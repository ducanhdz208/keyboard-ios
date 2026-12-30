#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Prints the short news of this version from the app's texts, a part for each language as Updates.java reads them."""
from pathlib import Path
import xml.etree.ElementTree as ET
res = Path(__file__).resolve().parents[1] / 'android/app/src/main/res'
parts = []
for heading, folder in (
    ('Tiếng Việt', 'values-vi'), ('English', 'values'), ('Español', 'values-es'),
    ('Français', 'values-fr'), ('Deutsch', 'values-de'), ('Português', 'values-pt'), ('Italiano', 'values-it'),
):
    strings = {v.attrib['name']: v.text for v in ET.parse(res / folder / 'strings.xml').getroot().findall('string')}
    news = strings['whats_new'].strip('"').replace('\\n', '\n').replace("\\'", "'").replace('\\"', '"')
    parts.append(f'## {heading}\n\n' + news.replace('• ', '- '))
print('\n\n'.join(parts))
