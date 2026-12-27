#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Builds, checks and, after asking, publishes the version set in android/app/build.gradle.
# Usage: tools/release.sh [signing properties file]   (see docs/RELEASE.md, "Signing key")
set -euo pipefail
stop() { echo; echo "Stopped: $*" >&2; exit 1; }

signing="${1:-}"
if [[ -n "$signing" ]]; then
  [[ -f "$signing" ]] || stop "there is no signing file at $signing"
  signing="$(cd "$(dirname "$signing")" && pwd)/$(basename "$signing")"
fi
cd "$(dirname "${BASH_SOURCE[0]}")/.."
gradle=android/app/build.gradle
version="$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" "$gradle")"
code="$(sed -n 's/.*versionCode \([0-9][0-9]*\).*/\1/p' "$gradle")"
tag="v$version"
apk="release/Keyboard-iOS-$version.apk"
repository="ducanhdz208/keyboard-ios"
page="https://github.com/$repository"
remote="$(git remote -v | awk -v r="$repository" '$2 ~ r "(\\.git)?$" {print $1; exit}')"
remote="${remote:-origin}"

echo "== $tag (versionCode $code): checking the repository"
command -v gh >/dev/null || stop "the GitHub command line tool is missing: brew install gh && gh auth login"
gh auth status >/dev/null 2>&1 || stop "sign in to GitHub first: gh auth login"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$sdk" || ! -f android/local.properties ]] || sdk="$(sed -n 's/^sdk\.dir=//p' android/local.properties)"
export ANDROID_HOME="${sdk:-$HOME/Library/Android/sdk}"
apksigner="$ANDROID_HOME/build-tools/36.0.0/apksigner"
[[ -x "$apksigner" ]] || stop "the Android SDK in $ANDROID_HOME lacks build-tools 36.0.0; see docs/BUILD.md"
[[ -z "$(git status --porcelain)" ]] || stop "there are uncommitted changes; see git status"
git fetch --quiet "$remote"
git merge-base --is-ancestor "$remote/main" HEAD || stop "this branch lacks commits that are on main: git merge $remote/main"
[[ -z "$(git ls-remote "$remote" "refs/tags/$tag")" ]] || stop "$tag is already on GitHub; raise versionName and versionCode"
changes="$(awk -v v="$version" '/^## /{on = ($2 == v); next} on' CHANGELOG.md)"
[[ -n "$changes" ]] || stop "CHANGELOG.md has no section for $version"
grep -q "Keyboard-iOS-$version.apk" README.md || stop "README.md still names another APK version"
[[ "$(cat docs/images/VERSION)" == "$version" ]] ||
  stop "the pictures of the README show version $(cat docs/images/VERSION); see docs/RELEASE.md, step 3"
python3 tools/verify_public_release.py
python3 tools/verify_translations.py
news="$(python3 tools/whats_new.py)"
command -v curl >/dev/null || stop "curl is missing"

echo "== Testing and building (a few minutes)"
output=android/app/build/outputs/apk/release
rm -f "$output"/*.apk
(cd android && ./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease \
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
python3 tools/update_file.py "$version" "$apk" > release/update.json
commit="$(git rev-parse --short=7 HEAD)"

notes="$(mktemp)"
trap 'rm -f "$notes"' EXIT
# Installed apps show the first two parts to whoever updates; see Updates.news.
cat > "$notes" <<NOTES
$news

## Changes
$changes

## Install

Download \`Keyboard-iOS-$version.apk\` below and open it on a phone with Android 13 or newer. It installs over earlier versions and keeps your settings; from 1.5.5 on, **Settings → Updates** does it for you. The first time, open **Keyboard iOS** and tap the card at the top to turn the keyboard on.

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
creates the GitHub release, which installed apps then offer as an update. The earlier releases
become drafts, so that only this version can be downloaded.
DONE
read -r -p "Publish $tag now? [y/N] " answer
[[ "$answer" == [yY] ]] || { echo "Nothing was published. Run this again when you are ready."; exit 0; }
[[ "$(git rev-parse --short=7 HEAD)" == "$commit" ]] || stop "the branch changed in the meantime; run this again"
[[ "$(git branch --show-current)" == main ]] || git fetch --quiet . HEAD:main
git tag -f "$tag" >/dev/null
git push "$remote" HEAD:refs/heads/main "refs/tags/$tag" # In full, as a branch may be called like the tag.
gh release create "$tag" "$apk" release/update.json --repo "$repository" --title "$tag" --notes-file "$notes" --verify-tag ||
  stop "main and $tag are pushed, but there is no release yet; add one with $apk and release/update.json at $page/releases/new?tag=$tag"
# Drafts are seen by the owner alone. Their files and tags stay: gh release edit v1.2.3 --draft=false
public="$(gh release list --repo "$repository" --limit 100 --json tagName,isDraft --jq '.[] | select(.isDraft | not) | .tagName')" ||
  stop "$tag is out, but the earlier releases can still be downloaded; hide each one: gh release edit v1.2.3 --draft"
for old in $public; do
  [[ "$old" == "$tag" ]] || gh release edit "$old" --repo "$repository" --draft >/dev/null ||
    echo "$old can still be downloaded. Hide it: gh release edit $old --repo $repository --draft" >&2
done
# From 1.7.0 on, installed apps read this file.
for wait in 0 3 10 20; do
  sleep "$wait"
  offered="$(curl -sSfL "$page/releases/latest/download/update.json" || true)"
  [[ "$offered" != "$(cat release/update.json)" ]] || break
done
[[ "$offered" == "$(cat release/update.json)" ]] ||
  stop "$tag is out, but $page/releases/latest/download/update.json is not its update.json, so apps do not see it"
echo "Published: $page/releases/tag/$tag"
