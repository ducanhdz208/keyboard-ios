// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fixes typos while typing Vietnamese. It weighs two stories about a finished word: that it was
 * typed as meant, or that the taps were meant for another word. Each story costs as much as its word
 * is rare after the previous one, plus how badly the taps fit. "khpng" turns into "không" because
 * the P lies next to the O and nobody writes "khpng"; a name tapped cleanly stays.
 *
 * <p>The same comparison gives back English words that Telex changed ("tét" → "test").
 */
final class TelexFixer {
  /** How many times likelier the other word must be, as a natural log, to replace what was typed. */
  private static final float TYPO = 2, TYPO_KNOWN = 3.5f, ENGLISH = 1.2f, SPLIT = 4;
  /** The same for an English word that Telex turned into something no list has, as "soon" → "sôn". */
  private static final float ENGLISH_ONLY = -2;
  /** Cost of an order of keys that {@link TelexKeys} does not list. */
  private static final float ODD_ORDER = 6.5f;
  /** Cost of meaning a word that Telex garbled, such as "ừii" for "wifi". */
  private static final float GARBLED = 6;
  /** Cost of typing a mark key twice to get its letter, as "off" for "of"; few do that on purpose. */
  private static final float ESCAPED = 3;
  /** Share of foreign words and of Vietnamese syllables that no list has, and of one chat spelling
   * or word of the user. */
  private static final double NOVEL = 0.02, NOVEL_SYLLABLE = 0.01, OWN = 2e-4;
  /** The most that a word without any pattern can cost, such as the name of a school: so much plus
   * so much for each key. */
  private static final float STRANGE = 12, STRANGE_KEY = 1.2f;
  /** A word in use is only a typo when its taps fit the other word nearly as well; one that only
   * sounds Vietnamese may be a little further off. */
  private static final float FITS = 4.9f, FITS_RARE = 9;
  /** Weight of the word before, whose counts come from written text. */
  private static final double PAIRS = 0.3;
  /** Shorter foreign words are too easily a Vietnamese word with a typo. */
  private static final int LONG_ENOUGH = 4;
  private static final int SHOWN = 6;
  private static final float WIDEST = 14;

  /** Abbreviations and spellings common in Vietnamese chats, which are right as they are. */
  private static final Set<String> CHAT =
      Set.of(
          "afk", "ahihi", "ak", "alo", "bb", "bbi", "bik", "bit", "bn", "bt", "bth", "bthg", "btw",
          "cgai", "cj", "ck", "clg", "cmn", "cmt", "ctrai", "cty", "cv", "cx", "dc", "dhs", "dk",
          "dm", "dmm", "dt", "dth", "ez", "fb", "ftu", "gato", "gd", "gg", "gr", "grr", "gv", "gđ",
          "haha", "hc", "hcm", "hcmut", "hdh", "hehe", "hem", "hic", "hihi", "hmm", "hn", "hnay",
          "hok", "hong", "hoy", "hqa", "hqua", "hsbg", "hsg", "huhu", "hust", "hông", "hơm", "ib",
          "idk", "ig", "ik", "insta", "iu", "ji", "kaka", "kb", "kbh", "kcj", "kg", "kh", "khg",
          "kk", "kkk", "klm", "klq", "ko", "kp", "kq", "kt", "ktx", "lazada", "lm", "lol", "lq",
          "lun", "lz", "lắk", "mess", "mjk", "mk", "mn", "mng", "momo", "ms", "mxh", "nc", "nch",
          "nchung", "neu", "ng", "ngl", "ngta", "ngte", "nhma", "nma", "nt", "ntn", "nv", "nx",
          "ny", "nyc", "oke", "oki", "okie", "okla", "omg", "ph", "pk", "plz", "ptit", "pv", "pắk",
          "qh", "qtr", "qua", "qá", "r", "rcm", "rk", "rùi", "sdt", "shopee", "sn", "stt", "sv",
          "sđt", "tbh", "tgian", "th", "thg", "thik", "thui", "tiktok", "tk", "tks", "tl", "tn",
          "tnao", "tphcm", "tq", "tr", "trc", "trg", "trùi", "ts", "tt", "ttin", "ttoan", "uet",
          "uhm", "uk", "ukie", "ukm", "um", "umm", "vch", "vcl", "vd", "vk", "vkl", "vl", "vn",
          "vnu", "vs", "vđ", "wa", "wow", "wtf", "xl", "xog", "ytb", "zalo", "zui", "đb", "đbqh",
          "đc", "đg", "đhqg", "đhs", "đk", "đkm", "đm", "đmm", "đt", "đth", "đắk", "í");

  /** What to do with a word, best alternatives first. */
  static final class Fix {
    static final Fix NONE = new Fix(null, null, List.of(), true);

    /** The word to put in place of the typed one at a space, or null to leave it. */
    final String word;
    /** The keys that were meant, when each tap stands for one of them; else null. */
    final String keys;
    final List<String> others;
    /** Whether the typed word is in a list, or too short to say. */
    final boolean known;

    Fix(String word, String keys, List<String> others, boolean known) {
      this.word = word;
      this.keys = keys;
      this.others = others;
      this.known = known;
    }
  }

  /** Another reading of the taps: its whole cost, and the part of it for the taps alone. */
  private record Guess(String text, String keys, float cost, float taps) {}

  private final VietnameseModel model;
  private final TelexKeys telex;
  private final LoanWords foreign;
  private final NextKeys next;
  private final LetterModel letters, englishLetters;

  TelexFixer(
      VietnameseModel model,
      TelexKeys telex,
      LoanWords foreign,
      NextKeys next,
      LetterModel letters,
      LetterModel englishLetters) {
    this.model = model;
    this.telex = telex;
    this.foreign = foreign;
    this.next = next;
    this.letters = letters;
    this.englishLetters = englishLetters;
  }

  /**
   * @param typed the word as Telex composed it
   * @param taps the letter keys behind it and where they were tapped
   * @param previous the word before, or ""
   */
  Fix fix(String typed, Taps taps, String previous, WordMemory memory) {
    String keys = taps.keys, text = typed.toLowerCase(Locale.ROOT);
    if (keys.length() < 2 || !TelexKeys.letters(keys)) return Fix.NONE;
    float tapped = taps.asTyped();
    double phrase = next.phrase(previous);
    float here = cost(1 - LoanWords.BORROWED - phrase);
    VietnameseModel.Following following = model.following(previous);

    // Typed as meant: a syllable, a word without its marks, the user's own word, or a new one.
    boolean changed = !text.equals(keys);
    Telex.Word parts = Telex.parse(text);
    int syllable = model.find(text);
    if (syllable >= 0 && changed && !model.real(syllable)) syllable = -1;
    boolean sounds = Telex.sounds(parts.base(), parts.tone(), false);
    boolean known = memory.knows(text) || CHAT.contains(text);
    float strange = STRANGE + STRANGE_KEY * keys.length();
    float foreignNovel = Math.min(strange, cost(NOVEL) + cost(englishLetters.start(keys)));
    float asTyped = Math.min(strange, cost(NOVEL_SYLLABLE) + cost(letters.start(keys)));
    if (syllable >= 0) asTyped = Float.POSITIVE_INFINITY; // Not new, so only as likely as listed.
    else if (!changed) asTyped = Math.min(asTyped, foreignNovel);
    else if (TelexKeys.letters(text))
      asTyped = Math.min(asTyped + GARBLED, ESCAPED + cost(foreign.share(text, phrase)));
    else if (!sounds && !Telex.onlyD(text)) asTyped += GARBLED;
    if (known) asTyped = Math.min(asTyped, cost(OWN));
    int node = telex.tree.find(keys);
    if (node > 0 && telex.tree.ends(node))
      for (int e = telex.first(node); e < telex.first(node + 1); e++) {
        int s = telex.syllable(e);
        boolean bare = !changed && VietnameseModel.fold(model.text(s)).equals(text);
        if (s == syllable || bare) {
          known = true;
          asTyped = Math.min(asTyped, here + telex.cost(e) + cost(following.probability(s, PAIRS)));
        }
      }
    if (syllable >= 0) {
      asTyped = Math.min(asTyped, here + ODD_ORDER + cost(following.probability(syllable, PAIRS)));
      if (model.probability(syllable) > 2e-7) known = true;
    }
    float foreignCost = cost(foreign.share(keys, phrase));
    if (!changed && foreignCost < Float.POSITIVE_INFINITY) {
      known = true;
      asTyped = Math.min(asTyped, foreignCost);
    }
    asTyped += tapped;

    List<Guess> guesses = new ArrayList<>();
    if (changed) {
      // A real syllable only gives way to a word known to be foreign.
      float raw = syllable < 0 ? Math.min(foreignCost, foreignNovel) : foreignCost;
      if (memory.knows(keys) || CHAT.contains(keys)) raw = Math.min(raw, cost(OWN));
      if (raw < Float.POSITIVE_INFINITY) guesses.add(new Guess(keys, keys, raw + tapped, tapped));
    }
    KeyDecoder decoder = new KeyDecoder(taps);
    float[] limit = {asTyped + 4};
    for (int id : following.ids)
      if (model.real(id)) for (TelexKeys.Way way : TelexKeys.ways(model.base(id), model.tone(id))) {
        float own = decoder.cost(way.keys());
        float cost = own + here + cost(way.share()) + cost(following.probability(id, PAIRS));
        if (cost < limit[0]) add(guesses, new Guess(model.text(id), way.keys(), cost, own));
      }
    float base = here + (following.ids.length == 0 ? 0 : cost(1 - PAIRS));
    decoder.search(
        telex.tree,
        base,
        limit[0],
        (found, length, cost) -> {
          for (int e = telex.first(found); e < telex.first(found + 1); e++) {
            int s = telex.syllable(e);
            if (!model.real(s)) continue;
            float total = base + cost + telex.cost(e) + cost(model.probability(s));
            if (total < limit[0]) add(guesses, new Guess(model.text(s), decoder.path(length), total, cost));
          }
          if (guesses.size() >= 2 * SHOWN) limit[0] = Math.min(limit[0], guesses.get(SHOWN).cost() + 1);
          return limit[0];
        });
    if (keys.length() >= LONG_ENOUGH && foreignCost == Float.POSITIVE_INFINITY) {
      KeyDecoder.Found loan =
          (found, length, cost) -> {
            String word = decoder.path(length);
            float total = cost + cost(foreign.share(word, phrase));
            if (length >= LONG_ENOUGH && total < limit[0]) add(guesses, new Guess(word, word, total, cost));
            return limit[0];
          };
      decoder.search(foreign.counted, cost(LoanWords.BORROWED), limit[0], loan);
      decoder.search(foreign.english, cost(LoanWords.most(phrase)), limit[0], loan);
    }
    // Another way to type the same word may explain the taps better.
    for (Guess guess : guesses) if (guess.text().equals(text)) asTyped = Math.min(asTyped, guess.cost());

    String fix = null, meant = null;
    List<String> others = new ArrayList<>();
    for (Guess guess : guesses) {
      if (guess.text().equals(text)) continue;
      if (fix == null && others.isEmpty()) {
        float margin = known ? TYPO_KNOWN : TYPO;
        if (guess.text().equals(keys))
          margin = known || foreignCost == Float.POSITIVE_INFINITY ? ENGLISH : ENGLISH_ONLY;
        float fits = known ? FITS : changed && sounds ? FITS_RARE : Float.POSITIVE_INFINITY;
        if (guess.taps() - tapped < fits && asTyped - guess.cost() >= margin) {
          fix = guess.text();
          meant = guess.keys();
          continue;
        }
      }
      if (others.size() < SHOWN && guess.cost() < guesses.get(0).cost() + WIDEST) others.add(guess.text());
    }
    if (!known) {
      float best = fix == null ? asTyped : guesses.get(0).cost() + SPLIT;
      Splitter.Word two = Splitter.split(taps, Math.min(asTyped, best) - SPLIT, syllables);
      if (two != null) {
        if (fix != null) others.add(0, fix);
        return new Fix(two.text(), null, others, false);
      }
    }
    return new Fix(fix, meant != null && meant.length() == keys.length() ? meant : null, others, known);
  }

  /** Vietnamese syllables for two words typed as one. */
  private final Splitter.Words syllables =
      new Splitter.Words() {
        @Override
        public void starts(KeyDecoder decoder, float limit, Splitter.Word[] best) {
          decoder.starts(
              telex.tree,
              0,
              limit,
              (node, length, costs, from, to) -> {
                for (int e = telex.first(node); e < telex.first(node + 1); e++) {
                  int s = telex.syllable(e);
                  if (!model.real(s)) continue;
                  float use = telex.cost(e) + cost(model.probability(s));
                  for (int i = from; i <= to; i++)
                    if (best[i] == null || costs[i] + use < best[i].cost())
                      best[i] = new Splitter.Word(model.text(s), costs[i] + use);
                }
              });
        }

        @Override
        public Splitter.Word rest(Taps taps, String previous, float limit) {
          KeyDecoder decoder = new KeyDecoder(taps);
          VietnameseModel.Following following = model.following(previous);
          Splitter.Word[] best = {null};
          float[] bound = {limit};
          for (int id : following.ids)
            if (model.real(id)) for (TelexKeys.Way way : TelexKeys.ways(model.base(id), model.tone(id))) {
              float cost = decoder.cost(way.keys()) + cost(way.share() * following.probability(id, PAIRS));
              if (cost < bound[0]) {
                bound[0] = cost;
                best[0] = new Splitter.Word(model.text(id), cost);
              }
            }
          float base = following.ids.length == 0 ? 0 : cost(1 - PAIRS);
          decoder.search(
              telex.tree,
              base,
              bound[0],
              (node, length, taken) -> {
                for (int e = telex.first(node); e < telex.first(node + 1); e++) {
                  int s = telex.syllable(e);
                  float cost = base + taken + telex.cost(e) + cost(model.probability(s));
                  if (!model.real(s) || cost >= bound[0]) continue;
                  bound[0] = cost;
                  best[0] = new Splitter.Word(model.text(s), cost);
                }
                return bound[0];
              });
          return best[0];
        }
      };

  /** Keeps one guess for each word, the cheapest, sorted by cost. */
  private static void add(List<Guess> guesses, Guess guess) {
    for (int i = 0; i < guesses.size(); i++)
      if (guesses.get(i).text().equals(guess.text())) {
        if (guesses.get(i).cost() <= guess.cost()) return;
        guesses.remove(i);
        break;
      }
    int at = 0;
    while (at < guesses.size() && guesses.get(at).cost() <= guess.cost()) at++;
    guesses.add(at, guess);
  }

  private static float cost(double probability) {
    return probability <= 0 ? Float.POSITIVE_INFINITY : (float) -Math.log(probability);
  }
}
