package com.classicfoo.messages;

import android.app.job.*;
import android.content.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import org.json.*;
import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class BackupSync {
    private static final String HOST="https://message-backup.classicfoo.com";
    private static final String AES="messages-drafts-token-v1", RSA="messages-drafts-key-v1";
    private static final int IMMEDIATE=81033, PERIODIC=81034;
    static final AtomicBoolean BUSY=new AtomicBoolean();
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("private_drafts_v1",Context.MODE_PRIVATE);}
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
            .put("mode","drafts-v1").put("publicKey",BackupCrypto.b64(draftPublic().getEncoded())),null);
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
        s.cancel(81031);s.cancel(81032);
        ComponentName service=new ComponentName(c,BackupJobService.class);
        if(s.getPendingJob(IMMEDIATE)==null)s.schedule(new JobInfo.Builder(IMMEDIATE,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
        if(s.getPendingJob(PERIODIC)==null)s.schedule(new JobInfo.Builder(PERIODIC,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(15*60*1000L).build());
    }
    // This job only checks the outgoing draft inbox and submits status receipts.
    // It never queries or uploads the SMS provider.
    static void sync(Context c)throws Exception{
        if(!enabled(c)||!SmsStore.ready(c)||!paired(c))return;
        if(!BUSY.compareAndSet(false,true))return;
        try{
            flushReceipts(c);
            JSONArray pending=drafts(c);
            boolean unseen=false;
            for(int i=0;i<pending.length();i++){
                String id=pending.getJSONObject(i).getString("id");
                if(!alreadyAttempted(c,id)&&!prefs(c).getBoolean("noticed_"+id,false)){
                    unseen=true;prefs(c).edit().putBoolean("noticed_"+id,true).apply();
                }
            }
            if(unseen)Alerts.show(c,319,"Draft ready for review","Open Messages and choose Review VPS drafts.",null);
        }finally{BUSY.set(false);}
    }
    static void flushReceipts(Context c)throws Exception{
        if(!enabled(c)||!paired(c))return;
        for(Map.Entry<String,?> entry:prefs(c).getAll().entrySet()){
            if(!entry.getKey().startsWith("receipt_")||!(entry.getValue() instanceof String))continue;
            String state=(String)entry.getValue(), id=entry.getKey().substring(8);
            draftResult(c,id,state);
            synchronized(BackupSync.class){
                if(state.equals(prefs(c).getString(entry.getKey(),"")))prefs(c).edit().remove(entry.getKey()).commit();
            }
        }
    }
    static JSONArray drafts(Context c)throws Exception{
        if(!paired(c)||!enabled(c))throw new IOException("Enable draft connection first");
        return post("/v1/drafts",new JSONObject(),getToken(c)).getJSONArray("drafts");
    }
    static boolean alreadyAttempted(Context c,String id){return prefs(c).getBoolean("draft_"+id,false);}
    static synchronized void markAttempted(Context c,String id){recordReceipt(c,id,"attempted");}
    static synchronized void recordReceipt(Context c,String id,String state){
        if(id==null||!id.matches("[0-9a-f]{64}"))return;
        prefs(c).edit().putBoolean("draft_"+id,true).putString("receipt_"+id,state).commit();
    }
    static void draftResult(Context c,String id,String status)throws Exception{
        post("/v1/draft-result",new JSONObject().put("id",id).put("state",status),getToken(c));
    }
}
