# SPDX-License-Identifier: GPL-3.0-only
"""Turns the counted misspellings into a small table: letters meant, letters written, cost."""
from rules import *
KAPPA=float(sys.argv[1]) if len(sys.argv)>1 else 15
near={}
rows=[('qwertyuiop',0),('asdfghjkl',.5),('zxcvbnm',1.5)]
pos={c:(i+o,r) for r,(k,o) in enumerate(rows) for i,c in enumerate(k)}
def nearkey(a,b): return a in pos and b in pos and abs(pos[a][0]-pos[b][0])<1.6 and abs(pos[a][1]-pos[b][1])<1.5
def physical(a,b):
    """What the plain key slips of KeyDecoder cost for the same edit, the word's edges aside."""
    a=a.strip('^$');b=b.strip('^$'); n,m=len(a),len(b); D=[[1e9]*(m+1) for _ in range(n+1)]; D[0][0]=0
    for i in range(n+1):
        for j in range(m+1):
            if i: D[i][j]=min(D[i][j],D[i-1][j]+(4 if i>1 and a[i-1]==a[i-2] else 5))
            if j: D[i][j]=min(D[i][j],D[i][j-1]+(6 if (j>1 and b[j-1]==b[j-2]) or (j<m and b[j]==b[j-1]) else 9))
            if i and j: D[i][j]=min(D[i][j],D[i-1][j-1]+(0 if a[i-1]==b[j-1] else 7 if nearkey(a[i-1],b[j-1]) else 10))
            if i>1 and j>1 and a[i-1]==b[j-2] and a[i-2]==b[j-1]: D[i][j]=min(D[i][j],D[i-2][j-2]+4.5)
    return D[n][m]
def learn(kappa=KAPPA,support=4,verbose=False):
    count=collections.Counter(); words=collections.defaultdict(set)
    for t,m,n in pairs():
        if len(t)<4: continue
        d,E=edits(t,m)
        if d>3.2 or not E: continue
        w=min(n,400)**.85+.03; T,M='^'+t+'$','^'+m+'$'
        # Two edits next to each other, as in "practicle", also count as one.
        E=E+[[p[0],q[1],p[2],q[3]] for p,q in zip(E,E[1:]) if q[0]-p[1]<=2]
        for i0,i1,j0,j1 in E:
            i0+=1;i1+=1;j0+=1;j1+=1
            for L in range(0,3):
                for R in range(0,3):
                    x,y=i0-L,i1+R
                    if x<0 or y>len(M) or y-x>4 or y-x<1 or M[x:i0]!=T[max(0,j0-L):j0] or M[i1:y]!=T[j1:j1+R]: continue
                    al,be=M[x:y],T[j0-L:j1+R]
                    if len(be)<=5: count[al,be]+=w; words[al,be].add(m)
    subs=collections.Counter()
    for w,n in c4.items():
        k=w.replace("'",'')
        if k in vocab:
            W='^'+k+'$'
            for i in range(len(W)):
                for l in range(1,5):
                    if i+l<=len(W): subs[W[i:i+l]]+=n
    cost={}
    for (a,b),n in count.items():
        if len(words[a,b])<2 or not a.strip('^$') : continue
        p=kappa*(n+.3)/(subs[a]+3000)   # a rare group of letters says little
        c=max(1.5,-math.log(min(p,.3)))
        if c<physical(a,b)-.4 and n>=support*.25: cost[a,b]=c
    keep={}
    for (a,b),c in sorted(cost.items(),key=lambda x:(len(x[0][0]),x[1])):
        best=9e9; todo=[(a,b)]; seen=set()
        while todo:
            x,y=todo.pop()
            for p in ((x[1:],y[1:]) if x[:1]==y[:1] and len(x)>1 else None,(x[:-1],y[:-1]) if x[-1:]==y[-1:] and len(x)>1 else None):
                if p and p not in seen: seen.add(p); todo.append(p); best=min(best,keep.get(p,9e9))
        if c<best-.5: keep[a,b]=c
    return keep
if __name__=='__main__':
    k=learn(); print(len(k),'rules'); s=sorted(k.items(),key=lambda x:x[1])
    print('  '.join(f'{a}→{b or "∅"} {c:.1f}' for (a,b),c in s[::max(1,len(s)//220)]))
    with open(WORK+'en_mistakes.tsv','w') as f:
        for (a,b),c in sorted(k.items()): f.write(f'{a}\t{b}\t{round(c*10)}\n')
