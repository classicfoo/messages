package com.classicfoo.messages;
import android.app.Service;
import android.content.*;
import android.os.IBinder;
import android.net.Uri;
/** Android's protected quick-response entry point. Only sends after the system's explicit user action. */
public final class RespondService extends Service {
 @Override public IBinder onBind(Intent i){return null;}
 @Override public int onStartCommand(Intent i,int flags,int startId){
    if(i!=null&&"android.intent.action.RESPOND_VIA_MESSAGE".equals(i.getAction())&&SmsStore.role(this)){
        Uri u=i.getData();String address=u==null?null:u.getSchemeSpecificPart();
        String message=i.getStringExtra(Intent.EXTRA_TEXT);
        String error=SmsSender.send(this,address,message);
        if(error!=null)Alerts.show(this,4,"Quick reply not sent",error,null);
    }
    stopSelf(startId);return START_NOT_STICKY;
 }
}
