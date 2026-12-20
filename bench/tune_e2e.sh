#!/bin/bash
# Makes a copy of the app whose tuning constants can be set with -Dtune=Class.FIELD=value,...
cd /work/bench; rm -rf tapp; mkdir -p tapp/ui-demo/app/src tapp/ui-demo/engine/src; cp -r /work/app/ui-demo/app/src/main tapp/ui-demo/app/src/; cp -r /work/app/ui-demo/engine/src/main tapp/ui-demo/engine/src/
for n in EnglishFixer TelexFixer Splitter KeyDecoder KeyTargets NextKeys TapHabit LoanWords; do sed -i -E 's/(private )?static final (float|double) ([A-Z_]+ = )/static \2 \3/' tapp/ui-demo/app/src/main/java/hu/keyboard/proof/$n.java; done
rm -rf e2e-$(echo /work/bench/tapp | md5sum | cut -c1-6); APP=/work/bench/tapp ./e2e.sh Smoke "vi:a_" > /dev/null
