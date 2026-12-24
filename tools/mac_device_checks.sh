#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Runs the emulator tests on a new Android 16 emulator without a window, which is deleted afterwards. The
# GitHub runner on a Mac uses it; emulators of your own are left alone.
# Usage: tools/mac_device_checks.sh pixel_7|pixel_c
set -euo pipefail
profile="${1:?Which device? pixel_7 is a phone, pixel_c a tablet.}"
sdk="${ANDROID_HOME:?ANDROID_HOME must be the Android SDK.}"
port=5580
export ANDROID_SERIAL="emulator-$port"
export PATH="$sdk/platform-tools:$PATH"
# The runner empties RUNNER_TEMP itself, also after a job that was cancelled half way.
work="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/checks.XXXXXX")"
export ANDROID_AVD_HOME="$work/avd"
mkdir -p "$ANDROID_AVD_HOME"
emulator=
finish() {
  if [[ -n "$emulator" ]]; then
    kill "$emulator" 2>/dev/null || true
    wait "$emulator" 2>/dev/null || true
  fi
  rm -rf "$work"
}
trap finish EXIT
trap 'exit 130' INT TERM

# The runner ends whatever a job has started. The adb server is shared with the rest of the Mac, so it stays.
RUNNER_TRACKING_ID='' adb start-server
if adb get-state >/dev/null 2>&1; then
  echo "$ANDROID_SERIAL is already running." >&2
  exit 1
fi
"$sdk/cmdline-tools/latest/bin/avdmanager" --silent create avd --name checks --device "$profile" \
  --package 'system-images;android-36;google_apis;arm64-v8a' </dev/null
echo 'hw.ramSize=2048' >> "$ANDROID_AVD_HOME/checks.avd/config.ini"
"$sdk/emulator/emulator" -avd checks -port "$port" -no-window -no-audio -no-snapshot -no-boot-anim \
  -gpu host >"$work/emulator.log" 2>&1 &
emulator=$!
booted=false
for attempt in {1..180}; do
  if ! kill -0 "$emulator" 2>/dev/null; then break; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
    booted=true
    break
  fi
  sleep 1
done
if [[ "$booted" != true ]]; then
  echo "The emulator did not start:" >&2
  tail -30 "$work/emulator.log" >&2
  exit 1
fi
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$scale" 0
done
"$(dirname "${BASH_SOURCE[0]}")/run_emulator_checks.sh" -PengineAbis=arm64-v8a \
  -Pandroid.testInstrumentationRunnerArguments.allowImeSwitch=true \
  -Pandroid.testInstrumentationRunnerArguments.expectedProcess64=true \
  :engine:connectedDebugAndroidTest :app:connectedDebugAndroidTest
