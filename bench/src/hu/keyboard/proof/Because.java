package hu.keyboard.proof;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.TapHabit;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexFixer;
import java.util.*;
/** Because "previous word"...: runs the fixer on clean taps of each word ("-" for no previous word). */
public class Because { public static void main(String[] a) throws Exception { if(System.getProperty("stdout.encoding")!=null){} Lab.load(); KeyTargets t=Lab.targets(TapHabit.Shift.NONE); WordMemory m=new WordMemory(); for(String l:a){ String[] p=l.split(" "); String prev=p[0].equals("-")?"":p[0], w=p[1], keys=Lab.ascii(w)?w:Lab.keys(w,new Random(1)); if(p.length>2) keys=p[2]; int[][] c=t.middles(keys); Telex x=new Telex(); String s=""; for(char ch:keys.toCharArray()) s=x.type(s,""+ch); TelexFixer.Fix f=Lab.fixer.fix(s,t.read(keys,c[0],c[1]),prev,m); int i=Lab.vi.find(s); System.out.printf("%s → %s  (listed %s)%n%n",s,f.word,i<0?"no":String.format("%.1e real=%b",Lab.vi.probability(i),Lab.vi.real(i))); } } }
