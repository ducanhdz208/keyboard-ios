# SPDX-License-Identifier: GPL-3.0-only
"""new_words.py <out>: letters/new_words.txt, how words that no list has are spelled (names, brands, foreign words)."""
import sys, io, contextlib
out=sys.argv[1]; sys.argv=['x']
from novel import *
open(out,'w',encoding='utf-8').write(letters.build([(w,n**.4) for w,n in names]))
