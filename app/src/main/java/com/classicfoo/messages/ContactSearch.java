package com.classicfoo.messages;
import java.text.Normalizer;
import java.util.*;
final class ContactSearch {
    static final class NumberOption {
        final String number,label,key;
        NumberOption(String number,String label,String key){this.number=number;this.label=label;this.key=key;}
    }
    static final class Person {
        final long id; final String name;final List<NumberOption> numbers=new ArrayList<>();
        Person(long id,String name){this.id=id;this.name=name;}
        void add(NumberOption option){for(NumberOption n:numbers)if(n.key.equals(option.key))return;numbers.add(option);}
    }
    static String folded(String s){return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);}
    static String digits(String s){return s==null?"":s.replaceAll("[^0-9]","");}
    static boolean matches(Person p,String raw){String q=folded(raw);if(q.isEmpty()||folded(p.name).contains(q))return true;
        if(!q.matches("[+0-9\\s().-]+"))return false;String d=digits(q);if(d.isEmpty())return false;
        for(NumberOption n:p.numbers)if(digits(n.number).contains(d)||digits(n.key).contains(d))return true;return false;}
    // A name is never a destination unless the user selected its exact number.
    // Editing the displayed label clears the selection in the UI.
    static String resolveRecipient(String typed,String label,String selected){
        if(typed!=null&&label!=null&&!label.isEmpty()&&typed.equals(label)&&selected!=null&&!selected.isEmpty())
            return SmsLogic.recipient(selected);
        return SmsLogic.recipient(typed);
    }
    static List<Person> filter(List<Person> all,String q){List<Person> found=new ArrayList<>();for(Person p:all)if(matches(p,q))found.add(p);return found;}
}
