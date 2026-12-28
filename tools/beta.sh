#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Builds the next developer beta and uploads it to the private repository where the beta app finds it.
# Usage: tools/beta.sh <signing properties file>   (see docs/RELEASE.md, "Developer beta")
set -euo pipefail
stop() { echo; echo "Stopped: $*" >&2; exit 1; }

[[ -f "${1:-}" ]] || stop "pass the signing properties file: tools/beta.sh /path/to/release.properties"
signing="$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"
cd "$(dirname "${BASH_SOURCE[0]}")/.."
repository="ducanhdz208/keyboard-ios-beta"
version="$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" android/app/build.gradle)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
tools="$ANDROID_HOME/build-tools/36.0.0"

gh auth status >/dev/null 2>&1 || stop "sign in to GitHub first: gh auth login"
[[ "$(gh repo view "$repository" --json visibility --jq .visibility)" == PRIVATE ]] ||
  stop "$repository is not private, and betas are not for everybody"
[[ -z "$(git status --porcelain)" ]] || stop "there are uncommitted changes; see git status"
last="$(gh release list --repo "$repository" --limit 200 --json tagName --jq '.[].tagName' | sed -n "s/^v$version-beta\.//p" | sort -n | tail -1)"
beta=$((${last:-0} + 1))
name="$version-beta.$beta"
apk="release/Keyboard-iOS-$name.apk"

echo "== $name: testing and building"
rm -f android/app/build/outputs/apk/beta/*.apk
(cd android && ./gradlew :app:testDebugUnitTest :app:lintBeta :app:assembleBeta "-Pbeta=$beta" "-PsigningPropertiesFile=$signing")
mkdir -p release
cp android/app/build/outputs/apk/beta/app-beta.apk "$apk"

python3 tools/verify_apk_compatibility.py "$apk" >/dev/null
certificates="$("$tools/apksigner" verify --print-certs "$apk")"
signer="$(sed -n 's/.*certificate SHA-256 digest: //p' <<<"$certificates")"
signer=${signer%%$'\n'*}
known="$(grep -oE '([0-9A-F]{2}:){31}[0-9A-F]{2}' docs/RELEASE.md | tr -d ':' | tr 'A-F' 'a-f')"
[[ "$signer" == "$known" ]] || stop "this APK is signed with another key, so the installed beta would refuse it"
badge="$("$tools/aapt2" dump badging "$apk")"
grep -q "package: name='io.github.ducanhdz208.keyboardios.beta'.*versionName='$name'" <<<"$badge" || stop "this is not $name"
! grep -q debuggable <<<"$badge" || stop "this build can be debugged"

notes="$(mktemp)"
trap 'rm -f "$notes"' EXIT
{ python3 tools/whats_new.py; echo; echo "## Commit"; echo; git log -1 --format='%h %s'; } > "$notes"
gh release create "v$name" "$apk" --repo "$repository" --title "$name" --notes-file "$notes" --latest
offered="$(gh api "repos/$repository/releases/latest" --jq '.tag_name + " " + .assets[0].digest')"
[[ "$offered" == "v$name sha256:$(shasum -a 256 "$apk" | cut -d ' ' -f 1)" ]] || stop "GitHub offers $offered instead of this APK"
echo "Uploaded: $name. Installed betas take it by themselves within some hours, over Wi-Fi and with the screen off."
