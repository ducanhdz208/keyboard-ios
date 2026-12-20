<p align="center">
  <img src="docs/images/app-icon.svg" width="104" height="104" alt="Keyboard iOS app icon" />
</p>

<h1 align="center">Keyboard iOS</h1>

<p align="center">
  <b>An iPhone-style keyboard for Android</b>, with a translucent Liquid Glass style,<br />
  Vietnamese Telex and offline autocorrection.
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-blue" alt="License: GPL-3.0-only" /></a>
  <img src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android 13 or newer" />
  <img src="https://img.shields.io/badge/Internet_permission-none-2ea44f" alt="No Internet permission" />
  <img src="https://img.shields.io/badge/status-development_preview-orange" alt="Status: development preview" />
</p>

<p align="center">
  <img src="docs/images/keyboard-light.png" width="31%" alt="Typing Vietnamese with Telex in light mode, with mark suggestions" />
  &nbsp;
  <img src="docs/images/keyboard-dark.png" width="31%" alt="The Liquid Glass style in dark mode, with word suggestions" />
  &nbsp;
  <img src="docs/images/settings-light.png" width="31%" alt="The Keyboard iOS settings app" />
</p>

<p align="center">
  <sub>Vietnamese Telex in light mode · Liquid Glass in dark mode · the settings app<br />
  Captured on an Android 16 emulator over the debug build's synthetic backdrop screen.</sub>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#vietnamese-telex">Vietnamese Telex</a> ·
  <a href="#install">Install</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="#credits">Credits</a>
</p>

---

## Features

- **Feels like an iPhone.** iOS-inspired layout and typing, long-press accents, a
  space bar that turns the keys into a cursor trackpad while held, an iOS-style 3×4 numpad for number and phone fields, and a compact
  landscape layout.
- **Liquid Glass.** An optional translucent style: the keys are cut out of a tinted,
  see-through board, on the keyboard, emoji panel and clipboard sheet.
- **Vietnamese Telex.** Extended Telex with classic tone placement; words typed
  without marks are suggested with them.
- **Offline autocorrection.** AOSP LatinIME correction, a suggestion strip, next-word
  predictions after a space and Backspace to undo a correction.
- **Dynamic key areas.** A tap between two letters goes to the one that fits the word,
  while the middle of a key always types that key. English and Vietnamese look at every
  word of their dictionary, weighted by how often people use it.
- **Vietnamese typo fixing.** `khpng` becomes **không**, and English words that Telex
  changed come back (**tét** → test). Slang such as `ko` and `dc` stays as typed.
- **Learns your typing, on the phone only.** Where your taps land and the words only you
  use. Switch it off to delete what it learned.
- **Emoji and clipboard.** Emoji categories, recents, skin tones and keyword search in
  one continuous strip, plus a clipboard panel.
- **Ten typing languages.** Switch with the globe key. The interface is available in
  all ten languages.
- **iOS 26-style settings.** Light and dark themes, Standard or Liquid Glass style,
  feedback, keyboard height and typing behavior.
- **Private by default.** No account, no analytics and no Internet permission.
  Optional dictation is the one exception; see [privacy](#privacy).

## Vietnamese Telex

| Type | Letter | Type | Tone |
| :-- | :-: | :-: | :-- |
| `aa` | â | `s` | sắc (á) |
| `aw` | ă | `f` | huyền (à) |
| `ee` | ê | `r` | hỏi (ả) |
| `oo` | ô | `x` | ngã (ã) |
| `ow` or `[` | ơ | `j` | nặng (ạ) |
| `uw`, `w` or `]` | ư | `z` | removes the tone |
| `dd` | đ | | |

For example, `xin chaof` gives **xin chào**. Suggestions come from a syllable model
counted from film subtitles and Vietnamese Wikipedia (CC BY-SA 4.0, see
`data/vietnamese/`): words typed without marks are offered with them, and a setting can add the most likely marks at the space.

At the space, a typo is replaced only when another word explains the taps much better:
a neighboring key, a missed or doubled one, two swapped ones or a missed space bar.
Backspace brings back what you typed, and the keyboard then leaves that word alone.

## Languages

**Typing:** English, Vietnamese, Hungarian, German, French, Spanish, Italian, Brazilian
Portuguese, Polish and Dutch. English and Vietnamese are on by default; check others in
**Settings → Languages and layout**, where languages with more than one layout (such as
Hungarian QWERTZ or QWERTY) also get a layout choice.

**Interface:** all ten languages, following Android or set independently in the app.

## Install

> [!NOTE]
> This is an early **development preview**. Download the signed APK from
> [GitHub Releases](https://github.com/ducanhdz208/keyboard-ios/releases/latest) or build from
> source, and check the signing certificate SHA-256 in [docs/RELEASE.md](docs/RELEASE.md).

1. Download `Keyboard-iOS-1.2.1.apk` from
   [Releases](https://github.com/ducanhdz208/keyboard-ios/releases/latest) (or build from
   [source](#build-from-source)) and install it on a phone running Android 13 or newer.
2. Open **Keyboard iOS** and enable it in Android's keyboard settings.
3. Choose **Keyboard iOS** in the system keyboard picker.
4. Tap the globe to switch between English and Vietnamese.

The application ID is `io.github.ducanhdz208.keyboardios`, so Keyboard iOS installs
next to the original iOS Keyboard for Android instead of updating it, with its own
settings. The default APK includes ARM64 and 32-bit ARM libraries; x86/x86_64 builds are
available for emulator testing. See the [compatibility matrix](docs/COMPATIBILITY.md)
for tested configurations and physical-device gaps, and the
[release guide](docs/RELEASE.md) before distributing a signed APK.

## Privacy

Typing, autocorrection and emoji search run on the phone. There is no account,
analytics, phone-to-developer server or background GitHub connection, and the keyboard
has no Internet permission. GitHub hosts the source; it is not a runtime backend.

**Optional dictation may upload audio** to the installed recognizer, usually Google's.
It needs separate first-use approval plus microphone permission, and local typing
continues if you decline it. See [dictation](docs/DICTATION.md) for recognizer setup and
troubleshooting.

Android warns when you enable any third-party keyboard, because an input method can
receive typed text. That standard warning is not a malware verdict, and it does not
prove that every APK with this name is safe either: check where your APK came from.
More in [privacy and warning explanations](PRIVACY.md), also available in the app's
settings.

<details>
<summary><b>Known limitations</b></summary>
<br />

- Android 13 or newer; physical validation across manufacturers is still incomplete.
- The experimental Android 15 16 KB emulator currently fails app-test editor
  connection preparation. Native tests passed there; full IME validation is pending.
- Emoji metadata covers 3,972 records. The nine component-only records are not
  standalone keys; the other 3,963 sequences are reachable through categories and
  variant selection. Rendering still depends on the installed emoji font. A check
  with the sampled Xiaomi font reported 19 unsupported sequences; this is not a
  universal count. See [emoji coverage](docs/COMPATIBILITY.md#emoji-coverage).
- Dictionaries are included for nine languages, but correction quality has not been
  measured equally across them. The Portuguese dictionary is the original OpenBoard
  version.
- Optional dictation uses an external recognizer and may upload audio. It needs a
  compatible, configured provider and microphone permission; language/model,
  connectivity, Android/OEM audio policy and partial-result support vary. The
  dictation fix was confirmed on a Xiaomi / Android 16 phone, not on every
  manufacturer. See [dictation evidence and limits](docs/DICTATION.md).
- No local speech engine or swipe typing. Next-word predictions come only from the
  bundled data; learning covers single words and tap positions.
- Landscape behavior, accessibility and compatibility with more host apps need further
  validation. Gboard or iOS parity is not claimed.
- Signed APKs are published manually on GitHub Releases (see [docs/RELEASE.md](docs/RELEASE.md));
  there is no Play Store listing or automatic update channel.

</details>

<details>
<summary><b>Frequently asked questions</b></summary>

### Can I get an iPhone-style keyboard on Android?

That is what this project provides: a separate Android keyboard inspired by the iOS
layout and typing experience. It is not an Apple product and does not include Apple
fonts or emoji artwork. Build and install it as described above; Android 13 or newer is
required.

### Does this Android keyboard work offline?

Typing, autocorrection and emoji search work locally without an account or Internet
permission. Optional dictation is separate: the installed speech provider may need a
network connection and may upload audio. See [privacy](PRIVACY.md).

### Does it support Vietnamese and accented letters?

Yes. Vietnamese types through extended Telex (see the [table](#vietnamese-telex)), and
words typed without marks are suggested with them. The other languages have long-press
accents, for example Hungarian Á, É, Í, Ó, Ö, Ő, Ú, Ü and Ű.

</details>

## Build from source

See [build instructions](docs/BUILD.md) for the pinned toolchain, then:

```sh
python3 tools/verify_engine_sources.py
python3 tools/verify_public_release.py
cd ui-demo
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug APK has application ID `io.github.ducanhdz208.keyboardios.debug`, so it does
not replace a release build. Enable it in Android's input-method settings, then select
it using the system input-method picker.

More: [contributing](CONTRIBUTING.md), [architecture](docs/ARCHITECTURE.md),
[license review](docs/LICENSING.md), [publication checklist](docs/OPEN-SOURCE.md) and
the [changelog](CHANGELOG.md).

## Credits

Keyboard iOS is based on
[iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android) by
[Yxonyx](https://github.com/Yxonyx), which provides the keyboard engine integration,
layouts, dictionaries, emoji data and most of the app. Jimmy Truong
([@ducanhdz208](https://github.com/ducanhdz208)) has modified it since December 2026:
Vietnamese Telex and suggestions, the Liquid Glass style, landscape and numpad layouts,
the reworked settings, and the new name and icon (see the [changelog](CHANGELOG.md)).

## License

Both projects are **GPL-3.0-only** ([LICENSE](LICENSE)); third-party components keep
their own licenses ([third-party notices](THIRD_PARTY_NOTICES.md)).

Keyboard iOS does not bundle Apple fonts, Apple emoji, reference screenshots or traced
screenshot artwork. Letter labels use Inter, key rectangles are generated from row
rules and icons are drawn in code. This project is independent of Apple, Google,
OpenBoard and HeliBoard.
