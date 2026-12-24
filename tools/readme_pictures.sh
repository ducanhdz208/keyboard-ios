#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Takes every picture of README.md again, all from the current source, on an emulator with a screen of
# 1080 by 2400 pixels and nothing of yours in it. tools/release.sh wants this done for every version.
# Usage: ANDROID_SERIAL=emulator-5554 tools/readme_pictures.sh
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
export ANDROID_SERIAL="${ANDROID_SERIAL:-$(adb get-serialno)}"
[[ "$ANDROID_SERIAL" == emulator-* ]] || { echo "Only for an emulator, as it switches the keyboard." >&2; exit 1; }
[[ "$(adb shell wm size | tail -1 | tr -d '\r')" == *1080x2400 ]] || { echo "The screen must have 1080 by 2400 pixels." >&2; exit 1; }
app=io.github.ducanhdz208.keyboardios.debug
version="$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" ui-demo/app/build.gradle)"
(cd ui-demo && ./gradlew -q :app:assembleDebug :app:assembleDebugAndroidTest)
adb install -r -g ui-demo/app/build/outputs/apk/debug/app-debug.apk
adb install -r -g ui-demo/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
result="$(adb shell am instrument -w -e readmePictures true -e class hu.keyboard.proof.ReadmePictures \
  "$app.test/androidx.test.runner.AndroidJUnitRunner")"
grep -q "^OK (1 test)" <<<"$result" || { echo "$result" >&2; exit 1; }
for picture in docs/images/*.png; do adb pull "/sdcard/Android/data/$app/files/readme/$(basename "$picture")" "$picture"; done
echo "$version" > docs/images/VERSION
echo "Look at the pictures in docs/images/ before you commit them."
