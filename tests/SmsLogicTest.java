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
  System.out.println("Recipient validation and multipart send-state tests passed.");
 }
}
