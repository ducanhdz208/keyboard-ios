# SPDX-License-Identifier: GPL-3.0-only
"""Just enough MessagePack to read the wordfreq lists: a header map, then lists of words, one list for each centibel step."""
import gzip, struct
def load(path):
    b=gzip.open(path,'rb').read(); i=0
    def take():
        nonlocal i
        c=b[i]; i+=1
        if c<0x80: return c
        if 0x80<=c<=0x8f: return {take():take() for _ in range(c&15)}
        if 0x90<=c<=0x9f: return [take() for _ in range(c&15)]
        if 0xa0<=c<=0xbf: n=c&31; s=b[i:i+n].decode(); i+=n; return s
        if c==0xc0: return None
        if c in(0xc2,0xc3): return c==0xc3
        if c in(0xd9,0xda,0xdb): k={0xd9:1,0xda:2,0xdb:4}[c]; n=int.from_bytes(b[i:i+k],'big'); i+=k; s=b[i:i+n].decode(); i+=n; return s
        if c in(0xdc,0xdd): k={0xdc:2,0xdd:4}[c]; n=int.from_bytes(b[i:i+k],'big'); i+=k; return [take() for _ in range(n)]
        if c in(0xcc,0xcd,0xce,0xcf): k={0xcc:1,0xcd:2,0xce:4,0xcf:8}[c]; n=int.from_bytes(b[i:i+k],'big'); i+=k; return n
        if c>=0xe0: return c-256
        raise ValueError(hex(c))
    return take()
def frequencies(path):
    data=load(path); out={}
    for step,words in enumerate(data[1:]):
        f=10**(-step/100)
        for w in words: out[w]=f
    return out
