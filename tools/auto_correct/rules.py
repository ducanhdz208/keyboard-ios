# SPDX-License-Identifier: GPL-3.0-only
"""Learns how people misspell: which letters get written instead of which, how often, from the codespell pairs and how often the web makes each mistake."""
import re, pickle, collections, math, sys
from paths import DOWNLOADS, ROOT, WORK

forms=pickle.load(open(WORK+'en_forms.pkl','rb')); c4=forms['c4_en.jsonl'][0]; entries,_=pickle.load(open(WORK+'en_entries.pkl','rb')); vocab={re.sub("[^a-z]",'',w.lower()) for w,_ in entries}
V=set('aeiouy')
def align(typed,meant):
    n,m=len(meant),len(typed); D=[[0]*(m+1) for _ in range(n+1)]; T=[[None]*(m+1) for _ in range(n+1)]
    for i in range(n+1):
        for j in range(m+1):
            if i==j==0: continue
            best=(1e9,None)
            if i and j:
                a,b=meant[i-1],typed[j-1]; c=0 if a==b else .9 if (a in V)==(b in V) else 1.3
                best=min(best,(D[i-1][j-1]+c,'s'))
            if i: best=min(best,(D[i-1][j]+(.8 if i>1 and meant[i-1]==meant[i-2] else 1),'d'))
            if j: best=min(best,(D[i][j-1]+(.8 if j>1 and typed[j-1]==typed[j-2] else 1),'i'))
            if i>1 and j>1 and meant[i-1]==typed[j-2] and meant[i-2]==typed[j-1] and meant[i-1]!=meant[i-2]: best=min(best,(D[i-2][j-2]+1,'t'))
            D[i][j],T[i][j]=best
    out=[]; i,j=n,m
    while i or j:
        o=T[i][j]
        if o=='s': out.append((i-1,i,j-1,j)); i-=1;j-=1
        elif o=='d': out.append((i-1,i,j,j)); i-=1
        elif o=='i': out.append((i,i,j-1,j)); j-=1
        else: out.append((i-2,i,j-2,j)); i-=2;j-=2
    return D[n][m],out[::-1]
def edits(typed,meant):
    d,a=align(typed,meant); r=[]
    for i0,i1,j0,j1 in a:
        if meant[i0:i1]==typed[j0:j1]: continue
        if r and r[-1][1]==i0 and r[-1][3]==j0: r[-1][1],r[-1][3]=i1,j1
        else: r.append([i0,i1,j0,j1])
    return d,r
def pairs():
    out=[]
    for l in open(DOWNLOADS+'codespell/dictionary.txt'):
        t,m=l.rstrip('\n').split('->'); m=[x.strip() for x in m.split(',') if x.strip()]
        if not re.fullmatch('[a-z]{3,}',t) or t in vocab: continue
        m=[x for x in m if re.fullmatch("[a-z]+('[a-z]+)?",x) and x.replace("'",'') in vocab]
        if not m: continue
        m=max(m,key=lambda x:c4.get(x,0)); k=m.replace("'",'')
        if k!=t: out.append((t,k,c4.get(t,0)))
    return out
