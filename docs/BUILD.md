# Build and test

The versions are fixed, so that everyone builds the same app:

- JDK 21
- Android SDK platform 36 and build-tools 36.0.0
- Android NDK 27.2.12479018 (r27c)
- Python 3, for the source checks and generated data

`sdkmanager`, which comes with the Android SDK, gets the parts of it:

```bash
sdkmanager 'platforms;android-36' 'build-tools;36.0.0' 'ndk;27.2.12479018'
```

Set `ANDROID_HOME`, or put `sdk.dir=/absolute/path/to/sdk` in the untracked
`android/local.properties`. For an NDK outside the SDK, pass `-PengineNdkPath=/path/to/ndk`.

## Build and unit tests

```bash
cd android
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease
```

| Build | APK in `android/app/build/outputs/apk/` | Application ID |
| --- | --- | --- |
| Debug | `debug/app-debug.apk` | `io.github.ducanhdz208.keyboardios.debug` |
| Release | `release/app-release-unsigned.apk` | `io.github.ducanhdz208.keyboardios` |

`TypingScoreTest` types the sentences of `bench/text` with the slips of real people and prints how many words come
out wrong, in `android/app/build/test-results/`. Look at these numbers before and after a change to auto-correction.

The two install side by side and have separate settings. Add `-Ptrial=name` to a debug build that is
only to be tried on a phone: it cannot be debugged or tested then, but runs as fast as a release and shows the name
after its version. For a signed release build, see
[RELEASE.md](RELEASE.md).

The APK holds ARM64 and 32-bit ARM libraries. For an Intel emulator, add `-PengineAbis=x86_64` to
every build and test command.

## Emulator tests

These switch the system keyboard, so run them on an emulator with nothing of yours in it. The script
refuses a physical phone:

```bash
ANDROID_SERIAL=emulator-5554 tools/run_emulator_checks.sh \
  -Pandroid.testInstrumentationRunnerArguments.allowImeSwitch=true \
  :engine:connectedDebugAndroidTest :app:connectedDebugAndroidTest
```

Without `allowImeSwitch`, the tests that type into a real text field are skipped and still count as
passed. One test writes to the clipboard, which the emulator shares with your computer.

GitHub runs the build and these tests for every push to `main` and every pull request, on emulators with
Android 13 to 16, among them a tablet and a phone with 16 KB pages; see
[android.yml](../.github/workflows/android.yml). On a Mac with Apple silicon, `tools/mac_device_checks.sh pixel_7`
runs them on a new Android 16 emulator, which it deletes afterwards.
On GitHub the engine is also tested with 32 bits, on Android TV, as emulators of phones have had none since Android 12.

## Source and generated data

```bash
python3 tools/verify_public_release.py
python3 tools/verify_translations.py
python3 tools/verify_apk_compatibility.py android/app/build/outputs/apk/debug/app-debug.apk
```

The first checks the licenses, that the data of others is still what its `SOURCE.json` names, the key layout, and that
no backup takes anything from the phone. The second compares all seven interface languages and the Android input subtypes. The third verifies the notice inside an APK,
its permissions, minimum Android version, supported processors and native library alignment. Give it `--abis x86_64` for
a build with `-PengineAbis=x86_64`.

After changing a wordlist, the emoji data or the layout, regenerate the assets and commit them:

```bash
python3 tools/build_layout.py
python3 tools/build_emoji_catalog.py
python3 tools/build_emoji_words.py
python3 tools/build_letter_model.py
```

When the emoji generators change the catalog or inline suggestions, record the new asset hashes in
`data/unicode/SOURCE.json` and run the source verifier again.

The auto-correct data and the swipe model need large downloads; see [data/auto_correct](../data/auto_correct/README.md)
and [data/swipe](../data/swipe/README.md).
