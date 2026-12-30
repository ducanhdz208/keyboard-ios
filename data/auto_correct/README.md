# Auto-correct data

The bundled word and phrase tables and English misspellings are counted from open text. The app ships the resulting tables of words and counts.

| Source | License | Used for |
| --- | --- | --- |
| [C4 and mC4](https://huggingface.co/datasets/allenai/c4) by the Allen Institute for AI, from Common Crawl: one English part, three Vietnamese parts, and one part each for Spanish, French, German, Portuguese and Italian | [ODC-BY 1.0](https://opendatacommons.org/licenses/by/1-0/) and the [Common Crawl terms of use](https://commoncrawl.org/terms-of-use) | words and phrases |
| [Tatoeba](https://tatoeba.org) sentences by its contributors | [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/) | words and conversational phrases |
| [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer, with data from SUBTLEX (Marc Brysbaert et al.), [Google Books Ngrams](http://books.google.com/ngrams), OpenSubtitles, the Leeds Internet Corpus, Wikipedia and ParaCrawl | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) | how often a word is used |
| [codespell](https://github.com/codespell-project/codespell) `dictionary.txt`, derived from English Wikipedia | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) | misspellings |

The English wordlist in `data/dictionaries/` and the counts in `data/english/` and
`data/vietnamese/` are used too. The Spanish, French, German, Portuguese and Italian tables also
use OpenBoard 1.4.5 GPL-3.0 wordlists and `wordfreq` lists whose URLs are in `SOURCE.json`.

| File in the app's assets | What it holds | License |
| --- | --- | --- |
| `letters/en_words.tsv` | English words, how often each is used and how it is written | GPL-3.0-only |
| `phrases/en.bin`, `phrases/vi.bin` | which words follow one or two others | GPL-3.0-only, CC BY-SA 4.0 |
| `letters/en_mistakes.tsv` | letters people write for others, and whole misspelled words | CC BY-SA 4.0 |
| `letters/new_words.txt` | which letters follow others in names and new words | CC BY-SA 4.0 |
| `letters/{es,fr,de,pt,it}_words.tsv` | vocabulary, spelling variants and word counts | GPL-3.0-only |
| `letters/{es,fr,de,pt,it}.txt` and `phrases/{es,fr,de,pt,it}.bin` | letter and phrase frequencies | GPL-3.0-only |

## Build it again

```sh
KEYBOARD_DATA=/folder/outside/the/repository tools/auto_correct/build.sh
```

The sources exceed 2 GB. The script fetches them, compares
their SHA-256 with `SOURCE.json`, which also holds those of the built files, and stops at one that differs.
Tatoeba replaces its export every week. A later one gives different phrase counts. Review it, then
put its SHA-256 into `SOURCE.json`, or pass `--allow-mismatch` for a trial.

In the tables of the five other Latin languages, `!` marks what OpenBoard calls possibly offensive, but for the everyday
words in `tools/auto_correct/latin_everyday.py`. `?` marks up to 110,000 rarer words that the keyboard leaves as typed and
never offers. Portuguese words are spelled as they have been since the reform of 2009, which OpenBoard's list is older than.

`seen_words.tsv` lists words that the English text uses more often than a misspelling or a missed
space would explain. They were picked with the app's own fixer, and the keyboard leaves them alone.
Two are newer than that text and were added by hand with a guess at their number: `otp` and `canva`.
