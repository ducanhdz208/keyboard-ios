# SPDX-License-Identifier: GPL-3.0-only
"""Pass 1: how often each English word form (with its capitals) is used inside sentences."""
import re, sys, time, pickle, collections
from multiprocessing import Pool
from paths import WORK
from chunks import ranges, texts
WORD=re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)*|\d[\d.,:]*|[^\W\d_]+|[^\s\w]|_")
END=re.compile(r'(?<=[.!?])["\')\]]*\s+')
def sentences(p):
    p=p.replace('’',"'").replace('‘',"'").replace('`',"'")
    for s in END.split(p):
        if s: yield s
def work(part):
    total=collections.Counter(); inside=collections.Counter(); n=0
    for p in texts(part):
        for s in sentences(p):
            t=WORD.findall(s); w=[x for x in t if x[0].isalpha()]
            if len(w)<3: continue
            low=sum(x[0].islower() for x in w)
            prose=low>=0.6*len(w)
            n+=len(w); first=True
            for x in w:
                if x.isascii():
                    total[x.lower()]+=1
                    if prose and not first: inside[x]+=1
                first=False
    return total,inside,n
if __name__=='__main__':
    t=time.time(); out={}
    with Pool(10) as pool:
        for name in ('c4_en.jsonl','tatoeba_en.txt'):
            a=collections.Counter(); b=collections.Counter(); n=0
            for x,y,m in pool.imap_unordered(work,ranges(name,40)):
                a.update(x); b.update(y); n+=m
            out[name]=(a,b); print(name,n,'words',len(a),'forms',round(time.time()-t),'s',flush=True)
    pickle.dump(out,open(WORK+'en_forms.pkl','wb'))
