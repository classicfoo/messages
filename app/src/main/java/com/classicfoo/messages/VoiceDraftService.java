package com.classicfoo.messages;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

// Opt-in visible service for timely draft checks while the user talks to Dot.
// It does not capture or upload any existing SMS.
public final class VoiceDraftService extends Service {
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private boolean started;
    static void start(Context c){
        if(!BackupSync.voiceEnabled(c)||!SmsStore.ready(c))return;
        try{c.startForegroundService(new Intent(c,VoiceDraftService.class));}catch(RuntimeException ignored){}
    }
    static void stop(Context c){try{c.stopService(new Intent(c,VoiceDraftService.class));}catch(RuntimeException ignored){}}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&"disable".equals(intent.getAction())){
            BackupSync.setVoice(this,java.util.Collections.emptySet(),false);stopSelf();return START_NOT_STICKY;
        }
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("voice_sms","Hands-free SMS",NotificationManager.IMPORTANCE_LOW));
        Intent stop=new Intent(this,VoiceDraftService.class).setAction("disable");
        PendingIntent stopPi=PendingIntent.getService(this,930,stop,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(this,"voice_sms").setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Hands-free SMS enabled").setContentText("Waiting for individually confirmed messages")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).addAction(new Notification.Action.Builder(null,"Disable",stopPi).build()).build();
        startForeground(930,n);
        if(!BackupSync.voiceEnabled(this)||!SmsStore.ready(this)){stopSelf();return START_NOT_STICKY;}
        if(!started){
            started=true;worker.scheduleWithFixedDelay(()->{
                if(!BackupSync.voiceEnabled(this)||!SmsStore.ready(this)){stopSelf();return;}
                try{BackupSync.sync(getApplicationContext());}catch(Exception ignored){}
            },0,8,TimeUnit.SECONDS);
        }
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int startId,int fgsType){stopSelf();}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onDestroy(){worker.shutdownNow();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
