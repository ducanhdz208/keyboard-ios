#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Turn the downloaded swipes into arrays: 64 points of each path, and the letters of its word.

Usage: prepare.py FOLDER, which holds train.jsonl, dev.jsonl, test.jsonl and swipe5.jsonl (see
data/swipe/README.md) and gets the arrays. Swipes that do not pass near the keys of their word are left out.
"""
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import json
import os
import sys
import unicodedata

import numpy as np

T, MAXLEN = 64, 24
LAYOUTS = {"qwerty": ("qwertyuiop", "asdfghjkl", "zxcvbnm"), "qwertz": ("qwertzuiop", "asdfghjkl", "yxcvbnm")}


def keys_of(rows):
    pos = np.full((26, 2), -1, np.float32)
    for r, (row, left) in enumerate(zip(rows, (0.05, 0.1, 0.2))):
        for i, ch in enumerate(row):
            pos[ord(ch) - 97] = left + 0.1 * i, (r + 0.5) / 3
    return pos


KEYS = {k: keys_of(v) for k, v in LAYOUTS.items()}


def letters(word):
    s = unicodedata.normalize("NFD", word.lower().replace("ß", "ss").replace("ł", "l").replace("đ", "d").replace("œ", "oe").replace("æ", "ae"))
    out = []
    for c in s:
        if "a" <= c <= "z":
            out.append(c)
        elif c.isdigit() or (c.isalpha() and unicodedata.category(c) != "Mn"):
            return ""
    return "".join(out)


def fits(x, y, word, keys, aspect):
    """The word's keys must lie along the path in order; returns the worst miss in key widths."""
    k = keys[[ord(c) - 97 for c in word]]
    dx = (x[None] - k[:, :1]) * 10
    dy = (y[None] - k[:, 1:]) * 3 * aspect
    d = np.sqrt(dx * dx + dy * dy)
    best = d[0].copy()
    for i in range(1, len(d)):
        best = np.maximum(np.minimum.accumulate(best), d[i])
    first, last = d[0, 0], d[-1, -1]
    return float(best.min()), float(first), float(last)


def resample(t, x, y, aspect):
    """Points spaced evenly by time and by distance, half each, so that neither a pause nor a dash is lost."""
    way = np.concatenate([[0], np.cumsum(np.hypot(np.diff(x) * 10, np.diff(y) * 3 * aspect))])
    time = (t - t[0]) / (t[-1] - t[0])
    u = 0.5 * time + 0.5 * (way / way[-1] if way[-1] > 0 else time)
    g = np.linspace(0, 1, T)
    return tuple(np.interp(g, u, v).astype(np.float32) for v in (x, y, time))


def part(args):
    path, start, end, only = args
    X, Y, L, M, W = [], [], [], [], []
    bad = 0
    with open(path, "rb") as f:
        f.seek(start)
        if start:
            f.readline()
        while f.tell() < end or (start == 0 and f.tell() == 0):
            line = f.readline()
            if not line:
                break
            r = json.loads(line)
            layout, lang = r.get("layout", "qwerty"), r.get("language", "en")
            if layout not in KEYS or r.get("dual_finger", 0) or (only and (layout, lang) not in only):
                continue
            w = letters(r["word"])
            p = r["data"]
            if not w or len(w) > MAXLEN or len(p) < 4:
                bad += 1
                continue
            t = np.array([q["t"] for q in p], np.float64)
            x = np.array([q["x"] for q in p], np.float64)
            y = np.array([q["y"] for q in p], np.float64)
            keep = np.concatenate([[True], np.diff(t) > 0])
            t, x, y = t[keep], x[keep], y[keep]
            if len(t) < 4 or not 60 <= t[-1] - t[0] <= 9000 or len(w) < 2:
                bad += 1
                continue
            aspect = (r["canvas_height"] / 3) / (r["canvas_width"] / 10)
            xs, ys, ts = resample(t, x, y, aspect)
            worst, first, last = fits(xs, ys, w, KEYS[layout], aspect)
            if worst > 1.6 or first > 1.8 or last > 1.8:
                bad += 1
                continue
            X.append(np.stack([xs, ys, ts], -1))
            Y.append([ord(c) - 96 for c in w] + [0] * (MAXLEN - len(w)))
            L.append(len(w))
            M.append((aspect, t[-1] - t[0], worst, len(t)))
            W.append((r["word"], r.get("sentence", ""), r.get("word_idx", -1), layout, lang))
    return X, Y, L, M, W, bad


def run(folder, name, source, only=None, words=False, workers=9):
    path = folder / source
    size = os.path.getsize(path)
    n = max(1, min(400, size // (24 << 20)))
    edges = np.linspace(0, size, n + 1).astype(np.int64)
    jobs = [(path, int(a), int(b), only) for a, b in zip(edges, edges[1:])]
    out, bad = [], 0
    with ProcessPoolExecutor(workers) as ex:
        for X, Y, L, M, W, b in ex.map(part, jobs):
            bad += b
            if X:
                out.append((np.array(X, np.float32), np.array(Y, np.int8), np.array(L, np.int8), np.array(M, np.float32), W))
    np.savez(folder / f"{name}.npz", x=np.concatenate([o[0] for o in out]), y=np.concatenate([o[1] for o in out]),
             n=np.concatenate([o[2] for o in out]), m=np.concatenate([o[3] for o in out]))
    if words:
        with open(folder / f"{name}.tsv", "w", encoding="utf-8") as f:
            for o in out:
                for w in o[4]:
                    f.write("\t".join(str(v).replace("\t", " ").replace("\n", " ") for v in w) + "\n")
    print(name, sum(len(o[1]) for o in out), "kept", bad, "dropped", flush=True)


if __name__ == "__main__":
    data = Path(sys.argv[1])
    run(data, "train", "train.jsonl")
    run(data, "dev", "dev.jsonl", words=True)
    run(data, "test", "test.jsonl", words=True)
    # Other languages on the same keys show whether the model expects English everywhere.
    run(data, "other", "swipe5.jsonl", only={("qwerty", "de"), ("qwerty", "pl"), ("qwerty", "fr"), ("qwertz", "de")}, words=True)
