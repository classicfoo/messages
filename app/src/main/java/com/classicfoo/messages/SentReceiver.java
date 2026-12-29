package com.classicfoo.messages;
import android.app.Activity;
import android.content.*;
public final class SentReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent intent){
   if(!SmsSender.ACTION.equals(intent.getAction()))return;
   SmsSender.result(c,intent.getLongExtra("smsId",-1),intent.getIntExtra("part",-1),getResultCode()==Activity.RESULT_OK);
 }
}
