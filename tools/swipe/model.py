#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""The swipe model: a small temporal convolution net that says for each moment of a swipe which key is meant.

swipe_net.h in the engine module runs the same net on the phone. The net never sees the keyboard: it
describes the meant place as a sum of waves, and only then are the keys looked up in it. Mirrored and
bent copies of the swipes keep it from learning English instead of paths.
"""
import math

import torch
import torch.nn as nn
import torch.nn.functional as F

T_IN, T_OUT, N_FREQ = 64, 32, 8
INPUTS = 10 + 14 + 1


def basis(keys):
    """keys (B, K, 2) in 0..1 -> cosine basis (B, K, 64)."""
    n = torch.arange(N_FREQ, device=keys.device, dtype=keys.dtype)
    cx, cy = torch.cos(math.pi * keys[..., 0:1] * n), torch.cos(math.pi * keys[..., 1:2] * n)
    return (cx.unsqueeze(-1) * cy.unsqueeze(-2)).flatten(-2)


# Savitzky-Golay over 7 points, a parabola: the smoothed value, the first and the second derivative.
SG = torch.tensor([[-2, 3, 6, 7, 6, 3, -2], [-3, -2, -1, 0, 1, 2, 3], [5, 0, -3, -4, -3, 0, 5]], dtype=torch.float32) / torch.tensor([[21.0], [28.0], [42.0]])


def features(p, plain):
    """p (B, 64, 3): x, y and time, all 0..1. plain (B): 1 for English on the usual layout."""
    q = torch.cat([p[:, :1].expand(-1, 3, -1), p, p[:, -1:].expand(-1, 3, -1)], 1)
    w = q.unfold(1, 7, 1)  # B 64 3 7
    sg = SG.to(p.device)
    s, d, a = (w * sg[0]).sum(-1), (w * sg[1]).sum(-1), (w * sg[2]).sum(-1)
    x, y, vx, vy, ax, ay = s[..., 0], s[..., 1], d[..., 0] * 30, d[..., 1] * 10, a[..., 0] * 100, a[..., 1] * 35
    v2 = vx * vx + vy * vy
    speed = torch.sqrt(v2 + 1e-6)
    turn = ((vx * ay - vy * ax) / (v2 + 0.02)).clamp(-3, 3)
    dt = d[..., 2] * 40
    near = [x * 2 - 1, y * 2 - 1, vx, vy, ax.clamp(-4, 4), ay.clamp(-4, 4), speed, turn, dt, torch.log(dt.clamp_min(0) + 0.05)]
    for u in range(1, 8):
        near.append(torch.cos(math.pi * u * x))
    for u in range(1, 8):
        near.append(torch.cos(math.pi * u * y))
    near.append(plain[:, None].expand_as(x))
    return torch.stack(near, -1)


class Block(nn.Module):
    def __init__(self, width, expand, kernel, dilation, drop):
        super().__init__()
        self.dw = nn.Conv1d(width, width, kernel, padding=dilation * (kernel // 2), dilation=dilation, groups=width)
        self.norm = nn.BatchNorm1d(width)
        self.up = nn.Linear(width, 2 * expand * width)
        self.down = nn.Linear(expand * width, width)
        self.drop = nn.Dropout(drop)

    def forward(self, x):  # B C T
        a, b = self.up(self.norm(self.dw(x)).transpose(1, 2)).chunk(2, -1)
        return x + self.drop(self.down(a * torch.sigmoid(b))).transpose(1, 2)


class Encoder(nn.Module):
    def __init__(self, early=((128, 1),), width=160, expand=2, kernel=7, late=(1, 2, 4, 1, 2, 4), drop=0.1):
        super().__init__()
        w0 = early[0][0]
        self.stem = nn.Conv1d(INPUTS, w0, 1)
        self.early = nn.ModuleList(Block(w0, expand, kernel, d, drop) for _, d in early)
        self.pool = nn.Conv1d(w0, width, 2, stride=2)
        self.late = nn.ModuleList(Block(width, expand, kernel, d, drop) for d in late)
        self.norm = nn.BatchNorm1d(width)
        self.where = nn.Linear(width, N_FREQ * N_FREQ)
        self.when = nn.Linear(width, 1)
        nn.init.zeros_(self.when.weight)
        nn.init.zeros_(self.when.bias)

    def forward(self, p, keys, plain):
        x = self.stem(features(p, plain).transpose(1, 2))
        for b in self.early:
            x = b(x)
        x = self.pool(x)
        for b in self.late:
            x = b(x)
        x = self.norm(x).transpose(1, 2)
        lam = self.when(x)
        z = self.where(x) @ basis(keys).transpose(1, 2)
        return torch.cat([F.logsigmoid(-lam), F.log_softmax(z, -1) + F.logsigmoid(lam)], -1)  # blank first
