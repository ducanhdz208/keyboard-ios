# SPDX-License-Identifier: GPL-3.0-only
"""Builds the Chinese word and phrase tables in the app's assets. See data/chinese/README.md.
Usage: KEYBOARD_DATA=/folder/outside/the/repository tools/chinese/build.py count|model"""
import collections, glob, gzip, json, math, multiprocessing, os, pickle, re, sys, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'auto_correct'))
import numpy as np
from paths import DOWNLOADS, ROOT, WORK


def setting(name, usual):
    """Settings can be changed from outside, to compare them with bench/chinese/run.sh."""
    return type(usual)(os.environ.get(name, usual))


LONGEST = 8        # characters of a word
SPECIAL = 3        # the signs of Phrases, before the numbers of the words
MAGIC = 0x4b425a48  # of words.bin
SIZE = 1 << 16     # the numbers that Phrases has
WORDS = setting('WORDS', 300000)
PAIRS, TRIPLES = setting('PAIRS', 900000), setting('TRIPLES', 400000)
DISCOUNT = setting('DISCOUNT', 1.5)   # taken off each count, as rare pairs say little
BLEND = setting('BLEND', .15)          # share of the dictionary's own counts in how often a word is used
ADAPT = setting('ADAPT', .3)          # how far the counts of pairs are moved toward that
WEIGHTS = {'web': setting('WEB', .2), 'chat': setting('CHAT', 1.), 'films': setting('FILMS', 2.)}
COMMON = set('的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里')
TOKEN = re.compile(r'[\u3400-\u9fff]+|[A-Za-z]+|\d[\d.,:/%]*|[^\s\w]|\n')
SENTENCE = re.compile('[\u4e00-\u9fff][，。？！；：,?!]')
# Much of the web text advertises gambling and the like.
SPAM = re.compile('彩票|棋牌|投注|时时彩|博彩|真钱|娱乐城|赌|快三|快乐十分|凯发|亚博|捕鱼|老虎机|开奖|六合|下注|牛牛|百家乐|'
                  '体育app|江泽民|三国群英传|版权所有|私服|代开|发票|成人|色情|做爱|美女视频')


def dictionary():
    """Each word with the weight of every reading."""
    found = collections.defaultdict(dict)
    for name in ('8105', 'base', 'ext'):
        on = False
        for line in open(f'{DOWNLOADS}rime-ice/{name}.dict.yaml', encoding='utf-8'):
            line = line.rstrip('\n')
            if line == '...':
                on = True
            elif on and line and line[0] != '#':
                word, reading, *rest = line.split('\t')
                parts = reading.split()
                if len(word) <= LONGEST and len(parts) == len(word) and all(re.fullmatch('[a-z]*[aeiouv][a-z]*', r) for r in parts):
                    found[word].setdefault(reading, max(float(rest[0]) if rest and rest[0] else 1, 1))
    return found


def jobs():
    """The text in parts of about the same size: the kind, the file, and which of so many lines."""
    web = [('web', f, 0, 1) for f in sorted(glob.glob(DOWNLOADS + 'c4-zh.*.json.gz'))]
    chat = [('chat', DOWNLOADS + 'lccc_base_train.jsonl.gz', i, 24) for i in range(24)]
    films = [('films', DOWNLOADS + 'opensubtitles_zh_cn.txt.gz', i, 12) for i in range(12)]
    return web + chat + films


def texts(job, every=1):
    """Readable text in simplified characters."""
    kind, file, part, parts = job
    with gzip.open(file, 'rt', encoding='utf-8', errors='replace') as lines:
        for i, line in enumerate(lines):
            if i % (parts * every) != part * every:
                continue
            if kind == 'films':
                yield line
            elif kind == 'chat':
                yield re.sub('(?<=[^A-Za-z]) | (?=[^A-Za-z])', '', '\n'.join(json.loads(line)))
            else:
                text = json.loads(line)['text']
                letters = re.findall('[\u4e00-\u9fff]', text)
                if '\ufffd' in text or len(letters) < 50 or sum(c in COMMON for c in letters) < .12 * len(letters) \
                        or len(SPAM.findall(text)) > 1:
                    continue
                yield '\n'.join(l for l in text.split('\n') if SENTENCE.search(l))  # No menus and titles.


def prepare(uses):
    """What the workers need to cut text into words: the cost of each word and every beginning of one."""
    global cost, starts
    total = sum(uses.values())
    cost = {w: math.log(total / n) for w, n in uses.items()}
    starts = {w[:i] for w in uses for i in range(1, len(w) + 1)}


def cut(text):
    n = len(text)
    best, back = [0.] + [1e9] * n, [0] * (n + 1)
    for i in range(n):
        b = best[i]
        if b + 25 < best[i + 1]:  # a character that no word has
            best[i + 1], back[i + 1] = b + 25, i
        for j in range(i + 1, min(n, i + LONGEST) + 1):
            w = text[i:j]
            if w not in starts:
                break
            c = cost.get(w)
            if c is not None and b + c < best[j]:
                best[j], back[j] = b + c, i
    words = []
    while n:
        words.append(text[back[n]:n])
        n = back[n]
    return words[::-1]


def tally(job):
    found = collections.Counter()
    for text in texts(job, 12):
        for run in re.findall('[\u3400-\u9fff]+', text):
            found.update(cut(run))
    return job[0], found


def stream(a):
    i, job = a
    out = []
    for text in texts(job):
        out.append(0)
        for t in TOKEN.findall(text):
            if '\u3400' <= t[0] <= '\u9fff':
                out.extend(number.get(w, 1) for w in cut(t))
            else:
                out.append(2 if t[0].isdigit() else 1 if t[0].isalpha() else 0)
    out = np.array(out, np.int64)
    out = out[np.concatenate(([True], (out[1:] != 0) | (out[:-1] != 0)))]
    u = np.bincount(out, minlength=highest).astype(float)
    out = np.where(out < SIZE, out, 1)
    k2 = (out[:-1] * SIZE + out[1:])[out[1:] != 0]
    k3 = ((out[:-2] * SIZE + out[1:-1]) * SIZE + out[2:])[(out[2:] != 0) & (out[1:-1] != 0)]
    np.savez(f'{WORK}zh_part_{i}.npz', u=u, k2=np.sort(k2), k3=np.sort(k3))
    return i, job[0], len(out)


def merged(parts, name, least):
    keys, counts = np.unique(np.concatenate([p[name] for p in parts]), return_counts=True)
    return keys[counts >= least], counts[counts >= least].astype(np.float32)


def kind_counts(a):
    kind, numbers = a
    parts = [np.load(f'{WORK}zh_part_{i}.npz') for i in numbers]
    k2, c2 = merged(parts, 'k2', 2)
    k3, c3 = merged(parts, 'k3', 3)
    np.savez(f'{WORK}zh_{kind}.npz', u=sum(p['u'] for p in parts), k2=k2, c2=c2, k3=k3, c3=c3)
    return kind, len(k2), len(k3)


def count():
    global number, highest
    fork, began = multiprocessing.get_context('fork'), time.time()
    say = lambda *what: print(*what, round(time.time() - began), 's', flush=True)
    readings = dictionary()
    total = sum(sum(r.values()) for r in readings.values())
    own = {w: sum(r.values()) / total for w, r in readings.items()}
    uses = own
    for _ in range(2):  # Once more, now that the text says how often each word is used.
        prepare(uses)
        found = collections.defaultdict(collections.Counter)
        with fork.Pool(8) as pool:
            for kind, c in pool.imap_unordered(tally, jobs()):
                found[kind].update(c)
        uses = {w: .3 * n for w, n in own.items()}
        for c in found.values():
            whole = sum(c.values())
            for w in uses:
                uses[w] += .7 / len(found) * c[w] / whole
    say('first looks')
    chosen = sorted((w for w in uses if len(w) > 1), key=lambda w: -uses[w])
    chosen = sorted([w for w in uses if len(w) == 1] + chosen[:WORDS], key=lambda w: (-uses[w], w))
    prepare({w: uses[w] for w in chosen})
    number = {w: i + SPECIAL for i, w in enumerate(chosen)}
    highest = max(SIZE, len(chosen) + SPECIAL)
    numbers, sizes = collections.defaultdict(list), collections.Counter()
    with fork.Pool(8) as pool:
        for i, kind, n in pool.imap_unordered(stream, list(enumerate(jobs()))):
            numbers[kind].append(i)
            sizes[kind] += n
    say('words of text:', dict(sizes))
    with fork.Pool(3) as pool:
        for done in pool.imap_unordered(kind_counts, numbers.items()):
            say('pairs and triples:', done)
    for i in range(len(jobs())):
        os.remove(f'{WORK}zh_part_{i}.npz')
    p = np.zeros(highest)
    p[SPECIAL:SPECIAL + len(chosen)] = [own[w] for w in chosen]
    np.save(WORK + 'zh_own.npy', p)
    pickle.dump((chosen, {w: readings[w] for w in chosen}), open(WORK + 'zh_words.pkl', 'wb'))


def weighted():
    """The counts of all kinds of text together."""
    kinds = {k: np.load(f'{WORK}zh_{k}.npz') for k, w in WEIGHTS.items() if w > 0}
    result = {'u': sum(WEIGHTS[k] * z['u'] for k, z in kinds.items())}
    for keys, counts in ('k2', 'c2'), ('k3', 'c3'):
        k = np.concatenate([z[keys] for z in kinds.values()])
        c = np.concatenate([WEIGHTS[name] * z[counts] for name, z in kinds.items()])
        result[keys], at = np.unique(k, return_inverse=True)
        result[counts] = np.bincount(at, weights=c).astype(np.float32)
    own = np.load(WORK + 'zh_own.npy')
    spoken = result['u'].copy()
    spoken[:SPECIAL] = 0
    spoken += .1
    spoken[:SPECIAL] = 0
    result['p'] = BLEND * own / own.sum() + (1 - BLEND) * spoken / spoken.sum()
    return result


def model():
    from lm import build
    from pack import write
    chosen, readings = pickle.load(open(WORK + 'zh_words.pkl', 'rb'))
    m = build('zh', PAIRS, TRIPLES, adapt=ADAPT, mix=1., z=weighted(), D2=DISCOUNT, D3=DISCOUNT)
    assets = os.environ.get('OUT', ROOT) + '/android/app/src/main/assets/'
    write(m, np.arange(SIZE), SIZE, 0, assets + 'phrases/zh.bin')
    os.makedirs(assets + 'chinese', exist_ok=True)
    ways = []
    for i, word in enumerate(chosen):
        alone = -math.log(max(1e-9, m.p1[i + SPECIAL]))
        total = sum(readings[word].values())
        for reading, n in readings[word].items():
            if n / total > .001:
                ways.append((reading.split(), alone - math.log(n / total), i))
    write_words(assets + 'chinese/words.bin', chosen, ways)


def write_words(file, chosen, ways):
    """The words, and the tree of their syllables as PinyinWords.java holds it, so that the app has nothing to sort."""
    syllables = sorted({s for reading, _, _ in ways for s in reading})
    place = {s: i for i, s in enumerate(syllables)}
    ways = sorted(([place[s] for s in reading], cost, word) for reading, cost, word in ways)
    # Level by level, so that the children of a node get numbers in a row.
    nodes, syllable, children, last = [(0, len(ways), 0)], [0], [], []
    for first, end, depth in nodes:  # It grows meanwhile.
        i = first
        while i < end and len(ways[i][0]) == depth:
            i += 1
        last.append(i)
        children.append(len(nodes))
        while i < end:
            start, s = i, ways[i][0][depth]
            while i < end and ways[i][0][depth] == s:
                i += 1
            nodes.append((start, i, depth + 1))
            syllable.append(s)
    children.append(len(nodes))
    steps = lambda numbers: np.diff(np.array(numbers, np.int64), prepend=0).astype('>i4').tobytes()
    texts = ['\n'.join(syllables).encode(), ''.join(chosen).encode()]
    with open(file, 'wb') as out:
        out.write(np.array([MAGIC, len(chosen), len(ways), len(nodes), *map(len, texts)], '>i4').tobytes())
        out.write(b''.join(texts))
        out.write(bytes(len(w.encode('utf-16-be')) // 2 for w in chosen))
        out.write(steps(children) + steps([n[0] for n in nodes]) + steps(last))
        out.write(np.array(syllable, '>i2').tobytes())
        out.write(np.array([w[2] for w in ways], '>i4').tobytes())
        out.write(np.array([round(w[1] * 2000) for w in ways], '>u2').tobytes())


if __name__ == '__main__':
    {'count': count, 'model': model}[sys.argv[1]]()
