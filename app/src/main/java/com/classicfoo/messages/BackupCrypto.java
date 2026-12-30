package com.classicfoo.messages;

import java.security.*;
import java.security.spec.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.JSONObject;
import android.util.Base64;
import java.nio.charset.StandardCharsets;

final class BackupCrypto {
    static String b64(byte[] b){return Base64.encodeToString(b,Base64.NO_WRAP);}
    static byte[] un64(String s){return Base64.decode(s,Base64.DEFAULT);}
    static JSONObject decrypt(JSONObject obj,PrivateKey key)throws Exception{
        // Android Keystore on Android 10 supports OAEP SHA-256 with MGF1 SHA-1,
        // not SHA-256. Drafts use the matching separate OAEP configuration.
        Cipher r=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        r.init(Cipher.DECRYPT_MODE,key,new OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA1,PSource.PSpecified.DEFAULT));
        byte[] aes=r.doFinal(un64(obj.getString("wrapped")));
        Cipher a=Cipher.getInstance("AES/GCM/NoPadding");a.init(Cipher.DECRYPT_MODE,new SecretKeySpec(aes,"AES"),new GCMParameterSpec(128,un64(obj.getString("nonce"))));
        a.updateAAD(obj.getString("id").getBytes(StandardCharsets.UTF_8));
        byte[] clear=a.doFinal(un64(obj.getString("cipher")));java.util.Arrays.fill(aes,(byte)0);
        return new JSONObject(new String(clear,StandardCharsets.UTF_8));
    }
}
