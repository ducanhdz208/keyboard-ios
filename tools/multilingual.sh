#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Builds and checks the public beta with seven typing languages. It publishes nothing: the APK and its update file
# go into the GitHub release of the stable version.
# Usage: tools/multilingual.sh <signing properties file> <number of the beta> [tag of the release]
# (see docs/RELEASE.md, "Multilingual beta")
set -euo pipefail
stop() { echo; echo "Stopped: $*" >&2; exit 1; }

[[ -f "${1:-}" ]] || stop "pass the signing properties file: tools/multilingual.sh /path/to/release.properties 1"
[[ "${2:-}" =~ ^[1-9][0-9]{0,2}$ ]] || stop "pass the number of this beta, from 1 to 999"
signing="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
beta="$2"
cd "$(dirname "${BASH_SOURCE[0]}")/.."
version="$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" android/app/build.gradle)"
release="${3:-v$version}"
name="$version-beta.$beta"
apk="release/Keyboard-iOS-$name.apk"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
tools="$ANDROID_HOME/build-tools/36.0.0"
[[ -z "$(git status --porcelain)" ]] || stop "there are uncommitted changes; see git status"
python3 tools/verify_public_release.py
python3 tools/verify_translations.py

echo "== $name: testing and building"
rm -f android/app/build/outputs/apk/multilingual/*.apk
(cd android && ./gradlew :app:testDebugUnitTest :app:lintMultilingual :app:assembleMultilingual \
  "-Pbeta=$beta" "-PsigningPropertiesFile=$signing")
mkdir -p release
cp android/app/build/outputs/apk/multilingual/app-multilingual.apk "$apk"

python3 tools/verify_apk_compatibility.py "$apk" >/dev/null
certificates="$("$tools/apksigner" verify --print-certs "$apk")"
signer="$(sed -n 's/.*certificate SHA-256 digest: //p' <<<"$certificates")"
signer=${signer%%$'\n'*}
known="$(grep -oE '([0-9A-F]{2}:){31}[0-9A-F]{2}' docs/RELEASE.md | tr -d ':' | tr 'A-F' 'a-f')"
[[ "$signer" == "$known" ]] || stop "this APK is signed with another key, so the installed beta would refuse it"
badge="$("$tools/aapt2" dump badging "$apk")"
grep -q "package: name='io.github.ducanhdz208.keyboardios.multilingual'.*versionName='$name'" <<<"$badge" ||
  stop "this is not $name"
! grep -q debuggable <<<"$badge" || stop "this build can be debugged"
python3 tools/update_file.py "$name" "$apk" "$release" > release/update-multilingual.json
echo "Ready: $apk and release/update-multilingual.json, for the release $release"
echo "SHA-256 $(shasum -a 256 "$apk" | cut -d ' ' -f 1)"
