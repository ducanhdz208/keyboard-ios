# Release

Signed APKs are on the [releases page](https://github.com/ducanhdz208/keyboard-ios/releases).
Every release is signed with this certificate (SHA-256):

```text
B9:ED:76:E5:ED:7C:C2:1D:34:0D:A9:8C:03:78:6C:2E:2A:A7:DF:45:A3:1F:49:28:72:2B:1D:3D:68:92:82:A7
```

## Check an APK

```bash
apksigner verify --print-certs Keyboard-iOS-*.apk
shasum -a 256 Keyboard-iOS-*.apk
```

`apksigner` is in Android build-tools. The certificate must match the one above, and the checksum the
one in the release notes.

## Publish a version

1. Set the version in `android/app/build.gradle`, add its section to `CHANGELOG.md`, sum it up in a few
   lines in `whats_new` in each of the seven `strings.xml` files, put the new APK name in `README.md` and commit. The app
   shows those lines under **Settings → Updates**, also before it updates.
2. Run the emulator tests from [BUILD.md](BUILD.md#emulator-tests).
3. Take the pictures of the README again with `ANDROID_SERIAL=emulator-5554 tools/readme_pictures.sh`, look
   at them and commit them. Then read `README.md`, `PRIVACY.md` and `docs/` for anything that this version
   has made untrue. `ReadmeTest` checks the tables of examples.
4. From the branch to release, run:

   ```bash
   tools/release.sh /absolute/private/release.properties
   ```

   It stops if the pictures show another version. It runs the source checks, unit tests and lint, builds the
   signed APK and compares its certificate with the one above. Then it stops, so you can try the APK on a
   phone. Only after a "y" does it move `main` to this commit, push it with the tag and create the GitHub
   release. That is where installed apps look for updates, so they are offered it from then on. Last, it
   turns the earlier releases into drafts: only the newest APK can be downloaded, while tags and source
   stay public. `gh release edit v1.2.3 --draft=false` brings one back.

## Multilingual beta

**Keyboard iOS Multilingual** is a public beta with eight typing languages. It is an app of its own
(`io.github.ducanhdz208.keyboardios.multilingual`), so it installs next to the released keyboard and has settings of its
own. Commit, then build it with a number that goes up with every beta of a version:

```bash
tools/multilingual.sh /absolute/private/release.properties 1
```

It tests, builds and signs the APK and writes `release/update-multilingual.json`. Attach both to the GitHub release of the
stable version, and push the commit with a tag such as `v1.9.0-beta.1`, as the license asks for the source. The app looks
for its updates in the newest release, so attach the two files to every later release as well, built again with its tag as
the third argument if the beta itself has not changed.

A release offers one multilingual APK. After attaching a newer beta, change its name, checksum and source link in the
release text and in the README of `main`, then delete the older beta's APK from the release. Its tag stays.

## Developer beta

**Keyboard iOS Beta** is an app of its own (`io.github.ducanhdz208.keyboardios.beta`, graphite icon), so a
beta never takes the place of the released keyboard. It finds its updates in a private repository,
`ducanhdz208/keyboard-ios-beta`, and installs them by itself while the screen is off (`BetaUpdates`). Commit, then:

```bash
tools/beta.sh /absolute/private/release.properties
```

It counts the betas of the version in `build.gradle`, tests, builds and signs the next one and uploads it. The
app needs a GitHub token that may read that repository, entered once under **Settings → Updates**.

`BetaUpdatesTest` lets one beta replace itself with another on an emulator. Build two with
`:app:assembleBeta -Pbeta=2` and then `-Pbeta=1 -PtestBuildType=beta :app:assembleBetaAndroidTest`, push the
first to `/data/local/tmp/next.apk` and run the test in the second. It ends with "Process crashed", as the app is
replaced under it; `dumpsys package` then has to show beta 2, with the screen still off.

## Signing key

The properties file holds `storeFile` (absolute keystore path), `storePassword`, `keyAlias` and
`keyPassword`. Keep it and the keystore outside this repository, and back both up: Android only
installs an update that is signed with the same key.
