#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Waits until an emulator has started and runs Gradle on it with the options and tasks given. Refuses a phone: the
# device tests change its keyboard, its settings and its clipboard.
# Usage: ANDROID_SERIAL=emulator-5554 tools/run_emulator_checks.sh <Gradle options and tasks>   (see docs/BUILD.md)
set -euo pipefail
stop() { echo "$*" >&2; exit 1; }
property() { adb shell getprop "$1" 2>/dev/null | tr -d '\r' || true; }

[[ $# -gt 0 ]] || stop "Which tasks? The tests of the app are :app:connectedDebugAndroidTest"
export ANDROID_SERIAL="${ANDROID_SERIAL:-$(adb get-serialno)}"
[[ "$ANDROID_SERIAL" == emulator-* ]] || stop "${ANDROID_SERIAL:-This} is not an emulator. Set ANDROID_SERIAL to one."
seconds=300
until [[ "$(property sys.boot_completed)" == 1 ]]; do
  ((seconds-- > 0)) || stop "$ANDROID_SERIAL has not started within five minutes."
  sleep 1
done
# The name alone could be that of a phone that is reached over the network.
[[ "$(property ro.hardware)" =~ ^(ranchu|goldfish)$ ]] || stop "$ANDROID_SERIAL is a real device, not an emulator."

cd "$(dirname "${BASH_SOURCE[0]}")/../android"
./gradlew --no-daemon "$@"
