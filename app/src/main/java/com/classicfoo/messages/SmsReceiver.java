package com.classicfoo.messages;
import android.content.*;
import android.net.Uri;
import android.provider.Telephony;
import android.telephony.*;
import java.util.concurrent.*;

public final class SmsReceiver extends BroadcastReceiver {
 private static final ExecutorService IO=Executors.newSingleThreadExecutor();
 @Override public void onReceive(Context c,Intent i){
   if(!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(i.getAction())||!SmsStore.role(c))return;
   final PendingResult pending=goAsync();final Context app=c.getApplicationContext();
   final Intent input=new Intent(i);
   IO.execute(()->{
     try{
       SmsMessage[] parts=Telephony.Sms.Intents.getMessagesFromIntent(input);
       if(parts==null||parts.length==0||parts[0]==null)return;
       String address=parts[0].getOriginatingAddress();if(address==null)address="Unknown sender";
       StringBuilder text=new StringBuilder();for(SmsMessage part:parts)if(part!=null&&part.getMessageBody()!=null)text.append(part.getMessageBody());
       int sub=input.getIntExtra("subscription",input.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX",SubscriptionManager.INVALID_SUBSCRIPTION_ID));
       if(!SmsStore.ready(app))throw new IllegalStateException("SMS access missing");
       Uri saved=SmsStore.incoming(app,address,text.toString(),parts[0].getTimestampMillis(),sub);
       if(saved!=null){Alerts.received(app,address);BackupSync.schedule(app);}
     }catch(RuntimeException ex){Alerts.show(app,3,"Could not save SMS","Switch back to your previous messaging app and check messages.",null);}
     finally{pending.finish();}
   });
 }
}
