#!/bin/bash
J=/work/app/ui-demo/app/src/main/java/hu/keyboard/proof
cd /work/bench; mkdir -p out
F=$(for n in Telex TelexKeys KeyTree VietnameseModel LetterModel KeyTargets TapHabit WordMemory NextKeys KeyDecoder LoanWords Taps Splitter EnglishFixer Taps Splitter EnglishFixer TelexFixer CompositionSession; do [ -f $J/$n.java ] && echo $J/$n.java; done)
javac -Xlint:none -d out $F $(ls src/hu/keyboard/proof/*.java) 2>&1 | grep -v "Picked up"
exit 0
