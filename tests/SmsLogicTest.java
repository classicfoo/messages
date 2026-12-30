package com.classicfoo.messages;
import java.util.*;
public final class SmsLogicTest {
 public static void main(String[] args) {
  if(!"+61412345678".equals(SmsLogic.recipient("+61 412 345 678")))throw new AssertionError();
  if(SmsLogic.recipient("0412;999")!=null||SmsLogic.recipient("Origin")!=null)throw new AssertionError();
  if(!"sending".equals(SmsLogic.result(1,2,false)))throw new AssertionError();
  if(!"failed".equals(SmsLogic.result(2,2,true)))throw new AssertionError();
  if(!"sent".equals(SmsLogic.result(2,2,false)))throw new AssertionError();
  if(!"AC".equals(SmsLogic.initials("Alex Chen")))throw new AssertionError();
  if(!SmsLogic.matches("alex chen\nold text\nlatest",true,"old text",false))throw new AssertionError("historic search");
  if(SmsLogic.matches("alex",false,"alex",true))throw new AssertionError("read filter");
  if(!SmsLogic.matches("alex",true,"",true))throw new AssertionError("unread filter");
  ContactSearch.Person alex=new ContactSearch.Person(1,"Alex Chen");
  alex.add(new ContactSearch.NumberOption("0412 345 678","Mobile","+61412345678"));
  alex.add(new ContactSearch.NumberOption("+61 412 345 678","Mobile","+61412345678"));
  alex.add(new ContactSearch.NumberOption("02 1234 5678","Work","+61212345678"));
  if(alex.numbers.size()!=2)throw new AssertionError("dedup only equivalent numbers");
  ContactSearch.Person grace=new ContactSearch.Person(2,"陳Grace");
  grace.add(new ContactSearch.NumberOption("0411 999 999","Mobile","+61411999999"));
  List<ContactSearch.Person> contacts=Arrays.asList(alex,grace);
  if(ContactSearch.filter(contacts,"alex").size()!=1||ContactSearch.filter(contacts,"+61 412").size()!=1||ContactSearch.filter(contacts,"0412").size()!=1||ContactSearch.filter(contacts,"陳").size()!=1)throw new AssertionError("name/number/unicode search");
  if(ContactSearch.filter(contacts,"no such person").size()!=0)throw new AssertionError("no results");
  if(!"0412345678".equals(ContactSearch.resolveRecipient("Alex Chen","Alex Chen","0412 345 678")))throw new AssertionError("selected contact resolves to number");
  if(ContactSearch.resolveRecipient("Alex Che","Alex Chen","0412 345 678")!=null)throw new AssertionError("modified label cannot use stale contact number");
  if(!"0491570006".equals(ContactSearch.resolveRecipient("0491 570 006","Alex Chen","0412 345 678")))throw new AssertionError("manual number replaces previous selected contact");
  if(ContactSearch.resolveRecipient("Alex Chen","","")!=null)throw new AssertionError("unselected name cannot send");
  System.out.println("Recipient validation and multipart send-state tests passed.");
 }
}
