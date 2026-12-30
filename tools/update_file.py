#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Prints update.json for a release: what Updates.java reads to find the newest version.

It holds the same fields as GitHub's API, which answers one internet address only 60 times an hour. People on
one mobile network or VPN share that; a file of the release has no such limit.
Usage: tools/update_file.py <version> <apk> [tag of the release that has the APK, if it is not that of the version]
"""
from pathlib import Path
import hashlib
import json
import subprocess
import sys

version, apk = sys.argv[1], Path(sys.argv[2])
release = sys.argv[3] if len(sys.argv) > 3 else f'v{version}'
name = f'Keyboard-iOS-{version}.apk'
if apk.name != name:
    sys.exit(f'{apk.name} is not {name}')
data = apk.read_bytes()
print(json.dumps({
    'tag_name': f'v{version}',
    'body': subprocess.run([sys.executable, str(Path(__file__).with_name('whats_new.py'))],
                           check=True, capture_output=True, text=True).stdout,
    'assets': [{
        'name': name,
        'browser_download_url': f'https://github.com/ducanhdz208/keyboard-ios/releases/download/{release}/{name}',
        'digest': 'sha256:' + hashlib.sha256(data).hexdigest(),
        'size': len(data),
    }],
}, ensure_ascii=False, indent=1))
