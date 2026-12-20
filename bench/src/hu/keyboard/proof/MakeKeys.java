package hu.keyboard.proof;
import java.io.*; import java.util.*;
public class MakeKeys { public static void main(String[] a) throws Exception { Lab.load(); for(String f:new String[]{"vi","en","mix","names","rare"}){ Random r=new Random(4); try(PrintWriter o=new PrintWriter("text/"+f+".keys","UTF-8")){ for(String l:Lab.lines(f+".txt")){ List<String> k=new ArrayList<>(); for(String w:l.split(" ")) k.add(f.equals("en")?w.toLowerCase():Lab.keys(w,r)); o.println(l.toLowerCase()+"\t"+String.join(" ",k)); } } } } }
