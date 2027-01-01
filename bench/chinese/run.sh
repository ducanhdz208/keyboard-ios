#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
# Types Chinese clauses into the engine on a computer and scores the answers.
# Usage: bench/chinese/run.sh <file with "text<tab>keys"> [words]   (ASSETS and OUT may point elsewhere)
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
source="$root/android/app/src/main/java/hu/keyboard/proof"
out="${OUT:-$(mktemp -d)}"; mkdir -p "$out/classes"
java="${JAVA_HOME:+$JAVA_HOME/bin/}"
"${java}javac" -d "$out/classes" "$source/typing/Phrases.java" "$source"/chinese/Pinyin{Words,Decoder,Memory}.java "$root/bench/chinese/Sentences.java"
"${java}java" -Xmx192m ${TUNE:-} -cp "$out/classes" Sentences "${ASSETS:-$root/android/app/src/main/assets}" "$@" > "$out/answers.tsv"
python3 -I "$root/bench/chinese/score.py" "$out/answers.tsv"
