#!/bin/bash
# Builds the net that reads swipes for this machine's JVM.
set -e
E=${1:-/work/app}/ui-demo/engine/src/main/cpp
J=/usr/lib/jvm/java-21-openjdk-amd64/include
g++ -shared -std=c++17 -O2 -fPIC -I"$J" -I"$J/linux" "$E/swipe.cpp" -o libswipe.so
ls -la libswipe.so
