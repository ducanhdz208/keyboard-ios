# Architecture and current boundaries

`ui-demo/app` is the native Android application and input method.
`KeyboardService` owns the editor connection, keyboard/emoji views, composition,
clipboard history (`ClipboardHistory`, shown by `ClipboardPanel`) and speech-recognition lifecycle. `KeyboardProofView` draws the
keyboard with Canvas. `Languages` defines layouts, accents and dictation locales.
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
meant as another word. Each costs as much as its word is rare plus how badly the taps fit, as
negative log probabilities. `KeyDecoder` finds the other words, allowing neighboring, missed, extra
and swapped keys, and `Splitter` a missed space bar. `TelexKeys` lists the ways to type each
syllable, and `LoanWords` the English words inside Vietnamese text. For English, LatinIME proposes
accents and apostrophes and `EnglishFixer` decides about other words, because the engine does not ask
whether a word is simply new.

Learning: `CompositionSession` reports a word once the user has typed on after it. `WordMemory`
keeps those that no dictionary has, `TapHabit` the average offset of the taps on each key, and
`TypingMemory` stores both in no-backup files. See [privacy](../PRIVACY.md#stored-on-the-device).

The language data in `assets/letters/` is built by `tools/build_letter_model.py` from the checked-in
wordlists, `data/english/` and `data/vietnamese/`.

`ui-demo/engine` isolates the JNI adapter and read-only AOSP LatinIME decoder.
Vendored upstream files are byte-verified against `upstream/SOURCE.json`; adapter
changes belong outside that tree.

`tools/build_layout.py` generates row rectangles without reference images. All
labels use Inter and all UI icons are drawn in application code or original vector
resources. `tools/build_emoji_catalog.py` generates emoji metadata from the included
Unicode and CLDR sources. The device or a user-imported font supplies emoji glyphs.
`EmbeddedEmojiView` shows them in `EmojiStrip`, one horizontally scrolling Canvas strip
whose visible emoji are virtual accessibility nodes.

All nine typing languages are exposed in settings and Android subtype metadata.
Each language remembers its own layout; the globe cycles through a nonempty user selection
in the order Settings lists it; holding the space bar moves the text cursor. Interface text uses English default Android resources plus eight locale
packs. Android 13+ LocaleManager persists the independent interface language and
exposes it in system app-language settings; first-use typing follows the system
locale, independently from the interface override. Accuracy and harmful-correction
rates have not been established across all nine dictionaries.

Run `python3 tools/verify_translations.py` to check complete locale-key coverage,
format placeholders, declared app locales and input subtypes. Native-speaker
editorial review of the translations remains welcome.

Dictation uses an external Android speech recognizer and may upload audio. No
speech-recognition library or audio model is bundled. See [privacy](../PRIVACY.md).
