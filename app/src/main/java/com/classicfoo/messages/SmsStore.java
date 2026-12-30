package com.classicfoo.messages;
import android.app.role.RoleManager;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.*;
import android.telephony.SubscriptionManager;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;
import android.Manifest;
import android.content.pm.PackageManager;
import java.util.*;

final class SmsStore {
    static final Uri SMS=Telephony.Sms.CONTENT_URI;
    static final String[] PROJECTION={"_id","thread_id","address","body","date","type","read","sub_id"};
    static boolean role(Context c) {
        RoleManager rm=c.getSystemService(RoleManager.class);
        return rm!=null&&rm.isRoleAvailable(RoleManager.ROLE_SMS)&&rm.isRoleHeld(RoleManager.ROLE_SMS);
    }
    static boolean ready(Context c){return role(c)&&c.checkSelfPermission(Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED;}
    static boolean canSend(Context c){return role(c)&&c.checkSelfPermission(Manifest.permission.SEND_SMS)==PackageManager.PERMISSION_GRANTED;}
    static class Msg{
        long id,thread,date;String address,body;int type,sub;boolean unread;
        Msg(long i,long t,String a,String b,long d,int ty,boolean u,int s){id=i;thread=t;address=a==null?"Unknown sender":a;body=b==null?"":b;date=d;type=ty;unread=u;sub=s;}
        boolean incoming(){return type==1;}
        String state(){return type==5?"Failed":type==4||type==6?"Sending…":type==3?"Draft":type==2?"Sent":"";}
    }
    static class ThreadRow {
        long id,date;String address,name,body,searchText="";boolean unread;int type;
        ThreadRow(Msg m,String n){id=m.thread;date=m.date;address=m.address;name=n;body=m.body;unread=m.incoming()&&m.unread;type=m.type;}
    }
    static Msg row(Cursor c){return new Msg(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3),c.getLong(4),c.getInt(5),c.getInt(6)==0,c.getInt(7));}
    static String contact(Context c,String address){
        if(address==null||address.isEmpty())return "Unknown sender";
        if(c.checkSelfPermission(Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED)return address;
        try(Cursor cursor=c.getContentResolver().query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(address)),new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){String n=cursor.getString(0);if(n!=null&&!n.isEmpty())return n;}
        }catch(RuntimeException ignored){}
        return address;
    }
    private static String country(Context c){
        try{TelephonyManager tm=c.getSystemService(TelephonyManager.class);String iso=tm==null?"":tm.getSimCountryIso();if(iso!=null&&iso.length()==2)return iso.toUpperCase(Locale.ROOT);}catch(RuntimeException ignored){}
        return Locale.getDefault().getCountry();
    }
    private static String international(String value,String country){
        try{return PhoneNumberUtils.formatNumberToE164(value,country);}catch(RuntimeException ignored){return null;}
    }
    static String phoneKey(Context c,String value){
        String valid=SmsLogic.recipient(value);if(valid==null)return "";
        String e164=international(valid,country(c));return e164!=null?e164:PhoneNumberUtils.normalizeNumber(valid);
    }
    static ThreadRow findConversation(Context c,List<ThreadRow> rows,String number) {
        String country=country(c),valid=SmsLogic.recipient(number);if(valid==null)return null;
        String normalized=PhoneNumberUtils.normalizeNumber(valid),e164=international(valid,country);
        for(ThreadRow row:rows){
            if(SmsLogic.recipient(row.address)==null)continue;
            if(normalized.equals(PhoneNumberUtils.normalizeNumber(row.address)))return row;
            if(e164!=null&&e164.equals(international(row.address,country)))return row;
        }
        // A stale or not-yet-loaded inbox must not create a new Android thread merely
        // because a contact was selected. Check exact known representations read-only.
        String intl=e164==null?valid:e164;
        try(Cursor cursor=c.getContentResolver().query(SMS,PROJECTION,"type != ? AND address IN (?,?,?)",new String[]{"3",number,normalized,intl},"date DESC, _id DESC")){
            if(cursor!=null&&cursor.moveToFirst()){Msg m=row(cursor);return new ThreadRow(m,contact(c,m.address));}
        }catch(RuntimeException ignored){}
        return null;
    }
    static List<ContactSearch.Person> phoneContacts(Context c){
        if(c.checkSelfPermission(Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED)return Collections.emptyList();
        String[] cols={ContactsContract.CommonDataKinds.Phone.CONTACT_ID,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.TYPE,ContactsContract.CommonDataKinds.Phone.LABEL,ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER};
        Map<Long,ContactSearch.Person> contacts=new LinkedHashMap<>();String country=country(c);
        try(Cursor cursor=c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,cols,null,null,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" COLLATE LOCALIZED ASC")){
            if(cursor==null)throw new IllegalStateException("Contacts unavailable");
            while(cursor.moveToNext()){
                long id=cursor.getLong(0);String name=cursor.getString(1),number=cursor.getString(2);
                if(SmsLogic.recipient(number)==null)continue;
                String key=international(number,country);if(key==null)key=cursor.getString(5);if(key==null||key.isEmpty())key=PhoneNumberUtils.normalizeNumber(number);
                String label=ContactsContract.CommonDataKinds.Phone.getTypeLabel(c.getResources(),cursor.getInt(3),cursor.getString(4)).toString();
                ContactSearch.Person p=contacts.get(id);if(p==null){p=new ContactSearch.Person(id,name==null||name.trim().isEmpty()?number:name);contacts.put(id,p);}
                p.add(new ContactSearch.NumberOption(number,label,key));
            }
        }
        return new ArrayList<>(contacts.values());
    }
    private static Map<String,String> contactIndex(Context c,String country){
        Map<String,String> index=new HashMap<>();
        if(c.checkSelfPermission(Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED)return index;
        String[] columns={ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME};
        // A single contact query avoids a separate slow provider lookup for every conversation.
        try(Cursor cursor=c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,columns,null,null,null)){
            if(cursor!=null)while(cursor.moveToNext()){
                String number=cursor.getString(0),normalized=cursor.getString(1),name=cursor.getString(2);
                if(number==null||name==null||name.trim().isEmpty())continue;
                String key=PhoneNumberUtils.normalizeNumber(number);
                if(!key.isEmpty())index.putIfAbsent(key,name);
                if(normalized!=null&&!normalized.isEmpty())index.putIfAbsent(normalized,name);
                String e164=international(number,country);if(e164!=null)index.putIfAbsent(e164,name);
            }
        }catch(RuntimeException ignored){}
        return index;
    }
    private static String indexedName(Map<String,String> contacts,String address,String country){
        if(SmsLogic.recipient(address)==null)return address; // alphanumeric service senders remain literal
        String exact=contacts.get(PhoneNumberUtils.normalizeNumber(address));
        if(exact!=null)return exact;
        String e164=international(address,country);
        return e164==null?address:contacts.getOrDefault(e164,address);
    }
    static List<ThreadRow> snapshot(Context c){
        if(!ready(c))return Collections.emptyList();
        String country=country(c);
        Map<String,String> contacts=contactIndex(c,country);
        Map<Long,ThreadRow> result=new LinkedHashMap<>();
        Map<Long,StringBuilder> searchable=new HashMap<>();
        // Walk the system SMS store once, building a small conversation row and an in-memory
        // search index. Nothing is persisted outside the Android SMS store.
        try(Cursor cursor=c.getContentResolver().query(SMS,PROJECTION,"type != ?",new String[]{"3"},"date DESC, _id DESC")){
            if(cursor==null)return Collections.emptyList();
            while(cursor.moveToNext()){
                Msg m=row(cursor);
                ThreadRow r=result.get(m.thread);
                if(r==null){
                    r=new ThreadRow(m,indexedName(contacts,m.address,country));result.put(m.thread,r);
                    searchable.put(m.thread,new StringBuilder((r.name+"\n"+r.address+"\n").toLowerCase(Locale.ROOT)));
                }else r.unread|=m.incoming()&&m.unread;
                searchable.get(m.thread).append(m.body.toLowerCase(Locale.ROOT)).append('\n');
            }
        }
        ArrayList<ThreadRow> out=new ArrayList<>(result.values());
        for(ThreadRow r:out)r.searchText=searchable.get(r.id).toString();
        return out;
    }
    static List<ThreadRow> filter(List<ThreadRow> rows,String query,boolean unreadOnly){
        String q=query==null?"":query.trim().toLowerCase(Locale.ROOT);
        ArrayList<ThreadRow> out=new ArrayList<>();
        for(ThreadRow r:rows)if(SmsLogic.matches(r.searchText,r.unread,q,unreadOnly))out.add(r);
        return out;
    }
    static List<ThreadRow> inbox(Context c,String query,boolean unreadOnly){return filter(snapshot(c),query,unreadOnly);}
    static List<Msg> thread(Context c,long id){
        if(!ready(c)||id<0)return Collections.emptyList();
        ArrayList<Msg> result=new ArrayList<>();
        try(Cursor cursor=c.getContentResolver().query(SMS,PROJECTION,"thread_id = ? AND type != ?",new String[]{Long.toString(id),"3"},"date ASC, _id ASC")){
            if(cursor!=null)while(cursor.moveToNext())result.add(row(cursor));
        }
        return result;
    }
    static long threadId(Context c,String addr){return Telephony.Threads.getOrCreateThreadId(c,addr);}
    static void read(Context c,long thread,boolean read){
        if(!ready(c)||thread<0)return;
        ContentValues v=new ContentValues();v.put("read",read?1:0);if(read)v.put("seen",1);
        c.getContentResolver().update(SMS,v,read?"thread_id = ? AND type = 1 AND (read = 0 OR seen = 0)":"thread_id = ? AND type = 1 AND read = 1",new String[]{Long.toString(thread)});
    }
    static void markAllRead(Context c){
        if(!ready(c))return;
        ContentValues v=new ContentValues();v.put("read",1);v.put("seen",1);
        c.getContentResolver().update(SMS,v,"type=1 AND read=0",null);
    }
    static void remove(Context c,long thread){
        if(!ready(c)||thread<0)throw new IllegalStateException("Messages is not the default SMS app.");
        c.getContentResolver().delete(SMS,"thread_id = ?",new String[]{Long.toString(thread)});
    }
    static Uri incoming(Context c,String address,String body,long sentAt,int sub){
        if(!ready(c))return null;
        if(sentAt>0)try(Cursor existing=c.getContentResolver().query(SMS,new String[]{"_id"},"type=1 AND address=? AND body=? AND date_sent=? AND sub_id=?",new String[]{address,body,Long.toString(sentAt),Integer.toString(sub)},null)){
            if(existing!=null&&existing.moveToFirst())return null;
        }
        ContentValues v=new ContentValues();v.put("address",address);v.put("body",body);v.put("date",System.currentTimeMillis());v.put("date_sent",sentAt);v.put("read",0);v.put("seen",0);v.put("type",1);
        if(SubscriptionManager.isValidSubscriptionId(sub))v.put("sub_id",sub);
        return c.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI,v);
    }
    static Uri outgoing(Context c,String address,String body,int sub){
        ContentValues v=new ContentValues();v.put("address",address);v.put("body",body);v.put("date",System.currentTimeMillis());v.put("read",1);v.put("seen",1);v.put("type",4);v.put("sub_id",sub);
        return c.getContentResolver().insert(Telephony.Sms.Outbox.CONTENT_URI,v);
    }
    static void markSent(Context c,Uri uri,boolean sent){
        if(uri==null||!role(c))return;
        ContentValues v=new ContentValues();v.put("type",sent?2:5);if(sent)v.put("date_sent",System.currentTimeMillis());
        c.getContentResolver().update(uri,v,null,null);
    }
}
