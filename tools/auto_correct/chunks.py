# SPDX-License-Identifier: GPL-3.0-only
"""Splits big text files into line-aligned byte ranges for worker processes."""
import json, os
from paths import WORK as D
def ranges(name, parts):
    size=os.path.getsize(D+name); step=size//parts+1
    return [(name,a,min(a+step,size)) for a in range(0,size,step)]
def lines(part):
    name,a,b=part
    with open(D+name,'rb') as f:
        if a: f.seek(a-1); f.readline()
        while f.tell()<b:
            l=f.readline()
            if not l: break
            yield l
def texts(part):
    if part[0].endswith('.jsonl'):
        for l in lines(part):
            for p in json.loads(l)['text'].split('\n'): yield p
    else:
        for l in lines(part): yield l.decode('utf-8','ignore').rstrip('\n')
