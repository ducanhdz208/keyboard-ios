#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Scores a model as a keyboard would use it: every word of the list against each swipe, no words before."""
import numpy as np
import torch


class Lexicon:
    def __init__(self, path, top, dev):
        used = {}
        for line in open(path, encoding="utf-8"):
            if not line.startswith("#"):
                keys, uses = line.rstrip("\n").split("\t")[:2]
                used[keys] = used.get(keys, 0) + int(uses)
        words = sorted((w for w in used if 2 <= len(w) <= 24), key=lambda w: -used[w])[:top]
        self.words = words
        self.index = {w: i for i, w in enumerate(words)}
        uses = np.array([used[w] for w in words], np.float64)
        self.logp = torch.tensor(np.log(uses / uses.sum()), dtype=torch.float32, device=dev)
        n = np.array([len(w) for w in words])
        self.groups = []
        for lo, hi in ((2, 4), (5, 6), (7, 8), (9, 11), (12, 24)):
            ids = np.nonzero((n >= lo) & (n <= hi))[0]
            m = n[ids].max()
            lab = np.zeros((len(ids), 2 * m + 1), np.int64)
            for r, i in enumerate(ids):
                for c, ch in enumerate(words[i]):
                    lab[r, 2 * c + 1] = ord(ch) - 96
            skip = np.zeros_like(lab, bool)
            skip[:, 3::2] = lab[:, 3::2] != lab[:, 1:-2:2]
            self.groups.append((torch.tensor(ids, device=dev), torch.tensor(lab, device=dev), torch.tensor(skip, device=dev).float(), torch.tensor(n[ids], device=dev)))
        self.n = torch.tensor(n, device=dev, dtype=torch.float32)

    @torch.no_grad()
    def ctc(self, logp):
        """logp (B, T, 27) -> (B, V) log-likelihood of every word."""
        B, T, K = logp.shape
        out = torch.empty(B, len(self.words), device=logp.device)
        for ids, lab, skip, n in self.groups:
            p = logp.exp()
            a = torch.zeros(B, *lab.shape, device=logp.device)
            a[..., 0] = p[:, 0, 0:1]
            a[..., 1] = p[:, 0][:, lab[:, 1]]
            total = torch.zeros(B, 1, device=logp.device)
            for t in range(1, T):
                e = p[:, t][:, lab]
                b = a.clone()
                b[..., 1:] += a[..., :-1]
                b[..., 2:] += a[..., :-2] * skip[None, :, 2:]
                a = b * e
                m = a.amax((1, 2), keepdim=True).clamp_min(1e-30)
                a = a / m
                total += m[..., 0].log()
            end = (2 * n)[None, :, None].expand(B, -1, 1)
            last = a.gather(2, end)[..., 0] + a.gather(2, end - 1)[..., 0]
            out[:, ids] = last.clamp_min(1e-38).log() + total
        return out


def evaluate(net, data, words, lex, keys, plain, dev, weights=((0.5, 0.5), (0.7, 0.8), (0.7, 1.2), (0.9, 1.0), (0.9, 1.5)), batch=48):
    """Best top-1 and top-3 share over some weights of the word's frequency and length; words not in the list are left out."""
    ok = [i for i, w in enumerate(words) if w in lex.index]
    hits = np.zeros((len(weights), 3))
    for s in range(0, len(ok), batch):
        ids = ok[s:s + batch]
        p = torch.tensor(data[ids], device=dev)
        with torch.no_grad():
            c = lex.ctc(net(p, keys[None].expand(len(ids), -1, -1), torch.full((len(ids),), float(plain), device=dev)))
        want = torch.tensor([lex.index[words[i]] for i in ids], device=dev)
        for k, (lm, le) in enumerate(weights):
            top = (c + lm * lex.logp + le * lex.n).topk(4, 1).indices
            hit = top == want[:, None]
            hits[k] += [hit[:, :1].any(1).sum().item(), hit[:, :3].any(1).sum().item(), hit.any(1).sum().item()]
    hits = 100 * hits / len(ok)
    b = hits[:, 0].argmax()
    return hits[b], weights[b]
