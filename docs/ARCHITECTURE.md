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
owns native decoding on one background executor. It verifies dictionary hashes
before copying assets into private application storage. Decoder failures fall
back to literal typing. Private and sensitive editors bypass correction.
After a space it asks the same engine for next-word predictions (LatinIME's word
pairs). For Vietnamese, `Telex` composes the letters and `VietnameseSuggestions` runs
`VietnameseModel`, a read-only syllable and syllable-pair table from
`data/vietnamese/` (built by `tools/extract_vietnamese_counts.py`), on its own
background thread.

Dynamic key areas: on touch down, `KeyTargets` scores the letters around the tap by distance and by
how likely each is to come next, and the middle of a key always wins. `NextKeys` works out those
odds from every dictionary word that goes on from the keys typed so far (`KeyTree`), the word before
and the user's own words; `LetterModel`, the odds of a letter after the last few, covers new words
and the languages without a tree. `TypingModels` loads all of it in the background. The word so far
comes from `CompositionSession.typedKeys()`, so fields that do not compose words, such as passwords,
keep the plain areas. Android reports the center of each touch; apps cannot read the raw capacitive
grid.

Typos: `TelexFixer` and `EnglishFixer` compare two stories about a finished word, typed as meant or
meant as another word. Each costs as much as its word is rare after the two words before
(`Phrases`) plus how badly the taps fit, as negative log probabilities. `Mistakes` makes the ways
people misspell English cheaper. `KeyDecoder` finds the other words, allowing neighboring, missed,
extra and swapped keys, and `Splitter` a missed space bar. `TelexKeys` lists the ways to type each
syllable, and `LoanWords` the English words inside Vietnamese text. A common syllable only gives
way to English keys in an English sentence, and a mark key typed twice counts as meant. For
English, LatinIME proposes accents and apostrophes and `EnglishFixer` decides about other words,
because the engine does not ask whether a word is simply new.

Learning: `CompositionSession` reports a word once the user has typed on after it. `WordMemory`
keeps those that no dictionary has, except what `EnglishFixer.misspelled` finds to be a misspelling and
the user did not choose by hand, `TapHabit` the average offset of the taps on each key, and
`TypingMemory` stores both in no-backup files. See [privacy](../PRIVACY.md#stored-on-the-device).

The letter tables in `assets/letters/` are built by `tools/build_letter_model.py` from the checked-in
wordlists, `data/english/` and `data/vietnamese/`. The English words and misspellings there and the
phrases in `assets/phrases/` come from `tools/auto_correct/`, whose sources are too large to check in:
`data/auto_correct/` lists them with their hashes.

`ui-demo/engine` isolates the JNI adapter and read-only AOSP LatinIME decoder.
Vendored upstream files are byte-verified against `upstream/SOURCE.json`; adapter
changes belong outside that tree.

`tools/build_layout.py` generates row rectangles without reference images. All
labels use Inter and all UI icons are drawn in application code or original vector
resources. `tools/build_emoji_catalog.py` generates emoji metadata from the included
Unicode and CLDR sources. The device or a user-imported font supplies emoji glyphs.
`EmbeddedEmojiView` shows them in `EmojiStrip`, one horizontally scrolling Canvas strip
whose visible emoji are virtual accessibility nodes.

Each of the ten typing languages remembers its own layout. The globe goes through the languages
chosen in settings, in the order shown there. The interface has English resources plus nine locale
packs; Android's `LocaleManager` stores that choice, separately from the typing language.

The app's own screens share `IosUi` (colors, type and icons) and `IosPage` (one scrolling page).
`LiquidGlass` draws the floating controls and the held thumbs of `LiquidSwitch`, `LiquidSlider` and
`LiquidTabs`, with the AGSL shaders in `GlassShaders`. Glass belongs to floating controls, never to
cards or rows. On the keyboard itself, `KeyboardProofView` uses the same shaders for popups.

Without a key or a connection, dictation uses the phone's speech recognizer: Google's first, unless the
user installed and chose another one (`SpeechEnginePolicy`). `Dictation` goes on to the next when one fails
or hears nothing.
Google's gets the sound from the keyboard's own `Microphone`, as one session with many pieces: with its
own recording it often loses what follows a pause. Other recognizers may not take sound from an app, so
they record themselves and are started again after every piece. From Android 15 on, a downloaded one that
is not the system's choice can start but hear only silence, so `Dictation.needsSetup` sends the user to
Android's voice-input settings instead. `SpokenText` turns
spoken marks into punctuation and drops the ones that a recognizer adds at pauses, and `DictationText`
fits each piece to the text before the cursor.

With the user's own API key (`Secret`), `OnlineDictation` comes first. Besides `Updates` it is the only class
that may use the network (`NetworkBoundaryTest`). It sends the `Tape` of the microphone to Google's live model, in the mode that
writes every word as spoken: the smart mode also rewords. `LiveTranscript` keeps the text as the model
writes it, `SpokenText` what is shown. `Correction` carries out plain corrections itself ("Jimmy, not
Gemini"). It asks a text model about others only where the words before bear them out, because such a
model also turns "It's a cat, not a dog" into "It's a dog".

`Updates` asks GitHub's API for the newest release of the private repository `keyboard-ios-releases`, with
the user's token, and streams the APK into a `PackageInstaller` session, which is only committed if size and
checksum match. `Secret` holds the token and the API key, encrypted through Android's keystore.
