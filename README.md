<p align="center">
  <img src="docs/images/app-icon.svg" width="112" height="112" alt="Keyboard iOS app icon" />
</p>

<h1 align="center">Keyboard iOS</h1>

<p align="center">
  <b>The iPhone keyboard, on Android.</b><br />
  Liquid Glass, keys that know what you meant, and Vietnamese done properly.<br />
  Typing never leaves your phone.
</p>

<p align="center">
  <a href="https://github.com/ducanhdz208/keyboard-ios/releases/latest"><b>Download</b></a>
  &nbsp;·&nbsp; Android 13+ &nbsp;·&nbsp; Typing stays on the phone &nbsp;·&nbsp; GPL-3.0
</p>

<br />

<p align="center">
  <img src="docs/images/keyboard-light.png" width="31%" alt="Light Liquid Glass keyboard offering không for the Vietnamese typo khpng" />
  &nbsp;
  <img src="docs/images/keyboard-dark.png" width="31%" alt="Dark Liquid Glass keyboard suggesting beach" />
  &nbsp;
  <img src="docs/images/settings-light.png" width="31%" alt="Keyboard iOS settings" />
</p>

## Highlights

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/images/key-areas.png" alt="Live key areas after typing ther: the E key has grown over its neighbors" /><br />
      <b>Keys that grow while you type</b><br />
      After <code>ther</code>, the gap next to E types an E. The drawn keys never move, and the middle of a key always types that key.
    </td>
    <td width="50%" valign="top">
      <img src="docs/images/trackpad.png" alt="The keys go blank while the space bar is held" /><br />
      <b>Hold space for a trackpad</b><br />
      The keys go blank. Slide to move the cursor by characters and lines.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/images/accents.png" alt="Glass accent popup above the E key" /><br />
      <b>Liquid Glass that bends light</b><br />
      Popups refract and frost the keys behind them, and the keyboard takes on the color of the app you are in.
    </td>
    <td width="50%" valign="top">
      <img src="docs/images/emoji.png" alt="The emoji panel with search and categories" /><br />
      <b>One continuous emoji strip</b><br />
      Recents, skin tones and keyword search, with no pages to flip.
    </td>
  </tr>
</table>

**It fixes typos, not slang**

| You type | You get | Why |
| :-- | :-- | :-- |
| `khpng` | **không** | P is next to O |
| `khoongbieets` | **không biết** | missed space |
| `tét` | **test** | English word that Telex changed |
| `atlk` | **talk** | swapped keys |
| `falculty` | **faculty** | common misspelling |
| `alot` | **a lot** | two words |
| `ko`, `dc`, `ntn` | unchanged | that's how people text |

It looks at the two words before to choose the right one, in English and Vietnamese.

Wrong guess? Press Backspace and your own word comes back. Names and slang then stay; misspellings of
usual words are not learned unless you choose them in the suggestion strip.

**Also in there**

- Dictation that keeps listening through pauses and writes only the punctuation you say: "phẩy", "chấm hỏi", "new line". With your own Gemini API key it is live, and "Jimmy, not Gemini" corrects what you said before
- Learns where your taps land and the words only you use, on the phone only
- Next-word predictions after every space
- Clipboard history with pinning
- iOS-style numpad, compact landscape layout, optional number row
- Light and dark, in Standard (the default) or Liquid Glass
- iOS 26-style settings, in all ten languages
- Updates itself from a private repository, with your own GitHub token

## Vietnamese

Full Telex, with marks anywhere in the word and classic tone placement (hòa, thúy).
`xin chaof` gives **xin chào**. Typing without marks works too: `tieng` offers **tiếng**.
For an English word that Telex would change, type the mark key twice: `didd` gives **did**.

| Type | Letter | | Type | Tone |
| :-- | :-: | :-: | :-- | :-- |
| `aa` | â | | `s` | sắc (á) |
| `aw` | ă | | `f` | huyền (à) |
| `ee` | ê | | `r` | hỏi (ả) |
| `oo` | ô | | `x` | ngã (ã) |
| `ow` or `[` | ơ | | `j` | nặng (ạ) |
| `uw`, `w` or `]` | ư | | `z` | removes the tone |
| `dd` | đ | | | |

**Other languages:** English, Hungarian, German, French, Spanish, Italian, Brazilian
Portuguese, Polish and Dutch. Tap the globe to switch.

## Install

1. Download `Keyboard-iOS-1.4.2.apk` from [Releases](https://github.com/ducanhdz208/keyboard-ios/releases/latest) and install it.
2. Open **Keyboard iOS** and turn it on in Android's keyboard settings.
3. Pick it in the keyboard switcher.

For Liquid Glass, go to **Settings → Keyboard → Theme & Style**.

Android shows a warning for every third-party keyboard. [PRIVACY.md](PRIVACY.md) explains it, and
[docs/RELEASE.md](docs/RELEASE.md) has the certificate to check your APK against.

## Privacy

Everything you type stays on your phone. There is no account and no analytics.

The one exception is **dictation**, which is optional and asks first:

- With your own Gemini API key ([get one](https://aistudio.google.com/apikey), enter it in **Settings →
  Dictation → API key**), it sends your voice and the dictated text to Google while the microphone is on.
  With a free key, Google may use them to improve its products.
- Without a key or a connection it uses the phone's speech recognizer, usually Google's, which may upload
  audio too. If that listens but writes nothing, open **Settings → Dictation → Recognizer** and pick Google there.

Besides that, the app only goes online to look for its own updates, and only once you have entered a GitHub
token in **Settings → Updates**. Keys and tokens are encrypted on the phone.

## Known limitations

- This is a development preview. It is tested on emulators with Android 13 to 16 and used on few real phones so far.
- Typo fixing and key areas are strongest in English and Vietnamese; correction in the other languages has not been measured.
- Dictation knows the spoken names of punctuation marks in Vietnamese and English only.
- No swipe typing and no built-in speech engine.
- Emoji look the way your phone draws them. Apple's emoji and fonts are not included.
- Updates are manual, through GitHub Releases.

## Build

Set up the [pinned toolchain](docs/BUILD.md), then:

```sh
cd ui-demo
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug app installs next to the release one.

[Architecture](docs/ARCHITECTURE.md) · [Releasing](docs/RELEASE.md) · [Changelog](CHANGELOG.md)

## Credits

**Designed and developed by Jimmy Truong ([@ducanhdz208](https://github.com/ducanhdz208)).**

Liquid Glass, the Vietnamese engine, dynamic key areas, typo fixing, on-device learning, the
trackpad, the clipboard, the emoji strip, the numpad and landscape layouts and the redesigned settings
were all built here.

Keyboard iOS started in December 2026 as a modified version of
[iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android) by
[Yxonyx](https://github.com/Yxonyx). The app code has since grown from about 5,500 to 14,300 lines,
and 73% of it is new or rewritten<sup>*</sup>. The autocorrect engine integration, the
dictation code and the original layouts still come from that project.

It also builds on AOSP LatinIME, OpenBoard dictionaries, AndroidLiquidGlass shaders, Inter and
FrequencyWords. Every source and license is in the [third-party notices](THIRD_PARTY_NOTICES.md).

<sub>* Lines of app Java in 1.2.1 that are not in the original's last version before the fork (<code>cd43c10</code>).</sub>

## License

[GPL-3.0-only](LICENSE). Independent project, not affiliated with Apple or Google.
