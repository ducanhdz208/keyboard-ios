# English word counts

`subtitles_50k.txt.gz` lists the 50,000 most frequent words of English film and TV
subtitles with their counts. The keyboard uses them to know which words people use
most. It is the unchanged list, compressed:

- *FrequencyWords* by Hermit Dave, 2018 English list built from OpenSubtitles 2018:
  <https://github.com/hermitdave/FrequencyWords>, content licensed
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

`tools/build_letter_model.py` combines these counts with the frequencies of the English
wordlist in `data/dictionaries/` (GPL-3.0) into `en_words.tsv` and `en.txt` under
`ui-demo/app/src/main/assets/letters/`: words outside that wordlist are dropped, split
contractions are joined and counts become uses per billion words. These two files are
GPL-3.0-only, which CC lists as a compatible license for adaptations. The exact input URL
and SHA-256 hashes are in `SOURCE.json`.
