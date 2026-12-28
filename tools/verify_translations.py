#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Checks that the app says the same in English and in Vietnamese: no text is missing, empty or there twice, each has
the same arguments in both, and Android is told of both languages, for the app and for the keyboard."""
import re
import sys
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

RES = Path(__file__).resolve().parents[1] / 'android/app/src/main/res'


def require(condition, message):
    if not condition:  # Not an assert, which python3 -O leaves out.
        sys.exit(message)


def texts(folder):
    nodes = ET.parse(RES / folder / 'strings.xml').iter('string')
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
for code in ['vi']:
    translated = texts(f'values-{code}')
    missing = base.keys() ^ translated.keys()
    require(not missing, f'Only one of the two languages has these: {sorted(missing)}')
    for name, text in base.items():
        require(arguments(text) == arguments(translated[name]), f'{name} has other arguments in {code}')
locales = set(listed('locales_config.xml', 'locale', 'name'))
require(locales == {'en', 'vi'}, f'Android is told of these languages for the app: {sorted(locales)}')
subtypes = listed('input_method.xml', 'subtype', 'languageTag')
require(len(subtypes) == 2 and {tag.split('-')[0] for tag in subtypes} == locales,
        f'Android is told of these languages for the keyboard: {subtypes}')
print(f'Complete: {len(base)} translated strings in English and Vietnamese; '
      f'{len(subtypes)} Android input subtypes')
