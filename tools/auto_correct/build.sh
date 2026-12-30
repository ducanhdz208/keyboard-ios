#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Rebuilds the auto-correct data in the app's assets. See data/auto_correct/README.md.
# Usage: KEYBOARD_DATA=/folder/outside/the/repository tools/auto_correct/build.sh [--allow-mismatch]
# Only with --allow-mismatch it takes other versions of the sources than those in SOURCE.json.
# Needs Python 3 with numpy, about 20 GB of disk and 16 GB of memory.
set -euo pipefail
: "${KEYBOARD_DATA:?set it to a folder outside the repository}"
export KEYBOARD_DATA
tools="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$tools/../.." && pwd)"
letters="${OUT:-$root}/android/app/src/main/assets/letters"
mkdir -p "$KEYBOARD_DATA/downloads" "$KEYBOARD_DATA/work" "$letters"
python3 "$tools/sources.py" "$@"
run() { echo "== $*"; python3 "$tools/$1.py" "${@:2}"; }
run en_forms
run en_vocab
run en_ids
run vi_ids
run ngrams en
run ngrams vi
CONT=.5 run pack en 400000 600000
run pack vi 400000 600000
run rules2
run mistakes "$letters/en_mistakes.tsv"
run new_words "$letters/new_words.txt"
run latin_pipeline --build es fr de pt it
