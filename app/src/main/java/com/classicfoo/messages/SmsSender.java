package com.classicfoo.messages;
import android.app.PendingIntent;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.telephony.*;
import java.util.*;

final class SmsSender {
    static final String ACTION="com.classicfoo.messages.SENT";
    static int defaultSub(){return SubscriptionManager.getDefaultSmsSubscriptionId();}
    static String send(Context c,String address,String body){return send(c,address,body,null);}
    static String send(Context c,String address,String body,String draftId){
        if(!SmsStore.canSend(c))return "Messages needs default SMS access and permission.";
        String to=SmsLogic.recipient(address);
        if(to==null)return "Enter a valid phone number.";
        if(body==null||body.trim().isEmpty())return "Enter a message.";
        int sub=defaultSub();
        if(!SubscriptionManager.isValidSubscriptionId(sub))return "Set a default SMS SIM in Android settings before sending.";
        Uri uri=null;
        try{
            SmsManager mgr=Build.VERSION.SDK_INT>=31?c.getSystemService(SmsManager.class).createForSubscriptionId(sub):SmsManager.getSmsManagerForSubscriptionId(sub);
            if(mgr==null)return "SMS service unavailable.";
            ArrayList<String> parts=mgr.divideMessage(body);
            if(parts.isEmpty())return "Unable to prepare message.";
            uri=SmsStore.outgoing(c,to,body,sub);
            if(uri==null)return "Couldn't save outgoing SMS. Nothing sent.";
            long id=ContentUris.parseId(uri);
            c.getSharedPreferences("send_results",Context.MODE_PRIVATE).edit().putInt(id+".total",parts.size()).putStringSet(id+".done",new HashSet<>()).putBoolean(id+".failed",false).putString(id+".draft",draftId).commit();
            ArrayList<PendingIntent> results=new ArrayList<>();
            for(int i=0;i<parts.size();i++){
                Intent result=new Intent(c,SentReceiver.class).setAction(ACTION).setData(Uri.parse("messages-result://sent/"+id+"/"+i)).putExtra("smsId",id).putExtra("part",i);
                results.add(PendingIntent.getBroadcast(c,0,result,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
            }
            if(parts.size()==1)mgr.sendTextMessage(to,null,parts.get(0),results.get(0),null);
            else mgr.sendMultipartTextMessage(to,null,parts,results,null);
            return null;
        }catch(RuntimeException e){
            if(uri!=null)try{SmsStore.markSent(c,uri,false);}catch(RuntimeException ignored){}
            return "SMS couldn't be sent. Check your SIM and mobile service.";
        }
    }
    static synchronized void result(Context c,long id,int part,boolean ok){
        SharedPreferences p=c.getSharedPreferences("send_results",Context.MODE_PRIVATE);
        int total=p.getInt(id+".total",0);if(total<1||part<0||part>=total)return;
        Set<String> done=new HashSet<>(p.getStringSet(id+".done",Collections.emptySet()));
        if(!done.add(Integer.toString(part)))return;
        boolean failed=p.getBoolean(id+".failed",false)||!ok;
        if(!"sending".equals(SmsLogic.result(done.size(),total,failed))){
            try{SmsStore.markSent(c,ContentUris.withAppendedId(SmsStore.SMS,id),!failed);}catch(RuntimeException ignored){}
            String draftId=p.getString(id+".draft",null);
            p.edit().remove(id+".total").remove(id+".done").remove(id+".failed").remove(id+".draft").apply();
            if(draftId!=null){BackupSync.recordReceipt(c,draftId,failed?"failed":"sent");BackupSync.schedule(c);}
            if(failed)Alerts.failure(c,id);
        }else p.edit().putStringSet(id+".done",done).putBoolean(id+".failed",failed).apply();
    }
}
