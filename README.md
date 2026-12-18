# Keyboard iOS

<img src="docs/images/app-icon.svg" width="88" height="88" alt="Keyboard iOS app icon" />

An iPhone-style keyboard for Android 13+, by **Jimmy Truong ([@ducanhdz208](https://github.com/ducanhdz208))**:
an iOS-inspired layout with an optional translucent Liquid Glass style, Vietnamese extended
Telex, offline autocorrection, ten typing languages, long-press accents and emoji search.
Optional dictation uses an external Android speech recognizer.

Keyboard iOS is based on Yxonyx's [iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android) (see [credits](#credits))
and is developed here as its own app, with its own name, icon and application ID.

Licensed under **GPL-3.0-only**, with separately licensed components listed in
[third-party notices](THIRD_PARTY_NOTICES.md).

This is a **development preview**, not a stable release. Android 13 or newer is
required. The default APK includes ARM64 and 32-bit ARM libraries; x86/x86_64 builds are
available for emulator testing. See the [compatibility matrix](docs/COMPATIBILITY.md)
for tested configurations and physical-device gaps. It does not bundle Apple fonts, Apple emoji, reference screenshots,
or traced screenshot artwork. Letter labels use Inter; key rectangles are generated
from row rules and icons are drawn in code.

## Install

No signed APK has been published from this repository yet. Build one with the
[pinned toolchain instructions](docs/BUILD.md), install it, open **Keyboard iOS** and
enable it in Android keyboard settings, then choose it in the system keyboard picker.
Tap the globe or hold the space bar to switch between the typing languages checked in
settings (English and Vietnamese by default).

The application ID is `io.github.ducanhdz208.keyboardios`, so Keyboard iOS installs next to the original iOS
Keyboard for Android instead of updating it, and keeps its own settings. See the
[release guide](docs/RELEASE.md) before distributing a signed APK.

## What works

- A real Android input method: typing into other apps, editor actions, selection
  replacement, grapheme deletion, accent choices and spacebar cursor movement.
- Offline AOSP LatinIME correction, a suggestion strip, next-word predictions after a
  space and immediate Backspace undo.
- Emoji categories, recents, skin-tone choices and CLDR search keywords. The emoji
  scroll as one continuous strip through every category; hold an emoji to see its
  skin-tone variants.
- Light and dark themes, a Standard or translucent Liquid Glass style, feedback,
  keyboard-height and typing-behavior settings, in an iOS 26-style settings app.
- Optional speech recognition through Google's installed recognizer or the system
  fallback. **Audio may leave the phone.** See [privacy](PRIVACY.md).

Language definitions, dictionaries and emoji keywords cover English, Hungarian,
German, French, Spanish, Italian, Brazilian Portuguese, Polish and Dutch. The
settings expose all nine typing languages and their layouts, plus a selectable
language cycle using a long press on the space bar. The interface is translated into the same nine languages
and can follow Android or use an independent application language.
Do not interpret the presence of dictionaries as measured correction quality in
all nine languages. The Portuguese dictionary here is the original OpenBoard
version, rather than the separately patched variant used in private development.

Vietnamese is a tenth typing language, added in Keyboard iOS. It types through extended Telex (aa â, aw ă,
ee ê, oo ô, ow or [ ơ, uw, w or ] ư, dd đ; s f r x j for the tones and z to remove
them), with classic tone placement. Its suggestions come from a syllable model counted
from film subtitles and Vietnamese Wikipedia (CC BY-SA 4.0, see `data/vietnamese/`):
words typed without marks are offered with them, and a setting can add the most likely
marks at the space. The interface is not translated into Vietnamese yet.

## Screenshots

<p>
  <img src="docs/images/keyboard-light.png" width="280" alt="Keyboard iOS in light mode, Standard style" />
  <img src="docs/images/keyboard-dark.png" width="280" alt="Keyboard iOS in dark mode, Liquid Glass style" />
</p>

Light mode with the Standard style, and dark mode with the Liquid Glass style, over the
debug build's synthetic backdrop screen on an Android 16 emulator.

For recognizer setup, live partial text and microphone troubleshooting, see
[dictation](docs/DICTATION.md).

## Known limitations

- Android 13 or newer; physical validation across manufacturers is still incomplete.
- The experimental Android 15 16 KB emulator currently fails app-test editor
  connection preparation. Native tests passed there; full IME validation is pending.
- Emoji metadata covers 3,972 records. The nine component-only records are not
  standalone keys; the other 3,963 sequences are reachable through categories and
  variant selection. Rendering still depends on the installed emoji font. A check
  with the sampled Xiaomi font reported 19 unsupported sequences; this is not a
  universal count. See [emoji coverage](docs/COMPATIBILITY.md#emoji-coverage).
- Dictionaries are included for nine languages; correction quality has not been
  measured equally across those languages.
- Optional dictation uses an external recognizer and may upload audio. It needs a
  compatible, configured provider and microphone permission; language/model,
  connectivity, Android/OEM audio policy and partial-result support vary. The
  dictation fix was confirmed by the user on a Xiaomi / Android 16 phone, not on
  every manufacturer. See [dictation evidence and limits](docs/DICTATION.md).

## Frequently asked questions

### Can I get an iPhone-style keyboard on Android?

That is what this project provides: a separate Android keyboard inspired by the iOS
layout and typing experience. It is not an Apple product and does not include Apple
fonts or emoji artwork. Build and install it as described above; Android 13 or newer is required.

### Does this Android keyboard work offline?

Typing, autocorrection and emoji search work locally without an account or Internet
permission. Optional dictation is separate: the installed speech provider may need a
network connection and may upload audio. See [privacy](PRIVACY.md).

### Does it support Vietnamese and accented letters?

Yes. Vietnamese types through extended Telex (for example `aa` → â, `dd` → đ, `s f r x j`
for the tones), and words typed without marks are suggested with them. The nine other
languages have long-press accents, for example Hungarian Á, É, Í, Ó, Ö, Ő, Ú, Ü and Ű.

## Privacy and the Android keyboard warning

Typing, autocorrection and emoji search run locally. There is no account, analytics,
phone-to-developer server or background GitHub connection. GitHub hosts the source;
it is not a runtime backend. **Optional external dictation may upload audio to the
installed recognizer, usually Google**, and needs separate first-use approval plus
microphone permission. Local typing continues if you decline it.

Android warns when enabling a third-party keyboard because an input method can
receive typed text. That standard warning alone is not a malware verdict. It also
does not prove that any APK with this name is safe: verify the download source and
the exact warning. Play Protect alerts and signature mismatches must be assessed
separately. See [privacy and warning explanations](PRIVACY.md), also available
inside application settings.

## Build and contribute

See [build instructions](docs/BUILD.md), [contributing](CONTRIBUTING.md),
[architecture](docs/ARCHITECTURE.md), [license review](docs/LICENSING.md),
and the [publication checklist](docs/OPEN-SOURCE.md).

```sh
python3 tools/verify_engine_sources.py
python3 tools/verify_public_release.py
cd ui-demo
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug application ID is `io.github.ducanhdz208.keyboardios.debug`, so testing it does not replace a
release build. Enable it in Android's input-method
settings, then select it using the system input-method picker.

## Limitations

No local speech engine, swipe typing or personal-dictionary learning is implemented;
predictions come only from the bundled data. Landscape behavior, accessibility and compatibility with
more host apps need further validation. Gboard or iOS parity is not claimed.
Public production signing and an update channel have not been established.

This project is independent of Apple, Google, OpenBoard and HeliBoard.

## Credits

Keyboard iOS is based on [iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android) by
[Yxonyx](https://github.com/Yxonyx), which provides the keyboard engine integration,
layouts, dictionaries, emoji data and most of the app. Jimmy Truong
([@ducanhdz208](https://github.com/ducanhdz208)) has modified it since December 2026:
Vietnamese Telex and suggestions, the Liquid Glass style, landscape and numpad layouts,
the reworked settings, and the new name and icon (see the [changelog](CHANGELOG.md)).
Both projects are GPL-3.0-only; third-party components keep their own licenses
([notices](THIRD_PARTY_NOTICES.md)).
