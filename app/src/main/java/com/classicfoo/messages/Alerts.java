package com.classicfoo.messages;
import android.app.*;
import android.content.*;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;

final class Alerts {
 static final String CHANNEL="incoming_sms";
 static void show(Context c,int id,String title,String text,String addr){
   if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
   NotificationManager nm=c.getSystemService(NotificationManager.class);if(nm==null)return;
   NotificationChannel channel=new NotificationChannel(CHANNEL,"Messages",NotificationManager.IMPORTANCE_HIGH);
   nm.createNotificationChannel(channel);
   Intent i=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
   if(addr!=null)i.putExtra("openAddress",addr);
   PendingIntent pi=PendingIntent.getActivity(c,id,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
   Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(pi).setCategory(Notification.CATEGORY_MESSAGE).build();
   nm.notify(id,n);
 }
 static void received(Context c,String address){show(c,10+(address.hashCode()&0x3fffffff),"New text message","Open Messages to read it.",address);}
 static void failure(Context c,long id){show(c,100000+(int)(id%100000),"Message not sent","Open Messages to check the failed SMS.",null);}
 static void mms(Context c){show(c,2,"MMS received","This SMS-only test app does not download MMS. Switch back to your previous messages app.",null);}
 static void cancel(Context c,String address){if(address!=null)c.getSystemService(NotificationManager.class).cancel(10+(address.hashCode()&0x3fffffff));}
}
