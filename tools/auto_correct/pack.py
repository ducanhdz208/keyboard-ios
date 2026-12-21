# SPDX-License-Identifier: GPL-3.0-only
"""Writes the app's model files from the counts: words and phrases of a language."""
import sys, struct, re, pickle, math, os
from lm import *
A=os.environ.get('OUT',ROOT)+'/ui-demo/app/src/main/assets/'; FLAT=float(os.environ.get('FLAT','1')); CONT=float(os.environ.get('CONT','0'))
UNIT=12
def varints(v):
    v=np.asarray(v,dtype=np.int64); out=bytearray()
    small=v<128
    if small.all(): return v.astype(np.uint8).tobytes()
    parts=np.zeros((len(v),3),np.uint8); n=np.ones(len(v),int)
    a=v&127; b=(v>>7)&127; c=v>>14; n[v>=128]=2; n[v>=16384]=3
    parts[:,0]=np.where(n>1,a|128,a); parts[:,1]=np.where(n>2,b|128,b); parts[:,2]=c
    mask=np.arange(3)[None,:]<n[:,None]; return parts[mask].tobytes()
def deltas(ids,starts_mask):
    d=ids.copy(); d[1:]-=ids[:-1]; d[starts_mask]=ids[starts_mask]; return d
def quant(p): return np.clip(np.round(-np.log(p)*UNIT),0,255).astype(np.uint8)
def write(m,remap,V,floor,path):
    """remap: new number of each old id."""
    v,w=remap[m.k2//B],remap[m.k2%B]; o=np.lexsort((w,v)); v,w,p2=v[o],w[o],m.p2[o]
    back2=np.ones(V); back2[remap[np.arange(B)[:len(remap)]][remap[:B]>=0]]=m.b2[:len(remap)][remap[:B]>=0]
    hu,hv=remap[m.h3//B],remap[m.h3%B]; o=np.lexsort((hv,hu)); hu,hv,b3=hu[o],hv[o],m.b3[o]; ctx=hu.astype(np.int64)*B+hv
    a,b,c=remap[m.k3//(B*B)],remap[(m.k3//B)%B],remap[m.k3%B]; h=a.astype(np.int64)*B+b; o=np.lexsort((c,h)); h,c,p3=h[o],c[o],m.p3[o]
    first=lambda k: np.concatenate(([True],k[1:]!=k[:-1])) if len(k) else np.zeros(0,bool)
    count3=np.bincount(np.searchsorted(ctx,h),minlength=len(ctx))
    data=b'KBPH'+struct.pack('>iiiii',floor,V,len(w),len(ctx),len(c))
    data+=quant(back2).tobytes()+varints(np.bincount(v,minlength=V))+varints(deltas(w,first(v)))+quant(p2).tobytes()
    data+=varints(np.bincount(hu,minlength=V))+varints(deltas(hv,first(hu)))+varints(count3)+quant(b3).tobytes()+varints(deltas(c,first(h)))+quant(p3).tobytes()
    import os,zlib; os.makedirs(os.path.dirname(path),exist_ok=True); open(path,'wb').write(data); print(path.split('/')[-1],len(data),'bytes,',len(zlib.compress(data,9)),'zipped;',len(w),'pairs',len(ctx),'contexts',len(c),'triples')
def two(n):
    n=np.maximum(1,np.round(n)).astype(np.int64); u=10**np.maximum(0,np.floor(np.log10(n)).astype(int)-1); return (np.round(n/u)*u).astype(np.int64)
def english(n2,n3,TOP=60000):
    z=np.load(WORK+'en_counts.npz'); m=build('en',n2,n3,adapt=.4,mix=.6,z=z,flat=FLAT,cont=CONT)
    entries,offensive=pickle.load(open(WORK+'en_entries.pkl','rb')); words=[w for w,_ in entries]; keys=[re.sub("[^a-z]",'',w.lower()) for w in words]
    uses=two(m.p1[4:4+len(words)]*1e9)
    floor=int(np.sort(uses)[::-1][TOP]+1); numbered=uses>=floor
    order=sorted(range(len(words)),key=lambda i:(keys[i],words[i])); remap=np.full(max(B,len(words)+4),-1); remap[:4]=range(4); k=4
    for i in order:
        if numbered[i] and i+4<B: remap[i+4]=k; k+=1
    print('numbered',k,'floor',floor)
    # n-grams of words without a number go away
    def drop(m):
        ok=(remap[m.k2//B]>=0)&(remap[m.k2%B]>=0); m.k2,m.p2=m.k2[ok],m.p2[ok]
        ok=(remap[m.k3//(B*B)]>=0)&(remap[(m.k3//B)%B]>=0)&(remap[m.k3%B]>=0); m.k3,m.p3=m.k3[ok],m.p3[ok]
        used=np.unique(m.k3//B); ok=np.isin(m.h3,used); m.h3,m.b3=m.h3[ok],m.b3[ok]
    drop(m); write(m,remap,k,floor,A+'phrases/en.bin')
    N=130757765   # words of the text
    seen={w:int(c) for w,c in (l.split() for l in open(ROOT+'data/auto_correct/seen_words.tsv') if l[0]!='#')}
    rows=[]
    with open(A+'letters/en_words.tsv','w') as f:
        f.write('# keys\tuses per billion words\thow it is written, unless that is just the keys\t! for a word that is never put in place of another, ? for one that is only known to exist\n')
        for i in order: rows.append(f'{keys[i]}\t{uses[i]}'+('' if words[i]==keys[i] else '\t'+words[i])+('\t!' if words[i].lower() in offensive and words[i]!=keys[i] else '\t\t!' if words[i].lower() in offensive else '')+'\n')
        rows+=[f'{w}\t{two(np.array([c/N*1e9]))[0]}\t\t?\n' for w,c in seen.items()]
        f.writelines(sorted(rows,key=lambda r:r.split('\t')[0]))
    return m
def vietnamese(n2,n3):
    rows=[l.rstrip('\n').split('\t') for l in open(ROOT+'data/vietnamese/syllables.tsv',encoding='utf-8') if l[0]!='#']
    a=np.array([[int(r[1])+.5,int(r[2])+.5] for r in rows]); p=np.zeros(len(rows)+3); p[3:]=.75*a[:,0]/a[:,0].sum()+.25*a[:,1]/a[:,1].sum()
    z=dict(np.load(WORK+'vi_counts.npz')); z['p']=p; m=build('vi',n2,n3,adapt=.5,mix=1.,z=z); V=len(rows)+3
    write(m,np.concatenate((np.arange(V),np.full(B-V,-1))),V,0,A+'phrases/vi.bin'); return m
if __name__=='__main__':
    n2,n3=int(sys.argv[2]),int(sys.argv[3]); m={'en':english,'vi':vietnamese}[sys.argv[1]](n2,n3)
