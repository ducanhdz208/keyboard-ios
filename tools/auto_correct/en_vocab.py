# SPDX-License-Identifier: GPL-3.0-only
"""The English vocabulary: how each word is written, the letter keys that type it and how often it is used."""
import sys, re, gzip, pickle, collections
from paths import DOWNLOADS, ROOT, WORK

from msgpack_min import frequencies
from spellings import *
CONTRACTIONS="""I'm I've I'll I'd you're you've you'll you'd he's he'll he'd she's she'll she'd it's it'll it'd we're we've we'll we'd they're they've they'll they'd that's that'll that'd there's there'll here's what's
what're what'll who's who'll who'd where's when's why's how's let's don't doesn't didn't can't couldn't won't wouldn't shouldn't isn't aren't wasn't weren't haven't hasn't hadn't mustn't needn't ain't shan't mightn't
would've could've should've might've must've y'all ma'am o'clock c'mon""".split()
def load():
    forms=pickle.load(open(WORK+'en_forms.pkl','rb')); wf=frequencies(DOWNLOADS+'wordfreq_en/large_en.msgpack.gz')
    c4,in4=forms['c4_en.jsonl']; ta,inT=forms['tatoeba_en.txt']; n4=sum(c4.values()); nt=sum(ta.values())
    listed=collections.defaultdict(dict); offensive=set()
    for l in gzip.open(ROOT+'data/dictionaries/en_wordlist.combined.gz','rt',encoding='utf-8'):
        m=re.match(r' word=([^,]+),f=(\d+)',l)
        if m and re.fullmatch('[A-Za-z]+',m[1]):
            if 'offensive=true' in l: offensive.add(m[1].lower())
            if int(m[2])>0: listed[m[1].lower()][m[1]]=int(m[2])
    bad={l.split('->')[0] for l in open(DOWNLOADS+'codespell/dictionary.txt')}-set(RIGHT)-set(CHAT)
    spoken={w:int(n) for w,n in (l.rsplit(' ',1) for l in gzip.open(ROOT+'data/english/subtitles_50k.txt.gz','rt',encoding='utf-8'))}; ns=sum(spoken.values())
    cap=collections.defaultdict(collections.Counter)
    for source,k in ((in4,1),(inT,3)):
        for w,n in source.items(): cap[w.lower()][w]+=k*n
    new={w for w,f in wf.items() if re.fullmatch('[a-z]{2,}',w) and w not in listed and w not in bad and w not in WRONG and (f>=3e-7 if len(w)>3 else f>=2e-6)}
    new|={w for w in RIGHT+CHAT if re.fullmatch('[a-z]{2,}',w) and w not in listed}|{w.lower() for w in FIXED+BOTH if w.lower() not in listed}
    fixed={w.lower():w for w in FIXED}; plain=set(PLAIN)|set(CHAT)-set(fixed)
    def written(w):
        if w in fixed: return fixed[w]
        if w in plain or len(w)<2: return w
        c=cap[w]; t=sum(c.values()); d=listed.get(w,{})
        if w not in c and w not in d and d: return max(d,key=d.get) if max(d,key=d.get)==w.capitalize() else w
        C=w.capitalize(); up=c.get(C,0); low=c.get(w,0)
        if t<8 or up<.5*t or len(w)<3: return w
        s=low/t
        if d: return C if s<=(.12 if w in d or len(w)<5 else .5) else w
        return C if s<=.3 and t>=30 else w
    def use(w):
        l=w.lower()
        f=wf.get(l,0); t=ta.get(l,0)/nt; c=c4.get(l,0)/n4
        if "'" in l: return .5*f+.5*t+1e-9
        return .45*spoken.get(l,0)/ns+.45*f+.1*c+(1e-9 if l in listed else 3e-7)
    both={w.lower():w for w in BOTH}; entries=[]
    for w in sorted(set(listed)|new):
        if w in both and w not in fixed:
            c=cap[w]; t=sum(c.values()); C=both[w]; s=min(.98,max(.02,c.get(C,0)/max(t,1))); u=use(w); entries+=[(w,u*(1-s)),(C,u*s)]
        else: entries.append((written(w) if w!='i' else 'I',use(w)))
    entries+=[(w,use(w)) for w in CONTRACTIONS]
    offensive-=set('john asap config hardcore insertions nasty placenta placentas placental fetus fetuses blacks hon ow ed el em ai harem morphine lactation procedure hooker junkie extracurricular'.split())
    entries.sort(key=lambda e:(-e[1],e[0])); return entries,offensive,listed,new
if __name__=='__main__':
    entries,offensive,listed,new=load(); pickle.dump((entries,offensive),open(WORK+'en_entries.pkl','wb')); f={w for w,_ in entries}
    print(len(entries),'entries',len(new),'new',len(offensive),'offensive'); show='monday london vietnam iphone facebook usa may march us apple will god dad covid github chatgpt hanoi july nasa wifi texas california lol idk ok jordan paris numpy pytorch tuesday uk eu pdf mr san francisco angeles los harry potter michael spotify netflix trump muslim'.split()
    print([[x for x in f if x.lower()==w] for w in show]); caps=[w for w,_ in entries if w!=w.lower() and "'" not in w]; print(len(caps),'capitals;',' '.join(w for w in caps[1200:1500]))
