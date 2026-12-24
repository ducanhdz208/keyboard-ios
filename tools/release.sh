#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Builds, checks and, after asking, publishes the version set in ui-demo/app/build.gradle.
# Usage: tools/release.sh [signing properties file]   (see docs/RELEASE.md, "Signing key")
set -euo pipefail
stop() { echo; echo "Stopped: $*" >&2; exit 1; }

signing="${1:-}"
if [[ -n "$signing" ]]; then
  [[ -f "$signing" ]] || stop "there is no signing file at $signing"
  signing="$(cd "$(dirname "$signing")" && pwd)/$(basename "$signing")"
fi
cd "$(dirname "${BASH_SOURCE[0]}")/.."
gradle=ui-demo/app/build.gradle
version="$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" "$gradle")"
code="$(sed -n 's/.*versionCode \([0-9][0-9]*\).*/\1/p' "$gradle")"
tag="v$version"
apk="release/Keyboard-iOS-$version.apk"
repository="ducanhdz208/keyboard-ios"
page="https://github.com/$repository"
updates="ducanhdz208/keyboard-ios-releases" # Private, for the APKs alone: installed apps update from it.

echo "== $tag (versionCode $code): checking the repository"
command -v gh >/dev/null || stop "the GitHub command line tool is missing: brew install gh && gh auth login"
gh auth status >/dev/null 2>&1 || stop "sign in to GitHub first: gh auth login"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$sdk" || ! -f ui-demo/local.properties ]] || sdk="$(sed -n 's/^sdk\.dir=//p' ui-demo/local.properties)"
export ANDROID_HOME="${sdk:-$HOME/Library/Android/sdk}"
apksigner="$ANDROID_HOME/build-tools/36.0.0/apksigner"
[[ -x "$apksigner" ]] || stop "the Android SDK in $ANDROID_HOME lacks build-tools 36.0.0; see docs/BUILD.md"
[[ -z "$(git status --porcelain)" ]] || stop "there are uncommitted changes; see git status"
git fetch --quiet origin
git merge-base --is-ancestor origin/main HEAD || stop "this branch lacks commits that are on main: git merge origin/main"
[[ -z "$(git ls-remote origin "refs/tags/$tag")" ]] || stop "$tag is already on GitHub; raise versionName and versionCode"
changes="$(awk -v v="$version" '/^## /{on = ($2 == v); next} on' CHANGELOG.md)"
[[ -n "$changes" ]] || stop "CHANGELOG.md has no section for $version"
grep -q "Keyboard-iOS-$version.apk" README.md || stop "README.md still names another APK version"
[[ "$(cat docs/images/VERSION)" == "$version" ]] ||
  stop "the pictures of the README show version $(cat docs/images/VERSION); see docs/RELEASE.md, step 3"
python3 tools/verify_engine_sources.py
python3 tools/verify_public_release.py
python3 tools/verify_translations.py
news="$(python3 tools/whats_new.py)"

echo "== Testing and building (a few minutes)"
output=ui-demo/app/build/outputs/apk/release
rm -f "$output"/*.apk
(cd ui-demo && ./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease \
  ${signing:+"-PsigningPropertiesFile=$signing"})
[[ -f "$output/app-release.apk" ]] || stop "the APK is not signed; pass the signing file: tools/release.sh /path/to/release.properties"

echo "== Checking the APK"
python3 tools/verify_apk_compatibility.py "$output/app-release.apk" >/dev/null
certificates="$("$apksigner" verify --print-certs "$output/app-release.apk")"
signer="$(echo "$certificates" | sed -n 's/.*certificate SHA-256 digest: //p')"
signer=${signer%%$'\n'*}
known="$(grep -oE '([0-9A-F]{2}:){31}[0-9A-F]{2}' docs/RELEASE.md)"
[[ "$signer" == "$(echo "$known" | tr -d ':' | tr 'A-F' 'a-f')" ]] ||
  stop "this APK is signed with another key than earlier releases, so phones would refuse the update"
mkdir -p release
cp "$output/app-release.apk" "$apk"
sum="$(shasum -a 256 "$apk" | cut -d ' ' -f 1)"
commit="$(git rev-parse --short=7 HEAD)"

notes="$(mktemp)"
trap 'rm -f "$notes"' EXIT
cat > "$notes" <<NOTES
Keyboard iOS $version (\`io.github.ducanhdz208.keyboardios\`). Installs directly over earlier \`1.x\` releases and keeps your settings.

## Changes
$changes

## Install / Update

1. Download \`Keyboard-iOS-$version.apk\` below and install it on Android 13 or newer, over the previous release if you have one.
2. If installing for the first time, open **Keyboard iOS**, enable it in Android's input-method settings, and choose it in the system keyboard picker.

## Verification

- Source tag: \`$tag\` (\`$commit\`)
- Application ID: \`io.github.ducanhdz208.keyboardios\`
- Version: \`$version\` (\`versionCode $code\`)
- Targets: Android 13+, \`arm64-v8a\` and \`armeabi-v7a\` (16 KB ELF page-aligned)
- APK SHA-256: \`$sum\`
- Signing certificate SHA-256: \`$known\`
- Passed on this build: unit tests, \`lintRelease\`, source checks and APK checks. Known limitations are in the [README]($page/blob/$tag/README.md#known-limitations).
NOTES

adb="$(command -v adb || echo "$ANDROID_HOME/platform-tools/adb")"
cat <<DONE

Ready: $apk
Signed with the same key as before. SHA-256 $sum

Try it on a phone before publishing; it installs over the version you have:
  "$adb" install -r "$PWD/$apk"

Publishing moves main to $commit, which also starts the GitHub checks, pushes the tag $tag and
creates the GitHub release.
DONE
read -r -p "Publish $tag now? [y/N] " answer
[[ "$answer" == [yY] ]] || { echo "Nothing was published. Run this again when you are ready."; exit 0; }
[[ "$(git rev-parse --short=7 HEAD)" == "$commit" ]] || stop "the branch changed in the meantime; run this again"
[[ "$(git branch --show-current)" == main ]] || git fetch --quiet . HEAD:main
git tag -f "$tag" >/dev/null
git push origin HEAD:main "$tag"
gh release create "$tag" "$apk" --repo "$repository" --title "$tag" --notes-file "$notes" --verify-tag ||
  stop "main and $tag are pushed, but there is no release yet; add one with $apk at $page/releases/new?tag=$tag"
gh release create "$tag" "$apk" --repo "$updates" --title "$tag" --notes "$news" ||
  stop "the release is out, but installed apps cannot see it yet: gh release create $tag $apk --repo $updates"
echo "Published: $page/releases/tag/$tag"
