#!/bin/bash
# why.sh "<previous> <word>"...  : the costs behind each decision of TelexFixer for clean taps
J=/work/app/android/app/src/main/java/hu/keyboard/proof; cd /work/bench; rm -rf wsrc wout; mkdir -p wsrc wout; cp "$J/vietnamese/TelexFixer.java" wsrc/
python3 - <<'P'
p='/work/bench/wsrc/TelexFixer.java'; s=open(p).read()
m='    String fix = null, meant = null;\n'
assert s.count(m)==1
s=s.replace(m,'    if (System.getProperty("why") != null) { System.out.printf("  %s [%s] after %s: as typed %.1f (taps %.1f) known=%b sounds=%b%n", text, keys, previous, asTyped, tapped, known, sounds); for (int q=0;q<Math.min(6,guesses.size());q++) System.out.printf("      %-10s %-10s %.1f (taps %.1f)%n", guesses.get(q).text(), guesses.get(q).keys(), guesses.get(q).cost(), guesses.get(q).taps()); }\n'+m)
open(p,'w').write(s)
P
javac -Xlint:none -d wout -cp out wsrc/TelexFixer.java src/hu/keyboard/proof/Because.java 2>&1 | grep -v "Picked up"
java -Dwhy=1 -Dstdout.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp wout:out hu.keyboard.proof.Because "$@" 2>&1 | grep -v "Picked up"
