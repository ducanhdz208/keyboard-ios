#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Build the word and letter tables behind the dynamic key targets and the typo fixer.

Input is checked-in data only: the dictionary wordlists in data/dictionaries, the English subtitle
counts in data/english and the Vietnamese syllable counts in data/vietnamese. Nothing typed on the
keyboard goes into it. Writes to the app's assets/letters:

en_words.tsv  every English dictionary word with how often it is used, per billion words.
{language}.txt  which letter keys tend to follow the last few keys of a word. One context per line:
    the previous keys ("^" is the start of the word), a tab, then pairs of a letter and one
    character holding its cost, chr(33 + round(4 * -log2 P)). Letters too rare to matter are left out.
"""
from collections import defaultdict
from pathlib import Path
import gzip
import math
import re
import unicodedata

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'ui-demo/app/src/main/assets/letters'
LANGUAGES = {'en': 'en', 'hu': 'hu', 'de': 'de', 'fr': 'fr', 'es': 'es', 'it': 'it',
             'pt': 'pt_BR', 'pl': 'pl', 'nl': 'nl'}
CONTEXT = 5          # previous keys looked at, the word start included
BACKOFF = 0.15       # share of the shorter context mixed into each longer one
KEEP = 3000          # contexts kept per language, those that tell the most over a shorter one
RAREST = 10          # letters below 2^-RAREST are left out
# LatinIME frequencies are logarithmic. This base fits them to the English subtitle counts.
BASE = 1.087
SPOKEN = 0.7         # weight of the subtitle counts against the dictionary's frequencies
# The subtitle list splits contractions ("don" + "'t"). These are rough shares of each ending, and
# of words typed without their apostrophe, which takes another page of the keyboard.
ENDINGS = {
    "'t": {'can': 0.14, 'won': 0.07},
    "'m": {'i': 1},
    "'re": {'you': 0.6, 'we': 0.2, 'they': 0.17, 'what': 0.01, 'who': 0.01},
    "'ll": {'i': 0.42, 'you': 0.17, 'we': 0.16, 'he': 0.07, 'it': 0.06, 'they': 0.05, 'she': 0.04,
            'that': 0.02},
    "'ve": {'i': 0.56, 'you': 0.22, 'we': 0.14, 'they': 0.05, 'could': 0.01, 'should': 0.01},
    "'d": {'i': 0.42, 'you': 0.2, 'he': 0.13, 'we': 0.08, 'she': 0.07, 'they': 0.06},
    "'s": {'it': 0.31, 'that': 0.2, 'he': 0.11, 'what': 0.08, 'let': 0.07, 'there': 0.06,
           'she': 0.05, 'here': 0.03, 'who': 0.02, 'where': 0.02, 'how': 0.01},
}
CUT_NOT = ['don', 'didn', 'doesn', 'isn', 'wasn', 'wouldn', 'couldn', 'aren', 'shouldn', 'weren',
           'hasn', 'hadn', 'haven', 'ain', 'mustn', 'needn']
NO_APOSTROPHE = 0.8
SPECIAL = str.maketrans({'ß': 's', 'ł': 'l', 'ø': 'o', 'đ': 'd', 'œ': 'oe', 'æ': 'ae', 'ı': 'i'})


def keys(word, own=''):
    """The letter keys that type a word: accents fold away unless the layout has that key."""
    result = ''
    for c in unicodedata.normalize('NFC', word.lower()):
        if c in own:
            result += c
        else:
            result += ''.join(m for m in unicodedata.normalize('NFD', c.translate(SPECIAL))
                              if not unicodedata.combining(m))
    return result


def wordlist(code):
    """The dictionary's words as typed keys with their relative frequency."""
    own = 'ñ' if code == 'es' else ''
    source = ROOT / f'data/dictionaries/{LANGUAGES[code]}_wordlist.combined.gz'
    with gzip.open(source, 'rt', encoding='utf-8') as lines:
        for line in lines:
            match = re.match(r' word=([^,]+),f=(\d+)', line)
            if match and int(match[2]) > 0:
                yield keys(match[1], own).replace('\u2019', "'"), BASE ** int(match[2])


def dictionary(code):
    for word, weight in wordlist(code):
        # An apostrophe ends the word being composed, so only the part before it counts.
        word = word.split("'")[0]
        if len(word) > 1 and re.fullmatch('[a-zñ]+', word):
            yield word, weight


def english():
    """Share of each English word in everyday use. Every dictionary word gets some."""
    listed = defaultdict(float)
    for word, weight in wordlist('en'):
        if re.fullmatch('[a-z]{2,}|[aiu]', word):
            listed[word] = max(listed[word], weight)
    total = sum(listed.values())
    share = defaultdict(float, {w: (1 - SPOKEN) * n / total for w, n in listed.items()})
    with gzip.open(ROOT / 'data/english/subtitles_50k.txt.gz', 'rt', encoding='utf-8') as lines:
        spoken = {w: int(n) for w, n in (line.rsplit(' ', 1) for line in lines)}
    total = sum(spoken.values())

    def contraction(start, ending, part):
        share[start + ending[1:]] += NO_APOSTROPHE * part
        share[start] += (1 - NO_APOSTROPHE) * part

    for ending, starts in ENDINGS.items():
        for start, part in starts.items():
            contraction(start, ending, SPOKEN * part * spoken[ending] / total)
    for word, count in spoken.items():
        part = SPOKEN * count / total
        if word in CUT_NOT:
            contraction(word, "'t", part)
        elif word in listed:
            share[word] += part
        elif count >= 1500 and re.fullmatch('[a-z]{3,}', word) and not misread(word, listed):
            share[word] += part / 2  # names, spoken forms and British spellings the list lacks
    total = sum(share.values())
    return {word: n / total for word, n in share.items()}


def misread(word, listed):
    """Subtitles read from pictures mix up l and i ("iike", "aii")."""
    return any(other in listed for other in
               {word.replace('l', 'i'), word.replace('i', 'l'), word.replace('ii', 'll'),
                word.replace('ii', 'il'), 'i' + word[1:], 'l' + word[1:]} - {word})


TONES = {'\u0301': 's', '\u0300': 'f', '\u0309': 'r', '\u0303': 'x', '\u0323': 'j'}


def telex(syllable):
    """The usual ways to type a syllable in Telex, with a rough share for each; see TelexKeys."""
    letters, tone = [], ''
    for c in syllable:
        base, *marks = unicodedata.normalize('NFD', c)
        shape = ''
        if c == 'đ':
            base = shape = 'd'
        for mark in marks:
            if mark in TONES:
                tone = TONES[mark]
            else:
                shape = base if mark == '\u0302' else 'w'
        letters.append((base, shape))
    nucleus = max((i for i, (b, _) in enumerate(letters) if b in 'aeiouy'), default=len(letters) - 1)
    join = lambda part: ''.join(b + s for b, s in part).replace('uwow', 'uow')
    plain = ''.join(b for b, _ in letters)
    shapes = ''.join(dict.fromkeys(s for _, s in letters if s))
    return [(join(letters) + tone, 0.8),
            (join(letters[:nucleus + 1]) + tone + join(letters[nucleus + 1:]), 0.1),
            (plain + shapes + tone, 0.05), (plain, 0.05)]


def vietnamese():
    rows = [line.split('\t') for line in
            (ROOT / 'data/vietnamese/syllables.tsv').read_text(encoding='utf-8').splitlines()
            if line and not line.startswith('#')]
    spoken, written = (sum(int(row[i]) for row in rows) for i in (1, 2))
    for syllable, a, b in rows:
        share = 0.75 * int(a) / spoken + 0.25 * int(b) / written  # as in VietnameseModel
        for typed, part in telex(syllable):
            if re.fullmatch('[a-z]+', typed):
                yield typed, share * part


def build(words):
    counts = defaultdict(lambda: defaultdict(float))
    for word, weight in words:
        text = '^' + word
        for i in range(1, len(text)):
            for k in range(min(i, CONTEXT) + 1):
                counts[text[i - k:i]][text[i]] += weight
    table, gain = {}, {}
    for context in sorted(counts, key=lambda c: (len(c), c)):
        mass = sum(counts[context].values())
        share = {c: n / mass for c, n in counts[context].items()}
        if context:
            back = table[context[1:]]
            share = {c: (1 - BACKOFF) * share.get(c, 0) + BACKOFF * back[c] for c in sorted(back)}
            gain[context] = mass * sum(p * math.log(p / back[c]) for c, p in share.items())
        table[context] = share
    kept = [''] + sorted(gain, key=lambda c: (-round(gain[c], 12), c))[:KEEP]
    lines = []
    for context in sorted(kept):
        cells = sorted(((c, p) for c, p in table[context].items() if p >= 2 ** -RAREST),
                       key=lambda item: (-item[1], item[0]))
        lines.append(context + '\t' + ''.join(c + chr(33 + round(-4 * math.log2(min(p, 1))))
                                              for c, p in cells))
    return '\n'.join(lines) + '\n'


def per_billion(share):
    """Two digits are plenty and pack better."""
    count = max(1, round(share * 1e9))
    unit = 10 ** max(0, len(str(count)) - 2)
    return round(count / unit) * unit


OUT.mkdir(parents=True, exist_ok=True)
words = english()
(OUT / 'en_words.tsv').write_text(
    '# word\tuses per billion words\n'
    + ''.join(f'{word}\t{per_billion(words[word])}\n' for word in sorted(words)), encoding='utf-8')
for code in LANGUAGES:
    source = words.items() if code == 'en' else dictionary(code)
    (OUT / f'{code}.txt').write_text(build(source), encoding='utf-8')
(OUT / 'vi.txt').write_text(build(vietnamese()), encoding='utf-8')
print(f'Wrote {len(words)} English words and next-letter tables for {len(LANGUAGES) + 1} languages')
