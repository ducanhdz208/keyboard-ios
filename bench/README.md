# Typing bench

Runs the real keyboard code without the Android SDK: simulated taps go in, editor text comes out.
Not part of the app. Put the app at `/work/app` and this folder at `/work/bench`.

## Setup

1. `apt install libandroid-23-java junit4 libasm-java libjson-java libandroid-json-org-java`
2. `native/build.sh` (the swipe net for Linux), `android/build.sh` (patched API jar), `python3 stubs/gen.py`, `fake.sh`
3. `app.sh` compiles the app, `ut.sh` runs the unit tests, `at.sh` compiles the device tests
4. `e2e.sh Smoke "vi:khpng_" "en:teh_"` types words (`_` is a space); `run_all.sh 28` measures every text

## Scripts

| Script | Purpose |
| --- | --- |
| `app.sh` | Compiles `android/app` and `android/engine` main sources against the stubs. |
| `ut.sh` | Compiles the app and runs all JVM unit tests via JUnitCore. |
| `at.sh` | Type-checks `androidTest` and `debug` sources against the compiled app. |
| `fake.sh` | Compiles the minimal Android runtime fakes under `fake/`. |
| `e2e.sh` | Compiles and runs an end-to-end typing harness class from `e2e/` (`Smoke`, `Type`, `Langs`). |
| `run_all.sh` | Runs `Type` across all corpora in `text/` at a given tap scatter. |
| `cmp.sh` | Compares an older checkout against the current checkout on the same simulated taps. |
| `tune_e2e.sh` | Copies the app into `tapp/` with tunable float/double constants exposed for `-Dtune=...`. |
| `sw.sh` | Sweeps `-Dtune=...` parameter combinations in parallel across `tapp/`. |
| `c.sh` | Compiles the standalone typing/correction core with the micro-benchmarks in `src/`. |
| `t.sh` | Like `c.sh`, but exposes tuning constants at runtime inside `tsrc/`. |
| `chinese/run.sh` | Types Chinese clauses in pinyin and scores the answers; needs only a JDK and Python. |
| `why.sh` | Prints the cost breakdown behind each `TelexFixer` decision for clean taps. |

## Directories

| Directory | Contents |
| --- | --- |
| `android/` | Patched Android API jar sources and `build.sh`. |
| `atest/` | Minimal `androidx.test` stubs for type-checking device tests without the SDK. |
| `e2e/` | End-to-end typing drivers (`E2E`, `Smoke`, `Type`, `Langs`). |
| `e2e_new/` | Learning/persistence check (`Learn`). |
| `fake/` | Minimal `android.*` JVM fakes (`Handler`, `Looper`, `View`, `AssetManager`, etc.). |
| `native/` | Linux build script for `libswipe.so`. |
| `src/` | Standalone analysis utilities (`Lab`, `Because`, `CheckWays`, `Common`, `Hit`, `MakeKeys`, `Real`, `Rimes`, `Speed`). |
| `stubs/` | Generated `R.java` stub and `gen.py`. |
| `text/` | Synthetic English and Vietnamese corpora (`*.txt`) and keystroke sequences (`*.keys`). |
