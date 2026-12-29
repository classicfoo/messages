package com.classicfoo.messages;
import android.content.*;
import android.provider.Telephony;
import java.io.*;
/** This test build explicitly does not download MMS. Preserve the notification PDU locally
 * rather than silently ignore an unsupported message. No network or sharing. */
public final class MmsReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent i){
   if(!Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION.equals(i.getAction())||!SmsStore.role(c))return;
   try{
     byte[] pdu=i.getByteArrayExtra("data");
     if(pdu!=null&&pdu.length<=1024*1024){
       File dir=new File(c.getFilesDir(),"unsupported-mms");dir.mkdirs();
       File f=File.createTempFile("notification-",".pdu",dir);
       try(FileOutputStream out=new FileOutputStream(f)){out.write(pdu);}
     }
     c.getSharedPreferences("settings",Context.MODE_PRIVATE).edit().putInt("mmsPending",c.getSharedPreferences("settings",Context.MODE_PRIVATE).getInt("mmsPending",0)+1).apply();
   }catch(IOException|RuntimeException ignored){}
   Alerts.mms(c);
 }
}
