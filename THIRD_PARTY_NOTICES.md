# Keyboard iOS

Design and development by [Jimmy Truong](https://github.com/ducanhdz208).

## Project history

Keyboard iOS began in December 2026 as a fork of [iOS Keyboard for Android](https://github.com/Yxonyx/ios-keyboard-for-android)
by Yxonyx, at commit `cd43c10`. Jimmy Truong has modified the project since then. The
[change history](CHANGELOG.md) describes the work on this fork, including the replacement keyboard,
settings, dictation, emoji components and build tools.

The project uses [GPL-3.0-only](LICENSE). Files marked Apache-2.0 retain that license.
The following components have their own licenses and credits.

## Components and sources

| Component | Origin | License and credit | Files |
| --- | --- | --- | --- |
| English wordlist | [OpenBoard 1.4.5](https://github.com/openboard-team/openboard/tree/6c7582aae8577f2953a597a547924bbea3d832f4) | GPL-3.0 as published by OpenBoard | [Source and checksum](data/dictionaries/SOURCE.json), [license](data/dictionaries/LICENSE). The build uses the compressed list to produce English word and letter tables. |
| Spanish, French, German, Portuguese and Italian wordlists | OpenBoard 1.4.5, from the same revision as English | GPL-3.0 as published by OpenBoard | [Sources and checksums](data/auto_correct/SOURCE.json). The build combines the lists with usage counts into GPL-3.0-only word, letter and phrase tables. |
| Swipes that the swipe model learned from | [swipe.futo.org](https://huggingface.co/datasets/futo-org/swipe.futo.org), given by its visitors; Copyright (c) 2025 FUTO | MIT; the swipes are not in this repository or the app, only the model trained on them, `assets/swipe/model.bin`, GPL-3.0-only | `data/swipe/README.md` and `SOURCE.json` |
| Inter variable font | [Google Fonts Inter](https://github.com/google/fonts/tree/main/ofl/inter), blob `047c92f6e2212473dc436020afed689527076d44` | SIL OFL 1.1; Copyright 2020 The Inter Project Authors | `android/app/src/main/assets/fonts/OFL.txt` and `SOURCE.json` |
| Unicode emoji data and CLDR annotations | Emoji 18.0 and CLDR commit `ba1b0a5a42af337b2ae879abe8971333b06c1f91`, with annotations and derived annotations for all seven languages | Unicode License V3 | `data/unicode/LICENSE.txt` and `SOURCE.json`. The catalog and inline suggestions use these annotations. |
| Vietnamese syllable and foreign-word counts | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 Vietnamese list by Hermit Dave (from OpenSubtitles 2018); Vietnamese Wikipedia dump 2023-11-01 by its contributors, via [wikimedia/wikipedia](https://huggingface.co/datasets/wikimedia/wikipedia) | Adapted counts under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); both sources CC BY-SA 4.0 | `data/vietnamese/README.md` (changes made) and `SOURCE.json`; copies under `assets/vietnamese/`, next-key table `assets/letters/vi.txt` derived from the syllable counts (same license) |
| English word counts | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 English list by Hermit Dave (from OpenSubtitles 2018) | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); combined with the GPL-3.0 English wordlist above into `assets/letters/en_words.tsv` and `en.txt`, GPL-3.0-only | `data/english/README.md` (changes made) and `SOURCE.json` |
| Web text for words and phrases | [C4 and mC4](https://huggingface.co/datasets/allenai/c4) by the Allen Institute for AI, from [Common Crawl](https://commoncrawl.org): one English and three Vietnamese parts | [ODC-BY 1.0](https://opendatacommons.org/licenses/by/1-0/), with the [Common Crawl terms of use](https://commoncrawl.org/terms-of-use); only counts are in the app: `assets/letters/en_words.tsv` and `assets/phrases/en.bin` GPL-3.0-only, `assets/phrases/vi.bin` and `assets/letters/new_words.txt` CC BY-SA 4.0 | `data/auto_correct/README.md` (changes made) and `SOURCE.json` |
| Spoken English sentences | [Tatoeba](https://tatoeba.org) by its contributors, export of December 2026 | [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/); only counts are in the app, in the English files above | `data/auto_correct/README.md` and `SOURCE.json` |
| English word frequencies | [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer, with data from SUBTLEX by Marc Brysbaert et al. ([freely available](http://crr.ugent.be/programs-data/subtitle-frequencies)), [Google Books Ngram Viewer](http://books.google.com/ngrams), [OpenSubtitles](http://www.opensubtitles.org/), the Leeds Internet Corpus, Wikipedia and ParaCrawl | Data under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); combined into `assets/letters/en_words.tsv` and `assets/phrases/en.bin`, GPL-3.0-only | `data/auto_correct/README.md` and `SOURCE.json` |
| Usage counts for Spanish, French, German, Portuguese and Italian | Five `wordfreq` lists by Robyn Speer, five mC4 parts by the Allen Institute for AI from Common Crawl, and five Tatoeba exports by its contributors | `wordfreq` data under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), mC4 under [ODC-BY 1.0](https://opendatacommons.org/licenses/by/1-0/) with the [Common Crawl terms of use](https://commoncrawl.org/terms-of-use), Tatoeba under [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/) | `data/auto_correct/README.md` and `SOURCE.json`. Derived tables are `assets/letters/{es,fr,de,pt,it}_words.tsv`, `assets/letters/{es,fr,de,pt,it}.txt` and `assets/phrases/{es,fr,de,pt,it}.bin`. |
| Chinese words and phrases | [rime-ice](https://github.com/iDvel/rime-ice) by iDvel and contributors (GPL-3.0); nine Chinese [mC4](https://huggingface.co/datasets/allenai/c4) parts by the Allen Institute for AI from [Common Crawl](https://commoncrawl.org); [LCCC-base](https://github.com/thu-coai/CDial-GPT) by Wang et al., Tsinghua University; [OpenSubtitles](https://www.opensubtitles.org/) 2018 from [OPUS](https://opus.nlpl.eu/) | GPL-3.0; mC4 under [ODC-BY 1.0](https://opendatacommons.org/licenses/by/1-0/) with the [Common Crawl terms of use](https://commoncrawl.org/terms-of-use); LCCC under the MIT License; only words and counts are in the app: `assets/chinese/words.bin` and `assets/phrases/zh.bin`, GPL-3.0-only | `data/chinese/README.md` (changes made) and `SOURCE.json` |
| Common English misspellings | [codespell](https://github.com/codespell-project/codespell) `dictionary.txt` by Lucas De Marchi and contributors, derived from English Wikipedia | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/); selected and counted into `assets/letters/en_mistakes.tsv`, CC BY-SA 4.0 | `data/auto_correct/README.md` and `SOURCE.json` |
| Liquid Glass shaders | [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Backdrop), commit `28df770f7a7b4e5aec58b3a27e4e242c72739625`; lens, dispersion and rim-light AGSL adapted for Android Views | Apache-2.0; Copyright 2025 Kyant | `GlassShaders.java` header (changes made); `LICENSES/Apache-2.0.txt` |
| OkHttp 4.12.0 with Okio 3.6.0 and the Kotlin standard library | [OkHttp](https://github.com/square/okhttp), [Okio](https://github.com/square/okio), [Kotlin](https://github.com/JetBrains/kotlin) | Apache-2.0; Copyright Square, Inc.; Copyright JetBrains s.r.o. and Kotlin contributors | `LICENSES/Apache-2.0.txt` |
| Gradle wrapper | Gradle 8.14.6 | Apache-2.0 | `LICENSES/Apache-2.0.txt`; distribution hash pinned in wrapper properties |

## Build tools and services

The Gradle files specify the versions of the Android Gradle Plugin, AndroidX Test and JUnit.
The build also requires a local Android SDK and NDK.

The keyboard draws its own keys and icons. Android supplies the default emoji font. An optional
imported font stays on the device. The repository contains no Apple fonts. The README images show
the app on an Android emulator using Noto Color Emoji (SIL OFL 1.1).

Dictation can use an installed Android recognizer or the Gemini API with the user's key. Those
services and their models are external to the app. See [Privacy](PRIVACY.md) for the data each uses.

The APK includes this notice and the license texts under `assets/licenses/`. Open **Settings →
Open-source licenses** to read them.
