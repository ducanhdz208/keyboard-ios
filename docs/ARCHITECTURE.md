# Architecture

`ui-demo/app` is the native Android application and input method.
`KeyboardService` owns the editor connection, keyboard/emoji views, composition,
clipboard history (`ClipboardHistory`, shown by `ClipboardPanel`) and speech-recognition lifecycle. `KeyboardProofView` draws the
keyboard with Canvas. It keeps the board with no key pressed as a picture on the GPU and draws only the
changed keys, the strip and the callout over it; anything new that alters a resting key belongs in its
`Look`, or the picture goes out of date. `Languages` defines layouts, accents and dictation locales.
`KeyboardSettings` stores preferences; `SettingsActivity` exposes the current UI.

`CompositionSession` makes conservative correction decisions at word boundaries,
rejects stale results and supports immediate Backspace undo. `CorrectionManager`
asks `EnglishFixer` on one background executor, also for the next word after a space. Failures fall
back to literal typing. Password fields bypass correction. While the phone is locked every field
is treated like one (`KeyboardService.locked`), as other apps can show one over the lock screen. A field that asks not
to be learned from (`KeyboardService.forgetful`) has everything but a memory and the clipboard list. For Vietnamese, `Telex` composes the letters and `VietnameseSuggestions` runs
`VietnameseModel`, the read-only syllable counts from
`data/vietnamese/` (built by `tools/extract_vietnamese_counts.py`), on its own
background thread. `NextSyllables` tells what tends to come after the last two words.

Dynamic key areas: on touch down, `KeyTargets` scores the letters around the tap by distance and by
how likely each is to come next, and the middle of a key always wins. `NextKeys` works out those
odds from every dictionary word that goes on from the keys typed so far (`KeyTree`), the words before
and the user's own words; `LetterModel`, the odds of a letter after the last few, covers new
words. `TypingModels` loads all of it in the background, one copy of about 45 MB for the whole process:
Android makes a new `KeyboardService` whenever the user comes back to the keyboard and may hold on to old
ones, so a closed one lets go of the data. The word so far
comes from `CompositionSession.typedKeys()`, so fields that do not compose words, such as passwords,
keep the plain areas. Android reports the center of each touch; apps cannot read the raw capacitive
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
and `WLAN`, and an apostrophe typed by hand say that the word is meant as it is.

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

Swipes: `KeyboardProofView` records the finger's way from a letter key as a `SwipePath`, and `SwipeTrail`
draws the trail over the kept picture of the board, one mesh for each frame. From 0.85 key widths on it is
a word. `SwipeTyping` reads it on its own thread, now and then while the finger moves and once when it
lifts; what the user does next waits for that answer (`settle`). While the word lists still load, swipes wait in
line, and each is read once the word before it is written. First `SwipeEncoder`, a small convolution
net in `swipe_net.h`, says for each of 32 moments which key is meant. It knows paths, not words, so the same
net serves both languages. Then `SwipeSearch` goes through a tree of all words at once and adds up every way
to spread a word's keys over the moments, and `SwipeWords` weighs that against how likely the word is after
the two before it. `VietnameseSwipes` knows the keys of each syllable, without shape marks and with the tone
key last or before the last letter, chat words (`Teencode`) and English words. The keys as read are the last resort, for names.
`CompositionSession` keeps a swiped word open: Backspace takes it back whole, the strip exchanges it, and the
next word brings the space. A typed word before a swipe is finished only once the swipe has become a word, as Android
may take the finger away: until then `beforeSwipe` works out how a space would leave it. The model is trained by
`tools/swipe/`; see `data/swipe/`.

Learning: `CompositionSession` reports a word once the user has typed on after it. `WordMemory`
keeps those that no dictionary has, except what `EnglishFixer.misspelled` finds to be a misspelling and
the user did not choose by hand, `TapHabit` the average offset of the taps on each key, and
`Tally` how many words, fixes, undone fixes and Backspaces there were with each version of the app.
`TypingMemory` stores all three in no-backup files. See [privacy](../PRIVACY.md#stored-on-the-device).

The letter tables in `assets/letters/` are built by `tools/build_letter_model.py` from the checked-in
wordlists, `data/english/` and `data/vietnamese/`. The English words and misspellings there and the
phrases in `assets/phrases/` come from `tools/auto_correct/`, whose sources are too large to check in:
`data/auto_correct/` lists them with their hashes.

`ui-demo/engine` holds the native code: the swipe model's net, and the JNI adapter and read-only AOSP
LatinIME decoder, which only steps in for English when the app's own word lists cannot be read. Every JNI function
runs in `guard::run`: a C++ exception that left it would end the app, so Java gets one of its own instead.
Vendored upstream files are byte-verified against `upstream/SOURCE.json`; adapter
changes belong outside that tree.

`tools/build_layout.py` generates row rectangles without reference images. All
labels use Inter and all UI icons are drawn in application code or original vector
resources. `tools/build_emoji_catalog.py` generates emoji metadata from the included
Unicode and CLDR sources, with everyday Vietnamese words of our own in `data/unicode/vi-more.tsv`. `EmojiCatalog.search`
ranks whole words first, and `EmojiQuery` is the search field with Telex. The search runs on a thread of its own, and
`EmojiResults` above the letters or the emoji panel shows what it found. The device or a user-imported font supplies
emoji glyphs.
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
and tries again at the next copy or when the list is opened (`ClipboardFile.recover`).

Fast typing: when a second finger comes down, `KeyboardProofView` first finishes what the first one is on, be it a key,
a swipe or a suggestion. The editor's answer whether a capital comes next may arrive while the next letter is down
already, and still counts for it. The microphone and the globe act on release, since the gestures of the phone begin at the
bottom edge as well, and take only what lands on their picture (`onBar`): a finger that comes down elsewhere just below the
keys meant the key above it. `KeyboardService.Frame` keeps all pages above the navigation buttons of a phone that has some.
An app that changes its text, as a chat does once a message is sent, starts its field anew, often
under a finger that is down by then: where the field wants the same keys, `KeyboardProofView.goOn` lets that finger finish.

English and Vietnamese each remember their own layout. The globe goes through the languages
chosen in settings, in the order shown there. Android keeps a language of its own for the keyboard and
repeats it now and then; `KeyboardSettings.followAndroid` takes it over only when it has changed. The interface has English and Vietnamese texts; Android's `LocaleManager` stores that choice, separately from the typing language.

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
user to Android's voice-input settings instead. `SpokenText` turns
spoken marks into punctuation and drops the ones that a recognizer adds at pauses, and `DictationText`
fits each piece to the text before the cursor.

With the user's own API key (`Secret`), `OnlineDictation` comes first. Besides `Updates` it is the only class
that may use the network (`NetworkBoundaryTest`). Its connections carry the key, so they follow no redirect. It sends the `Tape` of the microphone to Google's live model, in the mode that
writes every word as spoken: the smart mode also rewords. `LiveTranscript` keeps the text as the model
writes it, `SpokenText` what is shown. `Correction` carries out plain corrections itself ("Jimmy, not
Gemini"). It asks a text model about others only where the words before bear them out, because such a
model also turns "It's a cat, not a dog" into "It's a dog".

`Updates` reads `update.json` of the newest release, which `tools/update_file.py` writes, and streams the APK into a
`PackageInstaller` session, which is only committed if size and checksum match. Only the last request counts, and what
is downloaded already is not downloaded again. What it shows about a new
version is the part of the release's text under `## English` or `## Tiếng Việt`, which `tools/release.sh`
takes from `whats_new`. `Secret` holds the API key, encrypted through Android's keystore.
