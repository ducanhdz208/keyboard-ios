#!/bin/bash
# Compiles the whole app for real: no tolerated errors.
P=${1:-/work/app}/ui-demo; cd /work/bench; rm -rf app; mkdir -p app
javac -Xmaxerrs 400 -Xlint:-options -proc:none --release 17 -d app -cp android/gen:android/patched.jar:/usr/share/java/json-android.jar stubs/R.java $(find $P/app/src/main/java $P/engine/src/main/java -name '*.java') 2>&1 | grep -v "Picked up"
