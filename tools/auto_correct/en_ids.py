# SPDX-License-Identifier: GPL-3.0-only
"""Turns the English text into numbered words: 0 at sentence ends and punctuation, 1 for unknown words, 2 for numbers, 3 for a possessive ending, then the vocabulary in order of use."""
import re, sys, time, pickle, numpy as np, collections
from multiprocessing import Pool
from paths import DOWNLOADS, ROOT, WORK

from chunks import ranges, texts
from en_forms import WORD, sentences
entries,offensive=pickle.load(open(WORK+'en_entries.pkl','rb')); order=[w for w,_ in entries]
ids={}; capital={}; have={}
for i,w in enumerate(order): have.setdefault(w.lower(),[]).append((w,i+4))
for l,e in have.items():
    if len(e)==1: ids[l]=e[0][1]
    else:
        for w,i in e:
            if w==l: ids[l]=i
            else: capital[w]=i
        ids.setdefault(l,e[0][1])
for a in "don't didn't doesn't isn't wasn't wouldn't couldn't shouldn't aren't weren't hasn't hadn't haven't i'm i've you're you've you'll they're they've they'll that's what's there's he's who's".split():
    b=a.replace("'",''); 
    if b not in ids: ids[b]=ids[a]
NAMES={ids[w] for w in 'tom mary john boston'.split()}
def work(a):
    k,part=a; push=(o:=[]).append; miss=collections.Counter(); chat=part[0].startswith('tatoeba')
    for p in texts(part):
        for s in sentences(p):
            t=WORD.findall(s); w=[x for x in t if x[0].isalpha()]
            if len(w)<2: continue
            prose=sum(x[0].islower() for x in w)>=.6*len(w); first=True; push(0)
            for w in t:
                c=w[0]
                if c.isalpha():
                    i=capital.get(w) if prose and not first else None
                    if i is None: l=w.lower(); i=ids.get(l)
                    first=False
                    if i is None and "'" in l:
                        b=l.split("'")[0]; i=ids.get(b); push(1 if i is None else i); push(3 if l.endswith("'s") else 1); continue
                    if i is None: push(1); miss[l]+=1
                    elif chat and i in NAMES: push(1)
                    else: push(i)
                elif c.isdigit(): push(2); first=False
                else: push(0)
    np.save(f'{WORK}en_{part[0].split(".")[0]}_{k}.npy',np.array(o,dtype=np.int32)); return part[0],len(o),miss
if __name__=='__main__':
    t=time.time(); pickle.dump((order,order,[u for _,u in entries]),open(WORK+'en_order.pkl','wb'))
    jobs=[(k,r) for n,parts in (('c4_en.jsonl',20),('tatoeba_en.txt',10)) for k,r in enumerate(ranges(n,parts))]
    m=collections.Counter(); n=collections.Counter()
    with Pool(9) as pool:
        for name,k,miss in pool.imap_unordered(work,jobs): n[name]+=k; m.update(miss)
    print(dict(n),round(time.time()-t),'s'); print('unknown:',m.most_common(40)); pickle.dump(m,open(WORK+'en_unknown.pkl','wb'))
