package hu.keyboard.proof;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.TapHabit;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexFixer;
import java.io.*; import java.nio.file.*; import java.util.*;
public class Common { public static void main(String[] a) throws Exception { Lab.load(); KeyTargets t=Lab.targets(TapHabit.Shift.NONE); WordMemory m=new WordMemory(); int n=0; StringBuilder keep=new StringBuilder(); for(String l:Files.readAllLines(Path.of("/work/words/en_50k.txt"))){ String w=l.split(" ")[0]; if(!w.matches("[a-z]{2,}")) continue; if(++n>Integer.parseInt(a[0])) break; int[][] c=t.middles(w); Telex x=new Telex(); String s=""; for(char ch:w.toCharArray()) s=x.type(s,""+ch); if(s.equals(w)) continue; TelexFixer.Fix f=Lab.fixer.fix(s,t.read(w,c[0],c[1]),a[1],m); String o=f.word==null?s:f.word; int i=Lab.vi.find(o); if(!o.equals(w)) keep.append(w+"→"+o+(i<0?"":String.format("(%.0e)",Lab.vi.probability(i)))+"  "); } System.out.println(keep); } }
