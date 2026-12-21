# SPDX-License-Identifier: GPL-3.0-only
"""mistakes.py <out>: letters/en_mistakes.tsv from the rules of rules2.py and the usual misspellings of whole words."""
import sys
out=sys.argv[1]; sys.argv=['x']
from rules import *
P=sorted(set((t,m) for t,m,n in pairs() if n>=1 and len(t)>=4 and len(m)>=2))
R=list(open(WORK+'en_mistakes.tsv'))
open(out,'w').write('# letters meant\tletters written\tcost in tenths\n'+''.join(R)+'# whole words: written\tmeant\n'+''.join(f'{t}\t{m}\n' for t,m in P))
