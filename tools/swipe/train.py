#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Train the swipe model on an Apple GPU, with the arrays of prepare.py in FOLDER.

First round, about an hour:    train.py FOLDER
Second round, a quarter of it: train.py FOLDER --name tuned --start main.pt --glued glued.npz --lr 4e-4 --epochs 5
In the second round a quarter of each batch are the Vietnamese and chat swipes of glue.py.
"""
import argparse
import copy
import math
from pathlib import Path
import time

import numpy as np
import torch
import torch.nn.functional as F

from model import Encoder, T_OUT
import prepare
from score import Lexicon, evaluate

a = argparse.ArgumentParser()
a.add_argument("folder", type=Path)
a.add_argument("--name", default="main"); a.add_argument("--n", type=int, default=0); a.add_argument("--epochs", type=float, default=20)
a.add_argument("--batch", type=int, default=1024); a.add_argument("--lr", type=float, default=2e-3); 
a.add_argument("--plain", type=float, default=0.5); a.add_argument("--evals", type=int, default=5); a.add_argument("--seed", type=int, default=1)
a.add_argument("--start", default=""); a.add_argument("--glued", default=""); a.add_argument("--share", type=float, default=0.25)
a = a.parse_args()
dev = "mps"; torch.manual_seed(a.seed); np.random.seed(a.seed)
d = np.load(a.folder / "train.npz"); X, Y, L = d["x"], d["y"], d["n"]
if a.n: X, Y, L = X[:a.n], Y[:a.n], L[:a.n]
X, Y, L = torch.tensor(X, device=dev), torch.tensor(Y, device=dev).long(), torch.tensor(L, device=dev).long()
N = len(X); steps = int(N * a.epochs / a.batch)
KEYS = torch.tensor(prepare.KEYS["qwerty"], device=dev)
arch = dict(early=((128, 1),), width=160, late=(1, 2, 4, 1, 2, 4))
net = Encoder(**arch).to(dev)
print(a.name, sum(p.numel() for p in net.parameters()), "params", N, "swipes", steps, "steps", flush=True)
if a.start:
    net.load_state_dict(torch.load(a.folder / a.start, map_location=dev, weights_only=True)["ema"])
if a.glued:
    g = np.load(a.folder / a.glued); GX, GY, GN = torch.tensor(g["x"], device=dev), torch.tensor(g["y"], device=dev).long(), torch.tensor(g["n"], device=dev).long()
ema = copy.deepcopy(net).eval()
decay = [p for n, p in net.named_parameters() if p.ndim > 1]; rest = [p for n, p in net.named_parameters() if p.ndim <= 1]
opt = torch.optim.AdamW([{"params": decay, "weight_decay": 1e-2}, {"params": rest, "weight_decay": 0}], a.lr, betas=(0.9, 0.99))
WORDS = Path(__file__).resolve().parents[2] / "android/app/src/main/assets/letters/en_words.tsv"
lex = Lexicon(WORDS, 60000, dev)
dv = np.load(a.folder / "dev.npz"); dw = [prepare.letters(l.split("\t")[0]) for l in open(a.folder / "dev.tsv", encoding="utf-8")]


def augment(p, y, n):
    """Half stays as swiped. The rest is mirrored, turned back in time and bent together with its keys, so that the
    net learns to read paths rather than English."""
    B = len(p); plain = (torch.rand(B, device=dev) < a.plain).float(); f = (1 - plain).bool()
    k = KEYS[None].expand(B, -1, -1).clone(); q = p.clone()
    # A little of what no two hands do alike, for all
    q[..., :2] += torch.randn(B, 1, 2, device=dev) * torch.tensor([0.004, 0.012], device=dev)
    fx, fy = (torch.rand(B, device=dev) < 0.5) & f, (torch.rand(B, device=dev) < 0.5) & f
    for i, g in ((0, fx), (1, fy)):
        q[..., i] = torch.where(g[:, None], 1 - q[..., i], q[..., i]); k[..., i] = torch.where(g[:, None], 1 - k[..., i], k[..., i])
    r = (torch.rand(B, device=dev) < 0.25) & f
    q = torch.where(r[:, None, None], torch.cat([q.flip(1)[..., :2], 1 - q.flip(1)[..., 2:]], -1), q)
    pos = torch.arange(y.shape[1], device=dev)[None]; back = (n[:, None] - 1 - pos).clamp_min(0)
    y = torch.where(r[:, None] & (pos < n[:, None]), y.gather(1, back), y)
    s = 1 - torch.rand(B, 1, 2, device=dev) * torch.tensor([0.15, 0.25], device=dev) * f[:, None, None]
    sh = (torch.rand(B, 1, device=dev) - 0.5) * 0.12 * f[:, None]
    mv = (torch.rand(B, 1, 2, device=dev) - 0.5) * (1 - s)
    for z in (q, k):
        c = (z[..., :2] - 0.5) * s; c = torch.stack([c[..., 0] + sh * c[..., 1], c[..., 1]], -1)
        z[..., :2] = c + 0.5 + mv
    return q, y, n, k, plain


def lr(i):
    w = min(1000, steps // 10)
    return a.lr * (i / w if i < w else 0.01 + 0.99 * 0.5 * (1 + math.cos(math.pi * (i - w) / max(1, steps - w))))


@torch.no_grad()
def report(i, loss, t0):
    e = ema.eval(); ids = np.random.default_rng(0).choice(len(dw), 1500, replace=False)
    r1, w1 = evaluate(e, dv["x"][ids], [dw[j] for j in ids], lex, KEYS, 1, dev)
    r0, w0 = evaluate(e, dv["x"][ids], [dw[j] for j in ids], lex, KEYS, 0, dev)
    print(f"step {i} epoch {i*a.batch/N:.2f} loss {loss:.3f} {time.time()-t0:.0f}s | en plain top1/3/4 {r1.round(2)} {w1} | en free {r0.round(2)} {w0}", flush=True)
    torch.save({"arch": arch, "ema": ema.state_dict(), "step": i}, a.folder / f"{a.name}.pt")


t0 = time.time(); run = 0.0; perm = torch.randperm(N, device=dev); at = 0
for i in range(1, steps + 1):
    if at + a.batch > N: perm = torch.randperm(N, device=dev); at = 0
    ids = perm[at:at + a.batch]; at += a.batch
    q, y, n, k, plain = augment(X[ids], Y[ids], L[ids])
    if a.glued:  # Upright, and marked as not English.
        m = int(a.share * a.batch); j = torch.randint(0, len(GX), (m,), device=dev); e = GX[j].clone()
        e[..., :2] += torch.randn(m, 1, 2, device=dev) * torch.tensor([0.004, 0.012], device=dev)
        q[:m], y[:m], n[:m], k[:m], plain[:m] = e, GY[j], GN[j], KEYS, 0
    for g in opt.param_groups: g["lr"] = lr(i)
    net.train(); lp = net(q, k, plain)
    loss = F.ctc_loss(lp.transpose(0, 1), y, torch.full((len(q),), T_OUT, device=dev), n, zero_infinity=True)
    opt.zero_grad(set_to_none=True); loss.backward(); torch.nn.utils.clip_grad_norm_(net.parameters(), 1.0); opt.step()
    with torch.no_grad():
        m = min(0.9995, (1 + i) / (20 + i))
        torch._foreach_lerp_(list(ema.parameters()), list(net.parameters()), 1 - m)
        for b, c in zip(ema.buffers(), net.buffers()): b.copy_(c)
    if i % 50 == 0: run = loss.item()
    if i % 500 == 0: print(f"  {i}/{steps} loss {run:.3f} {i*a.batch/(time.time()-t0):.0f}/s", flush=True)
    if i == steps or (a.evals and i % (steps // a.evals) == 0): report(i, run, t0)
