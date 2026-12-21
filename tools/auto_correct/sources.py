# SPDX-License-Identifier: GPL-3.0-only
"""Fetches the sources in data/auto_correct/SOURCE.json that are not there yet, checks them and unpacks the texts."""
import bz2, gzip, hashlib, json, os, shutil, urllib.request
from paths import DOWNLOADS, ROOT, WORK

for name, source in json.load(open(ROOT + 'data/auto_correct/SOURCE.json'))['inputs'].items():
    path = DOWNLOADS + source['path']
    if not os.path.exists(path):
        print('Fetching', source['url'], flush=True)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with urllib.request.urlopen(source['url']) as remote, open(path + '.part', 'wb') as out:
            shutil.copyfileobj(remote, out)
        os.replace(path + '.part', path)
    with open(path, 'rb') as file:
        if hashlib.file_digest(file, 'sha256').hexdigest() != source['sha256']:
            print(f'Warning: {name} is another version than the app was built from; the tables will differ')
    text = source.get('text')
    if text and not os.path.exists(WORK + text):
        opened = gzip.open(path, 'rb') if path.endswith('.gz') else bz2.open(path, 'rb')
        with opened as packed, open(WORK + text + '.part', 'wb') as out:
            if text.endswith('.jsonl'):
                shutil.copyfileobj(packed, out, 1 << 24)
            else:  # Tatoeba: number, language, sentence
                out.writelines(line.split(b'\t', 2)[2] for line in packed)
        os.replace(WORK + text + '.part', WORK + text)
