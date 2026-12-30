"""Encrypted outgoing SMS draft relay. SMS archive uploads are disabled."""
import argparse, base64, hashlib, hmac, json, os, re, secrets, sqlite3, sys, time, threading
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

DATA = Path(os.environ.get("SMS_BACKUP_DATA", "/var/www/message-backup/data"))
PRIVATE = Path(os.environ.get("SMS_BACKUP_PRIVATE", "/var/lib/classicfoo-message-backup/private.pem"))
VOICE_SIGNING = Path(os.environ.get("SMS_VOICE_SIGNING", "/var/lib/classicfoo-message-backup/voice-signing.pem"))
DB = DATA / "archive.sqlite3"
MAX_BODY = 1024 * 1024
MAX_BATCH = 64
PAIR_LIMIT = 8
LOCK = threading.Lock()
attempts = []
ID = re.compile(r"^[0-9a-f]{64}$")
DEVICE = re.compile(r"^[0-9a-f-]{36}$")

def digest(s): return hashlib.sha256(s.encode()).hexdigest()
def now(): return int(time.time())
def db():
    DATA.mkdir(mode=0o700, parents=True, exist_ok=True)
    c = sqlite3.connect(DB, timeout=10)
    c.execute("PRAGMA journal_mode=WAL")
    c.execute("CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY,v TEXT NOT NULL)")
    c.execute("CREATE TABLE IF NOT EXISTS records(id TEXT PRIMARY KEY,wrapped TEXT NOT NULL,nonce TEXT NOT NULL,cipher TEXT NOT NULL,received INTEGER NOT NULL)")
    c.execute("CREATE TABLE IF NOT EXISTS drafts(id TEXT PRIMARY KEY,wrapped TEXT NOT NULL,nonce TEXT NOT NULL,cipher TEXT NOT NULL,expires INTEGER NOT NULL,state TEXT NOT NULL DEFAULT 'pending')")
    c.commit()
    return c
def get(c,k,d=""):
    r=c.execute("SELECT v FROM kv WHERE k=?", (k,)).fetchone()
    return r[0] if r else d
def setv(c,k,v): c.execute("INSERT OR REPLACE INTO kv VALUES(?,?)",(k,str(v)))
def b64(s, maxlen, exact=None):
    if not isinstance(s,str) or len(s)>maxlen: raise ValueError("bad envelope")
    v=base64.b64decode(s, validate=True)
    if exact is not None and len(v)!=exact: raise ValueError("bad envelope")
    return v
def envelope(o):
    if not isinstance(o,dict) or set(o)!={"id","wrapped","nonce","cipher"} or not isinstance(o["id"],str) or not ID.fullmatch(o["id"]): raise ValueError("bad envelope")
    b64(o["wrapped"], 600, 384)
    b64(o["nonce"], 24, 12)
    if len(b64(o["cipher"], 180000))<16: raise ValueError("bad ciphertext")
    return tuple(o[k] for k in ("id","wrapped","nonce","cipher"))

def pair(c,p):
    if p.get("mode")!="drafts-v1": return None
    code=p.get("code",""); dev=p.get("device",""); pub=p.get("publicKey","")
    if not isinstance(code,str) or not isinstance(dev,str) or not DEVICE.fullmatch(dev): return None
    if len(code)>100 or not get(c,"pair_hash") or int(get(c,"pair_until","0"))<now() or not hmac.compare_digest(get(c,"pair_hash"),digest(code.strip())): return None
    # Validate the device key separately; service never has the archive private key.
    from cryptography.hazmat.primitives.serialization import load_der_public_key
    from cryptography.hazmat.primitives.asymmetric.rsa import RSAPublicKey
    key=load_der_public_key(b64(pub,1024))
    if not isinstance(key,RSAPublicKey) or key.key_size not in (2048,3072): raise ValueError("invalid device key")
    # One active device. Existing encrypted archive is retained.
    token=secrets.token_urlsafe(48)
    setv(c,"token_hash",digest(token));setv(c,"device",dev);setv(c,"phone_pub",pub);setv(c,"mode","drafts-v1")
    c.execute("DELETE FROM kv WHERE k IN ('pair_hash','pair_until')")
    c.execute("UPDATE drafts SET state='cancelled' WHERE state='pending'")
    return token
def authorized(c, header):
    if not isinstance(header,str) or not header.startswith("Bearer ") or len(header)>200: return False
    token_hash=get(c,"token_hash")
    return get(c,"mode")=="drafts-v1" and bool(token_hash) and hmac.compare_digest(token_hash,digest(header[7:]))

class Handler(BaseHTTPRequestHandler):
    server_version="MessageBackup"
    sys_version=""
    def log_message(self,*args): pass # never log request data
    def response(self,code,obj):
        data=json.dumps(obj,separators=(",",":")).encode()
        self.send_response(code);self.send_header("Content-Type","application/json")
        self.send_header("Cache-Control","no-store");self.send_header("Content-Length",str(len(data)));self.end_headers()
        self.wfile.write(data)
    def do_GET(self):
        if self.path in ("/","/health"): return self.response(200,{"ok":True})
        return self.response(404,{"error":"not found"})
    def do_POST(self):
        try:
            if self.path=="/v1/sync": return self.response(410,{"error":"SMS history uploads disabled"})
            size=int(self.headers.get("Content-Length","0"))
            if size<1 or size>MAX_BODY: return self.response(413,{"error":"invalid size"})
            if not self.headers.get("Content-Type","").startswith("application/json"): return self.response(415,{"error":"invalid type"})
            if self.path not in ("/v1/pair","/v1/drafts","/v1/draft-result"): return self.response(404,{"error":"not found"})
            # Only bounded JSON, never log credentials, payload, or tokens.
            p=json.loads(self.rfile.read(size))
            if not isinstance(p,dict): raise ValueError("invalid input")
            with db() as c:
                c.execute("BEGIN IMMEDIATE")
                if self.path=="/v1/pair":
                    with LOCK:
                        cutoff=time.monotonic()-60
                        attempts[:]=[a for a in attempts if a>=cutoff]
                        if len(attempts)>=PAIR_LIMIT: return self.response(429,{"error":"try later"})
                        attempts.append(time.monotonic())
                    token=pair(c,p)
                    if token is None:return self.response(401,{"error":"invalid or expired pairing code"})
                    c.commit()
                    return self.response(200,{"token":token})
                if not authorized(c,self.headers.get("Authorization","")): return self.response(401,{"error":"not authorized"})
                if self.path=="/v1/drafts":
                    items=c.execute("SELECT id,wrapped,nonce,cipher FROM drafts WHERE state='pending' AND expires>=? ORDER BY expires LIMIT 20",(now(),)).fetchall()
                    return self.response(200,{"drafts":[dict(zip(("id","wrapped","nonce","cipher"),r)) for r in items]})
                rid=p.get("id"); state=p.get("state")
                if not isinstance(rid,str) or not ID.fullmatch(rid) or state not in ("sent","discarded","attempted","failed"): raise ValueError("invalid result")
                c.execute("UPDATE drafts SET state=? WHERE id=? AND state IN ('pending','attempted')",(state,rid))
                c.commit();return self.response(200,{"ok":True})
        except (ValueError,TypeError,KeyError,OverflowError): self.response(400,{"error":"invalid request"})
        except Exception: self.response(500,{"error":"request failed"})

def crypto():
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import padding
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    oaep=padding.OAEP(mgf=padding.MGF1(algorithm=hashes.SHA256()),algorithm=hashes.SHA256(),label=None)
    return serialization,AESGCM,oaep

def decrypt(row,private):
    ser,aes,oaep=crypto()
    rid,w,n,ct=row
    key=private.decrypt(base64.b64decode(w),oaep)
    return json.loads(aes(key).decrypt(base64.b64decode(n),base64.b64decode(ct),rid.encode()))

def encrypt(rid,payload,pub):
    ser,aes,oaep=crypto()
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import padding
    oaep=padding.OAEP(mgf=padding.MGF1(algorithm=hashes.SHA1()),algorithm=hashes.SHA256(),label=None)
    key=aes.generate_key(bit_length=256);nonce=secrets.token_bytes(12)
    data=aes(key).encrypt(nonce,json.dumps(payload,separators=(",",":"),ensure_ascii=False).encode(),rid.encode())
    return (rid,base64.b64encode(pub.encrypt(key,oaep)).decode(),base64.b64encode(nonce).decode(),base64.b64encode(data).decode())

def cli():
    parser=argparse.ArgumentParser()
    sub=parser.add_subparsers(dest="cmd",required=True)
    sub.add_parser("serve");sub.add_parser("pair-code");sub.add_parser("status");sub.add_parser("revoke")
    s=sub.add_parser("search");s.add_argument("--sender");s.add_argument("--contains");s.add_argument("--since",type=int,help="Unix timestamp seconds");s.add_argument("--limit",type=int,default=20)
    sub.add_parser("draft",help="Read JSON {to,body} from stdin; queued for phone review, never sends")
    sub.add_parser("draft-status")
    sub.add_parser("voice-send",help="Queue exactly one short-lived, signed, user-confirmed SMS; phone must opt in and whitelist the recipient")
    a=parser.parse_args()
    os.umask(0o077)
    if a.cmd=="serve":
        with db(): pass
        server=ThreadingHTTPServer(("127.0.0.1",int(os.environ.get("PORT","3822"))),Handler)
        server.serve_forever();return
    with db() as c:
        if a.cmd=="pair-code":
            code=secrets.token_urlsafe(15)
            setv(c,"pair_hash",digest(code));setv(c,"pair_until",now()+900)
            print(json.dumps({"pairing_code":code,"expires_in_seconds":900}))
        elif a.cmd=="status":
            print(json.dumps({"paired":bool(get(c,"token_hash")),"encrypted_messages":c.execute("SELECT count(*) FROM records").fetchone()[0],"pending_drafts":c.execute("SELECT count(*) FROM drafts WHERE state='pending' AND expires>=?",(now(),)).fetchone()[0]}))
        elif a.cmd=="revoke":
            c.execute("DELETE FROM kv WHERE k IN ('token_hash','pair_hash','pair_until','phone_pub')");c.execute("UPDATE drafts SET state='cancelled' WHERE state='pending'");print("Revoked; archive retained.")
        elif a.cmd=="search":
            if not any((a.sender,a.contains,a.since)):parser.error("specify sender, contains or since; use a targeted query")
            if not 1<=a.limit<=100:parser.error("limit 1–100")
            ser,_,_=crypto();key=ser.load_pem_private_key(PRIVATE.read_bytes(),password=None)
            matches=[]
            for row in c.execute("SELECT id,wrapped,nonce,cipher FROM records"):
                try:m=decrypt(row,key)
                except Exception:continue
                if not isinstance(m,dict):continue
                if a.sender and a.sender.casefold() not in str(m.get("address","")).casefold():continue
                if a.contains and a.contains.casefold() not in str(m.get("body","")).casefold():continue
                if a.since and int(m.get("date",0))<a.since*1000:continue
                matches.append(m)
            matches.sort(key=lambda m:int(m.get("date",0)),reverse=True)
            print(json.dumps(matches[:a.limit],ensure_ascii=False))
        elif a.cmd in ("draft","voice-send"):
            if get(c,"mode")!="drafts-v1" or not get(c,"token_hash") or not get(c,"phone_pub"):parser.error("pair phone first")
            p=json.load(sys.stdin)
            to=p.get("to","");body=p.get("body","")
            if not isinstance(to,str) or not re.fullmatch(r"\+?[0-9 ()-]{3,32}",to) or not isinstance(body,str) or not 1<=len(body)<=10000:parser.error("invalid recipient or message")
            ser,_,_=crypto();pub=ser.load_der_public_key(base64.b64decode(get(c,"phone_pub")))
            rid=secrets.token_hex(32)
            if a.cmd=="voice-send":
                # Only normal Australian mobile recipients, not premium/short/overseas numbers.
                if not re.fullmatch(r"\+614[0-9]{8}",to):parser.error("voice send requires an exact Australian mobile number in +614 format")
                if p.get("confirmed") is not True or len(body)>1000:parser.error("specific user confirmation and 1–1000 characters required")
                if c.execute("SELECT count(*) FROM drafts WHERE state='pending' AND expires>=?",(now(),)).fetchone()[0]:parser.error("another draft is pending")
                from cryptography.hazmat.primitives import hashes
                from cryptography.hazmat.primitives.asymmetric import padding
                expires=now()+300
                command=json.dumps({"id":rid,"to":to,"body":body,"expires":expires,"mode":"voice-send-v1"},ensure_ascii=False,separators=(",",":")).encode()
                key=ser.load_pem_private_key(VOICE_SIGNING.read_bytes(),password=None)
                signature=key.sign(command,padding.PKCS1v15(),hashes.SHA256())
                row=encrypt(rid,{"voiceCommand":base64.b64encode(command).decode(),"signature":base64.b64encode(signature).decode()},pub)
            else:
                expires=now()+86400
                row=encrypt(rid,{"to":to,"body":body,"expires":expires},pub)
            c.execute("INSERT INTO drafts(id,wrapped,nonce,cipher,expires,state) VALUES(?,?,?,?,?,'pending')",row+(expires,))
            print(json.dumps({"draft_id":rid,"status":"queued signed voice send; not sent" if a.cmd=="voice-send" else "queued for phone review; not sent"}))
        elif a.cmd=="draft-status":
            print(json.dumps([{"id":r[0],"state":r[1],"expires":r[2]} for r in c.execute("SELECT id,state,expires FROM drafts ORDER BY expires DESC LIMIT 30")]))

if __name__=="__main__":cli()
