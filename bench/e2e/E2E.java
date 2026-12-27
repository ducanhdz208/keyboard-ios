package hu.keyboard.proof;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import android.os.*; import android.view.*; import android.view.inputmethod.*; import java.io.*; import java.lang.reflect.*; import java.nio.file.*; import java.text.Normalizer; import java.util.*;
/** Types through the real service and view: touch events in, editor text out. Works with older versions of the app too. */
public class E2E {
  /** A plain text field that reports its selection late, as real apps do. */
  static class Editor { StringBuilder t=new StringBuilder(); int cur=0,cs=-1,ce=-1,batch=0; KeyboardService s; boolean changed; int os=0;
    InputConnection ic=(InputConnection)Proxy.newProxyInstance(E2E.class.getClassLoader(),new Class<?>[]{InputConnection.class},(p,m,a)->{ switch(m.getName()){
      case "setComposingText": { String v=a[0].toString(); int b=cs<0?cur:cs,e=cs<0?cur:ce; t.replace(b,e,v); cs=b; ce=b+v.length(); if(v.isEmpty())cs=ce=-1; cur=b+v.length(); note(); return true; }
      case "commitText": { String v=a[0].toString(); int b=cs<0?cur:cs,e=cs<0?cur:ce; t.replace(b,e,v); cs=ce=-1; cur=b+v.length(); note(); return true; }
      case "finishComposingText": cs=ce=-1; note(); return true;
      case "getTextBeforeCursor": return t.substring(Math.max(0,cur-(Integer)a[0]),cur);
      case "getTextAfterCursor": return t.substring(cur,Math.min(t.length(),cur+(Integer)a[0]));
      case "getSelectedText": return null;
      case "getSurroundingText": return new SurroundingText("",0,0,cur);
      case "deleteSurroundingText": { int n=(Integer)a[0]; int b=Math.max(0,cur-n); t.delete(b,cur); cur=b; note(); return true; }
      case "getCursorCapsMode": { int i=cur; while(i>0&&t.charAt(i-1)==' ')i--; return (i==0||".!?\n".indexOf(t.charAt(i-1))>=0)&&(i<cur||i==0)?0x4000:0; }
      case "beginBatchEdit": batch++; return true; case "endBatchEdit": batch--; if(batch==0&&changed) note(); return true;
      case "toString": return "editor"; case "hashCode": return 1; case "equals": return p==a[0]; default: return m.getReturnType()==boolean.class?(Object)true:m.getReturnType()==int.class?(Object)0:null; } });
    void note(){ if(batch>0){changed=true;return;} changed=false; int c=cur,a=cs,b=ce,o=os; os=cur; new Handler().post(()->s.onUpdateSelection(o,o,c,c,a,b)); } }
  final KeyboardService s=new KeyboardService(); final Editor ed=new Editor(); KeyboardProofView v; Field fs,fy,fh; Map<String,float[]> keys=new HashMap<>(); long wait=0;
  /** Starts the keyboard again with the files and settings of the one before. */
  static boolean keep;
  E2E(String language,int type) throws Exception { Looper.start(); if(!keep){ android.content.ContextWrapper.dir=Files.createTempDirectory("kb").toFile(); s.getSharedPreferences("keyboard_settings_v1",0).edit().clear().putString("language",language).apply(); } new File(android.content.ContextWrapper.dir,"nb").mkdirs(); new File(android.content.ContextWrapper.dir,"files").mkdirs(); ed.s=s; android.inputmethodservice.InputMethodService.connection=ed.ic; EditorInfo i=new EditorInfo(); i.inputType=type; android.inputmethodservice.InputMethodService.info=i; s.onCreate(); s.onCreateInputView(); s.onStartInput(i,false); s.onStartInputView(i,false);
    Field k=KeyboardService.class.getDeclaredField("keyboard"); k.setAccessible(true); v=(KeyboardProofView)k.get(s); fs=f("scale"); fy=f("shiftY"); fh=f("boardHeight"); redraw(); }
  Field f(String n) throws Exception { Field x=KeyboardProofView.class.getDeclaredField(n); x.setAccessible(true); return x; }
  void redraw(){ int h=v.getLayoutParams().height; v.layout(0,0,1260,h); v.draw(new android.graphics.Canvas()); }
  /** Finishes background work, as if the user paused for a moment. */
  void settle(int ms) throws Exception { long end=System.nanoTime()+ms*1000000L; int idle=0; while(idle<3||System.nanoTime()<end){ if(Looper.pump()==0) idle++; else idle=0; Thread.sleep(0,300000); } }
  Object session; Field fr,fw;
  /** Waits for the correction thread's answer about the open word, like the short pause before a space. */
  void answer() throws Exception { if(session==null){ Field c=KeyboardService.class.getDeclaredField("composition"); c.setAccessible(true); session=c.get(s); fr=CompositionSession.class.getDeclaredField("ready"); fw=CompositionSession.class.getDeclaredField("word"); fr.setAccessible(true); fw.setAccessible(true); } long end=System.nanoTime()+400_000_000L; while(System.nanoTime()<end){ Looper.pump(); if(((CharSequence)fw.get(session)).length()==0||fr.get(session)!=null) return; Thread.sleep(0,100000); } System.out.println("LATE "+ed.t); }
  /** Runs what the main thread has to do, without waiting. */
  void pump(){ while(Looper.pump()>0); }
  void touch(float x,float y,long hold) throws Exception { redraw(); float sc=fs.getFloat(v),sy=fy.getFloat(v),bh=fh.getFloat(v); float px=x*sc,py=(y*bh+sy+2556*(1-bh))*sc; long d=SystemClock.now; v.dispatchTouchEvent(MotionEvent.of(0,px,py,d,d)); SystemClock.now+=hold; v.dispatchTouchEvent(MotionEvent.of(1,px,py,d,SystemClock.now)); SystemClock.now+=70; if(wait==0) pump(); else settle((int)wait); }
  static final String L="qwertyuiopasdfghjklzxcvbnm"; static float cx(char c){int i=L.indexOf(c);int r=i<10?0:i<19?1:2;return new float[]{67.95f,125.9f,241.8f}[r]+115.9f*(i<10?i:i<19?i-10:i-19);} static float cy(char c){int i=L.indexOf(c);return 1794+162*(i<10?0:i<19?1:2);}
  void key(char c,float dx,float dy) throws Exception { if(c==' ') touch(589,2280,50); else if(c=='\b') touch(1094,2118,50); else touch(cx(c)+dx,Math.max(1702,cy(c)+dy),50); }
  void type(String t) throws Exception { for(char c:t.toCharArray()) key(c,0,0); }
  String text(){ return ed.t.toString(); }
  void close(){ s.onFinishInputView(true); s.onDestroy(); }
}
