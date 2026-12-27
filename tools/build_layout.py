#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Works out where every key lies and writes it to geometry.json, from which KeyboardProofView draws the keyboard.

All numbers are pixels of a screen that is 1179 wide; the app scales them. Letters and signs stand in ten columns. A
row says how many columns it leaves empty at both ends, and its keys share the rest evenly, so no key is placed by hand.
"""
import json
from pathlib import Path

GEOMETRY = Path(__file__).resolve().parents[1] / 'android/app/src/main/assets/geometry.json'
WIDTH = 1179
EDGE, GAP = 18, 16  # At both sides of the keyboard, and between two keys.
TOP, STEP, HEIGHT = 1728, 162, 132  # Where the first row begins, from one row to the next, and a key itself.
COLUMN = (WIDTH - 2 * EDGE + GAP) / 10
SHIFT = 134  # How wide Shift is, and Delete at the other end.
CORNER = 266  # How wide Return is, and what stands at the other end.
# The optional number row has square keys as wide as the letter keys, with the usual row gap.
SQUARE = COLUMN - GAP
NUMBER_STEP = round(SQUARE + STEP - HEIGHT)


def key(label, left, right, top, height=HEIGHT):
    whole = [round(edge, 3) for edge in (left, top, right, top + height)]
    return {'label': label, 'rect': [int(edge) if edge == int(edge) else edge for edge in whole]}


def share(labels, left, right, top, height=HEIGHT, gap=GAP):
    """Keys of the same width that fill the space from left to right."""
    step = (right - left + gap) / len(labels)
    return [key(label, left + n * step, left + (n + 1) * step - gap, top, height) for n, label in enumerate(labels)]


def page(*rows, shift, other):
    """Three rows, each with the columns it leaves empty, and the bottom row, which leads to the other page."""
    keys = []
    for n, (labels, empty) in enumerate(rows):
        keys += share(labels, EDGE + empty * COLUMN, WIDTH - EDGE - empty * COLUMN, TOP + n * STEP)
    third, bottom, end = TOP + 2 * STEP, TOP + 3 * STEP, WIDTH - EDGE
    keys += [key(shift, EDGE, EDGE + SHIFT, third), key('delete', end - SHIFT, end, third)]
    # As on iOS with more than one keyboard: the page key and the emoji key share the left slot.
    # Without the emoji key the renderer widens the page key over both.
    keys += share([other, 'emoji'], EDGE, EDGE + CORNER, bottom)
    return keys + [
        key('space', EDGE + CORNER + GAP, end - CORNER - GAP, bottom),
        key('return', end - CORNER, end, bottom),
    ]


def numpad():
    """Three wide columns with room between them, and rows that are higher than those of the letters."""
    edge, gap, step, height = 36, 21, 182, 160
    rows = ['123', '456', '789', ['.', '0', 'delete']]
    return [k for n, row in enumerate(rows) for k in share(row, edge, WIDTH - edge, TOP + n * step, height, gap)]


signs = ('.,?!’', 1.5)
data = {
    'schemaVersion': 2,
    'generator': 'tools/build_layout.py',
    'sourceWidth': WIDTH,
    'sourceHeight': 2556,
    'panelTop': 1650,
    'rowStep': STEP,
    'numberRowStep': NUMBER_STEP,
    # Optional digits above the letters in square keys; the board grows by numberRowStep.
    'numberRow': share('1234567890', EDGE, WIDTH - EDGE, TOP - NUMBER_STEP, SQUARE),
    'states': {
        # Each language puts its own letters on these keys; see Languages.
        'letters': page(('QWERTZUIOP', 0), ('ASDFGHJKL', 0.5), ('YXCVBNM', 1.5), shift='shift', other='123'),
        'numbers': page(('1234567890', 0), ('-/:;()€&@”', 0), signs, shift='#+=', other='ABC'),
        'symbols': page(('[]{}#%^*+=', 0), ('_\\|~<>$£¥•', 0), signs, shift='123', other='ABC'),
        'numpad': numpad(),
    },
}
# One key to a line, so that Git shows which ones moved.
text = json.dumps(data, ensure_ascii=False, separators=(',', ':')).replace('{"label"', '\n{"label"')
GEOMETRY.write_text(text + '\n', encoding='utf-8')
print(f"Generated {sum(map(len, data['states'].values())) + len(data['numberRow'])} keys from row rules.")
