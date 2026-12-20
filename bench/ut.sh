#!/bin/bash
# Compiles the app and runs every JVM unit test.
cd /work/bench; ./app.sh | grep -v "^Note" | cut -c1-190
CP=/usr/share/java/junit4.jar:/usr/share/java/hamcrest-all.jar:/usr/share/java/hamcrest-core.jar:/usr/share/java/hamcrest.jar:app:android/gen:android/patched.jar:/usr/share/java/json-android.jar
rm -rf ut; mkdir ut; javac -nowarn -proc:none -d ut -cp $CP $(find /work/app/ui-demo/app/src/test/java -name '*.java') 2>&1 | grep -v "Picked up\|^Note" | cut -c1-190 | head -${2:-40}
cd /work/app/ui-demo/app
T=${1:-$(cd src/test/java; find . -name '*Test.java' | sed 's#^\./##; s#/#.#g; s#\.java$##')}
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp $(echo $CP | sed 's#:\(app\|android\)#:/work/bench/\1#g'):/work/bench/ut org.junit.runner.JUnitCore $T 2>&1 | grep -v "Picked up" | grep -vE "^\s+at (java|org.junit|jdk|junit)" | cut -c1-220 | head -${2:-60}
