#!/bin/bash
# e2e.sh <main class> args...   APP=path of the checkout to test
APP=${APP:-/work/app}; OUT=/work/bench/e2e-$(echo $APP | md5sum | cut -c1-6)
cd /work/bench; if [ ! -d $OUT ] || [ -n "$REBUILD" ]; then rm -rf $OUT; mkdir $OUT
javac -nowarn -proc:none --release 17 -d $OUT -cp android/gen:android/patched.jar:/usr/share/java/json-android.jar stubs/R.java $(find $APP/ui-demo/app/src/main/java $APP/ui-demo/engine/src/main/java -name '*.java') 2>&1 | grep -v "Picked up\|^Note"
javac -nowarn -proc:none -d $OUT -cp $OUT:fk:android/gen:android/patched.jar e2e/*.java 2>&1 | grep -v "Picked up\|^Note" | cut -c1-200; fi
timeout ${LIMIT:-120} java $JOPT -Dapp=$APP -Djava.library.path=/work/bench/native -Dstdout.encoding=UTF-8 -cp $OUT:fk:android/gen:android/patched.jar:/usr/share/java/json-android.jar hu.keyboard.proof."$@" 2>&1 | grep --line-buffered -v "Picked up"
