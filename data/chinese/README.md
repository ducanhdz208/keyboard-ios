# Chinese data

The app's tables of Chinese words, and of which word follows which, are made from these. Only words, their pinyin and
counts are in the app, never a sentence of the texts.

| Source | License | Used for |
| --- | --- | --- |
| [rime-ice](https://github.com/iDvel/rime-ice) by iDvel and contributors: `8105`, `base` and `ext` of its dictionaries, which put together the lists that its page names | GPL-3.0 | words, their pinyin and how often each is used |
| [mC4](https://huggingface.co/datasets/allenai/c4) by the Allen Institute for AI, from Common Crawl: nine Chinese parts | [ODC-BY 1.0](https://opendatacommons.org/licenses/by/1-0/) and the [Common Crawl terms of use](https://commoncrawl.org/terms-of-use) | words and phrases |
| [LCCC-base](https://github.com/thu-coai/CDial-GPT) by Wang et al., Tsinghua University, short conversations | MIT | words and phrases |
| [OpenSubtitles](https://www.opensubtitles.org/) 2018 in simplified Chinese, from [OPUS](https://opus.nlpl.eu/) (Lison and Tiedemann, 2016) | free to use with a link to opensubtitles.org | words and phrases |

`SOURCE.json` has the addresses and the SHA-256 of each file, and those of the built ones, which are GPL-3.0-only:
`chinese/words.bin` with 300,000 words and the tree of their syllables, and `phrases/zh.bin` with pairs and triples of
the 65,533 most used words.

## Build it again

Put the files into `downloads/` of a folder outside the repository, under the names in `SOURCE.json`. Then, in about four
minutes with 8 cores and some 20 GB of memory:

```sh
KEYBOARD_DATA=/folder/outside/the/repository tools/chinese/build.py count
KEYBOARD_DATA=/folder/outside/the/repository tools/chinese/build.py model
```

Pages that advertise gambling and the like, or hold hardly any everyday characters, are left out.
`bench/chinese/run.sh` types clauses without spaces and tells how many come out right. On 3,000 clauses of
[Tatoeba](https://tatoeba.org), which the tables were not made from, the first answer was right for 74.5% and one of the
first five for 86.9%, where 他, 她 and 它, which sound the same, count as one.
