# Typing bench

Runs the real keyboard code without the Android SDK: simulated taps go in, editor text comes out.
Not part of the app. Put the app at `/work/app` and this folder at `/work/bench`.

1. `apt install libandroid-23-java junit4 libasm-java libjson-java libandroid-json-org-java`
2. `native/build.sh` (the swipe net for Linux), `android/build.sh` (patched API jar), `python3 stubs/gen.py`, `fake.sh`
3. `app.sh` compiles the app, `ut.sh` runs the unit tests, `at.sh` compiles the device tests
4. `e2e.sh Smoke "vi:khpng_" "en:teh_"` types words (`_` is a space); `run_all.sh 28` measures every text
