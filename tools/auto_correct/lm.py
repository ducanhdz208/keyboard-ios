# SPDX-License-Identifier: GPL-3.0-only
"""Backoff model from weighted counts: absolute discounting, then only the n-grams that say much more than the shorter context."""
import numpy as np, pickle, sys, time, re, unicodedata
from paths import DOWNLOADS, ROOT, WORK
B=1<<16
class Model: pass
FIRST={'en':3,'vi':3,'zh':3,'es':4,'fr':4,'de':4,'pt':4,'it':4}
def build(lang,n2,n3,D2=.8,D3=.8,adapt=.5,mix=.7,z=None,flat=1.,cont=0.):
    z=z or np.load(WORK+f'{lang}_counts.npz'); special=3 if lang in ('vi','zh') else 4
    U=z['u'].astype(float); P=z['p']; n=len(P); m=Model(); m.special=special; m.lang=lang
    top=min(n,B); u=np.zeros(n); u[:top]=U[:top]; u[:special]=0; u/=u.sum()
    pc=P.copy(); pc[:special]=0; pc/=pc.sum(); m.p1=mix*pc+(1-mix)*u; m.p1=np.maximum(m.p1,1e-10); m.p1[:special]=1e-12; m.p1/=m.p1.sum()
    # how a word is spread over contexts that say nothing about it: rarer words less rarely than their use says
    m.p0=m.p1; m.p1=m.p0**flat; m.p1[:special]=1e-12
    if cont:
        kk=z['k2']; g=z['c2']>1.2; nc=np.zeros(n); q=np.bincount(kk[g]%B,minlength=B)[:top].astype(float); nc[:top]=q; nc[:special]=0; nc/=nc.sum(); m.p1=m.p1/m.p1.sum()*(1-cont)+cont*np.where(nc>0,nc,0)
    m.p1/=m.p1.sum()
    # what the counts say, moved toward conversation word by word
    r=np.ones(B); r[:top]=((m.p0[:top]+1e-9)/(u[:top]+1e-9)).clip(.05,20)**adapt; r[:special]=0; r[3 if lang=='en' else 0]=lang=='en'
    k2,c2=z['k2'],z['c2'].astype(float); v,w=k2//B,k2%B; ok=(w>=FIRST[lang])&(c2>1.2); k2,c2,v,w=k2[ok],c2[ok]*r[w[ok]],v[ok],w[ok]
    tot=np.bincount(v,weights=c2,minlength=B); d=np.minimum(D2*r[w],c2*.9); nt=np.bincount(v,weights=d,minlength=B); lam=np.where(tot>0,nt/np.maximum(tot,1e-9),1)
    p=(c2-d)/tot[v]+lam[v]*m.p1[w]
    gain=c2*np.log(p/(lam[v]*m.p1[w])); keep=np.sort(np.argpartition(-gain,min(n2,len(gain)-1))[:n2]) if n2<len(gain) else np.arange(len(gain)); keep=keep[p[keep]>lam[v[keep]]*m.p1[w[keep]]]
    m.k2,m.p2=k2[keep],p[keep]; vv,ww=v[keep],w[keep]
    sp=np.bincount(vv,weights=m.p2,minlength=B); sb=np.bincount(vv,weights=m.p1[ww],minlength=B); m.b2=((1-sp)/np.maximum(1-sb,1e-6)).clip(1e-4,1)
    k3,c3=z['k3'],z['c3'].astype(float); w=k3%B; h=k3//B; ok=w>=FIRST[lang]; k3,c3,w,h=k3[ok],c3[ok]*r[w[ok]],w[ok],h[ok]
    # contexts: total of every trigram seen (pruned ones are lost, so take the bigram count when it is higher)
    first=np.empty(len(h),bool); first[0]=True; np.not_equal(h[1:],h[:-1],out=first[1:]); at=np.flatnonzero(first); hs=h[at]; idx=np.cumsum(first)-1
    tot=np.add.reduceat(c3,at); d=np.minimum(D3*r[w],c3*.9); nt=np.add.reduceat(d,at)
    kk=z['k2']; i=np.searchsorted(kk,hs).clip(0,len(kk)-1); full=np.where(kk[i]==hs,z['c2'][i],0); lost=np.maximum(full-tot,0); T=tot+lost; lam=(nt+lost)/T
    low=m.prob2(hs[idx]%B,w) if hasattr(m,'prob2') else prob2(m,hs[idx]%B,w)
    p=(c3-d)/T[idx]+lam[idx]*low; gain=c3*np.log(p/(lam[idx]*low)); keep=np.sort(np.argpartition(-gain,min(n3,len(gain)-1))[:n3]) if n3<len(gain) else np.arange(len(gain)); keep=keep[p[keep]>lam[idx[keep]]*low[keep]] if n3 else keep[:0]
    m.k3,m.p3=k3[keep],p[keep]; hh=idx[keep]; sp=np.bincount(hh,weights=m.p3,minlength=len(hs)); sb=np.bincount(hh,weights=low[keep],minlength=len(hs)); has=np.bincount(hh,minlength=len(hs))>0
    m.h3=hs[has]; m.b3=((1-sp)/np.maximum(1-sb,1e-6)).clip(1e-4,1)[has]; return m
def look(keys,vals,q,other):
    if len(keys)==0: return np.full(len(q),other)
    i=np.searchsorted(keys,q).clip(0,len(keys)-1); return np.where(keys[i]==q,vals[i],other)
def prob2(m,v,w):
    p=look(m.k2,m.p2,v*B+w,0.); return np.where(p>0,p,m.b2[v]*m.p1[w])
def prob3(m,u,v,w):
    h=u*B+v; p=look(m.k3,m.p3,h*B+w,0.); return np.where(p>0,p,look(m.h3,m.b3,h,1.)*prob2(m,v,w))
