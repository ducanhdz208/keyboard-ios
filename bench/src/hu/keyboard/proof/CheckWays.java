package hu.keyboard.proof;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;
import java.io.*; import java.util.*;
public class CheckWays { public static void main(String[] a) throws Exception { String A=a[0];
  long t0=System.nanoTime(); VietnameseModel m=VietnameseModel.load(new FileInputStream(A+"/vietnamese/syllables.tsv"),new FileInputStream(A+"/vietnamese/pairs.tsv")); long t1=System.nanoTime();
  TelexKeys k=new TelexKeys(m); long t2=System.nanoTime(); System.out.printf("model %.0f ms, tree %.0f ms, nodes %d%n",(t1-t0)/1e6,(t2-t1)/1e6,k.tree.size());
  double bad=0; Map<String,Double> worst=new TreeMap<>(); int n=0; double sum=0;
  for(int i=0;i<m.size();i++){ for(TelexKeys.Way w:TelexKeys.ways(m.base(i),m.tone(i))){ n++; sum+=w.share(); Telex t=new Telex(); String s=""; for(char c:w.keys().toCharArray()) s=t.type(s,""+c);
      boolean ok=VietnameseModel.normalize(s).equals(m.text(i))||VietnameseModel.fold(m.text(i)).equals(w.keys()); if(!ok){bad+=w.share()*m.probability(i); worst.merge(m.text(i)+"<"+w.keys()+">="+s,w.share()*m.probability(i),Double::sum);} } }
  System.out.printf("ways %d, share sum/size %.4f, failing mass %.5f%n",n,sum/m.size(),bad); worst.entrySet().stream().sorted((x,y)->Double.compare(y.getValue(),x.getValue())).limit(25).forEach(e->System.out.printf("%s %.1e | ",e.getKey(),e.getValue())); System.out.println();
  for(String s:"tiếng được mưa người như thuở đi quyết".split(" ")) { Telex.Word w=Telex.parse(s); System.out.println(s+" "+TelexKeys.ways(w.base(),w.tone())); } } }
