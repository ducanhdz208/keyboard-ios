#!/bin/bash
# Compiles the device tests and debug sources against the app (types only, nothing runs).
cd /work/bench; S=/work/app/ui-demo/app/src; rm -rf atest/out; mkdir -p atest/out
javac -Xmaxerrs 200 -nowarn -proc:none -d atest/out -cp app:android/gen:android/patched.jar:/usr/share/java/json-android.jar:/usr/share/java/junit4.jar:/usr/share/java/hamcrest-all.jar $(find atest/src $S/androidTest/java $S/debug/java -name '*.java') 2>&1 | grep -v "Picked up\|^Note" | cut -c1-200
