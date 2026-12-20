package hu.keyboard.proof;
import java.util.*;
public class Real { public static void main(String[] a) throws Exception { Lab.load(); double p=0,q=0; int n=0; List<String> bad=new ArrayList<>(); for(int i=0;i<Lab.vi.size();i++){ if(Lab.vi.real(i)){n++;p+=Lab.vi.probability(i);} else {q+=Lab.vi.probability(i); if(!Lab.ascii(Lab.vi.text(i))&&Lab.vi.probability(i)>2.5e-6) bad.add(Lab.vi.text(i));} }
  System.out.printf("real %d mass %.4f, other mass %.4f%n marked but not real: %s%n",n,p,q,bad); Set<String> t=new TreeSet<>(); for(String l:Lab.lines("vi.txt")) for(String w:l.split(" ")){int s=Lab.vi.find(w); if(s<0||!Lab.vi.real(s)) t.add(w);} System.out.println("test words not real: "+t); } }
