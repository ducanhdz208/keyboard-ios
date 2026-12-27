package hu.keyboard.proof;
import hu.keyboard.proof.typing.EnglishFixer;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.TapHabit;
import hu.keyboard.proof.typing.Taps;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.vietnamese.Telex;
import java.io.*; import java.util.*;
public class Speed { static long mem(){ for(int i=0;i<4;i++) System.gc(); return Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory(); }
  public static void main(String[] a) throws Exception { long m0=mem(); Lab.load(); EnglishFixer ef=new EnglishFixer(Lab.en,Lab.enL); System.out.printf("memory %.1f MB%n",(mem()-m0)/1e6); KeyTargets t=Lab.targets(TapHabit.Shift.NONE); WordMemory mem=new WordMemory(); Random r=new Random(1); List<String> w=new ArrayList<>(); for(String f:new String[]{"slang.txt","compound.txt"}) w.addAll(Lab.lines(f)); for(int i=0;i<150;i++){ StringBuilder s=new StringBuilder(); int n=3+r.nextInt(16); for(int k=0;k<n;k++) s.append((char)('a'+r.nextInt(26))); w.add(s.toString()); } w.add("khoongbieetsnoisgif"); w.add("internationalizationn"); w.add("thankyouforeverythinggg");
    for(int round=0;round<4;round++){ double vi=0,en=0,viM=0,enM=0; String vw="",ew=""; for(String s:w){ int[] x=new int[s.length()],y=new int[s.length()]; for(int i=0;i<x.length;i++){int k=Lab.LS.indexOf(s.charAt(i)); x[i]=Math.round(Lab.X[k]+(float)r.nextGaussian()*25);y[i]=Math.round(Lab.Y[k]+(float)r.nextGaussian()*25);} Taps taps=t.read(s,x,y); Telex tx=new Telex(); String c=""; for(char ch:s.toCharArray()) c=tx.type(c,""+ch); long t0=System.nanoTime(); Lab.fixer.fix(c,taps,"",mem); long t1=System.nanoTime(); ef.fix(taps,List.of()); long t2=System.nanoTime(); vi+=t1-t0;en+=t2-t1; if(t1-t0>viM){viM=t1-t0;vw=s;} if(t2-t1>enM){enM=t2-t1;ew=s;} } System.out.printf("round %d: vietnamese avg %.2f ms max %.1f (%s), english avg %.2f max %.1f (%s)%n",round,vi/w.size()/1e6,viM/1e6,vw,en/w.size()/1e6,enM/1e6,ew); } } }
