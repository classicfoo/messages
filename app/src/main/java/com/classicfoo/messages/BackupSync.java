package com.classicfoo.messages;

import android.app.job.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import org.json.*;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class BackupSync {
    private static final String HOST="https://message-backup.classicfoo.com";
    private static final String AES="messages-backup-token", RSA="messages-backup-draft-key";
    private static final int IMMEDIATE=81031, PERIODIC=81032;
    static final AtomicBoolean BUSY=new AtomicBoolean();
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("private_backup",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return prefs(c).getBoolean("enabled",false);}
    static boolean paired(Context c){return prefs(c).contains("token");}
    static KeyStore keystore()throws Exception{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;}
    private static javax.crypto.SecretKey tokenKey()throws Exception{
        KeyStore k=keystore();
        if(!k.containsAlias(AES)){
            KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(AES,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            g.generateKey();
        }
        return (javax.crypto.SecretKey)keystore().getKey(AES,null);
    }
    private static PublicKey draftPublic()throws Exception{
        KeyStore k=keystore();
        if(!k.containsAlias(RSA)){
            KeyPairGenerator g=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA,"AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder(RSA,KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA1)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP).build());g.generateKeyPair();
        }
        return keystore().getCertificate(RSA).getPublicKey();
    }
    static PrivateKey draftPrivate()throws Exception{return (PrivateKey)keystore().getKey(RSA,null);}
    private static void saveToken(Context c,String token)throws Exception{
        Cipher a=Cipher.getInstance("AES/GCM/NoPadding");a.init(Cipher.ENCRYPT_MODE,tokenKey());
        prefs(c).edit().putString("token",BackupCrypto.b64(a.doFinal(token.getBytes(StandardCharsets.UTF_8))))
            .putString("tokenIv",BackupCrypto.b64(a.getIV())).commit();
    }
    static String getToken(Context c)throws Exception{
        SharedPreferences p=prefs(c);String enc=p.getString("token",null);
        if(enc==null)throw new IOException("Not paired");
        Cipher a=Cipher.getInstance("AES/GCM/NoPadding");
        a.init(Cipher.DECRYPT_MODE,tokenKey(),new GCMParameterSpec(128,BackupCrypto.un64(p.getString("tokenIv",""))));
        return new String(a.doFinal(BackupCrypto.un64(enc)),StandardCharsets.UTF_8);
    }
    private static synchronized String device(Context c){
        SharedPreferences p=prefs(c);String id=p.getString("device",null);
        if(id==null){id=UUID.randomUUID().toString();p.edit().putString("device",id).commit();}
        return id;
    }
    static JSONObject post(String path,JSONObject obj,String token)throws Exception{
        HttpsURLConnection h=(HttpsURLConnection)new URL(HOST+path).openConnection();
        h.setInstanceFollowRedirects(false);h.setConnectTimeout(15000);h.setReadTimeout(20000);
        h.setRequestMethod("POST");h.setDoOutput(true);h.setRequestProperty("Content-Type","application/json");
        if(token!=null)h.setRequestProperty("Authorization","Bearer "+token);
        byte[] body=obj.toString().getBytes(StandardCharsets.UTF_8);if(body.length>1024*1024)throw new IOException("Batch too large");
        h.setFixedLengthStreamingMode(body.length);
        try{
            try(OutputStream os=h.getOutputStream()){os.write(body);}
            int status=h.getResponseCode();if(status!=200)throw new IOException("Server returned "+status);
            ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=h.getInputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>1024*1024)throw new IOException("Response too large");out.write(b,0,n);}}
            return new JSONObject(out.toString("UTF-8"));
        }finally{h.disconnect();}
    }
    static void pair(Context c,String code)throws Exception{
        if(!SmsStore.ready(c))throw new IOException("Default SMS access required");
        JSONObject result=post("/v1/pair",new JSONObject().put("code",code.trim()).put("device",device(c))
            .put("publicKey",BackupCrypto.b64(draftPublic().getEncoded())),null);
        String token=result.getString("token");if(token.length()<40)throw new IOException("Invalid response");
        saveToken(c,token);
    }
    static void enable(Context c){prefs(c).edit().putBoolean("enabled",true).commit();schedule(c);}
    static void pause(Context c){
        prefs(c).edit().putBoolean("enabled",false).commit();JobScheduler s=c.getSystemService(JobScheduler.class);
        if(s!=null){s.cancel(IMMEDIATE);s.cancel(PERIODIC);}
    }
    static void schedule(Context c){
        if(!enabled(c)||!paired(c)||!SmsStore.ready(c))return;
        JobScheduler s=c.getSystemService(JobScheduler.class);if(s==null)return;
        ComponentName service=new ComponentName(c,BackupJobService.class);
        if(s.getPendingJob(IMMEDIATE)==null)s.schedule(new JobInfo.Builder(IMMEDIATE,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        if(s.getPendingJob(PERIODIC)==null)s.schedule(new JobInfo.Builder(PERIODIC,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(15*60*1000L).build());
    }
    private static PublicKey archiveKey(Context c)throws Exception{
        try(InputStream in=c.getResources().openRawResource(R.raw.backup_public_key)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[1024];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(out.toByteArray()));
        }
    }
    static final class Checkpoint extends SQLiteOpenHelper {
        Checkpoint(Context c){super(c,"backup_checkpoint",null,1);}
        public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE synced(id TEXT PRIMARY KEY)");}
        public void onUpgrade(SQLiteDatabase d,int oldV,int newV){}
    }
    private static void upload(Context c,SQLiteDatabase d,JSONArray batch,List<String> keys)throws Exception{
        if(batch.length()==0)return;
        if(!enabled(c)||!SmsStore.ready(c)||Thread.currentThread().isInterrupted())throw new IOException("Sync paused");
        JSONObject ack=post("/v1/sync",new JSONObject().put("records",batch),getToken(c));
        if(ack.getInt("accepted")!=keys.size())throw new IOException("Incomplete acknowledgement");
        d.beginTransaction();try{for(String key:keys){ContentValues v=new ContentValues();v.put("id",key);d.insertWithOnConflict("synced",null,v,SQLiteDatabase.CONFLICT_IGNORE);}d.setTransactionSuccessful();}finally{d.endTransaction();}
    }
    static void sync(Context c)throws Exception{
        if(!enabled(c)||!SmsStore.ready(c)||!paired(c))return;
        if(!BUSY.compareAndSet(false,true))throw new IOException("Sync busy");
        try(Checkpoint checkpoint=new Checkpoint(c)){
            SQLiteDatabase d=checkpoint.getWritableDatabase();
            HashSet<String> done=new HashSet<>();try(Cursor cur=d.query("synced",new String[]{"id"},null,null,null,null,null)){while(cur.moveToNext())done.add(cur.getString(0));}
            PublicKey pub=archiveKey(c);String device=device(c);
            JSONArray batch=new JSONArray();List<String> keys=new ArrayList<>();int estimated=0;
            try(Cursor cur=c.getContentResolver().query(SmsStore.SMS,SmsStore.PROJECTION,"type IN (1,2)",null,"_id ASC")){
                if(cur==null)throw new IOException("SMS unavailable");
                while(cur.moveToNext()){
                    if(!enabled(c)||Thread.currentThread().isInterrupted())throw new IOException("Sync paused");
                    SmsStore.Msg m=SmsStore.row(cur);
                    String id=BackupCrypto.hash(device+":"+m.id+":"+m.date+":"+m.type);
                    if(done.contains(id))continue;
                    JSONObject item=BackupCrypto.encrypt(id,new JSONObject().put("address",m.address).put("body",m.body).put("date",m.date).put("type",m.type),pub);
                    int len=item.toString().length();
                    if(batch.length()>=48||estimated+len>700000){upload(c,d,batch,keys);batch=new JSONArray();keys=new ArrayList<>();estimated=0;}
                    batch.put(item);keys.add(id);estimated+=len;
                }
            }
            upload(c,d,batch,keys);
            try(Cursor count=d.rawQuery("SELECT COUNT(*) FROM synced",null)){if(count.moveToFirst())prefs(c).edit().putInt("count",count.getInt(0)).putLong("last",System.currentTimeMillis()).putString("status","Synced").apply();}
        }catch(Exception ex){prefs(c).edit().putString("status","Sync pending — will retry").apply();throw ex;}finally{BUSY.set(false);}
    }
    static JSONArray drafts(Context c)throws Exception{
        if(!paired(c)||!enabled(c))throw new IOException("Enable backup first");
        return post("/v1/drafts",new JSONObject(),getToken(c)).getJSONArray("drafts");
    }
    static boolean alreadyAttempted(Context c,String id){return prefs(c).getBoolean("draft_"+id,false);}
    static void markAttempted(Context c,String id){prefs(c).edit().putBoolean("draft_"+id,true).commit();}
    static void draftResult(Context c,String id,String status)throws Exception{
        post("/v1/draft-result",new JSONObject().put("id",id).put("state",status),getToken(c));
    }
}
