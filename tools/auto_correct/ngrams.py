# SPDX-License-Identifier: GPL-3.0-only
"""Weighted bigram and trigram counts of the numbered streams.
ngrams.py en|vi : text that sounds like conversation counts more (Moore & Lewis 2010), and one part of each source is held out."""
import numpy as np, glob, pickle, sys, time, gzip, re
from multiprocessing import Pool
from paths import DOWNLOADS, ROOT, WORK

lang=sys.argv[1]; V=60004 if lang=='en' else None
def merge(keys,counts):
    o=np.argsort(keys); k=keys[o]; c=counts[o]
    first=np.empty(len(k),bool); first[:1]=True; np.not_equal(k[1:],k[:-1],out=first[1:]); at=np.flatnonzero(first)
    return k[at],np.add.reduceat(c,at) if len(at) else c
def chat_unigram():
    if lang=='en':
        order,forms,use=pickle.load(open(WORK+'en_order.pkl','rb')); n=len(order)+4; p=np.zeros(n); p[4:]=use; return p/p.sum()
    rows=[l.rstrip('\n').split('\t') for l in open(ROOT+'data/vietnamese/syllables.tsv',encoding='utf-8') if l[0]!='#']
    p=np.zeros(len(rows)+3); p[3:]=[int(r[1])+.5 for r in rows]; return p/p.sum()
SPECIAL=4 if lang=='en' else 3
def files():
    if lang=='en': a=[f'{WORK}en_c4_en_{k}.npy' for k in range(20)]; b=[f'{WORK}en_tatoeba_en_{k}.npy' for k in range(10)]; return a[:-1],b[:-1],a[-1:]+b[-1:]
    a=[f'{WORK}vi_c4_vi_{s}_{k}.npy' for s in 'abc' for k in range(10)]; return a[:-1],[],a[-1:]+[f'{WORK}vi_tatoeba_vi_0.npy']
def uni(f):
    a=np.load(f); return np.bincount(a,minlength=N)
P=chat_unigram(); N=len(P)
def classes(a,web):
    """Weight class of every token from how conversational the 60 words around it are."""
    r=np.where(a>=SPECIAL,np.log((P[a]+1e-9)/(web[a]+1e-9)),0).clip(-4,4); r[a==1]=-1.0
    s=np.cumsum(np.concatenate(([0.],r))); h=30; n=len(a); lo=np.maximum(np.arange(n)-h,0); hi=np.minimum(np.arange(n)+h,n)
    m=(s[hi]-s[lo])/(hi-lo)
    return m
def count(job):
    f,web,cuts,weights,tatoeba=job; a=np.load(f)
    if tatoeba: w=np.full(len(a),tatoeba,np.float32)
    else: m=classes(a,web); w=np.asarray(weights,np.float32)[np.searchsorted(cuts,m)]
    if lang=='en': a=np.where(a>=60004,1,a)
    a=a.astype(np.int64); keep=np.ones(len(a),bool); keep[1:]=~((a[1:]==0)&(a[:-1]==0)); a=a[keep]; w=w[keep]
    B=1<<16
    u1=np.bincount(a,weights=w,minlength=B)
    ok=(a[1:]!=0); k2=merge((a[:-1]*B+a[1:])[ok],w[1:][ok])
    ok=(a[2:]!=0)&(a[1:-1]!=0); k3=merge((a[:-2]*B*B+a[1:-1]*B+a[2:])[ok],w[2:][ok])
    return u1,k2,k3
def mergepart(p):
    parts,lo,hi=p; ks=[];cs=[]
    for i in parts:
        k=np.load(f'{WORK}tmp_{lang}_{i}_k3.npy',mmap_mode='r'); a,b=np.searchsorted(k,[lo,hi]); ks.append(np.array(k[a:b])); cs.append(np.array(np.load(f'{WORK}tmp_{lang}_{i}_c3.npy',mmap_mode='r')[a:b]))
    k,c=merge(np.concatenate(ks),np.concatenate(cs)); keep=c>=float(MIN); return k[keep],c[keep],float(c.sum())
def run(a):
    i,job=a; u1,k2,k3=count(job); np.save(f'{WORK}tmp_{lang}_{i}_k3.npy',k3[0]); np.save(f'{WORK}tmp_{lang}_{i}_c3.npy',k3[1]); return i,u1,k2
MIN=1.5
if __name__=='__main__':
    t=time.time(); web,chat,held=files()
    with Pool(8) as pool:
        u=sum(pool.imap_unordered(uni,web)); W=u/u.sum()
        sample=np.concatenate(pool.starmap(classes,[(np.load(f)[:1500000],W) for f in web[:6]])); cuts=np.quantile(sample,[.5,.8,.93]); print('conversational cuts',cuts,round(time.time()-t))
        weights=[.35,1,2.5,5]
        jobs=[(f,W,cuts,weights,0) for f in web]+[(f,W,cuts,weights,3.) for f in chat]
        U=np.zeros(1<<16); ks=[];cs=[]
        for i,u1,(k,c) in pool.imap(run,list(enumerate(jobs))): U+=u1; ks.append(k); cs.append(c)
        print('counted',round(time.time()-t),flush=True)
        k2,c2=merge(np.concatenate(ks),np.concatenate(cs)); print(len(k2),'bigrams',round(time.time()-t),flush=True)
        sample=np.sort(np.concatenate([np.load(f'{WORK}tmp_{lang}_{i}_k3.npy',mmap_mode='r')[::997] for i in range(len(jobs))])); edges=[0]+list(sample[np.linspace(0,len(sample)-1,33).astype(int)[1:-1]])+[1<<62]
        out=pool.map(mergepart,[(range(len(jobs)),edges[i],edges[i+1]) for i in range(32)])
    k3=np.concatenate([o[0] for o in out]); c3=np.concatenate([o[1] for o in out]); print(len(k3),'trigrams of weight',c3.sum(),'of',sum(o[2] for o in out),round(time.time()-t))
    np.savez(WORK+f'{lang}_counts.npz',u=U,k2=k2,c2=c2,k3=k3,c3=c3,p=P,web=W)
