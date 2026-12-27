#!/bin/bash
# Makes a copy of the app whose tuning constants can be set with -Dtune=Class.FIELD=value,...
cd /work/bench; rm -rf tapp; mkdir -p tapp/android/app/src tapp/android/engine/src; cp -r /work/app/android/app/src/main tapp/android/app/src/; cp -r /work/app/android/engine/src/main tapp/android/engine/src/
for n in EnglishFixer TelexFixer Splitter KeyDecoder KeyTargets NextKeys TapHabit LoanWords; do
  src=$(find tapp/android/app/src/main/java/hu/keyboard/proof -name "$n.java" | head -n 1)
  sed -i -E 's/(private )?static final (float|double) ([A-Z_]+ = )/static \2 \3/' "$src"
done
rm -rf e2e-$(echo /work/bench/tapp | md5sum | cut -c1-6); APP=/work/bench/tapp ./e2e.sh Smoke "vi:a_" > /dev/null
