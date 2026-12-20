#!/bin/bash
# Makes android.jar for this bench: API 23 stubs returning defaults, plus the newer members the app uses.
cd /work/bench/android; ASM=/usr/share/java/asm.jar; rm -rf classes gen; mkdir -p classes gen
javac -nowarn -cp $ASM -d classes tool/*.java 2>&1 | grep -v "Picked up"
java -cp classes:$ASM Patch /usr/share/java/com.android.android-23.jar patched.jar add.txt 2>&1 | grep -v "Picked up"
java -cp classes:$ASM Nested gen 2>&1 | grep -v "Picked up"
javac -nowarn -cp gen:patched.jar:/usr/share/java/json-android.jar -d gen $(find src -name '*.java') 2>&1 | grep -v "Picked up"
