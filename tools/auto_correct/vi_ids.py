# SPDX-License-Identifier: GPL-3.0-only
"""Turns the Vietnamese text into numbered syllables: one int32 stream per part, 0 between sentences, 1 for foreign words, 2 for numbers."""
import re, sys, time, unicodedata, importlib.util, numpy as np, collections
from multiprocessing import Pool
from paths import DOWNLOADS, ROOT, WORK

from chunks import ranges, texts
spec=importlib.util.spec_from_file_location('x',ROOT+'tools/extract_vietnamese_counts.py'); x=importlib.util.module_from_spec(spec); spec.loader.exec_module(x)
TOK=re.compile(r"[^\W\d_]+|\d[\d.,:/]*|[^\s\w]")
syl={l.split('\t')[0]:i+3 for i,l in enumerate(l for l in open(ROOT+'data/vietnamese/syllables.tsv',encoding='utf-8') if l[0]!='#')}
def work(a):
    k,part=a; out=[]; miss=collections.Counter(); push=out.append
    for p in texts(part):
        t=TOK.findall(unicodedata.normalize('NFC',p))
        if len(t)<4: continue
        push(0)
        for w in t:
            c=w[0]
            if c.isalpha():
                s=x.normalize(w); i=syl.get(s) if s else None
                if i is None: push(1); miss[w.lower()]+=1
                else: push(i)
            elif c.isdigit(): push(2)
            else: push(0)
    np.save(f'{WORK}vi_{part[0].split(".")[0]}_{k}.npy',np.array(out,dtype=np.int32)); return part[0],len(out),miss
if __name__=='__main__':
    t=time.time(); jobs=[(k,r) for n,parts in (('c4_vi_a.jsonl',10),('c4_vi_b.jsonl',10),('c4_vi_c.jsonl',10),('tatoeba_vi.txt',1)) for k,r in enumerate(ranges(n,parts))]
    m=collections.Counter(); n=collections.Counter()
    with Pool(9) as pool:
        for name,k,miss in pool.imap_unordered(work,jobs): n[name]+=k; m.update(miss)
    print(dict(n),round(time.time()-t),'s'); print('foreign:',m.most_common(60))
