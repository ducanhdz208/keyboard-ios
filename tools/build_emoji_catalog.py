#!/usr/bin/env python3
"""Builds the emoji catalog of the app: every emoji in the order of Unicode, with keywords for all 7 languages.

Reads nothing but data/unicode/, so the same data always gives the same file. Another place to write it to may be
given, to compare the two.
"""
import importlib.util
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'data/unicode'
CATALOG = ROOT / 'android/app/src/main/assets/emoji/catalog.json'
LANGUAGES = ['en', 'vi', 'es', 'fr', 'de', 'pt', 'it']
# The categories of the panel, where 0 is for the recent ones. Unicode has two groups for what is one there.
CATEGORIES = {
    'Smileys & Emotion': 1,
    'People & Body': 1,
    'Animals & Nature': 2,
    'Food & Drink': 3,
    'Activities': 4,
    'Travel & Places': 5,
    'Objects': 6,
    'Symbols': 7,
    'Flags': 8,
    # Skin tones and hair on their own.
    'Component': 9,
}
EMOJI = re.compile(r'[0-9A-F ]+; (?:fully-qualified|component) +# (?P<emoji>\S+) E(?P<version>[\d.]+) (?P<name>.+)')

spec = importlib.util.spec_from_file_location('syllables', ROOT / 'tools/extract_vietnamese_counts.py')
syllables = importlib.util.module_from_spec(spec)
spec.loader.exec_module(syllables)


def bare(emoji):
    """CLDR leaves out the mark that asks for a colored picture."""
    return emoji.replace('\ufe0f', '')


def telex(words):
    # Tone marks go where the keyboard puts them: CLDR has both 'hoà' and 'hòa'.
    return re.sub(r'[^\W\d_]+', lambda word: syllables.normalize(word[0]) or word[0], words)


def phrases(words):
    # Searched by whole words, so 'cười' stays next to 'mặt cười'.
    return ' | '.join(dict.fromkeys(w.strip().lower() for w in words if w.strip()))


def telling(name, words):
    """The words that a search would miss without them: not those in the name or inside a longer word."""
    name, said = name.lower(), {word.lower() for word in words}
    return [
        word for word in words
        if word.lower() not in name and not any(word.lower() in other for other in said - {word.lower()})
    ]


def annotations(language):
    """What CLDR has for each emoji of a language: its keywords, and its name."""
    keywords, names = {}, {}
    for file in (f'{language}.xml', f'{language}-derived.xml'):
        for node in ET.parse(DATA / file).iter('annotation'):
            emoji, text = bare(node.get('cp')), node.text or ''
            if node.get('type') == 'tts':
                names[emoji] = text
            keywords.setdefault(emoji, []).extend(text.split(' | '))
    return keywords, names


def everyday():
    """Vietnamese words of our own, which come before those of CLDR."""
    words = {}
    for line in (DATA / 'vi-more.tsv').read_text(encoding='utf-8').splitlines():
        if line and not line.startswith('#'):
            emoji, own = line.split('\t')
            words[bare(emoji)] = own.split(' | ')
    return words


def build():
    english, _ = annotations('en')
    vietnamese, vietnamese_names = annotations('vi')
    others = {lang: annotations(lang) for lang in LANGUAGES if lang not in ('en', 'vi')}
    own = everyday()
    version, group, subgroup, entries = None, None, None, []
    for line in (DATA / 'emoji-test.txt').read_text(encoding='utf-8').splitlines():
        if line.startswith('# Version: '):
            version = line.split(': ')[1].strip()
        elif line.startswith('# group: '):
            group = line.split(': ', 1)[1].strip()
        elif line.startswith('# subgroup: '):
            subgroup = line.split(': ', 1)[1].strip()
        elif found := EMOJI.fullmatch(line):
            emoji, name = found['emoji'], found['name']
            key, keywords = bare(emoji), {}
            extra = phrases(telling(name, english.get(key, [])))
            if extra:
                keywords['en'] = extra
            if key in vietnamese_names:
                said = own.pop(key, []) + [vietnamese_names[key]] + vietnamese[key]
                keywords['vi'] = phrases(telex(word) for word in said)
            for lang, (kw_lang, names_lang) in others.items():
                said = ([names_lang[key]] if key in names_lang else []) + kw_lang.get(key, [])
                if text := phrases(said):
                    keywords[lang] = text
            entries.append({
                'emoji': emoji,
                'name': name,
                'kw': keywords,
                'group': CATEGORIES[group],
                'subgroup': subgroup,
                'version': found['version'],
            })
    if own:
        sys.exit(f'Unknown emoji in vi-more.tsv: {own}')
    return {'version': version, 'languages': LANGUAGES, 'entries': entries}


if __name__ == '__main__':
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else CATALOG
    target.write_text(json.dumps(build(), ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
