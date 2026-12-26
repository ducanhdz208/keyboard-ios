# Build and test

## Toolchain

- JDK 21
- Android SDK platform 36 and build-tools 36.0.0
- Android NDK 27.2.12479018 (r27c)
- Python 3, for the source checks and generated data

```sh
sdkmanager 'platforms;android-36' 'build-tools;36.0.0' 'ndk;27.2.12479018'
```

Set `ANDROID_HOME`, or put `sdk.dir=/absolute/path/to/sdk` in the untracked
`ui-demo/local.properties`. For an NDK outside the SDK, pass `-PlatinimeNdkPath=/path/to/ndk`.

## Build and unit tests

```sh
cd ui-demo
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease
```

| Build | APK in `ui-demo/app/build/outputs/apk/` | Application ID |
| --- | --- | --- |
| Debug | `debug/app-debug.apk` | `io.github.ducanhdz208.keyboardios.debug` |
| Release | `release/app-release-unsigned.apk` | `io.github.ducanhdz208.keyboardios` |

`TypingScoreTest` types the sentences of `bench/text` with the slips of real people and prints how many words come
out wrong, in `ui-demo/app/build/test-results/`. Look at these numbers before and after a change to auto-correction.

The two install side by side and have separate settings. Add `-Ptrial=name` to a debug build that is
only to be tried on a phone: it cannot be debugged or tested then, but runs as fast as a release and shows the name
after its version. For a signed release build, see
[RELEASE.md](RELEASE.md).

The APK holds ARM64 and 32-bit ARM libraries. For an Intel emulator, add `-PengineAbis=x86_64` to
every build and test command.

## Emulator tests

These switch the system keyboard, so run them on an emulator with nothing of yours in it. The script
refuses a physical phone:

```sh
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

## Source and generated data

```sh
python3 tools/verify_engine_sources.py
python3 tools/verify_public_release.py
python3 tools/verify_translations.py
python3 tools/verify_apk_compatibility.py ui-demo/app/build/outputs/apk/debug/app-debug.apk
```

They check the vendored sources and licenses, both interface languages, and the libraries inside
the APK. After changing a wordlist, the emoji data or the layout, regenerate the assets and commit them:

```sh
python3 tools/build_layout.py
python3 tools/build_emoji_catalog.py
python3 tools/build_emoji_words.py
python3 tools/build_letter_model.py
```

The auto-correct data and the swipe model need large downloads; see [data/auto_correct](../data/auto_correct/README.md)
and [data/swipe](../data/swipe/README.md).
