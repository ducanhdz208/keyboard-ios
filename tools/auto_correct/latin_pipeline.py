#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Builds offline vocabularies, phrase n-gram tables, and next-letter tables for es, fr, de, pt, it."""
import argparse
import collections
import gzip
import hashlib
import os
import pickle
import re
import sys
import time
import unicodedata
from multiprocessing import Pool
from pathlib import Path

import numpy as np

TOOLS_DIR = Path(__file__).resolve().parent
ROOT_DIR = TOOLS_DIR.parent.parent
sys.path.insert(0, str(TOOLS_DIR))
sys.path.insert(0, str(ROOT_DIR / 'tools'))

import build_letter_model as letter_model  # noqa: E402
import chunks  # noqa: E402
import latin_everyday  # noqa: E402
import lm  # noqa: E402
import msgpack_min  # noqa: E402
import pack  # noqa: E402
import sources  # noqa: E402
from paths import DOWNLOADS, WORK  # noqa: E402

LANGS = ('es', 'fr', 'de', 'pt', 'it')
OPENBOARD_FILES = {
    'es': 'openboard_es/es_wordlist.combined.gz',
    'fr': 'openboard_fr/fr_wordlist.combined.gz',
    'de': 'openboard_de/de_wordlist.combined.gz',
    'pt': 'openboard_pt/pt_BR_wordlist.combined.gz',
    'it': 'openboard_it/it_wordlist.combined.gz',
}
ELISIONS = {
    'fr': ("l'", "d'", "qu'", "j'", "n'", "s'", "c'", "m'", "t'", "jusqu'", "lorsqu'", "puisqu'"),
    'it': ("l'", "d'", "un'", "dell'", "all'", "dall'", "nell'", "sull'", "quest'", "quell'", "c'", "gl'"),
}
SINGLE_LETTERS = {
    'es': {'a', 'e', 'o', 'u', 'y'},
    'fr': {'a', 'à', 'y'},
    'de': set(),
    'pt': {'a', 'e', 'o', 'é', 'à'},
    'it': {'a', 'e', 'è', 'i', 'o'},
}
CORE_FUSED = {
    'fr': {"c'est", "j'ai", "n'est", "s'est", "d'accord", "qu'il", "qu'on", "qu'elle", "d'un", "d'une", "l'on", "c'était", "j'étais", "n'a", "n'ai", "m'a", "s'il"},
    'it': {"c'è", "l'ho", "l'ha", "d'accordo", "un'altra", "c'era", "l'hai", "l'hanno", "l'uomo", "l'anno", "l'amore"},
}
# Tatoeba translates English example sentences featuring these recurring names; mask them out
# in Tatoeba (mirroring en_ids.py) while keeping C4/wordfreq counts natural. German writes "Toms" for "Tom's".
TATOEBA_BOILERPLATE = frozenset(('tom', 'mary', 'john', 'boston', 'toms', 'marys', 'johns', 'bostons'))

WORD_RE = re.compile(r"[^\W\d_]+(?:'[^\W\d_]+)*|\d[\d.,:]*|[^\s\w]|_", re.UNICODE)
END_RE = re.compile(r'(?<=[.!?])["\')\]]*\s+')
B = 1 << 16
OB_BASE = 1.087
ASSETS = ROOT_DIR / 'android/app/src/main/assets'
VALID_KEY_RE = {
    'es': re.compile(r'^[a-zñ]{1,28}$'),
    'other': re.compile(r'^[a-z]{1,28}$'),
}


def java_keys(word, keep_enye=False):
    """Exact Python equivalent of Java LetterModel.keys()."""
    lowered = unicodedata.normalize('NFC', word.lower())
    out = []
    for ch in lowered:
        if ch == 'ñ':
            out.append('ñ' if keep_enye else 'n')
        elif ch == 'ł':
            out.append('l')
        elif ch == 'ß':
            out.append('ss')
        elif ch == 'ø':
            out.append('o')
        elif ch == 'œ':
            out.append('oe')
        elif ch == 'æ':
            out.append('ae')
        else:
            for part in unicodedata.normalize('NFD', ch):
                if not unicodedata.combining(part):
                    out.append(part)
    return ''.join(out)


def split_elision(word, elision_set):
    """Splits an FR/IT elided word into (prefix, stem) or None, matching LanguageProfile.splitElision()."""
    if not elision_set:
        return None
    q = word.find("'")
    if q <= 0 or q + 1 >= len(word) or word[q + 1] == "'":
        return None
    pref = word[:q + 1].lower()
    if pref in elision_set:
        return word[:q + 1], word[q + 1:]
    return None


# OpenBoard's Portuguese is older than the spelling reform, in force since 2009. Its rules, for words of any case:
# no trema after g and q (cinquenta), no circumflex on a double vowel (voo, leem), and no accent on the open ei and oi
# of the last syllable but one (ideia, heroico), unless the word ends in r (destróier).
PT_REFORM = (
    (re.compile(r'(?<=[gqGQ])ü'), 'u'),
    (re.compile(r'ôo(?=s?$)'), 'oo'),
    (re.compile(r'êem$'), 'eem'),
    (re.compile(r'éi(?=\w*[aeiouáâãàéêíóôõú])(?!\w*r$)'), 'ei'),
    (re.compile(r'ói(?=\w*[aeiouáâãàéêíóôõú])(?!\w*r$)'), 'oi'),
)
PT_REFORMED = {'feiúra': 'feiura', 'baiúca': 'baiuca', 'pára': 'para', 'pêlo': 'pelo', 'pêlos': 'pelos',
               'pólo': 'polo', 'pólos': 'polos', 'pêra': 'pera'}


def reformed(word, lang):
    """How a word is spelled today, for a list that is older than that."""
    if lang != 'pt' or word.isascii():
        return word
    new = PT_REFORMED.get(word.lower())
    if new is not None:
        return new[0].upper() + new[1:] if word[0].isupper() else new
    for old, today in PT_REFORM:
        word = old.sub(today, word)
    return word


def is_valid_surface(word, lang):
    """Checks that a vocabulary surface form maps cleanly into KeyTree/LetterModel for lang."""
    if not word or '-' in word or '_' in word:
        return False
    if word.count("'") > 1 or word.startswith("'") or word.endswith("'"):
        return False
    if "'" in word and lang not in ELISIONS:
        return False
    bare = word.replace("'", '')
    if not bare or not all(ch.isalpha() for ch in bare):
        return False
    if lang != 'es' and 'ñ' in bare.lower():
        return False
    key = java_keys(bare, keep_enye=(lang == 'es'))
    key_re = VALID_KEY_RE['es'] if lang == 'es' else VALID_KEY_RE['other']
    if not key_re.match(key):
        return False
    if len(key) == 1 and "'" not in word and word.lower() not in SINGLE_LETTERS[lang]:
        return False
    return True


def _sentences(text):
    text = unicodedata.normalize('NFC', text).replace('’', "'").replace('‘', "'").replace('`', "'")
    for sent in END_RE.split(text):
        if sent:
            yield sent


def _forms_worker(args):
    part, lang, elision_set = args
    min_low = 0.30 if lang == 'de' else 0.55
    total = collections.Counter()
    inside = collections.Counter()
    pref_counts = collections.Counter()
    n_tok = 0
    for p in chunks.texts(part):
        for s in _sentences(p):
            t = WORD_RE.findall(s)
            w = [x for x in t if x[0].isalpha()]
            if len(w) < 2:
                continue
            low = sum(x[0].islower() for x in w)
            prose = len(w) >= 3 and low >= min_low * len(w)
            n_tok += len(w)
            first = True
            for x in w:
                xl = x.lower()
                total[xl] += 1
                elided = split_elision(x, elision_set)
                if elided is not None:
                    pref_l = elided[0].lower()
                    pref_counts[pref_l] += 1
                    stem = elided[1]
                    total[stem.lower()] += 1
                    if prose:
                        inside[stem] += 1
                elif prose and not first:
                    inside[x] += 1
                first = False
    return total, inside, pref_counts, n_tok


def pass_forms(lang, workers):
    t0 = time.time()
    elision_set = set(ELISIONS.get(lang, ()))
    out = {}
    with Pool(workers) as pool:
        for src_name, n_parts in ((f'c4_{lang}.jsonl', 32), (f'tatoeba_{lang}.txt', 8)):
            tot = collections.Counter()
            ins = collections.Counter()
            pref = collections.Counter()
            n_tok = 0
            jobs = [(r, lang, elision_set) for r in chunks.ranges(src_name, n_parts)]
            for a, b, c, n in pool.imap_unordered(_forms_worker, jobs):
                tot.update(a)
                ins.update(b)
                pref.update(c)
                n_tok += n
            out[src_name] = (tot, ins, pref)
            print(f'[{lang}] forms {src_name}: {n_tok:,} tokens, {len(tot):,} types ({time.time() - t0:.1f}s)', flush=True)
    with open(f'{WORK}{lang}_forms.pkl', 'wb') as f:
        pickle.dump(out, f)
    return out


def load_openboard(lang):
    path = DOWNLOADS + OPENBOARD_FILES[lang]
    listed = collections.defaultdict(dict)
    offensive = set()
    with gzip.open(path, 'rt', encoding='utf-8') as f:
        for line in f:
            if not line.startswith(' word='):
                continue
            m = re.match(r' word=([^,]+),f=(\d+)(.*)', line)
            if not m:
                continue
            word, freq, rest = m[1], int(m[2]), m[3]
            if freq <= 0 or 'not_a_word=true' in rest:
                continue
            word = reformed(unicodedata.normalize('NFC', word).replace('’', "'"), lang)
            if not is_valid_surface(word, lang):
                continue
            low = word.lower()
            if 'offensive=true' in rest and low not in latin_everyday.EVERYDAY[lang]:
                offensive.add(low)
            listed[low][word] = max(listed[low].get(word, 0), freq)
    return listed, offensive


def merged(counts, lang):
    """The same counts with every word under the way it is spelled today."""
    result = collections.Counter()
    for word, count in counts.items():
        result[reformed(word, lang)] += count
    return result


def slip_of(word, share, letters):
    """Whether a word is no more frequent than the typos of a usual one: a letter more, less, other or swapped."""
    most = 2000 * share(word)
    for i in range(len(word) + 1):
        head, tail = word[:i], word[i:]
        if tail and share(head + tail[1:]) > most:
            return True
        if len(tail) > 1 and share(head + tail[1] + tail[0] + tail[2:]) > most:
            return True
        for c in letters:
            if share(head + c + tail) > most or (tail and share(head + c + tail[1:]) > most):
                return True
    return False


def run_together(word, share, lang):
    """Whether a word is two usual ones without their space: "sinembargo", "porfavor", or "derrepente" with a double r.
    German writes many words as one, so there both have to be among the most usual: "garnicht"."""
    usual, other = (3e-4, 3e-4) if lang == 'de' else (3e-4, 1e-5)
    for i in range(1, len(word)):
        head = share(word[:i])
        for tail in {word[i:], word[i + 1:] if word[i:i + 1] == word[i + 1:i + 2] else word[i:]}:
            rest = share(tail) if len(tail) > 1 else 0
            if min(head, rest) >= other and max(head, rest) >= usual:
                return True
    return False


def build_vocab(lang, forms, vocab_limit=60000, top_phrase_words=40000, known_limit=110000):
    listed, offensive = load_openboard(lang)
    wf = msgpack_min.frequencies(DOWNLOADS + f'wordfreq_{lang}/large_{lang}.msgpack.gz')
    c4_tot, c4_in, c4_pref = forms[f'c4_{lang}.jsonl']
    ta_tot_raw, ta_in_raw, ta_pref = forms[f'tatoeba_{lang}.txt']
    if lang == 'pt':
        wf, c4_tot, c4_in = (merged(counts, lang) for counts in (wf, c4_tot, c4_in))
        ta_tot_raw, ta_in_raw = merged(ta_tot_raw, lang), merged(ta_in_raw, lang)
    ta_tot = collections.Counter({w: c for w, c in ta_tot_raw.items() if w not in TATOEBA_BOILERPLATE})
    ta_in = collections.Counter({w: c for w, c in ta_in_raw.items() if w.lower() not in TATOEBA_BOILERPLATE})
    n4 = max(1, sum(c4_tot.values()))
    nt = max(1, sum(ta_tot.values()))

    ob_weights = {w: max(OB_BASE ** f for f in forms_dict.values()) for w, forms_dict in listed.items()}
    ob_sum = max(1.0, sum(ob_weights.values()))

    elision_list = ELISIONS.get(lang, ())
    elision_set = set(elision_list)

    # Identify unaccented/ASCII-folded forms of accented OpenBoard entries to block web typos.
    ob_folded_accented = set()
    for w_low in listed:
        fa = java_keys(w_low, keep_enye=False)
        if w_low != fa and fa not in listed:
            ob_folded_accented.add(fa)
        # So is "cest" for "c'est".
        bare = fa.replace("'", '')
        if bare != fa and bare not in listed:
            ob_folded_accented.add(bare)

    # In German, OpenBoard sometimes carries both a ß form (Straße) and a minor Swiss ss form (Strasse).
    # Suppress minor ss variants only when the ß form dominates >= 10x in real prose.
    de_suppressed_ss = set()
    by_ascii = collections.defaultdict(list)
    if lang == 'de':
        for w_low in listed:
            if 'ß' in w_low:
                by_ascii[java_keys(w_low, keep_enye=False)].append(w_low)
        for w_low in listed:
            if 'ß' not in w_low and 'ss' in w_low and w_low in by_ascii:
                ss_count = ta_tot[w_low] * 3 + c4_tot[w_low]
                beta_count = max(ta_tot[b] * 3 + c4_tot[b] for b in by_ascii[w_low])
                if beta_count >= 10 * max(1, ss_count):
                    de_suppressed_ss.add(w_low)

    # Split FR/IT apostrophe words in OpenBoard into non-elision words (keep) and elided combos (top fused only).
    ob_keep = {}
    elided_ob = {}
    for w_low, forms_dict in listed.items():
        if w_low in de_suppressed_ss:
            continue
        if "'" in w_low and split_elision(w_low, elision_set) is not None:
            elided_ob[w_low] = forms_dict
        else:
            ob_keep[w_low] = forms_dict

    # Rank top fused contractions (excluding 2-letter collisions like l'a / m'a / n'a / s'a / t'a unless c'è).
    fused_candidates = {}
    core_set = CORE_FUSED.get(lang, set())
    for w_low, forms_dict in elided_ob.items():
        bare_keys = java_keys(w_low.replace("'", ''), keep_enye=False)
        if len(bare_keys) < 3 and w_low not in core_set:
            continue
        share = 0.55 * (ta_tot[w_low] / nt) + 0.30 * (c4_tot[w_low] / n4) + 0.15 * (ob_weights[w_low] / ob_sum)
        if w_low in core_set or (ta_tot[w_low] >= 10 and c4_tot[w_low] >= 50):
            fused_candidates[w_low] = share
    top_fused = {w for w, _ in sorted(fused_candidates.items(), key=lambda x: (-x[1], x[0]))[:350]}
    top_fused |= (core_set & set(elided_ob.keys()))
    for w_low in top_fused:
        ob_keep[w_low] = elided_ob[w_low]

    # Add well-attested modern/spoken words from wordfreq absent from OpenBoard, blocking unaccented typos.
    new_words = set()
    for w, f in wf.items():
        if len(w) < 3 or w != w.lower() or "'" in w:
            continue
        if w in listed or w in ob_folded_accented or w in de_suppressed_ss or w in latin_everyday.MISSPELLED[lang]:
            continue
        if not is_valid_surface(w, lang):
            continue
        fa = java_keys(w, keep_enye=False)
        if fa in ob_folded_accented:
            continue
        if f < (2e-6 if len(w) > 3 else 1e-5):
            continue
        if ta_tot[w] >= 2 or (c4_tot[w] >= 200 and f >= 5e-6):
            new_words.add(w)

    # Ensure single-letter words from LanguageProfile are present.
    for s in SINGLE_LETTERS[lang]:
        if s not in ob_keep and s not in new_words:
            new_words.add(s)

    def wf_share(w_low):
        if w_low in wf:
            # wordfreq counts ß as ss, so "weiss" has the uses of "weiß" as well.
            sharp = [b for b in by_ascii.get(w_low, ()) if b not in wf]
            if sharp:
                c_ss = ta_tot[w_low] * 3 + c4_tot[w_low]
                c_beta = sum(ta_tot[b] * 3 + c4_tot[b] for b in sharp)
                return wf[w_low] * (c_ss / max(1, c_ss + c_beta))
            return wf[w_low]
        if lang == 'de' and 'ß' in w_low:
            folded = w_low.replace('ß', 'ss')
            f = wf.get(folded, 0.0)
            if f > 0:
                c_beta = ta_tot[w_low] * 3 + c4_tot[w_low]
                c_ss = ta_tot[folded] * 3 + c4_tot[folded]
                return f * (c_beta / max(1, c_beta + c_ss))
        return None

    def word_share(w_low):
        ta_s = ta_tot[w_low] / nt
        c4_s = c4_tot[w_low] / n4
        ob_s = ob_weights.get(w_low, 0.0) / ob_sum
        if "'" in w_low and w_low not in wf:
            return max(1e-9, 0.55 * ta_s + 0.30 * c4_s + 0.15 * ob_s)
        f_wf = wf_share(w_low)
        if f_wf is None:
            return max(1e-9, 0.50 * ta_s + 0.30 * c4_s + 0.20 * ob_s)
        boost = 1e-9 if w_low in listed else 0.0
        return max(1e-9, 0.45 * f_wf + 0.30 * ta_s + 0.15 * c4_s + 0.10 * ob_s + boost)

    def cap_forms(w_low, u):
        d = ob_keep.get(w_low, {})
        c_form = w_low[0].upper() + w_low[1:]
        low_mid = 3 * ta_in.get(w_low, 0) + c4_in.get(w_low, 0)
        up_mid = 3 * ta_in.get(c_form, 0) + c4_in.get(c_form, 0)
        t_mid = low_mid + up_mid

        if lang == 'de':
            has_low = w_low in d
            has_cap = c_form in d
            if has_cap and not has_low:
                if t_mid < 8 or up_mid >= 0.35 * t_mid:
                    return [(c_form, u)]
                if low_mid > 0.85 * t_mid:
                    return [(w_low, u)]
                s = min(0.95, max(0.05, up_mid / max(1, t_mid)))
                return [(w_low, u * (1 - s)), (c_form, u * s)]
            if has_low and has_cap:
                if t_mid >= 10:
                    s = up_mid / t_mid
                    if 0.15 <= s <= 0.85:
                        return [(w_low, u * (1 - s)), (c_form, u * s)]
                    return [(c_form, u)] if s > 0.85 else [(w_low, u)]
                return [(c_form, u)] if d[c_form] > d[w_low] else [(w_low, u)]
            if has_low and not has_cap:
                if t_mid >= 15:
                    s = up_mid / t_mid
                    if s >= 0.85:
                        return [(c_form, u)]
                    if 0.15 <= s < 0.85 and up_mid >= 15:
                        return [(w_low, u * (1 - s)), (c_form, u * s)]
                return [(w_low, u)]
            if t_mid >= 15 and up_mid >= 0.80 * t_mid:
                return [(c_form, u)]
            return [(w_low, u)]

        # Non-German: lowercase unless OpenBoard or strong mid-sentence evidence marks it capitalized.
        if not d:
            if t_mid >= 25 and len(w_low) >= 3 and low_mid <= 0.25 * t_mid:
                return [(c_form, u)]
            return [(w_low, u)]
        if w_low not in d:
            best_ob = max(d, key=d.get)
            if t_mid >= 12 and low_mid > 0.70 * t_mid:
                return [(w_low, u)]
            return [(best_ob, u)]
        if t_mid >= 15 and up_mid >= 0.85 * t_mid and len(w_low) >= 3:
            return [(c_form, u)]
        if c_form in d and t_mid >= 40 and len(w_low) >= 3:
            s = up_mid / t_mid
            if 0.25 <= s <= 0.75 and min(low_mid, up_mid) >= 20:
                return [(w_low, u * (1 - s)), (c_form, u * s)]
        return [(w_low, u)]

    # Build distinct surface forms with uses.
    form_weights = {}
    for w_low in sorted(set(ob_keep.keys()) | new_words):
        u = word_share(w_low)
        for surface, w_share in cap_forms(w_low, u):
            form_weights[surface] = form_weights.get(surface, 0.0) + w_share

    # Keep top vocab_limit forms by frequency (always retaining SINGLE_LETTERS).
    ranked = sorted(form_weights.items(), key=lambda item: (-item[1], item[0]))
    kept = {}
    for surface, share in ranked:
        if len(kept) < vocab_limit or surface.lower() in SINGLE_LETTERS[lang]:
            kept[surface] = share

    # Rarer words are only known to exist (?): the keyboard offers none of them, but leaves them as typed.
    def attested(w):
        return 0.5 * ta_tot[w] / nt + 0.5 * c4_tot[w] / n4

    spelled = 'abcdefghijklmnopqrstuvwxyz' + {'es': 'áéíñóúü', 'fr': 'àâçèéêëîïôùûœ', 'de': 'äöüß',
                                              'pt': 'àáâãçéêíóôõú', 'it': 'àèéìòù'}[lang]
    known = {}
    for surface, share in ranked:
        if surface not in kept and surface.lower() not in offensive:
            known[surface] = share
    lowered = {surface.lower() for surface in form_weights}
    for w in sorted(set(ta_tot) | set(wf)):
        if len(w) < 4 or w in lowered or w in listed or "'" in w or w in de_suppressed_ss or w in offensive:
            continue
        if w in latin_everyday.MISSPELLED[lang]:
            continue
        if not is_valid_surface(w, lang) or java_keys(w, keep_enye=False) in ob_folded_accented:
            continue
        if ta_tot[w] < 2 and not (wf.get(w, 0) >= 1e-7 and c4_tot[w] >= 20):
            continue
        # People who write example sentences part their words, unlike the web: "volevate" is no "voleva te" there.
        written = ta_tot[w] >= 12 or 5 * ta_tot[w] >= c4_tot[w]
        if slip_of(w, attested, spelled) or (not written and run_together(w, attested, lang)):
            continue
        # A name or a German noun is written with its capital here, too.
        low_mid, c_form = 3 * ta_in[w] + c4_in[w], w[0].upper() + w[1:]
        up_mid = 3 * ta_in[c_form] + c4_in[c_form]
        known[c_form if up_mid > 2 * low_mid else w] = word_share(w)
    known = dict(sorted(known.items(), key=lambda item: (-item[1], item[0]))[:known_limit])

    # Convert shares to rounded integer uses per billion words.
    entries = []
    for surface, share in kept.items():
        uses = int(pack.two(np.array([share * 1e9]))[0])
        entries.append((surface, max(1, uses), '!' if surface.lower() in offensive else '', False))

    # Determine phrase floor before clamping productive elision prefixes so all 12 FR/IT prefixes get IDs.
    uses_desc = sorted((u for _, u, _, _ in entries), reverse=True)
    if len(uses_desc) > top_phrase_words:
        floor = uses_desc[top_phrase_words] + 1
    else:
        floor = 1

    # Add FR/IT productive elision prefixes with '!' mark and guaranteed phrase IDs.
    for pref in elision_list:
        p_share = max(1e-9, 0.65 * (ta_pref.get(pref, 0) / nt) + 0.35 * (c4_pref.get(pref, 0) / n4))
        uses = max(floor, int(pack.two(np.array([p_share * 1e9]))[0]))
        entries.append((pref, uses, '!', True))
    for surface, share in known.items():
        uses = int(pack.two(np.array([share * 1e9]))[0])
        entries.append((surface, max(1, uses), '?', False))

    # Expand entries into TSV rows (with dual-indexing for es ñ/n and de ß ss/s).
    tsv_map = {}  # (key, surface) -> [uses, mark]
    for surface, uses, mark, is_elision in entries:
        if is_elision:
            primary_key = java_keys(surface[:-1], keep_enye=False)
            keys_list = [primary_key]
        else:
            bare = surface.replace("'", '')
            primary_key = java_keys(bare, keep_enye=(lang == 'es'))
            keys_list = [primary_key]
            if lang == 'es' and 'ñ' in primary_key:
                keys_list.append(primary_key.replace('ñ', 'n'))
            elif lang == 'de' and 'ß' in bare.lower():
                alt_s = java_keys(bare.lower().replace('ß', 's'), keep_enye=False)
                if alt_s != primary_key:
                    keys_list.append(alt_s)

        for key in keys_list:
            pair = (key, surface)
            if pair in tsv_map:
                tsv_map[pair][0] = max(tsv_map[pair][0], uses)
                tsv_map[pair][1] = tsv_map[pair][1] or mark
            else:
                tsv_map[pair] = [uses, mark]

    # Sort strictly by (key, surface) matching Java String.compareTo order.
    rows = []
    for (key, surface), (uses, mark) in sorted(tsv_map.items(), key=lambda kv: (kv[0][0], kv[0][1])):
        rows.append((key, uses, surface, mark))

    # Assign phrase IDs 4..V-1 in exact TSV file order, matching EnglishWords.java.
    form_to_id = {}
    for _, uses, surface, mark in rows:
        if uses >= floor and mark != '?' and surface not in form_to_id:
            if len(form_to_id) + 4 < B:
                form_to_id[surface] = len(form_to_id) + 4
    V = 4 + len(form_to_id)
    assert V <= B, f'V={V} exceeds B={B}'

    # Build lookup maps for Pass 3 tokenization.
    lower_to_id = {}
    cap_to_id = {}
    grouped = collections.defaultdict(list)
    for surface, pid in form_to_id.items():
        grouped[surface.lower()].append((surface, pid))
    for low, items in grouped.items():
        if len(items) == 1:
            lower_to_id[low] = items[0][1]
        else:
            for surface, pid in items:
                if surface == low:
                    lower_to_id[low] = pid
                else:
                    cap_to_id[surface] = pid
            lower_to_id.setdefault(low, items[0][1])
    if lang == 'pt':
        # Texts from before the reform count as well.
        for old in set(forms[f'c4_{lang}.jsonl'][0]) | set(forms[f'tatoeba_{lang}.txt'][0]):
            today = reformed(old, lang)
            if today != old and today in lower_to_id:
                lower_to_id[old] = lower_to_id[today]

    # Build conversational prior P over 0..V-1 (from Tatoeba + vocab uses) for Moore-Lewis weighting.
    p_vec = np.zeros(V, dtype=float)
    surface_uses = {}
    for _, uses, surface, mark in rows:
        if mark == '?':
            continue
        surface_uses[surface] = max(surface_uses.get(surface, 0), uses)
    for surface, pid in form_to_id.items():
        low = surface.lower()
        if surface.endswith("'"):
            p_vec[pid] = max(1.0, ta_pref.get(low, 0) * 1e4 + surface_uses.get(surface, 0) + 0.5)
        else:
            p_vec[pid] = max(1.0, ta_tot.get(low, 0) * 1e4 + surface_uses[surface])
    p_vec[:4] = 0.0
    p_vec /= p_vec.sum()

    vocab = {
        'lang': lang,
        'rows': rows,
        'floor': floor,
        'V': V,
        'form_to_id': form_to_id,
        'lower_to_id': lower_to_id,
        'cap_to_id': cap_to_id,
        'p_vec': p_vec,
        'top_fused': top_fused,
        'surface_uses': surface_uses,
        'offensive': offensive,
    }
    print(
        f'[{lang}] vocab: {len(rows)} TSV rows, {V - 4} numbered forms (floor={floor}), '
        f'{sum(1 for *_, m in rows if m == "!")} marked !, {sum(1 for *_, m in rows if m == "?")} marked ?, '
        f'{len(new_words)} wordfreq additions',
        flush=True,
    )
    return vocab


def _ids_worker(args):
    k, part, lang, lower_to_id, cap_to_id, elision_set, fused_ids = args
    min_low = 0.30 if lang == 'de' else 0.55
    out = []
    push = out.append
    f2_pairs, f2_at = [], []
    f3_triples, f3_at = [], []
    is_chat = part[0].startswith('tatoeba')
    for p in chunks.texts(part):
        for s in _sentences(p):
            t = WORD_RE.findall(s)
            w = [x for x in t if x[0].isalpha()]
            if len(w) < 2:
                continue
            low = sum(x[0].islower() for x in w)
            prose = len(w) >= 3 and low >= min_low * len(w)
            first = True
            push(0)
            prev2, prev1 = 0, 0
            for tok in t:
                ch = tok[0]
                if ch.isalpha():
                    tok_low = tok.lower()
                    if is_chat and tok_low in TATOEBA_BOILERPLATE:
                        push(1)
                        prev2, prev1 = prev1, 1
                        first = False
                        continue
                    elided = split_elision(tok, elision_set)
                    if elided is not None:
                        pref, stem = elided
                        pid = lower_to_id.get(pref.lower(), 1)
                        # Also record incoming transitions to top fused contractions (e.g. c'est, c'è)
                        # so Fixer context scores match after BREAK or preceding words.
                        fid = fused_ids.get(tok_low)
                        if fid is not None:
                            f2_pairs.append(prev1 * B + fid)
                            f2_at.append(len(out))
                            if prev1 != 0:
                                f3_triples.append(prev2 * B * B + prev1 * B + fid)
                                f3_at.append(len(out))
                        sid = (cap_to_id.get(stem) if prose else None)
                        if sid is None:
                            sid = lower_to_id.get(stem.lower(), 1)
                        push(pid)
                        push(sid)
                        prev2, prev1 = pid, sid
                        first = False
                        continue
                    idx = cap_to_id.get(tok) if (prose and not first) else None
                    if idx is None:
                        idx = lower_to_id.get(tok_low, 1)
                    first = False
                    push(idx)
                    prev2, prev1 = prev1, idx
                elif ch.isdigit():
                    push(2)
                    prev2, prev1 = prev1, 2
                    first = False
                else:
                    push(0)
                    prev2, prev1 = 0, 0
    arr = np.array(out, dtype=np.int32)
    npy_path = f'{WORK}{lang}_{part[0].split(".")[0]}_{k}.npy'
    np.save(npy_path, arr)
    f2_arr = np.array(f2_pairs, dtype=np.int64)
    f3_arr = np.array(f3_triples, dtype=np.int64)
    if len(f2_arr) or len(f3_arr):
        np.savez(f'{WORK}{lang}_fused_{k}_{1 if is_chat else 0}.npz', f2=f2_arr, f3=f3_arr,
                 at2=np.array(f2_at, dtype=np.int64), at3=np.array(f3_at, dtype=np.int64))
    return npy_path, (f'{WORK}{lang}_fused_{k}_{1 if is_chat else 0}.npz' if (len(f2_arr) or len(f3_arr)) else None), is_chat, len(arr)


def _merge(keys, counts):
    if len(keys) == 0:
        return np.zeros(0, dtype=np.int64), np.zeros(0, dtype=np.float64)
    o = np.argsort(keys)
    k = keys[o]
    c = counts[o]
    first = np.empty(len(k), dtype=bool)
    first[:1] = True
    np.not_equal(k[1:], k[:-1], out=first[1:])
    at = np.flatnonzero(first)
    return k[at], np.add.reduceat(c, at)


def _classes(a, web, p_vec):
    r = np.where(a >= 4, np.log((p_vec[a] + 1e-9) / (web[a] + 1e-9)), 0.0).clip(-4.0, 4.0)
    r[a == 1] = -1.0
    s = np.cumsum(np.concatenate(([0.0], r)))
    h = 30
    n = len(a)
    lo = np.maximum(np.arange(n) - h, 0)
    hi = np.minimum(np.arange(n) + h, n)
    return (s[hi] - s[lo]) / (hi - lo)


def _count_worker(args):
    i, npy_path, f_path, lang, web, cuts, weights, is_chat, p_vec = args
    a = np.load(npy_path)
    if is_chat:
        w = np.full(len(a), 3.0, dtype=np.float32)
    else:
        m = _classes(a, web, p_vec)
        w = np.asarray(weights, dtype=np.float32)[np.searchsorted(cuts, m)]
    a = a.astype(np.int64)
    placed = w
    keep = np.ones(len(a), dtype=bool)
    keep[1:] = ~((a[1:] == 0) & (a[:-1] == 0))
    a = a[keep]
    w = w[keep]
    u1 = np.bincount(a, weights=w, minlength=B)
    ok2 = a[1:] != 0
    k2, c2 = _merge((a[:-1] * B + a[1:])[ok2], w[1:][ok2])
    ok3 = (a[2:] != 0) & (a[1:-1] != 0)
    k3, c3 = _merge((a[:-2] * B * B + a[1:-1] * B + a[2:])[ok3], w[2:][ok3])
    if f_path is not None and os.path.exists(f_path):
        fz = np.load(f_path)
        f2 = fz['f2']
        f3 = fz['f3']
        if len(f2):
            fk2, fc2 = _merge(f2, placed[fz['at2']].astype(np.float64))
            k2, c2 = _merge(np.concatenate([k2, fk2]), np.concatenate([c2, fc2]))
        if len(f3):
            fk3, fc3 = _merge(f3, placed[fz['at3']].astype(np.float64))
            k3, c3 = _merge(np.concatenate([k3, fk3]), np.concatenate([c3, fc3]))
    np.save(f'{WORK}tmp_{lang}_{i}_k3.npy', k3)
    np.save(f'{WORK}tmp_{lang}_{i}_c3.npy', c3)
    return i, u1, (k2, c2)


def _mergepart_worker(args):
    lang, parts, lo, hi, min_count = args
    ks, cs = [], []
    for i in parts:
        k = np.load(f'{WORK}tmp_{lang}_{i}_k3.npy', mmap_mode='r')
        a, b = np.searchsorted(k, [lo, hi])
        if b > a:
            ks.append(np.array(k[a:b]))
            cs.append(np.array(np.load(f'{WORK}tmp_{lang}_{i}_c3.npy', mmap_mode='r')[a:b]))
    if not ks:
        return np.zeros(0, dtype=np.int64), np.zeros(0, dtype=np.float64)
    k, c = _merge(np.concatenate(ks), np.concatenate(cs))
    keep = c >= min_count
    return k[keep], c[keep]


def count_ngrams(lang, vocab, workers):
    t0 = time.time()
    elision_set = set(ELISIONS.get(lang, ()))
    lower_to_id = vocab['lower_to_id']
    cap_to_id = vocab['cap_to_id']
    p_vec = vocab['p_vec']
    V = vocab['V']

    fused_ids = {}
    for w_low in vocab['top_fused']:
        pid = lower_to_id.get(w_low)
        if pid is not None:
            fused_ids[w_low] = pid

    jobs = []
    idx = 0
    for src_name, n_parts in ((f'c4_{lang}.jsonl', 32), (f'tatoeba_{lang}.txt', 8)):
        for r in chunks.ranges(src_name, n_parts):
            jobs.append((idx, r, lang, lower_to_id, cap_to_id, elision_set, fused_ids))
            idx += 1

    web_files = []
    chat_files = []
    tot_tok = 0
    with Pool(workers) as pool:
        for npy_path, f_path, is_chat, n_arr in pool.imap_unordered(_ids_worker, jobs):
            tot_tok += n_arr
            if is_chat:
                chat_files.append((npy_path, f_path, True))
            else:
                web_files.append((npy_path, f_path, False))

    web_files.sort()
    chat_files.sort()
    print(f'[{lang}] tokenized {tot_tok:,} stream tokens ({time.time() - t0:.1f}s)', flush=True)

    # Compute web unigram distribution W and conversational cuts across web chunks.
    with Pool(workers) as pool:
        u_parts = pool.map(np.load, [p for p, _, _ in web_files])
        u_sum = sum(np.bincount(a, minlength=V) for a in u_parts)
        W = u_sum / max(1.0, float(u_sum.sum()))
        sample = np.concatenate([_classes(a[:1_500_000], W, p_vec) for a in u_parts[:6]])
        del u_parts
        cuts = np.quantile(sample, [0.5, 0.8, 0.93])
        weights = [0.35, 1.0, 2.5, 5.0]
        all_files = web_files + chat_files
        cjobs = [(i, p, fp, lang, W, cuts, weights, ic, p_vec) for i, (p, fp, ic) in enumerate(all_files)]
        U = np.zeros(B, dtype=np.float64)
        ks2, cs2 = [], []
        for _, u1, (k2p, c2p) in pool.imap(_count_worker, cjobs):
            U += u1
            ks2.append(k2p)
            cs2.append(c2p)
        k2, c2 = _merge(np.concatenate(ks2), np.concatenate(cs2))
        del ks2, cs2
        sample3 = np.sort(
            np.concatenate([np.load(f'{WORK}tmp_{lang}_{i}_k3.npy', mmap_mode='r')[::997] for i in range(len(all_files))])
        )
        edges = [0] + list(sample3[np.linspace(0, len(sample3) - 1, 33).astype(int)[1:-1]]) + [1 << 62]
        out3 = pool.map(_mergepart_worker, [(lang, range(len(all_files)), edges[i], edges[i + 1], 1.5) for i in range(32)])

    k3 = np.concatenate([o[0] for o in out3])
    c3 = np.concatenate([o[1] for o in out3])

    # Clean up temporary per-chunk files.
    for p, fp, _ in all_files:
        if os.path.exists(p):
            os.remove(p)
        if fp and os.path.exists(fp):
            os.remove(fp)
    for i in range(len(all_files)):
        for suf in ('k3', 'c3'):
            tmp = f'{WORK}tmp_{lang}_{i}_{suf}.npy'
            if os.path.exists(tmp):
                os.remove(tmp)

    print(f'[{lang}] counted {len(k2):,} bigrams, {len(k3):,} trigrams ({time.time() - t0:.1f}s)', flush=True)
    counts = {'u': U, 'k2': k2, 'c2': c2, 'k3': k3, 'c3': c3, 'p': p_vec, 'web': W}
    np.savez(f'{WORK}{lang}_counts.npz', **counts)
    return counts


def emit_assets(lang, vocab, counts, n2, n3):
    V = vocab['V']
    floor = vocab['floor']
    rows = vocab['rows']

    m = lm.build(lang, n2, n3, adapt=0.4, mix=0.6, z=counts, cont=0.5)
    remap = np.full(B, -1, dtype=np.int64)
    remap[:V] = np.arange(V, dtype=np.int64)
    bin_path = ASSETS / 'phrases' / f'{lang}.bin'
    pack.write(m, remap, V, floor, str(bin_path))

    tsv_path = ASSETS / 'letters' / f'{lang}_words.tsv'
    tsv_path.parent.mkdir(parents=True, exist_ok=True)
    with open(tsv_path, 'w', encoding='utf-8') as f:
        f.write('# keys\tuses per billion words\thow it is written, unless that is just the keys\t! for a word that is never put in place of another, ? for one that is only known to exist\n')
        for key, uses, surface, mark in rows:
            if surface == key:
                line = f'{key}\t{uses}' + (f'\t\t{mark}' if mark else '')
            else:
                line = f'{key}\t{uses}\t{surface}' + (f'\t{mark}' if mark else '')
            f.write(line + '\n')
    print(f'[{lang}] wrote {tsv_path.name} ({tsv_path.stat().st_size:,} bytes, {len(rows):,} entries)', flush=True)

    # Build next-letter table via tools/build_letter_model.py.
    # For es, split dual-indexed ñ/n forms evenly so total word weight isn't doubled.
    letter_weights = collections.defaultdict(float)
    surface_uses = vocab['surface_uses']
    for surface, u in surface_uses.items():
        if surface.endswith("'"):
            continue
        bare = surface.replace("'", '')
        if lang == 'es':
            k_enye = java_keys(bare, keep_enye=True)
            k_plain = java_keys(bare, keep_enye=False)
            if k_enye != k_plain:
                letter_weights[k_enye] += 0.5 * u
                letter_weights[k_plain] += 0.5 * u
            else:
                letter_weights[k_enye] += u
        else:
            letter_weights[java_keys(bare, keep_enye=False)] += u
    total_w = max(1.0, sum(letter_weights.values()))
    norm_weights = [(k, w / total_w) for k, w in letter_weights.items()]
    txt_path = letter_model.write_latin(lang, norm_weights, ASSETS / 'letters')
    print(f'[{lang}] wrote {txt_path.name} ({txt_path.stat().st_size:,} bytes)', flush=True)

    return bin_path, tsv_path, txt_path


def sha256_file(path):
    with open(path, 'rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def build_language(lang, args):
    forms = pass_forms(lang, args.workers)
    vocab = build_vocab(lang, forms, vocab_limit=args.vocab_limit, top_phrase_words=args.phrase_words,
                        known_limit=args.known_words)
    counts = count_ngrams(lang, vocab, args.workers)
    bin_path, tsv_path, txt_path = emit_assets(lang, vocab, counts, args.bigrams, args.trigrams)
    for p in (tsv_path, bin_path, txt_path):
        rel = p.relative_to(ASSETS)
        print(f'  asset {rel}: {p.stat().st_size:,} bytes sha256={sha256_file(p)}', flush=True)


def main():
    parser = argparse.ArgumentParser(description='Offline corpus pipeline for es, fr, de, pt, it.')
    parser.add_argument('langs', nargs='*', default=list(LANGS), help='Languages to process (default: es fr de pt it)')
    parser.add_argument('--fetch', action='store_true', help='Verify and unpack source inputs before building')
    parser.add_argument('--build', action='store_true', help='Build vocabulary, phrase, and letter assets')
    parser.add_argument('--allow-mismatch', action='store_true', help='Forward --allow-mismatch to sources.fetch_sources')
    parser.add_argument('--workers', type=int, default=min(8, os.cpu_count() or 4))
    parser.add_argument('--vocab-limit', type=int, default=60000)
    parser.add_argument('--phrase-words', type=int, default=40000)
    parser.add_argument('--known-words', type=int, default=110000)
    parser.add_argument('--bigrams', type=int, default=180000)
    parser.add_argument('--trigrams', type=int, default=220000)
    args = parser.parse_args()

    for lang in args.langs:
        if lang not in LANGS:
            sys.exit(f'Unsupported language: {lang} (expected one of {LANGS})')

    if not args.fetch and not args.build:
        args.build = True

    if args.fetch:
        only = []
        for lang in args.langs:
            only.extend([f'openboard_{lang}', f'wordfreq_{lang}', f'c4_{lang}', f'tatoeba_{lang}'])
        sources.fetch_sources(only=only, allow_mismatch=args.allow_mismatch)

    if args.build:
        for lang in args.langs:
            build_language(lang, args)


if __name__ == '__main__':
    main()
