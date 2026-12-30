# SPDX-License-Identifier: GPL-3.0-only
"""Fetches the sources in data/auto_correct/SOURCE.json that are not there yet, checks them and unpacks the texts.

Stops at a file that is not the one named there: whoever could change it would change what the keyboard writes.
With --allow-mismatch it goes on, for a newer version that somebody has looked at.
"""
import argparse
import bz2
import gzip
import hashlib
import json
import os
import shutil
import ssl
import sys
import urllib.request
from paths import DOWNLOADS, ROOT, WORK


def _ssl_context():
    if not ssl.get_default_verify_paths().cafile and os.path.exists('/etc/ssl/cert.pem'):
        return ssl.create_default_context(cafile='/etc/ssl/cert.pem')
    return None


def fetch_sources(only=None, allow_mismatch=False):
    """Fetch, verify SHA-256 (unless allow_mismatch), and unpack requested entries from SOURCE.json."""
    with open(ROOT + 'data/auto_correct/SOURCE.json', encoding='utf-8') as file:
        inputs = json.load(file)['inputs']
    names = list(inputs.keys()) if only is None else list(only)
    os.makedirs(DOWNLOADS, exist_ok=True)
    os.makedirs(WORK, exist_ok=True)
    ctx = _ssl_context()
    for name in names:
        if name not in inputs:
            sys.exit(f'Unknown input in SOURCE.json: {name}')
        source = inputs[name]
        path = DOWNLOADS + source['path']
        if not os.path.exists(path):
            print('Fetching', source['url'], flush=True)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            req = urllib.request.Request(source['url'], headers={'User-Agent': 'Keyboard-iOS-corpus-builder/1.0'})
            with urllib.request.urlopen(req, context=ctx) as remote, open(path + '.part', 'wb') as out:
                shutil.copyfileobj(remote, out)
            os.replace(path + '.part', path)
        with open(path, 'rb') as file:
            digest = hashlib.file_digest(file, 'sha256').hexdigest()
        size = os.path.getsize(path)
        expected_bytes = source.get('bytes')
        if digest != source['sha256'] or (expected_bytes is not None and size != expected_bytes):
            other = f'{name} is another version than the app was built from (got {size} bytes, {digest})'
            if not allow_mismatch:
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


def main():
    parser = argparse.ArgumentParser(description='Fetches and checks the sources of the auto-correct data.')
    parser.add_argument('--allow-mismatch', action='store_true', help='also take files other than those in SOURCE.json')
    parser.add_argument('--only', nargs='+', help='only process these named input entries from SOURCE.json')
    args = parser.parse_args()
    fetch_sources(only=args.only, allow_mismatch=args.allow_mismatch)


if __name__ == '__main__':
    main()
