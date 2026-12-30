import base64,json,tempfile,unittest
from pathlib import Path
from cryptography.hazmat.primitives import serialization,hashes
from cryptography.hazmat.primitives.asymmetric import rsa,padding
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
import message_backup as m
class Test(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        m.DATA=Path(self.tmp.name);m.DB=m.DATA/"archive.sqlite3"
        self.key=rsa.generate_private_key(public_exponent=65537,key_size=3072)
    def tearDown(self): self.tmp.cleanup()
    def test_pair(self):
        pub=base64.b64encode(self.key.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
        with m.db() as c:
            m.setv(c,"pair_hash",m.digest("fixture-code"));m.setv(c,"pair_until",m.now()+900)
            payload={"code":"fixture-code","device":"11111111-2222-3333-4444-555555555555","publicKey":pub,"mode":"drafts-v1"}
            token=m.pair(c,payload)
            self.assertTrue(m.authorized(c,"Bearer "+token))
            self.assertFalse(m.authorized(c,"Bearer wrong"))
            self.assertIsNone(m.pair(c,payload))
    def test_archive_envelope(self):
        rid="a"*64;nonce=b"0"*12;key=AESGCM.generate_key(bit_length=256)
        wrap=self.key.public_key().encrypt(key,padding.OAEP(mgf=padding.MGF1(hashes.SHA256()),algorithm=hashes.SHA256(),label=None))
        msg={"address":"synthetic","body":"fixture text","date":12345,"type":1}
        cipher=AESGCM(key).encrypt(nonce,json.dumps(msg).encode(),rid.encode())
        row={"id":rid,"wrapped":base64.b64encode(wrap).decode(),"nonce":base64.b64encode(nonce).decode(),"cipher":base64.b64encode(cipher).decode()}
        vals=m.envelope(row)
        self.assertEqual(m.decrypt(vals,self.key),msg)
        with m.db() as c:
            c.executemany("INSERT OR IGNORE INTO records VALUES(?,?,?,?,?)",[vals+(m.now(),)]*2)
            self.assertEqual(c.execute("SELECT count(*) FROM records").fetchone()[0],1)
            self.assertNotIn(b"fixture text",m.DB.read_bytes())
    def test_draft_oaep(self):
        rid="b"*64;row=m.encrypt(rid,{"to":"+61000000000","body":"fixture only"},self.key.public_key())
        key=self.key.decrypt(base64.b64decode(row[1]),padding.OAEP(mgf=padding.MGF1(hashes.SHA1()),algorithm=hashes.SHA256(),label=None))
        self.assertEqual(json.loads(AESGCM(key).decrypt(base64.b64decode(row[2]),base64.b64decode(row[3]),rid.encode()))["body"],"fixture only")
    def test_voice_cli_signed_single_use(self):
        import subprocess,sys,os
        signer=rsa.generate_private_key(public_exponent=65537,key_size=2048)
        keyfile=m.DATA/"fixture-sign.pem"
        keyfile.write_bytes(signer.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
        phone=rsa.generate_private_key(public_exponent=65537,key_size=2048)
        pub=base64.b64encode(phone.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
        with m.db() as c:
            m.setv(c,"pair_hash",m.digest("fixture-code"));m.setv(c,"pair_until",m.now()+900)
            self.assertTrue(m.pair(c,{"mode":"drafts-v1","code":"fixture-code","device":"11111111-2222-3333-4444-555555555555","publicKey":pub}))
        env=dict(os.environ,SMS_BACKUP_DATA=str(m.DATA),SMS_VOICE_SIGNING=str(keyfile))
        def queue(payload):
            return subprocess.run([sys.executable,m.__file__,"voice-send"],input=json.dumps(payload),text=True,capture_output=True,env=env)
        payload={"to":"+61400000000","body":"synthetic fixture","confirmed":True}
        self.assertNotEqual(queue(dict(payload,confirmed=False)).returncode,0)
        self.assertNotEqual(queue(dict(payload,to="1900")).returncode,0)
        self.assertEqual(queue(payload).returncode,0)
        self.assertNotEqual(queue(payload).returncode,0)
        with m.db() as c:
            rid,w,n,ct=c.execute("SELECT id,wrapped,nonce,cipher FROM drafts").fetchone()
            self.assertEqual(c.execute("SELECT count(*) FROM records").fetchone()[0],0)
        key=phone.decrypt(base64.b64decode(w),padding.OAEP(mgf=padding.MGF1(hashes.SHA1()),algorithm=hashes.SHA256(),label=None))
        outer=json.loads(AESGCM(key).decrypt(base64.b64decode(n),base64.b64decode(ct),rid.encode()))
        raw=base64.b64decode(outer["voiceCommand"]);sig=base64.b64decode(outer["signature"])
        signer.public_key().verify(sig,raw,padding.PKCS1v15(),hashes.SHA256())
        command=json.loads(raw)
        self.assertEqual(command["id"],rid);self.assertEqual(command["body"],payload["body"]);self.assertEqual(command["to"],payload["to"])
        self.assertTrue(m.now()<command["expires"]<=m.now()+300)
    def test_reject_plaintext(self):
        with self.assertRaises(ValueError):m.envelope({"id":"a"*64,"body":"fixture"})

class HTTPTest(unittest.TestCase):
    def test_authenticated_http(self):
        import json, urllib.request, urllib.error, threading
        from http.server import ThreadingHTTPServer
        with tempfile.TemporaryDirectory() as tmp:
            m.DATA=Path(tmp);m.DB=m.DATA/"archive.sqlite3"
            archive=rsa.generate_private_key(public_exponent=65537,key_size=3072)
            phone=rsa.generate_private_key(public_exponent=65537,key_size=2048)
            pub=base64.b64encode(phone.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)).decode()
            with m.db() as c:
                m.setv(c,"pair_hash",m.digest("test-code"));m.setv(c,"pair_until",m.now()+900)
            server=ThreadingHTTPServer(("127.0.0.1",0),m.Handler)
            thread=threading.Thread(target=server.serve_forever,daemon=True);thread.start()
            def post(path,obj,token=None):
                h={"Content-Type":"application/json"}
                if token:h["Authorization"]="Bearer "+token
                req=urllib.request.Request("http://127.0.0.1:"+str(server.server_address[1])+path,json.dumps(obj).encode(),headers=h)
                try:
                    with urllib.request.urlopen(req,timeout=3) as r:return r.status,json.load(r)
                except urllib.error.HTTPError as e:return e.code,json.load(e)
            try:
                self.assertEqual(post("/v1/sync",{"records":[]})[0],410)
                payload={"code":"test-code","device":"11111111-2222-3333-4444-555555555555","publicKey":pub,"mode":"drafts-v1"}
                self.assertEqual(post("/v1/pair",{k:v for k,v in payload.items() if k!="mode"})[0],401)
                status,reply=post("/v1/pair",payload);self.assertEqual(status,200);token=reply["token"]
                self.assertEqual(post("/v1/pair",payload)[0],401)
                rid="e"*64;key=AESGCM.generate_key(bit_length=256);nonce=b"9"*12
                wrapped=archive.public_key().encrypt(key,padding.OAEP(mgf=padding.MGF1(hashes.SHA256()),algorithm=hashes.SHA256(),label=None))
                msg={"address":"fixture","body":"synthetic SMS","date":12345,"type":1}
                row={"id":rid,"wrapped":base64.b64encode(wrapped).decode(),"nonce":base64.b64encode(nonce).decode(),"cipher":base64.b64encode(AESGCM(key).encrypt(nonce,json.dumps(msg).encode(),rid.encode())).decode()}
                self.assertEqual(post("/v1/sync",{"records":[row]},token)[0],410)
                self.assertEqual(post("/v1/sync",{"records":[row]},token)[0],410)
                with m.db() as c:
                    self.assertEqual(c.execute("SELECT count(*) FROM records").fetchone()[0],0)
                    draft=m.encrypt("d"*64,{"to":"+61000000000","body":"synthetic draft"},phone.public_key())
                    c.execute("INSERT INTO drafts(id,wrapped,nonce,cipher,expires,state) VALUES(?,?,?,?,?,'pending')",draft+(m.now()+100,))
                self.assertEqual(len(post("/v1/drafts",{},token)[1]["drafts"]),1)
                self.assertEqual(post("/v1/draft-result",{"id":"d"*64,"state":"attempted"},token)[0],200)
                self.assertEqual(post("/v1/drafts",{},token)[1]["drafts"],[])
                self.assertEqual(post("/v1/draft-result",{"id":"d"*64,"state":"sent"},token)[0],200)
                self.assertEqual(post("/v1/draft-result",{"id":"d"*64,"state":"attempted"},token)[0],200)
                with m.db() as c:self.assertEqual(c.execute("SELECT state FROM drafts WHERE id=?",("d"*64,)).fetchone()[0],"sent")
                self.assertEqual(post("/v1/search",{"q":"fixture"},token)[0],404)
            finally:server.shutdown();server.server_close()

if __name__=="__main__":unittest.main()
