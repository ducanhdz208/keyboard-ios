#!/bin/bash
# Builds the keyboard's own LatinIME engine for this machine's JVM.
set -e
E=${1:-/work/app}/ui-demo/engine/src/main/cpp
J=/usr/lib/jvm/java-21-openjdk-amd64/include
cat > srcs.mk <<M
LOCAL_PATH := x
include $E/upstream/NativeFileList.mk
print:
	@echo \$(LATIN_IME_CORE_SRC_FILES)
M
SRCS=$(make -s -f srcs.mk print)
mkdir -p o; : > list
echo "$E/bridge.cpp" >> list; for s in $SRCS; do echo "$E/upstream/src/$s" >> list; done
xargs -a list -P 2 -I{} sh -c 'o=o/$(echo {} | md5sum | cut -c1-12).o; [ -f $o ] || g++ -std=c++17 -O2 -fPIC -fexceptions -frtti -w -fpermissive -include cstdint -include cstring -include climits -I'$E'/upstream -I'$E'/upstream/src -I'$J' -I'$J'/linux -c {} -o $o'
g++ -shared -o libkeyboard_latinime.so o/*.o
ls -la libkeyboard_latinime.so
