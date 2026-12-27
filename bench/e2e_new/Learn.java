package hu.keyboard.proof;
import hu.keyboard.proof.typing.TypingMemory;
import java.io.*; import java.lang.reflect.*; import java.nio.file.*;
/** Learning through the real service: what is kept, where, and that switching it off removes it. */
public class Learn {
  static File nb(){ return new File(android.content.ContextWrapper.dir,"nb"); }
  static String files() throws Exception { StringBuilder b=new StringBuilder(); for(File f:nb().listFiles()) b.append(f.getName()).append("=").append(Files.readString(f.toPath()).replace("\n"," ").trim()).append("; "); return b.toString(); }
  static TypingMemory memory(E2E e) throws Exception { Field f=KeyboardService.class.getDeclaredField("memory"); f.setAccessible(true); return (TypingMemory)f.get(e.s); }
  static E2E open(String l,int type) throws Exception { E2E e=new E2E(l,type); e.wait=30; e.type("a "); e.settle(1800); return e; }
  static void words(E2E e,String w,int n) throws Exception { for(int i=0;i<n;i++) e.type(w+" "); e.settle(200); }
  static void shut(E2E e) throws Exception { e.close(); Thread.sleep(300); }
  static void set(E2E e,boolean on) throws Exception { e.s.getSharedPreferences("keyboard_settings_v1",0).edit().putBoolean("learn_typing",on).apply(); }
  static void is(String what,boolean ok){ System.out.println((ok?"ok    ":"WRONG ")+what); }
  public static void main(String[] a) throws Exception { Thread.setDefaultUncaughtExceptionHandler((t,x)->{x.printStackTrace();System.exit(1);});
    E2E e=open("vi",0x4001); words(e,"skibidi",4); is("word learned after some uses",memory(e).words.knows("skibidi")); words(e,"khoong",6); shut(e); String f=files(); System.out.println("      "+f); is("saved",f.contains("skibidi")); is("dictionary words are not saved",!f.contains("không"));
    E2E.keep=true; e=open("vi",0x4001); is("known after a restart",memory(e).words.knows("skibidi")); shut(e); String before=files();
    for(int type:new int[]{0x81,0x91,0xe1,0x21,0x11,0x80001,0x12}){ e=open("vi",type); words(e,"hunterx",5); is(String.format("nothing learned in field type %x",type),!memory(e).words.knows("hunterx")); shut(e); is("      file has no such word",!files().contains("hunterx")); }
    e=new E2E("vi",0x4001); android.inputmethodservice.InputMethodService.info.imeOptions=0x1000000; e.s.onStartInput(android.inputmethodservice.InputMethodService.info,false); e.s.onStartInputView(android.inputmethodservice.InputMethodService.info,false); e.wait=30; e.type("a "); e.settle(1500); words(e,"hunterx",5); is("nothing learned in a private field",!memory(e).words.knows("hunterx")); shut(e);
    e=open("vi",0x4001); words(e,"skibidi",1); e.type("bombardiro"); set(e,false); e.settle(300); is("switched off: forgotten",!memory(e).words.knows("skibidi")&&memory(e).words.isEmpty()); Thread.sleep(200); is("switched off: files gone",nb().listFiles().length==0); words(e,"skibidi",5); is("switched off: learns nothing",!memory(e).words.knows("skibidi")); shut(e); is("switched off: still no files  "+files(),nb().listFiles().length==0);
    set(e,true); e=open("vi",0x4001); words(e,"skibidi",4); shut(e); is("learned again",files().contains("skibidi")); set(e,false); e=open("vi",0x4001); Thread.sleep(200); is("switched off while closed: files gone at the next start",nb().listFiles().length==0); shut(e); System.exit(0); } }
