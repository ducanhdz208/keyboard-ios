package hu.keyboard.proof;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.TapHabit;
import java.util.*;
/** Wrong letters with fixed and dynamic key areas. */
public class Hit { public static void main(String[] a) throws Exception { Lab.load(); int reps=Integer.parseInt(a[0]);
  for(String f:new String[]{"vi","en","mix","names"}) { boolean v=!f.equals("en"); NextKeys nk=v?Lab.nextVi:Lab.nextEn; List<String> text=Lab.lines(f+".txt");
    for(float sd:new float[]{20,28,36}) { Random r=new Random(5); KeyTargets t=Lab.targets(TapHabit.Shift.NONE); long n=0,e0=0,e1=0,f0=0,f1=0,fn=0; double bits=0; long bn=0; long ns=0;
      for(int rep=0;rep<reps;rep++) for(String line:text){ String prev=""; for(String w:line.split(" ")){ String k=Lab.keys(w,r); NextKeys.Expected ex=nk.expect(prev,List.of()); boolean ok=true;
          for(int i=0;i<k.length();i++){ int want=Lab.LS.indexOf(k.charAt(i)); float x=Lab.X[want]+(float)r.nextGaussian()*sd,y=Lab.Y[want]+(float)r.nextGaussian()*sd; int p=Lab.plain(x,y); long t0=System.nanoTime(); NextKeys.Odds o=nk.after(k.substring(0,i),ex,List.of()); int q=p<0?p:t.resolve(x,y,p,o); ns+=System.nanoTime()-t0; n++; if(rep==0){bits-=o.log(k.charAt(i))/Math.log(2);bn++;}
            if(p!=want)e0++; if(q!=want)e1++; if(i==0){fn++; if(p!=want)f0++; if(q!=want)f1++;} } prev=w; } }
      System.out.printf("%-5s sd=%.0f fixed %.2f%% dynamic %.2f%% (%+.0f%%) first letter %.2f%%->%.2f%% bits %.2f  %.1f us/tap%n",f,sd,100.*e0/n,100.*e1/n,100.*(e1-e0)/e0,100.*f0/fn,100.*f1/fn,bits/bn,ns/1e3/n); } } } }
