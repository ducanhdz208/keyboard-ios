# SPDX-License-Identifier: GPL-3.0-only
"""How many of the answers of Sentences.java are right. "he=she" takes 他, 她 and 它 for the same, as they sound the same."""
import sys
same=str.maketrans('她它牠妳','他他他你')
de=str.maketrans('地得','的的')
def dist(a,b):
    p=list(range(len(b)+1))
    for i,x in enumerate(a,1):
        q=[i]
        for j,y in enumerate(b,1): q.append(min(p[j]+1,q[-1]+1,p[j-1]+(x!=y)))
        p=q
    return p[-1]
for f in sys.argv[1:]:
    R=[l.rstrip('\n').split('\t') for l in open(f)]
    n=len(R); top=five=ta=ta5=err=ch=tade=0; by={}
    for w,k,*c in R:
        h=c[0] if c else ''; W=w.translate(same)
        top+=h==w; five+=w in c[:5]; a=h.translate(same)==W; ta+=a; ta5+=W in [x.translate(same) for x in c[:5]]
        tade+=h.translate(same).translate(de)==W.translate(de)
        err+=dist(h,w); ch+=len(w); b='2-4' if len(w)<5 else '5-8' if len(w)<9 else '9-15'; g=by.setdefault(b,[0,0]); g[0]+=a; g[1]+=1
    print(f'{f.split("/")[-1]:22} n={n} first={top/n:.1%} in5={five/n:.1%} | he=she: first={ta/n:.1%} in5={ta5/n:.1%} | +de: {tade/n:.1%} | wrong chars={err/ch:.1%} | '+' '.join(f'{b}: {x/y:.0%} of {y}' for b,(x,y) in sorted(by.items())))
