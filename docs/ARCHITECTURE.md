# Architecture

## Repository and package layout

```text
android/
  app/                 Android application (Java sources, resources, assets, tests)
  engine/              Native swipe neural-net module (libswipe.so, SwipeEncoder JNI)
bench/                 Standalone JVM typing simulation and tuning harness (not part of the APK)
data/                  Pinned upstream sources, word counts, Unicode/CLDR data, swipe specs
docs/                  Architecture, build, and release guides plus README screenshots
tools/                 Asset generators, source/translation/APK verifiers, release scripts
```

Java sources under `android/app/src/*/java/hu/keyboard/proof/` are grouped by feature. The
manifest components (`KeyboardService`, `SettingsActivity`, `TypingActivity`,
`MicPermissionActivity`) keep their class names under `hu.keyboard.proof`. The release application ID
is `io.github.ducanhdz208.keyboardios`. Android uses these identities to keep the keyboard enabled across updates.

| Package | Responsibility |
| --- | --- |
| `hu.keyboard.proof` | Android entrypoints (`KeyboardService`, activities), `ActiveEditor`, `KeyboardSettings`, `Languages`, `EnterKey`, `Secret`, `NoticeText` |
| `hu.keyboard.proof.keyboard` | `KeyboardProofView`, `CompositionSession`, `SuggestionQueue`, `KeyboardLayoutMetrics`, `KeyboardPreview`, `Wallpaper` |
| `hu.keyboard.proof.typing` | Key targets/areas, word/letter/phrase models, `KeyDecoder`, `Splitter`, `LookBack`, `EnglishFixer`, `LanguageProfile`, `TypingMemory`, `CorrectionManager` |
| `hu.keyboard.proof.vietnamese` | `Telex`, `TelexKeys`, `TelexFixer`, `VietnameseModel`, `VietnameseSuggestions`, `NextSyllables`, `Marks`, `LoanWords`, `SoundAlikes`, `Teencode` |
| `hu.keyboard.proof.swipe` | `SwipePath`, `SwipeTrail`, `SwipeTyping`, `SwipeSearch`, `SwipeWords`, `EnglishSwipes`, `VietnameseSwipes` |
| `hu.keyboard.proof.dictation` | `Speech`, `Dictation`, `OnlineDictation`, `Microphone`, `Tape`, `SpeechEnginePolicy`, `SpokenText`, `DictationText`, `LiveTranscript`, `Correction` |
| `hu.keyboard.proof.emoji` | `EmojiCatalog`, `EmojiIcon`, `EmojiQuery`, `EmojiResults`, `EmojiSearchPanel`, `EmojiStrip`, `EmojiWords`, `EmbeddedEmojiView`, `SearchField` |
| `hu.keyboard.proof.clipboard` | `ClipboardHistory`, `ClipboardFile`, `ClipboardPanel`, `Envelope` |
| `hu.keyboard.proof.ui` | `IosUi`, `IosPage`, `IosSheet`, `LiquidGlass`, `LiquidSlider`, `LiquidSwitch`, `LiquidTabs`, `GlassShaders` |
| `hu.keyboard.proof.update` | `Updates`, release, multilingual and developer beta `Channel`, and beta-only `BetaUpdates` |

## Runtime design

Android starts `KeyboardService` in `android/app` when an editor needs the keyboard. The service owns
the keyboard, emoji and clipboard pages, dispatches gestures and controls dictation. `ActiveEditor`
looks up the current input connection for each operation. A connection may change even if the keyboard
stays on screen. The service class name stays stable so Android can keep the selected keyboard on update.
In landscape, the IME frame insets all panels equally on both sides and extends their tint to the square
edges of the window. The margins also clear a side navigation bar or display cutout.

`KeyboardProofView` draws resting keys into a cached GPU picture. Only changed keys, the suggestion
strip and popups need to be drawn over it. Include anything that changes a resting key in `Look` so that
the view knows when to rebuild the picture. `Languages` lists layouts, long-press popups (letter accents,
symbols, currencies and email domains) and dictation locales.
`SettingsActivity` changes the preferences that `KeyboardSettings` reads.

`CompositionSession` tracks the open word, rejects stale answers and undoes a correction on Backspace.
Each language has its own `SuggestionQueue`. A newer word supersedes earlier queued lookups, while a
prediction requested after a space leaves the last correction eligible to run. `CorrectionManager` uses
`EnglishFixer` for English, Spanish, French, German, Portuguese and Italian. `LanguageProfile` supplies the
lexical rules and `EnglishWords` reads that language’s word table. For Vietnamese, `Telex` composes the letters, or in VNI the digits, `VietnameseSuggestions` uses syllable counts
in `VietnameseModel`, and `NextSyllables` predicts what follows the previous two words. The counts in
`data/vietnamese/` come from `tools/extract_vietnamese_counts.py`.

Chinese has a session of its own, `chinese/PinyinSession`, and `KeyboardService` chooses between the two by the typing
language. The open pinyin is the composing text. `PinyinEngine` asks `PinyinDecoder` on its own thread, which follows all
ways to cut the keys into words of `PinyinWords` and ranks them with `phrases/zh.bin`; one more key only adds to what it
knows. A space waits up to a second for the answer. `PinyinMemory` holds what the user chose by hand, stored by
`TypingMemory` like the learned words. `CandidateRow` draws the strip that scrolls and `CandidatePanel` all answers. The
tables come from `tools/chinese/build.py`, see `data/chinese/README.md`. The app itself is not translated into Chinese, so
`Languages.interfaceLanguages()` is shorter than `Languages.ALL`.

VNI: `KeyboardSettings.vietnameseMode` picks `Telex.Mode`, and `showsNumberRow` adds the number row while Vietnamese
is typed with it. The taps, the word tables and the fixer work with letter keys, so a marked word gets the Telex keys
of its letters; nobody typed those. `TelexFixer` therefore reads plain letters as letters only, so that `teen` is not
taken for "tên", a marked word keeps the marks that were typed, and the made-up keys are never offered or learned as a
word. What reads keys as Telex stays away: the dynamic key areas and `LookBack` for a typed word.

Text replacement: `TextReplacements` stores shortcut and phrase pairs in a private file. Changes use a single worker
thread and notify the IME through `CHANGED_KEY`. `CompositionSession` looks up the token as written and as typed, so
symbols, digits and shortcuts changed by Telex or VNI can all expand. A space, punctuation or Return expands the shortcut.
Backspace restores it after a space or punctuation. Shortcut expansions are excluded from typing counts and learning.

Passwords bypass corrections. While the phone is locked, `KeyboardService.locked` applies the same
restrictions to all fields, including those shown over the lock screen: Telex and VNI go on, and nobody is asked
about the word. A field requesting no personalized learning can still receive corrections. `KeyboardService.forgetful` prevents
learning and hides the clipboard, and `learns` tells the correction threads that they may only read `WordMemory` there.

Dynamic key areas: on touch down, `KeyTargets` scores the letters around the tap by distance and by
how likely each is to come next, and the middle of a key always wins. `NextKeys` works out those
odds from every dictionary word that goes on from the keys typed so far (`KeyTree`), the words before
and the user's own words; `LetterModel`, the odds of a letter after the last few, covers new
words. Pinyin has no spaces, so there it adds up all ways to part the keys into words.
`TypingModels` loads the offline tables on demand and shares them across keyboard service instances.
It keeps up to two Latin bundles in access order, reserves English when Vietnamese needs it, and reloads
evicted bundles when they are used again. A closed service releases its references. The word so far
comes from `CompositionSession.typedKeys()`, or from `PinyinSession`. Where words are not composed, as with suggestions
and corrections off, the session only remembers the letters typed since the last space. Passwords keep the plain
areas. Android reports the center of each touch; apps cannot read the raw capacitive
grid. A tap on the top edge of the keys below the letters goes to the letter above where the word is not over yet
(`KeyTargets.above`). `KeyAreas` turns the areas into lines for "Show key areas".

Typos: `TelexFixer` and `EnglishFixer` compare two stories about a finished word, typed as meant or
meant as another word. Each costs as much as its word is rare after the two words before
(`Phrases`) plus how badly the taps fit, as negative log probabilities. `Mistakes` makes the ways
people misspell English cheaper. `KeyDecoder` finds the other words, allowing neighboring, missed,
extra and swapped keys, and `Splitter` a missed space bar. `TelexKeys` lists the ways to type each
syllable, and `LoanWords` the English words inside Vietnamese text. A common syllable only gives
way to English keys in an English sentence, and a mark key typed twice counts as meant. A chat word
(`Teencode`) never becomes a name there: `nyc` stays `nyc`. One English word does not make an English
sentence for chat words and common syllables: `ok ko` and `sorry tao` stay. Capitals inside a word, as in `iOS`
and `WLAN`, protect the spelling. French and Italian profiles can split an elided prefix from its stem for
lookup and context. This lets the fixer keep `l'` and correct `ordinteur` to `ordinateur`. The word and key
trees handle `a`–`z` plus `ñ`. Keys for `ß` fold to `ss`, with the dictionary retaining the written `ß`.

Looking back: each finished word goes to `LookBack` once more with every letter of the next one, as a
`CompositionSession.Finished` with its taps. The same sum as above, now with the next word in it, may change it
(`their is`, `triều nay`) or join both where the space was a slip (`wh at`). Sound-alikes and mix-ups cost
as much as they are rare, names in small letters have a price of their own, and the other word has to be about
20 times likelier. The answer comes back in `Result.back` and is applied with the next space, if the word still
stands there; Backspace takes it back. Words that the user chose, corrected by hand or taught are never looked at.
A swiped word is weighed again among the guesses of `SwipeWords`, and a swipe brings the answer for the word
before it along.

Marks: with "Add marks" turned on, `Marks` chooses the marks of a word typed without any together with those of the
word before, which may change once more (`ban` is "bạn", `ban dem` "ban đêm").

Changed words are committed with a `SuggestionSpan`, which apps draw as a thin line until the next word is
written. The session remembers the last 40 of a field (`Fixed`), so that putting the cursor into one offers in the
strip what was typed.

Swipes: `KeyboardProofView` records the finger's way from a letter key as a `SwipePath`, and `SwipeTrail` draws
the trail over the kept picture of the board, one mesh for each frame. From 0.85 key widths on it is a word.
Within 250 ms of a tap, and when another finger comes down, it takes 1.3, and up to 1.2 more in the first 120
ms: in fast typing a thumb slips, or leaves for the next key before it is lifted. `SwipeTyping` reads it on its
own thread, now and then while the finger moves and once when it lifts; what the user does next waits for that
answer (`settle`). While the word lists still load, swipes wait in line, and each is read once the word before
it is written. First `SwipeEncoder`, a small convolution net in `swipe_net.h`, says for each of 32 moments which
key is meant. The same path encoder serves all languages. Then `SwipeSearch` goes through the active
language’s word tree and adds up every way to spread a word's keys over the moments, and `SwipeWords` weighs
that against how likely the word is after the two before it. `VietnameseSwipes` knows the keys of each syllable,
without shape marks and with the tone key last or before the last letter, chat words (`Teencode`) and English
words. `PinyinSwipes` finds the pinyin of a Chinese word, which goes on in `PinyinSession` as if it were typed.
The keys as read are the last resort, for names. `CompositionSession` keeps a swiped word open: Backspace
takes it back whole, the strip exchanges it, and the next word brings the space. A typed word before a swipe is
finished only once the swipe has become a word, as Android may take the finger away: until then `beforeSwipe`
works out how a space would leave it. The model is trained by `tools/swipe/`; see `data/swipe/`.

Learning: `CompositionSession` reports a word once the user has typed on after it. `WordMemory`
keeps those that no dictionary has, except what `EnglishFixer.misspelled` finds to be a misspelling and
the user did not choose by hand. English and Vietnamese share them, and each other language is only offered
those typed in it. `TapHabit` keeps the average offset of the taps on each key, and
`Tally` how many words, fixes, undone fixes and Backspaces there were with each version of the app.
`TypingMemory` stores all three in no-backup files, on one thread for all keyboards in the process. It writes nothing
before it has read them, and nothing that is older than their deletion. See
[privacy](../PRIVACY.md#stored-on-the-device).

The English and Vietnamese letter tables in `assets/letters/` can be rebuilt with `tools/build_letter_model.py`
from the checked-in counts and wordlists. `tools/auto_correct/` builds the word and phrase tables, English
misspellings, and the five new Latin letter tables. `data/auto_correct/SOURCE.json` records the hashes of
the large inputs and the outputs bundled in the app.

The only native library is `libswipe.so`, built from `android/engine/src/main/cpp/swipe.cpp`.
`SwipeEncoder` calls it through JNI. `guard.h` catches exceptions at the JNI boundary.
The [English OpenBoard wordlist](../data/dictionaries/SOURCE.json) and [five additional OpenBoard
wordlists](../data/auto_correct/SOURCE.json) are build inputs. The APK contains the resulting tables.
If a table fails to load, the keyboard can still type literal input in that language.

`tools/build_layout.py` computes key bounds from row widths and spacing. The keyboard uses Inter
for labels and draws icons with Canvas and vector resources. `tools/build_emoji_catalog.py` combines
Unicode and CLDR annotations in all seven languages with the terms in `data/unicode/vi-more.tsv`. `EmojiQuery` tracks both
the Vietnamese word that Telex or VNI makes and the keys as typed. `EmojiCatalog.search` ranks whole words first. The service sends
only the latest search result to `EmojiSearchPanel` above the letters or to the full emoji panel.
The system or a user-selected font supplies the glyphs.

`EmbeddedEmojiView` shows them in `EmojiStrip`, one horizontally scrolling Canvas strip
whose visible emoji are virtual accessibility nodes.

Emoji in the suggestion strip: `EmojiWords` finds what the open word stands for, or the phrase of up to four words
that it ends. It is asked on the main thread at every key, so it only looks up a table and needs none of the other
word data. `CompositionSession.pickEmoji` writes the emoji in place of the word or behind it.
`tools/build_emoji_words.py` makes the table, `assets/emoji/words.tsv`, from the list in
`data/unicode/suggestions.tsv`, which is written by hand: the catalog's keywords are for searching, where many hits
are welcome, and would put a flag next to every "anh". A word belongs there only if it clearly means its emoji.

Clipboard: `ClipboardHistory` is the list and `ClipboardFile` its file, which is read and written on a thread of its
own, one for all keyboards in the process. `Envelope` encrypts it with a random key of its own, and the keystore
encrypts only that key, once, as it takes its time over everything that it is handed. Now and then the keystore
does not answer. The list is then `unread`: the keyboard goes on with an empty one in memory, leaves the file as it is
and tries again at the next copy or when the list is opened (`ClipboardFile.recover`). Copies are recorded while the
keyboard is hidden, too, so the last field still tells whether one is private. Nobody can read the clipboard of a locked
phone: `KeyboardService.copiedLocked` notes when something was copied there, to leave it out afterwards.

Fast typing: when a second finger comes down, `KeyboardProofView` first finishes what the first one is on, be it a key,
a swipe or a suggestion. The editor's answer whether a capital comes next may arrive while the next letter is down
already, and still counts for it. The microphone and the globe act on release, since the gestures of the phone begin at the
bottom edge as well, and take only what lands on their picture (`onBar`): a finger that comes down elsewhere just below the
keys meant the key above it. `KeyboardService.Frame` keeps all pages above the navigation buttons of a phone that has some.
An app that changes its text, as a chat does once a message is sent, starts its field anew, often
under a finger that is down by then: where the field wants the same keys, `KeyboardProofView.goOn` lets that finger finish.

Each typing language remembers its own layout. The globe goes through the languages
chosen in settings, in the order shown there. Android keeps a language of its own for the keyboard and
repeats it now and then; `KeyboardSettings.followAndroid` takes it over only when it has changed. A fresh
install starts with English and, if supported, the phone’s other language. Android's `LocaleManager`
stores the interface language separately from the typing languages and layouts.

The app's own screens share `IosUi` (colors, type and icons) and `IosPage` (one scrolling page).
`LiquidGlass` draws the floating controls and the held thumbs of `LiquidSwitch`, `LiquidSlider` and
`LiquidTabs`, with the AGSL shaders in `GlassShaders`. Glass belongs to floating controls, never to
cards or rows. The keyboard itself uses no shaders: its keys and popups are see-through fills over the
window's own blur. Curved shapes that lie over the keys are drawn as masks in software
(`KeyboardProofView.Smooth`), because the GPU smooths curves in four steps only.

Without a key or a connection, dictation uses the phone's speech recognizer: Google's first, unless the
user installed and chose another one (`SpeechEnginePolicy`). An app with a name of Google's must have come with
the phone or be signed like the Google app or the Play Store that did, as it is handed the sound. `Dictation` goes on to the next when one fails
or hears nothing.
Google's gets the sound from the keyboard's own `Microphone`, as one session with many pieces: with its
own recording it often loses what follows a pause. Only one recording runs at a time, also while the last word of the
one before still comes in: a new one first waits until that has let go of the microphone. Other recognizers may not
take sound from an app, so they record themselves and are started again after every piece. From Android 15 on, a
downloaded one that is not the system's choice can start but hear only silence, so `Dictation.needsSetup` sends the
user to Android's voice-input settings instead. `SpokenText` uses the active typing language’s commands
for spoken punctuation and drops marks that a recognizer adds at pauses. `DictationText`
fits each piece to the text before the cursor.

With the user's own API key (`Secret`), `OnlineDictation` comes first. Besides `Updates` it is the only class
that may use the network (`NetworkBoundaryTest`). Its connections carry the key, so they follow no redirect. It sends the `Tape` of the microphone to Google's live model, in the mode that
writes every word as spoken. `LiveTranscript` keeps the text as the model
writes it, `SpokenText` what is shown. `Correction` carries out plain corrections itself ("Jimmy, not
Gemini") when the active typing language is English or Vietnamese and spoken corrections are enabled.
It asks a text model about others only where the words before bear them out, because such a
model also turns "It's a cat, not a dog" into "It's a dog".

`Updates` reads `update.json` of the newest release, which `tools/update_file.py` writes, and streams the APK into a
`PackageInstaller` session, which is only committed if size and checksum match. Only the last request counts, and what
is downloaded already is not downloaded again. What it shows about a new
version is the part of the release text under the interface language’s heading, with English as a fallback.
`tools/release.sh` takes the seven sections from `whats_new`. `Secret` holds the API key, encrypted through
Android's keystore.
