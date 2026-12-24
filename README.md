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
      <img src="docs/images/swipe.png" alt="A trail follows the finger from C over H, A and F to O, and the strip offers chào" />
    </td>
    <td width="50%" valign="top">
      <b>New in 1.5: slide to type</b><br />
      In Vietnamese and English, with a trail that follows your finger. A model trained for this keyboard reads the path on the phone. On FUTO's own test its first word is wrong about as often as FUTO Swipe's, and over a quarter less often than Gboard's or iOS's. <a href="CHANGELOG.md">How it was trained and measured</a>
    </td>
  </tr>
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
      <b>Liquid Glass, popups included</b><br />
      Keys and popups let the app behind them through, so the keyboard takes on its color. In the settings, buttons, switches and sliders bend the light.
    </td>
    <td width="50%" valign="top">
      <img src="docs/images/emoji.png" alt="The emoji panel with search and categories" /><br />
      <b>One continuous emoji strip</b><br />
      Recents, skin tones and keyword search, with no pages to flip.
    </td>
  </tr>
</table>

**Slide to type**

Slide from letter to letter and lift your finger at the end of the word. The word shows in the strip while
you are still sliding, spaces come by themselves, and one Backspace takes the whole word back. A small
model that runs on the phone reads the path, and the two words before help to choose.

| You swipe | You get | |
| :-- | :-- | :-- |
| `khong` | **không** | shape marks are left out |
| `chaof` or `chafo` | **chào** | the tone is its Telex key, last or before the last letter |
| `gwri` | **gửi** | `w` helps, but you can leave it out: `guri` |
| `vcl`, `bic`, `dc` | **vcl**, **bic**, **đc** | teencode is as good as any word |

Forgot the tone? Tap its key right after the swipe.

**It fixes typos, not slang**

| You type | You get | Why |
| :-- | :-- | :-- |
| `khpng` | **không** | P is next to O |
| `khoongbieets` | **không biết** | missed space |
| `test` | **test** | Telex alone would make it tét |
| `atlk` | **talk** | swapped keys |
| `falculty` | **faculty** | common misspelling |
| `alot` | **a lot** | two words |
| `ko`, `ntn`, `hiur` | **ko**, **ntn**, **hỉu** | that's how people text |
| `sddt` | **sđt** | and so is this |

It looks at the two words before to choose the right one, in English and Vietnamese.

Wrong guess? Press Backspace and your own word comes back. Names and slang then stay; misspellings of
usual words are not learned unless you choose them in the suggestion strip.

**Also in there**

- Dictation that keeps listening through pauses and writes the punctuation you say: "phẩy", "chấm hỏi", "new line". Only a question mark may come by itself. With your own Gemini API key it is live, and "Jimmy, not Gemini" corrects what you said before
- Learns where your taps land and the words only you use, on the phone only
- Next-word predictions after every space
- Clipboard history with pinning
- iOS-style numpad, compact landscape layout, optional number row
- Light and dark, in Standard (the default) or Liquid Glass
- iOS 26-style settings, in English and Vietnamese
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

Tap the globe to switch between Vietnamese and English.

## Install

1. Download `Keyboard-iOS-1.5.4.apk` from [Releases](https://github.com/ducanhdz208/keyboard-ios/releases/latest) and install it.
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
- Swiping was measured on real swipes in English only.
- There is no speech engine in the app: dictation needs Google or the recognizer on your phone.
- Emoji look the way your phone draws them. Apple's emoji and fonts are not included.
- The app updates itself only with a GitHub token that can read the private repository of the APKs. Without one, install new versions by hand.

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

Liquid Glass, the Vietnamese engine, swipe typing, dynamic key areas, typo fixing, on-device learning, the
trackpad, the clipboard, the emoji strip, the numpad and landscape layouts and the redesigned settings
were all built here.

Keyboard iOS started in December 2026 as a modified version of
[iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android) by
[Yxonyx](https://github.com/Yxonyx). The app code has since grown from about 5,500 to 21,500 lines,
and 83% of it is new or rewritten<sup>*</sup>. The LatinIME integration, the emoji catalog and most of its
panel, parts of the dictation code and the original layouts still come from that project.

It also builds on AOSP LatinIME, an OpenBoard dictionary, AndroidLiquidGlass shaders, Inter,
FrequencyWords and the swipes that people gave to FUTO. Every source and license is in the [third-party notices](THIRD_PARTY_NOTICES.md).

<sub>* Lines of app Java in 1.5.3 that Git counts as added since the original's last version before the fork (<code>cd43c10</code>).</sub>

## License

[GPL-3.0-only](LICENSE). Independent project, not affiliated with Apple or Google.
