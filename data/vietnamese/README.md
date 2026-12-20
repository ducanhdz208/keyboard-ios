# Vietnamese syllable counts

`syllables.tsv` lists 7,600 Vietnamese syllables with two counts: how often each
appears in film and TV subtitles, and in how many Vietnamese Wikipedia articles.
`pairs.tsv.gz` lists, for each syllable, the syllables that most often follow it
in Wikipedia articles (counted once per article). `loans.tsv` lists 8,055 foreign
words found in the same subtitles that the English dictionary also has. The keyboard
uses them to add tone marks, complete syllables, predict the next one, size the key
areas and fix typos. It never adds what you type.

## Sources and license

These counts are adapted from:

- *FrequencyWords* by Hermit Dave, 2018 Vietnamese list built from
  OpenSubtitles 2018: <https://github.com/hermitdave/FrequencyWords>,
  content licensed CC BY-SA 4.0.
- *Vietnamese Wikipedia* by its contributors, dump of 2023-11-01 as published in
  <https://huggingface.co/datasets/wikimedia/wikipedia> (one shard of four),
  licensed CC BY-SA 4.0.

Changes: only valid Vietnamese syllables were kept, tone marks were moved to the
classic position (hòa, thúy), Wikipedia was counted once per article, rare entries
were removed and each syllable keeps at most 24 following syllables.

The adapted counts in this folder are licensed under the Creative Commons
Attribution-ShareAlike 4.0 International license:
<https://creativecommons.org/licenses/by-sa/4.0/>. Exact input URLs and SHA-256
hashes are in `SOURCE.json`. To rebuild, download both inputs and run
`tools/extract_vietnamese_counts.py --subtitles vi_full.txt --wikipedia shard.parquet`
(Wikipedia needs `pyarrow`; without it only `loans.tsv` is written), then copy `syllables.tsv`, `loans.tsv` and the decompressed `pairs.tsv` to
`ui-demo/app/src/main/assets/vietnamese/`.
