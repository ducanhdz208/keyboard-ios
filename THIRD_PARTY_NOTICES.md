# Third-party notices

The default license for original project code and documentation is GPL-3.0-only
([LICENSE](LICENSE)). Existing explicit Apache-2.0 headers remain in effect for
those files. Third-party components retain their own licenses and copyright
notices; the default project license does not replace them.

| Component | Source and version | License | Local notice/source |
| --- | --- | --- | --- |
| AOSP LatinIME native files | [HeliBoard snapshot](https://github.com/HeliBorg/HeliBoard/tree/3e91b4f1bf711a8bd3eb2d049c8b285fcc9cfa10/app/src/main/jni) | Apache-2.0, original file notices preserved | `ui-demo/engine/src/main/cpp/upstream/LICENSE` and `SOURCE.json` |
| English dictionary and its compressed wordlist | [OpenBoard 1.4.5](https://github.com/openboard-team/openboard/tree/6c7582aae8577f2953a597a547924bbea3d832f4) | GPL-3.0, as declared by that repository | `data/dictionaries/LICENSE`; binary/source SHA-256 mapping in `ui-demo/engine/src/main/assets/dictionaries/SOURCE.json` |
| Swipes that the swipe model learned from | [swipe.futo.org](https://huggingface.co/datasets/futo-org/swipe.futo.org), given by its visitors; Copyright (c) 2025 FUTO | MIT; the swipes are not in this repository or the app, only the model trained on them, `assets/swipe/model.bin`, GPL-3.0-only | `data/swipe/README.md` and `SOURCE.json` |
| Inter variable font | [Google Fonts Inter](https://github.com/google/fonts/tree/main/ofl/inter), blob `047c92f6e2212473dc436020afed689527076d44` | SIL OFL 1.1; Copyright 2020 The Inter Project Authors | `ui-demo/app/src/main/assets/fonts/OFL.txt` and `SOURCE.json` |
| Unicode emoji data and CLDR annotations | Emoji 18.0; CLDR commit `ba1b0a5a42af337b2ae879abe8971333b06c1f91` | Unicode License V3 | `data/unicode/LICENSE.txt` and `SOURCE.json`; generated catalog under `assets/emoji/` |
| Vietnamese syllable, pair and foreign-word counts | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 Vietnamese list by Hermit Dave (from OpenSubtitles 2018); Vietnamese Wikipedia dump 2023-11-01 by its contributors, via [wikimedia/wikipedia](https://huggingface.co/datasets/wikimedia/wikipedia) | Adapted counts under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); both sources CC BY-SA 4.0 | `data/vietnamese/README.md` (changes made) and `SOURCE.json`; copies under `assets/vietnamese/`, next-key table `assets/letters/vi.txt` derived from the syllable counts (same license) |
| English word counts | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 English list by Hermit Dave (from OpenSubtitles 2018) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); combined with the GPL-3.0 English wordlist above into `assets/letters/en_words.tsv` and `en.txt`, GPL-3.0-only | `data/english/README.md` (changes made) and `SOURCE.json` |
| Web text for words and phrases | [C4 and mC4](https://huggingface.co/datasets/allenai/c4) by the Allen Institute for AI, from [Common Crawl](https://commoncrawl.org): one English and three Vietnamese parts | [ODC-BY 1.0](https://opendatacommons.org/licenses/by/1-0/), with the [Common Crawl terms of use](https://commoncrawl.org/terms-of-use); only counts are in the app: `assets/letters/en_words.tsv` and `assets/phrases/en.bin` GPL-3.0-only, `assets/phrases/vi.bin` and `assets/letters/new_words.txt` CC BY-SA 4.0 | `data/auto_correct/README.md` (changes made) and `SOURCE.json` |
| Spoken English sentences | [Tatoeba](https://tatoeba.org) by its contributors, export of December 2026 | [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/); only counts are in the app, in the English files above | `data/auto_correct/README.md` and `SOURCE.json` |
| English word frequencies | [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer, with data from SUBTLEX by Marc Brysbaert et al. ([freely available](http://crr.ugent.be/programs-data/subtitle-frequencies)), [Google Books Ngram Viewer](http://books.google.com/ngrams), [OpenSubtitles](http://www.opensubtitles.org/), the Leeds Internet Corpus, Wikipedia and ParaCrawl | Data under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); combined into `assets/letters/en_words.tsv` and `assets/phrases/en.bin`, GPL-3.0-only | `data/auto_correct/README.md` and `SOURCE.json` |
| Common English misspellings | [codespell](https://github.com/codespell-project/codespell) `dictionary.txt` by Lucas De Marchi and contributors, derived from English Wikipedia | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/); selected and counted into `assets/letters/en_mistakes.tsv`, CC BY-SA 4.0 | `data/auto_correct/README.md` and `SOURCE.json` |
| Liquid Glass shaders | [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Backdrop), commit `28df770f7a7b4e5aec58b3a27e4e242c72739625`; lens, dispersion and rim-light AGSL adapted for Android Views | Apache-2.0; Copyright 2025 Kyant | `GlassShaders.java` header (changes made); `LICENSES/Apache-2.0.txt` |
| OkHttp 4.12.0 with Okio 3.6.0 and the Kotlin standard library | [OkHttp](https://github.com/square/okhttp), [Okio](https://github.com/square/okio), [Kotlin](https://github.com/JetBrains/kotlin) | Apache-2.0; Copyright Square, Inc.; Copyright JetBrains s.r.o. and Kotlin contributors | `LICENSES/Apache-2.0.txt` |
| Gradle wrapper | Gradle 8.14.6 | Apache-2.0 | `LICENSES/Apache-2.0.txt`; distribution hash pinned in wrapper properties |

Android Gradle Plugin 8.13.2, AndroidX Test and JUnit are fetched as build/test
dependencies. See Gradle files for exact versions. The Android SDK and NDK are
external development tools and are not redistributed in this repository.

The original application layout explored an iPhone-like keyboard. This public
source snapshot excludes the private screenshot gallery, measurements, extracted
glyph paths and old screenshot-based evidence. `tools/build_layout.py` generates
all key rectangles without reading a reference image. Inter renders every key
label; the application draws its icon shapes directly. No Apple emoji font or
foreign gesture-typing library is included. The optional user font importer does not give
redistribution rights to fonts selected by a user.

Google's recognizer is an optional external service accessed using Android's
speech APIs. Its implementation and models are not part of this source release.

The same license texts and an attribution notice are bundled in the APK under
`assets/licenses/`, accessible from Settings → Open-source licenses.

The README screenshots in `docs/images/` show Keyboard iOS 1.2.1 in its own screens on an
Android emulator; emoji are drawn by the emulator's Noto Color Emoji font (SIL OFL 1.1).
They are documentation images, not app assets.
