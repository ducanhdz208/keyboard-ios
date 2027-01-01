#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Checks resource keys and format arguments in every app language, plus the Android locale and subtype lists."""
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

RES = Path(__file__).resolve().parents[1] / 'android/app/src/main/res'
LANGUAGES = ('en', 'vi', 'es', 'fr', 'de', 'pt', 'it')
TYPING = LANGUAGES + ('zh',)  # The app itself is not in Chinese.


def require(condition, message):
    if not condition:  # Not an assert, which python3 -O leaves out.
        sys.exit(message)


def texts(folder):
    path = RES / folder / 'strings.xml'
    require(path.is_file(), f'Missing {folder}/strings.xml')
    nodes = ET.parse(path).iter('string')
    found = [node for node in nodes if node.get('translatable') != 'false']
    twice = [name for name, times in Counter(node.get('name') for node in found).items() if times > 1]
    require(not twice, f'{folder} has these twice: {twice}')
    result = {node.get('name'): ''.join(node.itertext()).strip('" ') for node in found}
    empty = [name for name, text in result.items() if not text]
    require(not empty, f'{folder} has no text for these: {empty}')
    return result


def arguments(text):
    """What Java puts into a text, such as %1$s. Languages may order it differently."""
    return Counter(re.findall(r'%(?:\d+\$)?[\d.]*[a-zA-Z]', text))


def listed(file, tag, attribute):
    nodes = ET.parse(RES / 'xml' / file).iter(tag)
    return [node.get('{http://schemas.android.com/apk/res/android}' + attribute, '') for node in nodes]


base = texts('values')
for code in LANGUAGES[1:]:
    translated = texts(f'values-{code}')
    missing = base.keys() - translated.keys()
    extra = translated.keys() - base.keys()
    require(not (missing or extra), f'{code}: missing {sorted(missing)}, extra {sorted(extra)}')
    for name, text in base.items():
        require(arguments(text) == arguments(translated[name]), f'{name} has other arguments in {code}')
locales = listed('locales_config.xml', 'locale', 'name')
require(Counter(locales) == Counter(LANGUAGES), f'Android is told of these languages for the app: {locales}')
subtypes = listed('input_method.xml', 'subtype', 'languageTag')
require(tuple(tag.split('-')[0] for tag in subtypes) == TYPING,
        f'Android is told of these languages for the keyboard: {subtypes}')
print(f'Complete: {len(base)} translated strings in {len(LANGUAGES)} languages; '
      f'{len(subtypes)} Android input subtypes')
