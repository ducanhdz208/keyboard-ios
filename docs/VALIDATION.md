# Validation

## 1.2.1: "cưới" + O, and processor time, 2026-12-20

On an Android API 36 emulator (arm64-v8a); **no phone was used**. All 126 unit tests pass, and the same
32 instrumentation tests as for 1.2.0. On the signed APK, installed over the signed 1.2.0, "cuowis" gives
"cưới" and one more O "cuối"; "muwownso" gives "muốn" and "cuoisow" gives "cưới".

Processor time of the keyboard's process for each key, typing 86 English or 92 Vietnamese keys at about
7 keys a second into the Contacts app, as the mean of four to six runs of the signed APKs. The 1.2.1
column was measured on the language fix alone, before the Telex fix:

| | 1.1.1 | 1.2.0 | 1.2.1 |
| --- | --- | --- | --- |
| English, no typing language chosen yet | 31 ms | 31 ms | 24 ms |
| Vietnamese | 23 ms | 23 ms | 22 ms |
| 30 s open without typing | 0 ms | 0–10 ms | 0 ms |
| 30 s hidden | 0 ms | 0 ms | 0 ms |
| Memory (PSS) after typing, hidden | 47 MB | 52 MB | 51 MB |

About 70 to 80 % of the time of a key is drawing, which the emulator does without a phone's GPU. In debug
builds, Liquid Glass took about 20 % more than Standard. The keyboard held no wake locks, alarms or jobs.
Battery use and the cost of the window blur on a phone's GPU were not measured.

## 1.2.0: Key areas, typo fixing and learning, 2026-12-20

On an Android API 36 emulator (arm64-v8a); **no phone was used**:

- 32 instrumentation tests pass, including the new
  `KeyboardRenderingTest.tapsBetweenLettersFollowTheWord`. Left out:
  `ImeCompatibilityTest.noLearningEditorSuppressesTheClipboardOfferAndSuggestionStrip`, which writes
  the shared clipboard.
- The signed APK installs over the signed 1.1.1. Typed by taps in its "Try the keyboard" page:
  "seeyou atlk numpy" gives "See you talk numpy"; "khpng", "tieegns", "khoongbieets" and "ddawks" give
  "không", "tiếng", "không biết" and "đắk"; "test", "wifi" and "ko" stay.
- Known gap: the word data loads once, in the background. The first word typed right after the first
  switch to Vietnamese was left as typed ("khpng"); the same word was fixed every time after that.

Before that, on a machine without the Android SDK:

- All 124 JVM tests pass, 41 of them new. The app sources compile without errors against an API 23
  stub jar extended by hand with the newer calls in use. The instrumentation and debug sources
  compile except for calls which that jar lacks and which were there before.
- `verify_engine_sources.py`, `verify_public_release.py` and `verify_translations.py` (169 strings)
  pass, and `build_letter_model.py` reproduces `assets/letters` exactly.
- The real `KeyboardService`, `KeyboardProofView` and LatinIME engine, the latter compiled for Linux,
  ran on a small imitation of the Android classes: touch events in, editor text out.

That last setup typed the same simulated taps into 1.1.1 and into this version: 183 Vietnamese, 122
English and 181 mixed, name, rare-word and slang lines written for this test. Taps scatter around the
key centers, by a standard deviation of 20 or 28 units on a 116-unit key step, and about 1.6 % of the
keys are missed, doubled or swapped. Wrong words in percent, 1.1.1 → now:

| Text | Careful, on the key centers | Scatter 20 | Scatter 28 |
| --- | --- | --- | --- |
| Vietnamese | 0.06 → 0 | 7.4 → 2.3 | 22.7 → 4.6 |
| English | 0.44 → 0 | 3.4 → 2.5 | 8.4 → 4.6 |
| Vietnamese with English words | 9.9 → 0 | 16.5 → 2.8 | 29.5 → 5.9 |
| Names in Vietnamese | 1.3 → 0 | 7.6 → 3.1 | 20.2 → 7.6 |
| Rare Vietnamese words | 0.83 → 0.42 | 8.0 → 3.8 | 23.0 → 7.9 |
| Vietnamese slang | 11.6 → 0 | 19.6 → 8.0 | 31.9 → 19.6 |
| English slang | 13.0 → 1.5 | 18.6 → 9.7 | 27.3 → 23.0 |

Read these as a comparison, not as what a person will see: the taps are simulated, and the constants
in `TelexFixer`, `KeyDecoder` and `KeyTargets` were tuned on the same lines. Known misses with careful
typing: "lét" becomes "lets", and unlisted words typed together, such as "nhatrang", can lose a part.

With the same setup: words are learned after three uses and survive a restart; nothing is learned in
password, email, address, number, no-suggestion and no-personalized-learning fields; turning learning
off deletes both files, also when the keyboard was not running at that moment. The fixer took about
2.5 ms a word on a server CPU, and up to 20 ms for very long unknown words; phones were not timed.

## 1.1.1: Cursor trackpad and glass popups, 2026-12-20

`ImeCompatibilityTest.heldSpaceMovesTheCursorAndNeverLeavesTheField` (new) holds the space bar in a
two-line field and checks character and line steps, both ends of the text, the focus and the typing
language. `KeyboardRenderingTest.spaceHoldIsJudgedByTouchTimesWhenItsTimerIsLate` also covers a
second finger during the gesture. 31 of 32 instrumentation tests passed on the debug build via
`am instrument -w -e allowImeSwitch true` on the API 36 ARM64 `lockin_api36` emulator;
`ImeCompatibilityTest.noLearningEditorSuppressesTheClipboardOfferAndSuggestionStrip` was left out
because it writes to the clipboard the emulator shares with the host. The accent popup and key
callout were looked at in both styles, light and dark, with and without the suggestion strip, and in
landscape (dark Liquid Glass only). 83 JVM unit tests, `lintDebug`/`lintRelease`
(no errors), `verify_engine_sources.py`, `verify_public_release.py`, `verify_translations.py` (164
strings in 10 interface languages, 10 subtypes) and `verify_apk_compatibility.py` (debug and signed
release APKs) passed, and `apksigner verify` (v2 scheme) matched the certificate SHA-256 in
`docs/RELEASE.md`. The signed release APK (`io.github.ducanhdz208.keyboardios` `1.1.1`,
`versionCode 23`) installed in place over `1.1.0` (`versionCode 22`). Android 13 to 15, TalkBack,
haptics and a physical phone or tablet were not checked.

## 1.1.0: Liquid Glass Settings, 2026-12-20

Every Settings page, the emoji-font menu, the support sheet and the typing page were looked at on
the API 36 ARM64 `lockin_api36` emulator. The main pages were checked in light and dark; Vietnamese,
150 % font size, landscape and a held back swipe were checked in light only. 30 of 31
instrumentation tests passed via `am instrument -w -e allowImeSwitch true`;
`ImeCompatibilityTest.noLearningEditorSuppressesTheClipboardOfferAndSuggestionStrip` was left out
because it writes to the clipboard the emulator shares with the host. 83 JVM unit tests,
`lintDebug`/`lintRelease` (no errors), `verify_engine_sources.py`, `verify_public_release.py` and
`verify_translations.py` (164 strings in 10 interface languages, 10 subtypes) and
`verify_apk_compatibility.py` (debug and signed release APKs) passed, and `apksigner verify` (v2
scheme) matched the certificate SHA-256 in `docs/RELEASE.md`. The signed release APK
(`io.github.ducanhdz208.keyboardios` `1.1.0`, `versionCode 22`) upgraded in place over `1.0.4`
(`versionCode 21`) and kept its settings. Android 13 to 15, TalkBack and a physical phone or tablet
were not checked.

## 1.0.4: Clipboard button with suggestions off, 2026-12-19

`ImeCompatibilityTest.clipboardButtonStaysWhenSuggestionsAreOff` (new) checks that the strip keeps
its height before and during typing with suggestions off, and that its button still opens the
clipboard list. All 31 instrumentation tests passed via `am instrument -w -e allowImeSwitch true`
on the API 36 ARM64 `lockin_api36` emulator, including `ImeCompatibilityTest` (13). The signed
release APK (`io.github.ducanhdz208.keyboardios` `1.0.4`, `versionCode 21`) upgraded in place over
`1.0.2` (`versionCode 19`); with suggestions turned off in its Settings, the clipboard button
stayed above the keys while typing and opened the list. 83 JVM unit tests, `lintDebug`/
`lintRelease` (no errors), `verify_engine_sources.py`, `verify_public_release.py`,
`verify_translations.py` (163 strings in 10 interface languages, 10 subtypes),
`verify_apk_compatibility.py` (debug and signed release APKs), and `apksigner verify` (v2 scheme
matching the certificate SHA-256 in `docs/RELEASE.md`) passed. A physical phone or tablet was not
checked.

## 1.0.3: Clipboard list after its last delete, tablets in landscape, 2026-12-19

`ClipboardPanelTest` (new, 3 tests) failed on the 1.0.2 code in all three cases: the list stayed
blank after its last item was deleted, the "Pinned" header outlived its last item, and leaving the
list during a row collapse threw a `NullPointerException`. With the fix, all 30 instrumentation
tests passed via `am instrument -w` on the API 36 ARM64 `lockin_api36` emulator, including
`ImeCompatibilityTest` (12). The signed release APK (`io.github.ducanhdz208.keyboardios` `1.0.3`,
`versionCode 20`) upgraded cleanly over `1.0.2` (`versionCode 19`), and swiping every item away in
it showed the empty state at once. 83 JVM unit tests, `lintDebug`/`lintRelease` (no errors),
`verify_engine_sources.py`, `verify_public_release.py`, `verify_translations.py` (163 strings in
10 interface languages, 10 subtypes), `verify_apk_compatibility.py` (debug and signed release
APKs), and `apksigner verify` (v2 scheme matching the certificate SHA-256 in `docs/RELEASE.md`)
passed. A physical phone or tablet was not checked.

## 1.0.2: Blue clipboard pin and vertical delete collapse, 2026-12-19

Updated `ClipboardPanel` pinned item badges and pin glyphs to iOS blue (`#007AFF` light /
`#0A84FF` dark) and replaced horizontal swipe-off row deletion with a gentle 260 ms vertical height
collapse synced with Liquid Glass cards. On the API 36 ARM64 `lockin_api36` emulator:
`KeyboardRenderingTest`, `LanguageSettingsTest`, and `PrivacyBoundaryTest` passed via
`am instrument -w` (11 instrumentation tests, 6.3 s); the signed release APK
(`io.github.ducanhdz208.keyboardios` `1.0.2`, `versionCode 19`) upgraded cleanly over `1.0.1`
(`versionCode 18`). 81 JVM unit tests, `lintDebug`/`lintRelease` (no errors),
`verify_engine_sources.py`, `verify_public_release.py`, `verify_translations.py` (163 strings in
10 interface languages, 10 subtypes), `verify_apk_compatibility.py` (debug and signed release
APKs), and `apksigner verify` (v2 scheme matching the certificate SHA-256 in `docs/RELEASE.md`)
passed. A physical phone was not checked during automated validation.

## 1.0.1: Cut-through Liquid Glass across clipboard, emoji and strip, 2026-12-19

Extended Liquid Glass cut-through (`PorterDuff.Mode.SRC`) and Standard `blurred` translucency
across `ClipboardPanel` (sheet surface, item cards, and bottom `ABC` / delete pills),
`EmbeddedEmojiView` (board and search bar), `KeyboardService` emoji search bar (plus live panel
refresh when cross-window blur toggles), and `KeyboardProofView` suggestion strip highlights. On
the API 36 ARM64 `lockin_api36` emulator: `KeyboardRenderingTest` (4 tests, including the new
pixel-alpha regression test verifying `0xa8` dark / `0xc4` light cut-through alpha on clipboard
cards, bottom pills, and suggestion strip highlights plus `0xc4` vs `0xf8` Standard light sheet
alpha), `LanguageSettingsTest`, and `PrivacyBoundaryTest` passed (11 instrumentation tests); the
signed release APK (`io.github.ducanhdz208.keyboardios` `1.0.1`, `versionCode 18`) installed/upgraded
cleanly over `1.0.0`. 81 JVM unit tests, `lintDebug`/`lintRelease` (no errors),
`verify_engine_sources.py`, `verify_public_release.py`, `verify_translations.py` (163 strings in
10 interface languages, 10 subtypes), `verify_apk_compatibility.py` (debug and signed release
APKs), and `apksigner verify` (v2 scheme matching the certificate SHA-256 in `docs/RELEASE.md`)
passed. A physical phone was not checked during automated validation.

## 1.0.0: Liquid Glass style, neutral grey dark palette, Settings and release APK, 2026-12-19

Release 1.0.0, Vietnamese UI, offline VietQR support dialog and Settings back-navigation fallback,
2026-12-19: added full Vietnamese interface localization (`values-vi`, 163 strings across 10
interface languages), an offline Techcombank VietQR support dialog in Settings (with one-time
prompt after setup, PNG export via `MediaStore` without storage permissions, and account copy), an
`onBackPressed()` fallback in `SettingsActivity` for Android 13–15 devices and OEM gesture skins
(such as OriginOS), and sub-page-scoped `OnBackInvokedCallback` registration so the root Settings
screen retains predictive back-to-home animation. On the API 36 ARM64 `lockin_api36` emulator:
`LanguageSettingsTest` (including all 10 interface locales, the VietQR support dialog check, and
the `settingsSubpagesPopOnLegacyOnBackPressedAndFinishOnlyAtRoot` regression test) and
`PrivacyBoundaryTest` passed (7 instrumentation tests); the signed release APK
(`io.github.ducanhdz208.keyboardios` `1.0.0`, `versionCode 17`) upgraded cleanly over
`versionCode 16`, showed `Keyboard iOS 1.0.0`, rendered Vietnamese interface labels (`Cài đặt`,
`Ủng hộ tác giả`) and the VietQR dialog, and stepped back through `Theme & Style` → `Keyboard` →
`Settings` on edge-swipe back. 81 JVM unit tests, `lintDebug`/`lintRelease` (no errors),
`verify_engine_sources.py`, `verify_public_release.py`, `verify_translations.py` (163 strings in
10 interface languages, 10 subtypes), `verify_apk_compatibility.py` (debug and signed release
APKs), and `apksigner verify` (v2 scheme matching the certificate SHA-256 in `docs/RELEASE.md`)
passed. A physical OriginOS phone was not checked directly during automated validation.

Earlier pre-release checks, 2026-12-18:

Checked on the API 36 ARM64 `lockin_api36` emulator (1080 x 2400 portrait, captures kept outside
Git), over the debug-only striped backdrop screen: Liquid Glass in light and dark (translucent
keys, strip highlights, emoji search field, clipboard cards and pills; no rims) on the letters
and 123 pages, the emoji panel and the clipboard sheet; a held `e` accent popup in light and
dark (board stays glass, popup draws whole over a frosted band); a half swipe on a clipboard row
(red shows only in the revealed part, row reopened and closed, nothing deleted); Standard in
dark now neutral grey; switching Settings → Keyboard → Appearance → Style applied live. 81 JVM
unit tests, `lintDebug`/`lintRelease` (no errors), `verify_engine_sources.py`,
`verify_public_release.py`, `verify_translations.py` (155 strings) and
`verify_apk_compatibility.py` on the unsigned release APK passed; the release manifest has no
debug backdrop activity. IME instrumentation tests were not re-run for these visual changes, and
a physical phone was not checked.

Rework, 2026-12-19: keys now replace the board under them (cut-through glass). Re-checked on the
same emulator over the purple, dark and striped backdrops in light and dark: dark glass over
purple sampled board (62, 35, 70) and key (77, 67, 82), close to the plum reference capture;
light glass over a dark app sampled board (157, 158, 165) and key (205, 206, 209), with dark
globe and microphone glyphs; emoji panel, clipboard sheet and a held `e` accent popup in both.
Standard rendered as before. The `resize` backdrop reproduced black top corners from the app's
own black window background behind the keyboard; corner shape and IME insets are unchanged from
1.0.2. An identical old and new APK keyboard height was measured in Chrome. 81 JVM unit tests,
`lintDebug`/`lintRelease` (no errors), and `verify_apk_compatibility.py` on the unsigned release
APK passed again.

Settings, name and icon, 2026-12-19: on the same emulator, Back from Keyboard, Languages and
Theme & Style returned to the main Settings page both on the Android 16 path and with the app
forced onto the Android 13 to 15 path (`enableOnBackInvokedCallback="false"` in a throwaway
build); Theme & Style saved light/standard and system/glass; the Languages page showed one
checklist, the English layout row and the Telex note; Settings was checked in light and dark;
the launcher drawer showed "Keyboard iOS" with the new icon. 81 JVM unit tests, `lintDebug`/
`lintRelease` (no errors), `verify_engine_sources.py`, `verify_public_release.py`,
`verify_translations.py` (155 strings) and `verify_apk_compatibility.py` passed, and the four
`LanguageSettingsTest` instrumentation tests passed with the new English plus Vietnamese default
(the class filter also ran against the engine module, which has no such class). A physical phone
running Android 13 to 15 was not checked.

Own application ID, 2026-12-19: with application ID `io.github.ducanhdz208.keyboardios`
(debug `.debug`), the release APK reported that package and the label "Keyboard iOS"; the debug
build installed beside the earlier `hu.keyboard.proof.debug` build on the API 36 emulator and was
enabled and selected as its own input method. The README screenshots of that version were captured there
over the synthetic backdrop. 81 JVM unit tests, both lint variants (no errors), the four verify scripts and
the `LanguageSettingsTest` and `PrivacyBoundaryTest` instrumentation classes (6 tests, including
the no-Internet-permission check) passed.

## 1.0.2: Vietnamese Telex reliability, suggestion strip tracking and compact landscape layout, 2026-12-18

Checked on the API 36 ARM64 `lockin_api36` emulator (1080 x 2400 portrait and 2400 x 1080
landscape, light and dark themes, captures kept outside Git): suggestion words (`“Tieng”`,
`Tiếng`, `Tiêng`, `“vietj”`, `viẹt`, `việt`) rendered cleanly with tighter tracking; landscape
mode dropped the bottom globe/microphone bar while clearing Android's bottom gesture pill,
placed the language-switch globe key in the emoji slot, scaled key rows ~20% taller, and
switched `VI` → `EN` on globe tap with the `English` space-bar label; Vietnamese Telex typed
`Tiếng viẹt` cleanly in portrait and landscape.

Results: verify scripts passed (`verify_engine_sources.py`, `verify_public_release.py`,
`verify_translations.py`: 152 strings in 9 interface languages, 10 subtypes;
`verify_apk_compatibility.py` on both debug and unsigned release APKs: `arm64-v8a` +
`armeabi-v7a`, 16 KB aligned, no INTERNET permission); 81 JVM unit tests passed (including
new Telex tests for stale pre-compose `onUpdateSelection` callbacks, editors rejecting
`setComposingText`, batched tail pickup, NFD combining marks, active selections and
`telexAllowed` field policy); `lintDebug` and `lintRelease` reported no errors; all 24 app
instrumentation tests passed via `am instrument -w -e allowImeSwitch true` (72.0 s) on the
emulator (tracking was then nudged from `-0.042em` to `-0.039em` and all verify scripts, 81
unit tests, lint and debug/release builds re-ran and passed). A physical phone was not checked.

## 1.0.0: Return/icon polish, iOS clipboard sheet, top-row popups, extended Telex and dark rose-plum palette, 2026-12-17

Checked on the API 36 ARM64 `lockin_api36` emulator (1080 x 2400), light and dark themes,
against user-supplied iOS screenshots (kept outside Git): bold straight-down-then-left
Return arrow (`↵`) and harmonized Shift/Delete/Emoji stroke weights; redesigned iOS modal
clipboard sheet (top grabber, circular dismiss button, elevated 16 dp cards, soft orange
pin badges, swipe-left trash reveal, translucent `ABC`/`⌫` pills) checked in light, dark
and swipe states with synthetic items; mid-press captures confirmed top-row key preview
callouts on `T` and edge key `Q`; dark rose-plum charcoal palette (`#372533`→`#2d1f2c`
board, `#554957` keys, `#4f3d4d` emoji search pill) verified across keyboard and emoji
panels.

Results: verify scripts passed (152 strings in 9 interface languages, 10 subtypes,
public-source boundary and APK compatibility on `arm64-v8a` + `armeabi-v7a`, 16 KB
aligned, no INTERNET permission); 72 JVM unit tests passed (including extended Telex cases
`giwx` → `giữ`, `giwax` → `giữa`, `ngwoif` → `người`, `ddwocj` → `được`, `thuowr` → `thuở`,
`luuw` → `lưu`); debug lint reported no errors; 24 of 24 app instrumentation tests passed
via `am instrument -e allowImeSwitch true` (62.2 s). The release build and a physical
phone were not checked.

## 1.0.0: height recalibration, smooth G2 top corners and iOS emoji layout, 2026-12-17

Checked on the API 36 ARM64 `lockin_api36` emulator (1080 x 2400), both light and dark
themes, against a user-supplied iOS emoji keyboard screenshot (kept outside Git): default
100% height matches the former 113% pixel height (1129 px with number row and strip);
zoomed top-left corner captures confirmed smooth symmetric G2 corners with zero square
cross-window blur bleed; the emoji panel showed 4 rows of smaller (~30.5 dp rendered)
emoji across ~7.3 columns, `ABC` + 9 compact category icons (with circular selection
highlight) + delete in the category row, and bottom-left globe / bottom-right microphone
aligned within 0.5 px of the main keyboard's bottom row; tapping the emoji-panel globe
switched typing language and returned to letters.

Results: verify scripts passed (152 strings in 9 interface languages, 10 subtypes,
Vietnamese count provenance and asset copies); 72 JVM unit tests passed (including height
recalibration and migration); debug lint reported no errors; all 24 app instrumentation
tests passed via `am instrument -e allowImeSwitch true` on the emulator (including
updated `designToScreenY` coordinates for the recalibrated base height). The release
build and a physical phone were not checked.

## 1.0.0: suggestions, predictions, emoji strip and minimal settings, 2026-12-17

Checked on the API 36 ARM64 `lockin_api36` emulator (1080 x 2400), light theme, at the
new 107% default height with the number row: typing `tieng` offered “Tieng”, Tiếng and
Tiêng; tapping Tiếng inserted it and predicted nói, anh and với; `viet` then offered việt
and viết; with tone marks at space off, space kept `viet`. The emoji panel scrolled as one
strip across category boundaries (Activities into Travel), kept the section title at the
left edge, followed the scroll in the category bar, glided to a tapped category and
inserted a tapped emoji. The lower strip, the three-screen settings and the Keyboard
screen were checked.

Results: verify scripts passed (152 strings in 9 interface languages, 10 subtypes,
Vietnamese count provenance and asset copies); 70 JVM tests passed, including the
Vietnamese model on the bundled data, predictions, tone-mark correction and its undo;
debug lint reported no errors; the app instrumentation suite passed 24 of 24 with IME
switching allowed, started with another keyboard selected, including the rewritten
emoji scrolling test. The first device build could not open `pairs.tsv.gz` because
Android's asset packager unpacks `.gz` assets; the asset is now stored uncompressed and
checked against the compressed data file. The debug APK is signed with the local debug
key; the release build and a physical phone were not checked.

## iOS UI, Vietnamese Telex and clipboard history, 2026-12-17

Checked on the API 36 ARM64 `lockin_api36` emulator (1080 x 2400), light and dark,
against a user-supplied iPhone keyboard screenshot (kept outside Git): always-visible
strip with the clipboard symbol, edge-to-edge board, bottom row and globe/microphone
glyphs, language code in the space bar, optional number row (letters, 123 and #+=
pages), Telex typing (chaof → chào, tieengs vieetj → tiếng việt), the redesigned
settings screens, and the clipboard list (copy three synthetic texts, open, pin by
holding, swipe-to-delete, tap to paste; the saved file matched each step).

Results: verify scripts passed (229 strings in 9 interface languages, 10 subtypes);
58 JVM tests (including Telex and clipboard-history tests) and debug lint passed; the
app instrumentation suite passed 24 of 24 with IME switching allowed when started from
a state where this keyboard was not already selected. When the keyboard was already
selected and showing before Gradle reinstalled the app, the first IME test
(`lateDeliveredGlobeTapSwitchesLanguageNotTheKeyboardPicker`) could not find the
keyboard window (3 of 3 such runs). Throughout this work the emulator also needed the
keyboard to be re-selected after manual reinstalls, so this looks like the reinstall
dropping the input-method binding; it was not compared against the previous release.
The release build and a physical phone were not checked.

## iOS detail pass, 2026-11-19

Compared on an iOS 27.2 Simulator (iPhone 18 Pro, stock keyboard; reference captures
kept outside Git) against the API 36 ARM64 `medium_phone` emulator started with
`-read-only`, using the public 0.8.2-preview APK as "before" and this change's debug
build as "after". All nine typing languages were cycled with a held space bar; their
layouts (QWERTZ for Hungarian/German, AZERTY with M and apostrophe for French, Ñ for
Spanish) and English accent order matched the reference. Holding space inserted no
text. The listening state, emoji glyph, language label, blue Search key, emoji tap,
emoji hold (keyboard picker) and dark theme were checked on the emulator; captures
are in [validation/ios-details-2026-11-19](validation/ios-details-2026-11-19/README.md).
Hiding the system IME buttons applies only from API 36; older Android keeps them.
The physical-phone check is recorded separately when done.

## Dictation setup and live editor regression, 2026-11-16

The user subsequently confirmed that dictation worked on the Xiaomi phone after
the system-recognizer correction. This is a user-confirmed physical result; the
recognized utterance was not captured as evidence. The lifecycle-only log also
confirmed repeated Google partial-result callbacks followed by final-result
callbacks, without storing their text. It must not be generalized to
all manufacturers or recognition engines. A native haptic tap is now requested
once per recognition session when its ready callback arrives, respecting existing
haptic preferences.

The local API 36 ARM64 suite passed 29 JVM tests, 21 app instrumentation tests and
6 native tests, with zero failures or skips. Debug/release lint and compilation
passed. The new synthetic recognition service exists only in the test APK, opens
no audio recorder, and verifies partial text is composing in the actual host editor
before a final result replaces/commits it without duplication. It is not a speech
accuracy benchmark.

On the Xiaomi / Android 16 phone, selecting the installed Google Speech Services
as the system recognizer changed its audio capture from `silenced` to
`silenced:false`. No default recognizer had previously been configured. Suspending
the environmental sound recognition accessibility service did not fix capture;
its original setting was restored. See [DICTATION.md](DICTATION.md) for the framework
binding-policy explanation and the distinction between audio routing, synthetic
editor validation and recognition of a real spoken utterance. No real recognized
text or audio is included in the diagnostics.

The Hungarian A/E/I/O popup changes were visually inspected on the phone using
synthetic editor content. The original iPhone reference images remain outside Git.

## Signed preview publication, 2026-11-16

Version 0.8.1-preview (version code 9) adds optional external signing configuration.
The signed release build passed release lint and 24 JVM tests; its signature and
ARM64/ARM32 native packaging passed verification. The signed APK installed and
started on the API 36 ARM64 emulator, and the selected release IME inserted synthetic
text through its on-screen keys. The private release key is outside Git; its public
certificate fingerprint is recorded in RELEASE.md.

The full local source suite passed 20 app and 6 native tests earlier in this change.
Hosted results for 3635965 passed build/provenance, API 34 phone, API 35 regular phone,
API 36 tablet and the API 33 32-bit native fixture. API 33 phone stopped on Maven HTTP
429 before tests. The API 35 experimental 16 KB image passed native tests but failed
IME editor-connection preparation in 9 app tests. Subsequent diagnostic runs remain
separate evidence, not proof of a fix. This preview does not claim that configuration
as validated. See the current Actions run for the final candidate's exact status.

## Emoji and public-preview cleanup, 2026-11-16

The local ARM64 Android 16 / API 36 emulator run passed **20 app instrumentation
and 6 native instrumentation tests**, with no failures or skips. The app suite
includes emoji swipe-forward/swipe-back without insertion, search-and-insert,
heart-category placement, catalog reachability, and hold-space switching through
all nine languages while retaining their layout choices.

The candidate also passed **24 JVM unit tests**, debug/release builds, debug/release
lint, the source and license inventories, all nine translation/format checks,
and generated-layout/emoji reproduction. Both packaged APKs passed the ABI/16 KB
alignment checks and contain no INTERNET permission. Gitleaks reported no leaks
in the Git history and working tree. These checks do not constitute a formal
security audit or proof of every-device compatibility.

The original launcher mark and its Android monochrome variant were rendered and
visually reviewed. All nine interface-language instructions now describe long-press
space switching. The README, changelog and release guide distinguish a source
preview from an unsigned release artifact and a future signed distribution.

The physical Xiaomi installation used the `hu.keyboard.proof` development build;
this is installation/use evidence, not completion of the full physical-device
checklist. The font-specific 19 unsupported sequences remain documented under
[emoji coverage](COMPATIBILITY.md#emoji-coverage). No production key, stable APK or
update channel was created. Hosted matrix results for earlier commits remain
historical; the changed candidate must obtain its own hosted results.

The first hosted run of this cleanup exposed a startup race on the API 35 16 KB
image: `sys.boot_completed` was set before `/sdcard` was writable. Zero tests ran
in that job. The emulator wrapper now waits up to 30 seconds for its diagnostics
directory to become writable and fails explicitly if storage never becomes ready;
it continues to refuse physical devices. The wrapper passed a local ready-storage
run; the hosted matrix is rerun for the correction.

## Compatibility and privacy update, 2026-11-12

The compatibility candidate passed 24 JVM unit tests, 11 app instrumentation tests
and 6 native instrumentation tests locally on the ARM64 API 36 emulator. No tests
were skipped. Clipboard tests verify that denied access never invokes the reader and that
revoked, expired, consumed or sensitive offers are discarded. A host-editor test
checks suppression in an IME_FLAG_NO_PERSONALIZED_LEARNING field with a positive
clipboard control in a normal field. The app tests include actual IME/editor interaction and declining
external speech approval without losing local typing. All nine language/layout
definitions rendered at four screen geometries in both themes; this exposed and
fixed the missing M key in AZERTY.

Debug/release builds and lint passed. The packaged APKs include ARM64 and 32-bit
ARM, with 16 KB ELF and uncompressed-ZIP alignment, no Internet permission, and
optional microphone/portrait hardware declarations. These packaging checks are
not a physical 32-bit ARM runtime result. See [COMPATIBILITY.md](COMPATIBILITY.md)
for the hosted matrix and the explicitly untested manufacturer/device cases.

### Hosted results and offline proof

All seven jobs passed for `a47977a640e255339240d0d8b5236ed8bf002fe0` in
[run 43295566207](https://github.com/Yxonyx/ios-keyboard-for-android/actions/runs/43295566207).
The tested source was merged through [PR #1](https://github.com/Yxonyx/ios-keyboard-for-android/pull/1).

| Configuration | Result |
| --- | --- |
| Build, lint, 24 JVM tests, provenance and APK inspection | Passed |
| Android 13 / API 33, x86_64 phone, 4 KB | 11 app + 6 native tests passed |
| Android 14 / API 34, x86_64 phone, 4 KB | 11 app + 6 native tests passed |
| Android 15 / API 35, x86_64 phone, 4 KB | 11 app + 6 native tests passed |
| Android 16 / API 36, x86_64 tablet, 4 KB | 11 app + 6 native tests passed |
| Android 15 / API 35, x86_64 phone, asserted 16 KB | 11 app + 6 native tests passed |
| Android TV 13 / API 33, asserted 32-bit x86 process | 6 native tests passed; no app UI certification |

The final ARM64 API 36 instrumentation run also passed all 17 tests with airplane
mode enabled, Wi-Fi and mobile data disabled, and `dumpsys connectivity` reporting
`Active default network: none` and `mDefaultNetwork=null` before execution.
This establishes offline operation of the tested typing/correction/editor paths;
external speech recognition was declined or blocked by the consent gate, not
validated as offline speech. The emulator's previous network settings were restored.
Synthetic editor screenshots and detailed local logs were retained separately.

## Initial source preview, 2026-11-11

These results apply to the public-source 0.8.0-preview candidate, including the
programmatic renderer, Inter labels, OpenBoard Portuguese dictionary and new name.

| Check | Result |
| --- | --- |
| Debug APK, unsigned release APK and both instrumentation APKs | Built successfully with JDK 21, SDK 36, NDK 27.2.12479018 |
| Debug and release Android lint | Completed successfully; existing warnings remain |
| Visual renderer smoke check | Opened the public debug build on the API 36 emulator; inspected light and dark keyboard previews and the full new title |
| Offline license screen | Opened from Settings → Karbantartás → Nyílt forráskódú licencek on the emulator; notice text and source links rendered |
| Hosted CI | Both jobs passed for `c915003c072055fa3c03285042ae4f305de8bb8a`: [run 43106862109](https://github.com/Yxonyx/ios-keyboard-for-android/actions/runs/43106862109), including API 35 x86_64 instrumentation |
| JVM unit tests | 19 passed, 0 failures |
| App integration on ARM64 API 36 emulator | 1 passed, 0 failures |
| Native engine on ARM64 API 36 emulator | 5 passed, 0 failures; includes opening all nine dictionaries and recognizing common words |
| Native-source and dictionary inventories | SHA-256 checks passed |
| Editable dictionary wordlists | All nine included and SHA-256 verified |
| Generated layout and emoji catalog | Byte-identical after regeneration |
| Public-source boundary and APK license checks | Passed `verify_public_release.py` |
| Secret scan | Gitleaks 8.30.1 reported no findings in the source snapshot; a separate scan of 18 private-history commits also reported no findings |
| Release permission/name inspection | `iOS Keyboard for Android`; `RECORD_AUDIO`; no `INTERNET` permission |

## Reproduce

Follow [BUILD.md](BUILD.md). Source verification is offline; build dependencies
must first be available in the Gradle cache. For an externally stored NDK, append
`-PlatinimeNdkPath=/absolute/path/to/android-ndk-r27c` to Gradle commands.

```sh
python3 tools/verify_engine_sources.py
python3 tools/verify_public_release.py
python3 tools/build_layout.py
python3 tools/build_emoji_catalog.py
git diff --exit-code -- ui-demo/app/src/main/assets/geometry.json ui-demo/app/src/main/assets/emoji/catalog.json
cd ui-demo
./gradlew --no-daemon :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleDebugAndroidTest :engine:assembleDebugAndroidTest
ANDROID_SERIAL=EMULATOR_SERIAL ./gradlew --no-daemon :engine:connectedDebugAndroidTest :app:connectedDebugAndroidTest
```

## Limits

The Xiaomi API 37 test attempt was blocked by
`INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`. It is not counted as
a passing real-device run. The earlier private keyboard remains the selected IME
on that phone. The successful instrumentation results above are from an emulator.

Native compilation retains upstream Clang variable-length-array warnings; Gradle
reports deprecated features. Lint success does not mean zero warnings. Nine common
word checks establish load/lookup compatibility, not multilingual correction
accuracy. Dictation quality, accessibility, host-app coverage and production
signing need separate validation. No complete security or legal audit is claimed.

The README's two owner-approved screenshots show the private preview before the
public renderer changes. They are not new public-build device-validation evidence.
Hosted GitHub Actions results are separate from these local results; inspect the
repository's Actions page for the current run.
