# SPDX-License-Identifier: GPL-3.0-only
"""Fetches the sources in data/auto_correct/SOURCE.json that are not there yet, checks them and unpacks the texts.

Stops at a file that is not the one named there: whoever could change it would change what the keyboard writes.
With --allow-mismatch it goes on, for a newer version that somebody has looked at.
"""
import argparse, bz2, gzip, hashlib, json, os, shutil, sys, urllib.request
from paths import DOWNLOADS, ROOT, WORK

parser = argparse.ArgumentParser(description='Fetches and checks the sources of the auto-correct data.')
parser.add_argument('--allow-mismatch', action='store_true', help='also take files other than those in SOURCE.json')
allowed = parser.parse_args().allow_mismatch

for name, source in json.load(open(ROOT + 'data/auto_correct/SOURCE.json'))['inputs'].items():
    path = DOWNLOADS + source['path']
    if not os.path.exists(path):
        print('Fetching', source['url'], flush=True)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with urllib.request.urlopen(source['url']) as remote, open(path + '.part', 'wb') as out:
            shutil.copyfileobj(remote, out)
        os.replace(path + '.part', path)
    with open(path, 'rb') as file:
        digest = hashlib.file_digest(file, 'sha256').hexdigest()
    if digest != source['sha256']:
        other = f'{name} is another version than the app was built from'
        if not allowed:
            sys.exit(f'{other}: {path}\nDelete it to fetch it again. If its publisher has a newer one, look at that '
                     'and put its SHA-256 into SOURCE.json, or pass --allow-mismatch.')
        print(f'Warning: {other}; the tables will differ')
    text = source.get('text')
    if not text:
        continue
    # Beside a text stands which file it came from, as the one of a trial must not be taken for the right one later.
    origin = WORK + text + '.sha256'
    if not (os.path.exists(WORK + text) and os.path.exists(origin) and open(origin).read() == digest):
        if os.path.exists(origin):
            os.remove(origin)
        opened = gzip.open(path, 'rb') if path.endswith('.gz') else bz2.open(path, 'rb')
        with opened as packed, open(WORK + text + '.part', 'wb') as out:
            if text.endswith('.jsonl'):
                shutil.copyfileobj(packed, out, 1 << 24)
            else:  # Tatoeba: number, language, sentence
                out.writelines(line.split(b'\t', 2)[2] for line in packed)
        os.replace(WORK + text + '.part', WORK + text)
        with open(origin, 'w') as out:
            out.write(digest)
