# The swipe model

`ui-demo/app/src/main/assets/swipe/model.bin` reads the path of a finger over the letter keys. It learned
from 895,512 swipes of visitors of [swipe.futo.org](https://swipe.futo.org), who swiped English sentences on
their phones. FUTO publishes them as
[futo-org/swipe.futo.org](https://huggingface.co/datasets/futo-org/swipe.futo.org) under the MIT license
(Copyright (c) 2025 FUTO). Neither this repository nor the app holds any of the swipes, only the model.

FUTO also publishes a model of its own, under a license that asks for a notice in every app that uses it.
Nothing of that model is used here. The idea to describe the meant place as a sum of waves, so that the net
need not know the keyboard, comes from its [paper](https://arxiv.org/abs/2606.25247) (CC BY 4.0).

## How it works

- 64 points of a path go in, spaced evenly by time and by distance, half each. Out come 32 moments, each with
  the chance of every key and of none. The net has 1.09 million weights in seven layers of temporal convolutions.
- It never sees the keyboard: it describes the meant place, and only then are the keys looked up in it. Half of
  the training swipes are mirrored, reversed and bent together with their keys, so that the net learns paths and
  not English. An input tells it which half a swipe belongs to: 1 for English on a QWERTY board, 0 for the rest.
- A second, shorter round adds what English lacks: two-letter words, and Vietnamese syllables with their tone keys,
  last or before the last letter.
  There is no public collection of Vietnamese swipes that we know of, so `glue.py` puts them together from pieces of the
  real ones, each piece a real finger's way around one key.
- The words are up to the app: `SwipeSearch`, `EnglishSwipes` and `VietnameseSwipes`.

## How good it is

| Swipes | First word right | Among the first three |
| --- | --- | --- |
| English, the first 20,000 swipes of `test.jsonl` longer than a letter, with the words before them | 92.2% | 95.9% |
| The same without those that do not follow their word and without digits, 5,950 words | 94.1% | 97.3% |
| Polish and German on QWERTY, 1,757 real swipes, no words before | 95% | 99% |
| Vietnamese sentences, 1,335 swipes glued from pieces of `test.jsonl`, tone last | 93.3% | 98.5% |
| The same with the tone before the last letter, 1,840 swipes | 91.4% | 98.6% |
| Teencode and other short words, 1,600 drawn swipes | 96.1% | 99.1% |

The model was never told about Polish or German, so these stand in for real Vietnamese swipes, of which there is no
public collection that we know of. They were scored against 60,000 words of each language, without words that the
list lacks.

## Build it again

```sh
pip install numpy torch
tools/swipe/prepare.py /folder/with/the/downloads
tools/swipe/train.py /folder/with/the/downloads
tools/swipe/glue.py /folder/with/the/downloads
tools/swipe/train.py /folder/with/the/downloads --name tuned --start main.pt --glued glued.npz --lr 4e-4 --epochs 5
tools/swipe/export.py /folder/with/the/downloads/tuned.pt ui-demo/app/src/main/assets/swipe/model.bin
```

The downloads are 6 GB, too large for this repository; `SOURCE.json` has their addresses and SHA-256. Training
takes about 75 minutes on an Apple M1 Max. A GPU does not add up in the same order every time, so another run gives a
slightly different model of the same quality.
