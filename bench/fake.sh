#!/bin/bash
cd /work/bench; rm -rf fk; mkdir fk
javac -nowarn -proc:none -d fk -cp android/gen:android/patched.jar $(find fake -name '*.java') 2>&1 | grep -v "Picked up\|^Note" | cut -c1-210 | head -60
