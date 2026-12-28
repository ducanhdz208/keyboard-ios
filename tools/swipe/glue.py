#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Glue pieces of real training swipes into swipes over other keys, for the second round of training.

Hardly any English word has two letters, and none is "dc" or "chaof". So for each key of a Vietnamese syllable
with its tone key, of a chat word, or of any two to four keys, this takes the way that a real finger took the
same turn elsewhere on the board. vietnamese_keys.tsv lists the keys and how often they are used; the app's
VietnameseSwipes.ways and Teencode made it.

Usage: glue.py FOLDER, which holds train.npz and the model of the first round, main.pt; writes glued.npz.
"""
from collections import defaultdict
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
import pickle
import sys

import numpy as np

import prepare

K = prepare.KEYS["qwerty"]
SWIPES = 400000
STEP = np.array([20, 3])


def vec(a, b):
    return tuple(np.round((K[b] - K[a]) * STEP).astype(int).tolist())


def align(R, Y, N):
    """The moment each key was meant, by the best path, for many swipes at once."""
    B, T, _ = R.shape; S = 2 * Y.shape[1] + 1
    lab = np.zeros((B, S), int); lab[:, 1::2] = Y; rows = np.arange(B)[:, None]
    skip = np.zeros((B, S), bool); skip[:, 3::2] = lab[:, 3::2] != lab[:, 1:-2:2]
    a = np.full((B, S), -1e9); a[:, 0] = R[:, 0, 0]; a[:, 1] = R[np.arange(B), 0, lab[:, 1]]; back = np.zeros((B, T, S), np.int8)
    for t in range(1, T):
        one = np.concatenate([np.full((B, 1), -1e9), a[:, :-1]], 1); two = np.where(skip, np.concatenate([np.full((B, 2), -1e9), a[:, :-2]], 1), -1e9)
        c = np.stack([a, one, two]); back[:, t] = c.argmax(0); a = c.max(0) + R[rows, t, lab]
    e = 2 * N; s = np.where(a[np.arange(B), e] > a[np.arange(B), e - 1], e, e - 1); score = np.maximum(a[np.arange(B), e], a[np.arange(B), e - 1])
    at = np.zeros((B, Y.shape[1])); cnt = np.zeros_like(at); r = np.arange(B)
    for t in range(T - 1, -1, -1):
        odd = s % 2 == 1; np.add.at(at, (r[odd], s[odd] // 2), t); np.add.at(cnt, (r[odd], s[odd] // 2), 1); s = s - back[r, t, s]
    return np.where(cnt > 0, at / np.maximum(cnt, 1) * 2 + 0.5, -1).round().astype(int), score


def bank(folder):
    import torch
    from model import Encoder
    c = torch.load(folder / "main.pt", map_location="cpu", weights_only=True); net = Encoder(**c["arch"]); net.load_state_dict(c["ema"]); net.eval().to("mps")
    d = np.load(folder / "train.npz"); m = d["m"]; ok = np.nonzero((m[:, 1] > 250) & (m[:, 1] < 2500) & (m[:, 2] < 1.2))[0]
    ids = np.sort(np.random.default_rng(1).choice(ok, 70000, replace=False)); X, Y, N, M = d["x"][ids], d["y"][ids].astype(int), d["n"][ids].astype(int), m[ids]
    k = torch.tensor(K, device="mps"); R = []
    with torch.no_grad():
        for i in range(0, len(X), 500): b = torch.tensor(X[i:i+500], device="mps"); R.append(net(b, k[None].expand(len(b), -1, -1), torch.ones(len(b), device="mps")).cpu().numpy())
    at, score = align(np.concatenate(R), Y, N); units = defaultdict(list)
    for x, y, n, mm, a, s in zip(X, Y, N, M, at, score):
        a = a[:n]
        if s < -2.5 * n or (a < 0).any() or (np.diff(a) <= 0).any(): continue
        w = y[:n] - 1; way = np.hypot(np.diff(x[:, 0]) * 10, np.diff(x[:, 1]) * 4.2).sum(); tempo = mm[1] / max(way, .5)
        for i in range(n):
            lo = 0 if i == 0 else (a[i-1] + a[i]) // 2; hi = 63 if i == n - 1 else (a[i] + a[i+1]) // 2
            if hi - lo < 1: continue
            p = x[lo:hi+1].copy(); p[:, :2] -= K[w[i]]; p[:, 2] = (p[:, 2] - p[0, 2]) * mm[1]
            units[vec(w[i-1], w[i]) if i else None, vec(w[i], w[i+1]) if i < n - 1 else None].append((p, a[i] - lo, tempo))
    g = np.random.default_rng(2)
    for q in units:
        if len(units[q]) > 150: units[q] = [units[q][i] for i in g.choice(len(units[q]), 150, replace=False)]
        units[q].sort(key=lambda u: u[2])
    pickle.dump(dict(units), open(folder / "bank.pkl", "wb")); print(len(units), "kinds of turns", sum(map(len, units.values())), "pieces")


units, kinds, near = None, None, {}


def pieces(q):
    if q in near: return near[q]
    if q in units and len(units[q]) >= 4: r = units[q]
    else:
        def far(o): return sum(1e4 if (a is None) != (b is None) else 0 if a is None else np.hypot(a[0] - b[0], 6 * (a[1] - b[1])) for a, b in zip(q, o))
        r = sorted([u for o in sorted(kinds, key=far)[:4] for u in units[o]], key=lambda u: u[2])
    near[q] = r, np.array([u[2] for u in r]); return near[q]


def swipe(keys, rng):
    w = [ord(c) - 97 for c in keys]; n = len(w); tempo = float(np.exp(rng.normal(np.log(100), .5))); parts = []
    for i, k in enumerate(w):
        q = (vec(w[i-1], k) if i else None, vec(k, w[i+1]) if i < n - 1 else None); r = pieces(q); u, ts = r if isinstance(r, tuple) else (r, None)
        j = int(np.searchsorted(ts, tempo)); lo = max(0, j - 12); p, a, t0 = u[int(rng.integers(lo, min(len(u), max(lo + 6, j + 12))))]
        p = p.copy(); p[:, :2] += K[k]; p[:, 2] *= tempo / t0; parts.append((p, a))
    for (p, a), (q, b) in zip(parts, parts[1:]):
        j = (p[-1, :2] + q[0, :2]) / 2; e, s = j - p[-1, :2], j - q[0, :2]
        if len(p) - 1 > a: p[a:, :2] += np.linspace(0, 1, len(p) - a)[:, None] * e
        if b > 0: q[:b+1, :2] += np.linspace(1, 0, b + 1)[:, None] * s
    pts, t = [], 0.
    for p, _ in parts: p[:, 2] += t; t = p[-1, 2] + 8; pts.append(p)
    p = np.concatenate(pts); ts = np.maximum.accumulate(p[:, 2]) + np.arange(len(p)) * 1e-3
    return np.stack(prepare.resample(ts, p[:, 0], p[:, 1], 1.5), -1)


def some(args):
    global units, kinds
    folder, seed, words, share, n = args; rng = np.random.default_rng(seed)
    if units is None: units = pickle.load(open(folder / "bank.pkl", "rb")); kinds = list(units)
    X, Y, N = [], [], []
    while len(X) < n:
        if rng.random() < .25:
            k = "".join(chr(97 + v) for v in rng.integers(0, 26, int(rng.choice([2, 3, 4], p=[.5, .3, .2]))))
            if any(a == b for a, b in zip(k, k[1:])): continue
        else: k = words[int(rng.choice(len(words), p=share))]
        try: x = swipe(k, rng)
        except (ValueError, IndexError): continue
        if not np.isfinite(x).all(): continue
        X.append(x); Y.append([ord(c) - 96 for c in k] + [0] * (24 - len(k))); N.append(len(k))
    return np.array(X, np.float32), np.array(Y, np.int8), np.array(N, np.int8)


if __name__ == "__main__":
    data = Path(sys.argv[1])
    bank(data)
    rows = [line.split("\t") for line in open(Path(__file__).parent / "vietnamese_keys.tsv", encoding="utf-8") if line[0] != "#"]
    words = [row[0] for row in rows]
    often = np.array([float(row[1]) for row in rows]) ** .5  # the rare ones need practice too
    with ProcessPoolExecutor(8) as pool:
        out = list(pool.map(some, [(data, 100 + i, words, often / often.sum(), SWIPES // 64) for i in range(64)]))
    np.savez(data / "glued.npz", **{name: np.concatenate([o[i] for o in out]) for i, name in enumerate("xyn")})
    print(sum(len(o[0]) for o in out), "swipes")
