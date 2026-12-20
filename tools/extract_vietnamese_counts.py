#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Count Vietnamese syllables and syllable pairs into data/vietnamese/.

Inputs are downloaded separately (see data/vietnamese/SOURCE.json for URLs and hashes):
  --subtitles  FrequencyWords 2018 vi_full.txt (CC-BY-SA-4.0), conversational unigrams
  --wikipedia  wikimedia/wikipedia 20231101.vi parquet shard (CC BY-SA 4.0), unigrams and pairs
Reading the parquet shard needs pyarrow; without it only loans.tsv is written, the foreign words
(ok, taxi, video) that Vietnamese subtitles use. For the other files only valid Vietnamese syllables are kept, each
normalized to the keyboard's classic tone placement (hòa, thúy) so they match Telex output.
"""
import argparse
import collections
import gzip
import re
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "data/vietnamese"
TONE_MARKS = {"́": 1, "̀": 2, "̉": 3, "̃": 4, "̣": 5}
TONE_BY_NUMBER = {number: mark for mark, number in TONE_MARKS.items()}
VOWELS = set("aăâeêioôơuưy")
SHAPED = set("ăâêôơư")
SYLLABLE = re.compile(r"^(ngh|ng|nh|ch|gh|gi|kh|ph|qu|th|tr|[bcdđghklmnprstvx])?([aăâeêioôơuưy]{1,3})(ch|nh|ng|[cmnpt])?$")
PAIR_KEEP = 12
LOAN_KEEP = 10
SHORT_LOANS = {"cd", "cv", "dj", "id", "mc", "mv", "ok", "pc", "pr", "tv"}


def bare(ch):
    return {"ă": "a", "â": "a", "ê": "e", "ô": "o", "ơ": "o", "ư": "u", "đ": "d"}.get(ch, ch)


def parse(word):
    """Tone-less base (NFC) and tone number, or None when the word has two tone marks."""
    tone, out = 0, []
    for ch in unicodedata.normalize("NFD", word):
        if ch in TONE_MARKS:
            if tone:
                return None
            tone = TONE_MARKS[ch]
        else:
            out.append(ch)
    return unicodedata.normalize("NFC", "".join(out)), tone


def tone_position(base):
    """The same rule as Telex.tonePosition: classic placement (hòa, thúy, khỏe)."""
    n, start = len(base), 0
    while start < n and base[start] not in VOWELS:
        start += 1
    if start < n - 1 and base[start + 1] in VOWELS:
        before = base[start - 1] if start > 0 else ""
        first = bare(base[start])
        if (before == "q" and first == "u") or (start == 1 and before == "g" and first == "i"):
            start += 1
    end = start
    while end < n and base[end] in VOWELS:
        end += 1
    if end == start:
        return -1
    marked = -1
    for i in range(start, end):
        if base[i] in SHAPED:
            marked = i
    if marked >= 0:
        return marked
    length = end - start
    if length == 1:
        return start
    if end < n:
        return end - 1
    if length == 3:
        return start + 1
    return start


def render(base, tone):
    if tone == 0:
        return base
    i = tone_position(base)
    if i < 0:
        return None
    marked = unicodedata.normalize("NFD", base[i]) + TONE_BY_NUMBER[tone]
    return unicodedata.normalize("NFC", base[:i] + marked + base[i + 1:])


_cache = {}


def normalize(token):
    """A valid lowercase syllable in classic tone placement, or None."""
    if token in _cache:
        return _cache[token]
    result = None
    word = unicodedata.normalize("NFC", token.lower())
    parsed = parse(word) if 0 < len(word) <= 8 else None
    if parsed:
        base, tone = parsed
        match = SYLLABLE.match(base)
        # Syllables ending in a stop take only the sắc or nặng tone.
        if match and not (match.group(3) in ("c", "ch", "p", "t") and tone not in (1, 5)):
            result = render(base, tone)
    if len(_cache) < 2_000_000:
        _cache[token] = result
    return result


def subtitles(path):
    counts = collections.Counter()
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        parts = line.rsplit(" ", 1)
        if len(parts) == 2 and parts[1].isdigit():
            syllable = normalize(parts[0])
            if syllable:
                counts[syllable] += int(parts[1])
    return counts


def loans(path):
    """Foreign words in the subtitles, if the English dictionary has them."""
    with gzip.open(ROOT / "data/dictionaries/en_wordlist.combined.gz", "rt", encoding="utf-8") as lines:
        english = {m[1].lower() for m in (re.match(r" word=([^,]+),", line) for line in lines) if m}
    counts = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        word, _, count = line.rpartition(" ")
        if (re.fullmatch("[a-z]{3,}", word) or word in SHORT_LOANS) and int(count) >= LOAN_KEEP:
            if word in english and not normalize(word):
                counts[word] = int(count)
    return counts


def wikipedia(path):
    import pyarrow.parquet as pq

    # Counted once per article (document frequency), so long lists and repeated sentences in one
    # article do not dominate.
    unigrams, pairs = collections.Counter(), collections.Counter()
    segment = re.compile(r"[^\W\d_]+(?:[ \t]+[^\W\d_]+)*")
    table = pq.ParquetFile(path)
    for group in range(table.num_row_groups):
        for text in table.read_row_group(group, columns=["text"]).column(0).to_pylist():
            seen, seen_pairs = set(), set()
            for run in segment.findall(text):
                previous = None
                for token in run.split():
                    syllable = normalize(token)
                    if syllable:
                        seen.add(syllable)
                        if previous:
                            seen_pairs.add((previous, syllable))
                    previous = syllable
            unigrams.update(seen)
            pairs.update(seen_pairs)
    return unigrams, pairs


def adapted(count, second, spoken, written, spoken_total, written_total):
    """Pair weight moved toward conversation: P(second | first) times how much more common the
    second syllable is in subtitles than in Wikipedia (the same correction the app applies)."""
    ratio = ((spoken[second] + 1) / spoken_total) / ((written[second] + 1) / written_total)
    return count * min(max(ratio, 0.1), 20.0)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--subtitles", required=True)
    parser.add_argument("--wikipedia")
    args = parser.parse_args()
    foreign = loans(args.subtitles)
    with (OUT / "loans.tsv").open("w", encoding="utf-8", newline="\n") as out:
        out.write("# word\tsubtitles\n")
        for word in sorted(foreign):
            out.write(f"{word}\t{foreign[word]}\n")
    print(f"{len(foreign)} loanwords")
    if not args.wikipedia:
        return
    spoken = subtitles(args.subtitles)
    written, pairs = wikipedia(args.wikipedia)
    keep = {s for s in set(spoken) | set(written) if spoken[s] >= 3 or written[s] >= 20}
    OUT.mkdir(parents=True, exist_ok=True)
    rows = sorted(keep, key=lambda s: (-(spoken[s] + written[s]), s))
    with (OUT / "syllables.tsv").open("w", encoding="utf-8", newline="\n") as out:
        out.write("# syllable\tsubtitles\twikipedia\n")
        for s in rows:
            out.write(f"{s}\t{spoken[s]}\t{written[s]}\n")
    spoken_total, written_total = sum(spoken.values()), sum(written.values())
    following = collections.defaultdict(list)
    for (first, second), count in pairs.items():
        if count >= 3 and first in keep and second in keep:
            weight = adapted(count, second, spoken, written, spoken_total, written_total)
            following[first].append((weight, second, count))
    with gzip.GzipFile(OUT / "pairs.tsv.gz", "wb", mtime=0) as raw:
        lines = ["# first\tsecond\twikipedia\n"]
        for first in sorted(following):
            # The most frequent pairs as counted, plus those most common in conversation.
            by_count = sorted(following[first], key=lambda c: (-c[2], c[1]))[:PAIR_KEEP]
            by_weight = sorted(following[first], key=lambda c: (-c[0], c[1]))[:PAIR_KEEP]
            kept = {c[1]: c[2] for c in by_count + by_weight}
            for second in sorted(kept, key=lambda w: (-kept[w], w)):
                lines.append(f"{first}\t{second}\t{kept[second]}\n")
        raw.write("".join(lines).encode("utf-8"))
    print(f"{len(rows)} syllables, {len(lines) - 1} pairs")


if __name__ == "__main__":
    main()
