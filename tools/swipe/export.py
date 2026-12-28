#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Write a trained model for the phone: export.py main.pt android/app/src/main/assets/swipe/model.bin

Batch norms are folded into their neighbours and the weights become 16-bit floats; swipe_net.h reads them.
"""
import struct
import sys

import numpy as np
import torch

from model import Encoder


def export(checkpoint, path):
    c = torch.load(checkpoint, map_location="cpu", weights_only=True); net = Encoder(**c["arch"]); net.load_state_dict(c["ema"]); net.eval()
    out = bytearray(b"SWP1"); early, late = list(net.early), list(net.late); blocks = early + late
    head = [blocks[0].dw.kernel_size[0], blocks[0].down.in_features // blocks[0].down.out_features, net.stem.out_channels, net.pool.out_channels, len(early), len(late)]
    out += struct.pack("<%di" % (len(head) + len(blocks)), *head, *[b.dw.dilation[0] for b in blocks])

    def put(t):
        a = t.detach().double().numpy()
        if not (np.abs(a).max() < 65000):
            raise ValueError("Weight exceeds float16 range")
        out.extend(a.astype("<f2").tobytes())

    def layer(w, b):  # weight by input, then output
        put(w.t().contiguous() if w.ndim == 2 else w); put(b)

    def fold(n):
        s = n.weight / torch.sqrt(n.running_var + n.eps)
        return s, n.bias - n.running_mean * s

    layer(net.stem.weight[..., 0], net.stem.bias)
    for b in blocks:
        s, m = fold(b.norm)
        put((b.dw.weight[:, 0] * s[:, None]).t().contiguous()); put(b.dw.bias * s + m)
        layer(b.up.weight, b.up.bias); layer(b.down.weight, b.down.bias)
    w = net.pool.weight  # out, in, 2
    layer(torch.cat([w[..., 0], w[..., 1]], 1), net.pool.bias)
    s, m = fold(net.norm); put(s); put(m)
    layer(net.where.weight, net.where.bias); layer(net.when.weight, net.when.bias)
    open(path, "wb").write(out); return net, len(out)


if __name__ == "__main__":
    _, size = export(sys.argv[1], sys.argv[2])
    print(sys.argv[2], size, "bytes")
