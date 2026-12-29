package com.classicfoo.messages;
import java.util.*;
final class SmsLogic {
    static String recipient(String raw) {
        if(raw==null)return null;
        String n=raw.trim().replaceAll("[\\s().-]","");
        return n.matches("\\+?[0-9]{2,20}")?n:null;
    }
    static String result(int completed,int total,boolean failed) {
        if(total<1||completed<total)return "sending";
        return failed?"failed":"sent";
    }
    static boolean matches(String searchable,boolean unread,String query,boolean unreadOnly){
        return (!unreadOnly||unread)&&(query.isEmpty()||searchable.contains(query));
    }
    static String initials(String name){
        if(name==null||name.trim().isEmpty())return "?";
        String n=name.trim();
        if(n.matches("[+0-9 ()-]+"))return "#";
        String[] words=n.split("\\s+");
        return (words[0].substring(0,1)+(words.length>1?words[1].substring(0,1):"")).toUpperCase(Locale.ROOT);
    }
}
