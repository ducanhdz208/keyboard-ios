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
  &nbsp;·&nbsp; Android 13+ &nbsp;·&nbsp; Free, no ads, no account &nbsp;·&nbsp; GPL-3.0
</p>

<br />

<p align="center">
  <img src="docs/images/keyboard-light.png" width="31%" alt="Light Liquid Glass keyboard offering không for the Vietnamese typo khpng" />
  &nbsp;
  <img src="docs/images/keyboard-dark.png" width="31%" alt="Dark Liquid Glass keyboard offering beach and its emoji" />
  &nbsp;
  <img src="docs/images/settings-light.png" width="31%" alt="Keyboard iOS settings" />
</p>

## Highlights

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/images/swipe.png" alt="A trail follows the finger from C over H, A and F to O, and the strip offers chào" />
    </td>
    <td width="50%" valign="middle">
      <b>Slide to type</b><br />
      Available in all typing languages, in Chinese as the pinyin of a word, with a trail that follows your finger. A model trained for this keyboard reads the path on the phone. In FUTO's English test its first word is wrong about as often as FUTO Swipe's, and over a quarter less often than Gboard's or iOS's. <a href="CHANGELOG.md">How it was trained and measured</a>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/images/key-areas.png" alt="Live key areas after typing ther: the E key has grown over its neighbors" /><br />
      <b>Keys that grow while you type</b><br />
      After <code>ther</code>, the gap next to E types an E. The drawn keys never move, and the middle of a key always types that key. A letter that slips onto the edge of the space bar counts too.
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
      Recents, skin tones and search in all typing languages, in one scrolling strip.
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

Forgot the tone? Tap its key right after the swipe, with VNI its digit.

**It fixes typos, not slang**

| You type | You get | Why |
| :-- | :-- | :-- |
| `khpng` | **không** | P is next to O |
| `khoongbieets` | **không biết** | missed space |
| `test` | **test** | Telex alone would make it tét |
| `atlk` | **talk** | swapped keys |
| `falculty` | **faculty** | common misspelling |
| `alot` | **a lot** | two words |
| `their is` | **there is** | the next word tells |
| `trieeuf nay` | **chiều nay** | sounds the same to many |
| `wh at` | **what** | a stray space |
| `ko`, `ntn`, `hiur` | **ko**, **ntn**, **hỉu** | that's how people text |
| `sddt` | **sđt** | and so is this |

In all typing languages but Chinese, it uses the two words before to choose a correction. It can revisit a word when you type the next one, unless it was typed with [VNI](#vietnamese).

Wrong guess? A changed word has a thin line under it for a moment. Press Backspace and your own word comes
back, or tap any changed word later and pick yours in the strip. Names and slang then stay; misspellings of
usual words are not learned unless you choose them there.

No time for marks? Turn on **Settings → Keyboard → Add marks** and `hom nay may co di hoc khong` becomes
**hôm nay mày có đi học không**. Each word is chosen together with the one before it, so about nine in ten are right.

**Also in there**

- Dictation that keeps listening through pauses and writes spoken punctuation in all languages but Chinese, such as “phẩy”, “new line”, “nueva línea” or “point d’interrogation”. With your own Gemini API key, English and Vietnamese also support spoken corrections such as “Jimmy, not Gemini”
- Learns where your taps land and the words only you use, on the phone only
- Next-word predictions after every space, from the two words before
- Emoji in the strip while you type: ❤️ for `tim`, 🎂 for `sinh nhật`, 🍕 for `pizza`
- Text replacement expands shortcuts into phrases, e-mail addresses or symbols in all typing languages but Chinese. Add them under **Settings → Keyboard → Text replacement**. Backspace restores the shortcut after a space or punctuation. The list supports import and export.
- A typing score that shows whether you press Backspace less with a new version
- Clipboard history with pinning, also for passwords and one-time codes, in a file that is encrypted as a whole
- iOS-style numpad, landscape keys inset from the sides, optional number row (VNI brings its own)
- Light and dark, in Liquid Glass (the default) or Standard
- Settings in English, Vietnamese, Spanish, French, German, Portuguese and Italian
- New versions come to you: **Settings → Updates** finds them, and Android asks before it installs one

## Languages

The six additional languages described here are a beta: **Keyboard iOS Multilingual**, an app of its own that installs next to
the stable **Keyboard iOS**, which has English and Vietnamese. Both are in the [latest release](https://github.com/ducanhdz208/keyboard-ios/releases/latest).

Choose your typing languages, layout and interface language in **Settings → Languages and layout**.
Tap the globe to cycle through your enabled typing languages. Each language remembers its layout.

| Typing language | Default layout | Example |
| :-- | :-- | :-- |
| English | QWERTY | `atlk` → talk |
| Vietnamese | QWERTY with Telex or VNI | `chaof` → chào |
| Spanish | QWERTY-Ñ | `nino` → niño |
| French | AZERTY | `cest` → c'est |
| German | QWERTZ | `strasse` → Straße |
| Portuguese | QWERTY | `voce` → você |
| Italian | QWERTY | `perche` → perché |
| Chinese (simplified), a trial | QWERTY with pinyin | `nihaoma` → 你好吗 |

### Chinese pinyin

Type whole sentences in pinyin without spaces or tones. Space takes the first answer, and a tap takes another one or just
the first word of it. The first letters are enough for common words: `nh` → 你好. `v` stands for ü, Return keeps the
letters, and the arrow in the strip shows everything there is. It works without the Internet. This is a first version:
on test sentences about three in four came out right at once. It has no slide to type, traditional characters or
correction of slips yet.

### Vietnamese

Telex or VNI, with marks anywhere in the word and classic tone placement (hòa, thúy). Typing without marks
works too: `tieng` offers **tiếng**. Choose under **Settings → Languages and layout → Vietnamese input**.

**Full Telex** is how it starts. `xin chaof` gives **xin chào**.
For an English word that Telex would change, type the mark key twice: `didd` gives **did**.
The examples above are typed with Telex.

| Type | Letter | | Type | Tone |
| :-- | :-: | :-: | :-- | :-- |
| `aa` | â | | `s` | sắc (á) |
| `aw` | ă | | `f` | huyền (à) |
| `ee` | ê | | `r` | hỏi (ả) |
| `oo` | ô | | `x` | ngã (ã) |
| `ow` or `[` | ơ | | `j` | nặng (ạ) |
| `uw`, `w` or `]` | ư | | `z` | removes the tone |
| `dd` | đ | | | |

With **VNI** the marks are digits, and letters are only letters: `xin chao2` gives **xin chào**. The number row
shows by itself while you type Vietnamese. The same digit again takes the mark back and writes the digit:
`a44` gives **a4**.

| Type (VNI) | Letter | | Type (VNI) | Tone |
| :-- | :-: | :-: | :-- | :-- |
| `a6` | â | | `1` | sắc (á) |
| `a8` | ă | | `2` | huyền (à) |
| `e6` | ê | | `3` | hỏi (ả) |
| `o6` | ô | | `4` | ngã (ã) |
| `o7` | ơ | | `5` | nặng (ạ) |
| `u7` | ư | | `0` | removes the tone |
| `d9` | đ | | | |

Suggestions, auto-correct and the emoji search work with VNI too. Two things are for Telex only: keys that
grow while you type, and another look at the word before.

## Install

1. Download `Keyboard-iOS-1.10.1.apk`, or `Keyboard-iOS-1.10.1-beta.5.apk` for the multilingual beta, from [Releases](https://github.com/ducanhdz208/keyboard-ios/releases/latest) and open it. Android asks once whether your browser may install apps.
2. Open **Keyboard iOS**, tap the card at the top, and follow its two steps: enable the keyboard, then select it.

It starts in Liquid Glass. If you prefer solid keys, choose Standard in **Settings → Keyboard → Theme &
Style**. Later versions come through **Settings → Updates** and keep your settings.

Android shows a warning for every third-party keyboard. [PRIVACY.md](PRIVACY.md) explains it, and
[docs/RELEASE.md](docs/RELEASE.md) has the certificate to check your APK against.

## Privacy

Everything you type stays on your phone. There is no account and no analytics.

The one exception is **dictation**, which is optional and asks first:

- With your own Gemini API key ([get one](https://aistudio.google.com/apikey), then enter it in **Settings →
  Dictation**), it sends your voice and the dictated text to Google while the microphone is on.
  With a free key, Google may use them to improve its products.
- Without a key or a connection it uses the phone's speech recognizer, usually Google's, which may upload
  audio too. If that listens but writes nothing, open **Settings → Dictation → Recognizer** and pick Google there.

Besides that, the app only asks GitHub for a new version of itself, when you open the settings and once a day
at most. **Settings → Updates → Check automatically** turns that off. Your API key is encrypted on the phone.
While the phone is locked, the keyboard shows nothing that you copied or that it learned. None of its data goes into
a cloud backup or along to a new phone.

## Known limitations

- Dictation needs Google or the recognizer on your phone: there is no speech engine in the app.
- Emoji look the way your phone draws them. Apple's emoji and fonts are not included.
- The swipe benchmark above uses recorded English swipes. The app also tests the other languages with generated swipe paths.

Something wrong, or missing? [Open an issue](https://github.com/ducanhdz208/keyboard-ios/issues/new/choose)
with your phone, its Android version and the app you were typing in. Please use made-up text. For a security hole,
see [SECURITY.md](SECURITY.md).

## Build

Set up the [pinned toolchain](docs/BUILD.md), then:

```sh
cd android
./gradlew --no-daemon :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The debug app installs next to the release one.

[Architecture](docs/ARCHITECTURE.md) · [Releasing](docs/RELEASE.md) · [Changelog](CHANGELOG.md)

## Credits

**Designed and developed by Jimmy Truong ([@ducanhdz208](https://github.com/ducanhdz208)).**

Keyboard iOS includes offline correction for seven languages, pinyin for Chinese, its own swipe model, dynamic key
targets, Liquid Glass interface and Android input service. The native library runs the swipe model.
All word lookup and correction run on the phone. If a language’s data cannot load, you can still type in that language.

See [project history and third-party notices](THIRD_PARTY_NOTICES.md) for the original project,
the OpenBoard wordlist, training data, fonts, shaders and other contributors. The same notices are
in **Settings → Open-source licenses → Keyboard iOS**.

## License

[GPL-3.0-only](LICENSE). Independent project, not affiliated with Apple or Google. iPhone and iOS are
trademarks of their owners.
