package com.classicfoo.messages;
import java.util.*;
public final class SmsLogicTest {
 public static void main(String[] args) {
  if(!"+61412345678".equals(SmsLogic.recipient("+61 412 345 678")))throw new AssertionError();
  if(SmsLogic.recipient("0412;999")!=null||SmsLogic.recipient("Origin")!=null)throw new AssertionError();
  if(!"sending".equals(SmsLogic.result(Set.of(0),2,false)))throw new AssertionError();
  if(!"failed".equals(SmsLogic.result(Set.of(0,1),2,true)))throw new AssertionError();
  if(!"sent".equals(SmsLogic.result(Set.of(0,1),2,false)))throw new AssertionError();
  if(!"AC".equals(SmsLogic.initials("Alex Chen")))throw new AssertionError();
  System.out.println("Recipient validation and multipart send-state tests passed.");
 }
}
