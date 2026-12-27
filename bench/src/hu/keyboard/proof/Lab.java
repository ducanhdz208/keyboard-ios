package hu.keyboard.proof;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.TapHabit;
import hu.keyboard.proof.vietnamese.LoanWords;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexFixer;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;
import java.io.*; import java.nio.file.*; import java.text.Normalizer; import java.util.*;
/** Shared pieces of the typing simulation. */
public class Lab {
  static final String A="/work/app/android/app/src/main/assets", T="/work/bench/text/";
  static final char[] L="qwertyuiopasdfghjklzxcvbnm".toCharArray(); static final float[] X=new float[26],Y=new float[26];
  static final float STEP=115.9f,ROW=162; static final String LS=new String(L);
  static { for(int i=0;i<26;i++){ int r=i<10?0:i<19?1:2; int c=i<10?i:i<19?i-10:i-19; X[i]=new float[]{67.95f,125.9f,241.8f}[r]+STEP*c; Y[i]=144+ROW*r; } }
  static KeyTargets targets(TapHabit.Shift s){ return new KeyTargets(L,X,Y,STEP,ROW,300,879,s); }
  /** The key whose own area holds a point: nearest row, then nearest key; -1 for shift/delete. */
  static int plain(float x,float y){ int r=Math.max(0,Math.min(2,Math.round((y-144)/ROW))); int a=r==0?0:r==1?10:19,b=r==0?10:r==1?19:26; if(r==2&&(x<X[19]-STEP/2-8||x>X[25]+STEP/2+8))return -1; int best=a; for(int i=a;i<b;i++) if(Math.abs(x-X[i])<Math.abs(x-X[best]))best=i; return best; }
  static List<String> lines(String f) throws IOException { List<String> o=new ArrayList<>(); for(String s:Files.readAllLines(Path.of(T+f))) if(!s.isBlank()) o.add(Normalizer.normalize(s.trim(),Normalizer.Form.NFC)); return o; }
  static LoanWords loans; static TelexFixer fixer; static VietnameseModel vi; static TelexKeys telex; static KeyTree en; static LetterModel enL,viL; static NextKeys nextVi,nextEn;
  static void load() throws Exception { vi=VietnameseModel.load(new FileInputStream(A+"/vietnamese/syllables.tsv"),new FileInputStream(A+"/vietnamese/pairs.tsv")); telex=new TelexKeys(vi); long t=System.nanoTime(); en=KeyTree.load(new FileInputStream(A+"/letters/en_words.tsv")); System.out.printf("english tree %d nodes, %.0f ms%n",en.size(),(System.nanoTime()-t)/1e6); enL=LetterModel.load(new FileInputStream(A+"/letters/en.txt")); viL=LetterModel.load(new FileInputStream(A+"/letters/vi.txt")); loans=new LoanWords(en,KeyTree.load(new FileInputStream(A+"/vietnamese/loans.tsv"))); nextVi=new NextKeys(viL,loans,vi,telex); nextEn=new NextKeys(enL,en); fixer=new TelexFixer(vi,telex,loans,nextVi,viL,enL); }
  static boolean ascii(String w){ return w.chars().allMatch(c->c<128); }
  /** His way to type a word in Telex: shapes inline, tone last. Plain words are typed as they are. */
  static String keys(String w,Random r){ String l=w.toLowerCase(Locale.ROOT); if(ascii(l)) return l; Telex.Word p=Telex.parse(l); String inline=""; List<TelexKeys.Way> ways=TelexKeys.ways(p.base(),p.tone()); // the first ways are tone-last
    double u=r.nextDouble(); int n=0; for(TelexKeys.Way x:ways) if(x.share()>0.25) n++; int pick=(int)(u*n); for(TelexKeys.Way x:ways) if(x.share()>0.25&&pick--==0) return x.keys(); return ways.get(0).keys(); }
}
