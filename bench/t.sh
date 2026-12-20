#!/bin/bash
# Like c.sh, but with the tuning constants changeable at run time.
J=/work/app/ui-demo/app/src/main/java/hu/keyboard/proof
cd /work/bench; rm -rf tune tsrc; mkdir -p tune tsrc
for n in Telex TelexKeys KeyTree VietnameseModel LetterModel KeyTargets TapHabit WordMemory NextKeys KeyDecoder LoanWords TelexFixer; do sed -E 's/(private )?static final (float|double) ([A-Z_]+ = )/static \2 \3/' $J/$n.java > tsrc/$n.java; done
sed -i 's/^  static float CORE_X = 0.35f, CORE_Y = 0.35f/  static float CORE_X = 0.35f, CORE_Y = 0.35f/' tsrc/KeyTargets.java
javac -Xlint:none -d tune tsrc/*.java src/hu/keyboard/proof/{Lab,Words,Sweep}.java 2>&1 | grep -v "Picked up"
exit 0
