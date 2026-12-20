package hu.keyboard.proof;
/** Langs "es:manana_tambien_"...: types words in any language and prints the text. */
public class Langs { public static void main(String[] a) throws Exception { Thread.setDefaultUncaughtExceptionHandler((t,x)->{x.printStackTrace();System.exit(1);}); for(String w:a){ String l=w.substring(0,2); E2E e=new E2E(l,1); e.wait=40; e.type("a "); e.settle(1500); e.type(w.substring(3).replace('_',' ')); System.out.println(l+" -> ["+e.text()+"]"); e.close(); } System.exit(0); } }
