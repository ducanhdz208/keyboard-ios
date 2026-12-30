#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Builds assets/emoji/words.tsv: the words that offer an emoji in the suggestion strip.

They come from data/unicode/suggestions.tsv, which is written by hand. Added to them are
  - English plurals that the word list of the app knows,
  - countries, by their names in CLDR,
  - for the Vietnamese keyboard, spellings without marks where they hardly mean anything else, and the English words
    that are not a Vietnamese syllable without its marks: "bat" is mostly "bắt" there.
Run tools/build_emoji_catalog.py first. With --report it prints what it added and left out.
"""
import collections
import importlib.util
import json
import re
import sys
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "android/app/src/main/assets"
#: Android 13, the oldest that the app runs on, draws the emoji up to this version.
NEWEST = 14.0
#: As many words as EmojiWords.MOST.
MOST_WORDS = 4
#: How likely a syllable without its marks has to be meant as this word.
LIKELY = 0.6
#: Phrases that are something else at least as often without their marks, by the phrase table of the app: "con voi" is
#: mostly "còn với", and "ba noi" "bà nói".
UNCLEAR = set(re.split(r"\s*\|\s*", """há há | hí hí | hì hì | hề hề | cười xỉu | cưng quá | mê quá | chụt chụt | thơm má | ôm ôm
    | thanh thản | kinh quá | nổ não | đau não | chất quá | quá chất | đáng nghi | nghi quá | mắc cỡ | tấu hài | ngại ghê
    | thư tình | thất tình | tim cam | tim vàng | tim xanh lá | tim xanh | tim tím | tim đen | tim trắng | tim hồng
    | đôi môi | bắn tim | bái bai | hay lắm | dở tệ | cụng tay | chốt kèo | đau răng | ông nội | bà nội | nâng tạ | chó con
    | gấu túi | con hổ | con bò | con lợn | con khỉ | con cú | con công | con dơi | con voi | hà mã | lạc đà | con dê | con cua
    | con ong | con sâu | con gián | lá phong | cháy quá | mưa rồi | mưa giông | người tuyết | gió to | quả cam | quả dâu
    | quả dừa | quả lê | dưa lưới | cay quá | bánh mì gối | ăn lẩu | cơm nắm | ăn kem | đá lạnh | nước đá | thắng rồi | cờ vua
    | mô tô | la bàn | đi chùa | máy ảnh | cái kéo | thức dậy | đợi xíu | mắt kính | lá thư | phong bì | cắm điện | đôi vớ
    | người hàn | đi mà | nhớ em | nhớ anh | nhớ quá | nhớ lắm""".strip()))
#: The same for words that have no marks: whoever writes "cua" in a text without any mostly means "của".
DOUBTFUL = {"moa", "ma", "tai", "voi", "cua", "ong", "cam", "chanh", "nho", "cay", "canh", "dao", "bay", "thi", "vua",
            "son", "say"}
#: From this probability on, a syllable without its marks is more likely than an English word.
COMMON = 2e-5
#: So often, per billion words, an English word is too common to be a Vietnamese one without marks: "but" is no "bút".
ENGLISH = 10_000
#: Languages whose words and CLDR countries are included beyond the existing en/vi pipeline.
NEW_LANGUAGES = ("es", "fr", "de", "pt", "it")
#: Countries that are something else as well, mostly first names.
AMBIGUOUS = {"chad", "georgia", "guinea", "jersey", "jordan", "sark", "dominica", "st. lucia", "st. martin"}
AMBIGUOUS_BY_LANG = {
    "es": {"chile", "granada", "guadalupe", "mauricio", "san martín", "santa lucía"},
    "fr": {"dominique", "grenade", "la réunion", "maurice", "saint martin", "sainte lucie", "salvador"},
    "pt": {"granada", "guiné", "malta", "peru", "reunião", "santa lúcia"},
    "it": {"malta", "riunione", "santa lucia"},
}
#: Plurals that mean something else.
NO_PLURALS = {"goods"}
TONES = "🏻🏼🏽🏾🏿"

spec = importlib.util.spec_from_file_location("syllables", ROOT / "tools/extract_vietnamese_counts.py")
syllables = importlib.util.module_from_spec(spec)
spec.loader.exec_module(syllables)


def classic(words):
    """Tone marks where the keyboard puts them: "hòa", not "hoà"."""
    return re.sub(r"[^\W\d_]+", lambda word: syllables.normalize(word[0]) or word[0], words)


def fold(text):
    parts = unicodedata.normalize("NFD", text.replace("đ", "d"))
    return "".join(c for c in parts if not unicodedata.combining(c))


def probabilities():
    """How often each syllable is used, weighed as in VietnameseModel."""
    rows = [line.split("\t") for line in (ROOT / "data/vietnamese/syllables.tsv").read_text().splitlines()
            if line and line[0] != "#"]
    spoken, written = (sum(int(row[i]) for row in rows) for i in (1, 2))
    return {row[0]: 0.75 * int(row[1]) / spoken + 0.25 * int(row[2]) / written for row in rows}


def plural(word):
    if re.search(r"(s|x|z|ch|sh)$", word):
        return word + "es"
    return word[:-1] + "ies" if re.search(r"[^aeiou]y$", word) else word + "s"


def read():
    """The words of all languages as they are listed, each with its emoji, and the phrases that stay before it."""
    words = {language: {} for language in ("vi", "en", *NEW_LANGUAGES)}
    stay = collections.defaultdict(set)
    section = None
    for line in (ROOT / "data/unicode/suggestions.tsv").read_text(encoding="utf-8").splitlines():
        if not line or line[0] == "#":
            continue
        if line.startswith("[") and line.endswith("]"):
            section = line[1:-1]
            if section not in NEW_LANGUAGES:
                sys.exit(f"Unknown section in suggestions.tsv: {section}")
            continue
        if section is None:
            emoji, vietnamese, english = (line + "\t").split("\t")[:3]
            pairs = (("vi", vietnamese), ("en", english))
        else:
            emoji, cell = line.split("\t")[:2]
            pairs = ((section, cell),)
        for language, cell in pairs:
            for word in filter(None, (word.strip().lower() for word in cell.split("|"))):
                stays, word = word.endswith("+"), word.rstrip("+")
                word = classic(word) if language == "vi" else word
                if stays:
                    if " " not in word:
                        sys.exit(f"A single word goes: {word}")
                    stay[language].add(word)
                if len(word.split(" ")) > MOST_WORDS:
                    sys.exit(f"Too long: {word}")
                if word in words[language]:
                    sys.exit(f"{language} {word}: {words[language][word]} and {emoji}")
                words[language][word] = emoji
    return words, stay


def main():
    entries = json.loads((ASSETS / "emoji/catalog.json").read_text())["entries"]
    catalog = {entry["emoji"]: entry for entry in entries}
    words, stay = read()
    notes = collections.defaultdict(list)
    for language in words:
        for word, emoji in words[language].items():
            if emoji not in catalog:
                sys.exit(f"Not in the catalog as written: {emoji} {word}")
            if float(catalog[emoji]["version"]) > NEWEST:
                sys.exit(f"Too new: {emoji} {word}")

    for entry in entries:
        if entry["subgroup"] != "country-flag":
            continue
        names = {"en": entry["name"]}
        for language in ("vi", *NEW_LANGUAGES):
            names[language] = entry["kw"].get(language, "")
        for language, text in names.items():
            for name in text.lower().split(" | "):
                name = (
                    re.sub(r"^(flag|cờ|bandera|drapeau\u202f?|flagge|bandeira|bandiera): ", "", name)
                    if ": " in name
                    else None
                )
                if not name:
                    continue
                name = name.replace("-", " ")
                if language == "vi":
                    name = classic(name)
                # "Áo" is a shirt and "Đức" a first name: single syllables need the word for a country before them.
                single = language == "vi" and " " not in name and fold(name) != name
                ambiguous = name in AMBIGUOUS or name in AMBIGUOUS_BY_LANG.get(language, ())
                usable = re.fullmatch(r"[^\W\d_]+( [^\W\d_]+){0,3}", name) and not ambiguous and not single
                if usable:
                    words[language].setdefault(name, entry["emoji"])
                else:
                    notes["Left out, countries"].append(f"{language}:{name}")

    known = {}
    for line in (ASSETS / "letters/en_words.tsv").read_text().splitlines():
        if line[0] != "#":
            word, uses = line.split("\t")[:2]
            known[word] = int(uses)
    for word, emoji in list(words["en"].items()):
        flag = catalog[emoji]["subgroup"] == "country-flag"
        if len(word) > 2 and " " not in word and not flag and plural(word) in known and plural(word) not in NO_PLURALS:
            if words["en"].setdefault(plural(word), emoji) == emoji:
                notes["Added, plurals"].append(plural(word))

    probability = probabilities()
    readings = collections.Counter()
    for syllable, share in probability.items():
        readings[fold(syllable)] += share
    listed = dict(words["vi"])
    plain = collections.defaultdict(set)
    for word, emoji in listed.items():
        plain[fold(word)].add(emoji)
    for word, emoji in listed.items():
        bare = fold(word)
        if bare in words["vi"]:
            continue
        if " " in word:
            clear = word not in UNCLEAR
        else:
            clear = probability.get(word, 0) >= LIKELY * readings[bare] and known.get(bare, 0) < ENGLISH
        if clear and len(plain[bare]) == 1:
            words["vi"][bare] = emoji
            if word in stay["vi"]:
                stay["vi"].add(bare)
        notes[f"{'Added' if bare in words['vi'] else 'Left out'}, without marks"].append(word)
    for word, emoji in words["en"].items():
        if " " in word or readings[word] < COMMON:
            if words["vi"].setdefault(word, emoji) == emoji and word in stay["en"]:
                stay["vi"].add(word)
        elif word not in words["vi"]:
            notes["Left out, English on the Vietnamese keyboard"].append(word)

    if not (UNCLEAR <= set(listed) and DOUBTFUL <= set(listed)):
        sys.exit(str((UNCLEAR | DOUBTFUL) - set(listed)))
    out = ["# Built by tools/build_emoji_words.py: an emoji, with ~ if it has skin tones, and the words that offer it,",
           "# with + if they stay before it, and ? if they mostly mean something else in a text without marks."]
    for language in sorted(words):
        groups = collections.defaultdict(list)
        for word, emoji in words[language].items():
            groups[emoji].append(word)
        out.append(f"[{language}]")
        for emoji, group in groups.items():
            first = emoji.replace("\ufe0f", "", 1) if emoji[1:2] == "\ufe0f" else emoji
            toned = [first[0] + tone + first[1:] for tone in TONES]
            has = [tone in catalog and float(catalog[tone]["version"]) <= NEWEST for tone in toned]
            if not (all(has) or not any(has)):
                sys.exit(str(emoji))
            group = [word + ("+" if word in stay[language] else "?" if language == "vi" and word in DOUBTFUL else "")
                     for word in group]
            out.append(f"{emoji}{'~' if all(has) else ''}\t{'|'.join(group)}")
    asset = ASSETS / "emoji/words.tsv"
    asset.write_text("\n".join(out) + "\n")
    print(", ".join(f"{language}: {len(group)} words" for language, group in words.items()) + ",",
          asset.stat().st_size, "bytes")
    if "--report" in sys.argv:
        for why, group in notes.items():
            print(f"\n{why}: {', '.join(group)}")


if __name__ == "__main__":
    main()
