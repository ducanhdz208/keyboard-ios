# SPDX-License-Identifier: GPL-3.0-only
"""Letter table of words that no list has: names, brands, foreign words."""
import sys, pickle, math, collections, re, importlib.util, io, contextlib
from paths import DOWNLOADS, ROOT, WORK

sys.path.insert(0,ROOT+'tools'); import build_letter_model as letters
miss=pickle.load(open(WORK+'en_unknown.pkl','rb')); bad={l.split('->')[0] for l in open(DOWNLOADS+'codespell/dictionary.txt')}
names=[(w,n) for w,n in miss.items() if re.fullmatch('[a-z]{2,24}',w) and n>=5 and w not in bad]
print(len(names),'unknown words,',sum(n for _,n in names),'uses')
