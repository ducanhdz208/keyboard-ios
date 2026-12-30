// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexKeys;

/**
 * Fixes English words: slips of the finger, misspellings ("falculty"), a missed space bar, missing
 * apostrophes and capitals ("im", "london") and, with more caution, a real word typed for another.
 * Works like {@link TelexFixer}: it weighs the story that the word was typed as meant against every
 * word that the taps may have been meant for. Each story costs as much as its word is rare after
 * the words before, plus how badly the taps fit. The keyboards of both languages use it, each on a
 * thread of its own.
 */
public final class EnglishFixer {
  /**
   * How many times likelier the other word must be, as a natural log: for a word that no list has,
   * for one that is in use, for two words, and for another way to write the same letters.
   */
  private static final float TYPO = 1, TYPO_KNOWN = 1.5f, SPLIT = 3, SPELLED = 1.2f;
  /**
   * The same for a word in use where the taps lie on other keys only by a missed, extra or
   * swapped one.
   */
  private static final float EDIT_KNOWN = 3;
  /** Share of words that no list has, and how much more often one with a capital is a new name. */
  private static final double NOVEL = 0.005, NAME = 4;
  /**
   * What it adds to a word in small letters that a capital was typed inside a sentence, and to every
   * other word that there were more.
   */
  private static final float CAPITAL = 3, CAPITALS = 4;
  /** What it adds that a new word has the letters of a listed one, and that it is a single letter. */
  private static final float LISTED = 4, SINGLE = 4;
  /** How much more it takes to change a word in use into another form of itself. */
  private static final float FORM = 3;
  /**
   * The most that a word without any pattern can cost, such as the name of a school: so much plus
   * so much for each key.
   */
  private static final float STRANGE = 12, STRANGE_KEY = 1.2f;
  /** The cost of a common misspelling, and how much less it is a new word. */
  private static final float MISSPELLED = 3, NOT_NEW = 4;
  /** The cost of one of the user's own words. */
  private static final float OWN = 8.5f;
  /** The least cost of a word that is not listed but made of one that is, and what that adds. */
  private static final float MADE = 16, MAKING = 2, RARE = 11.5f;
  /**
   * What two words cost more that are not known to follow each other, and the most that the second
   * may cost where the two could also be one new word ("teambuilding").
   */
  private static final float STRANGERS = 4, COMPOUND = 3;
  /** The most that a possessive ending may cost after a word. */
  private static final float WHOSE = 4.5f;
  /** Cost of a word that goes on from what is typed, in the list of suggestions. */
  private static final float LONGER = 2;
  private static final int SHOWN = 4;
  /**
   * How much more than the likeliest word here one may cost in the first search, and how much more
   * in each one after that.
   */
  private static final float NEAR = 9, FURTHER = 4, FURTHEST = 27;
  /** How much likelier another word must be, without any context, for one that is never learned. */
  private static final float SURELY = 3;

  /** What to do with a word, best alternatives first. */
  public static final class Fix {
    static final Fix NONE = new Fix(null, List.of(), false, 0);

    /** What to put in place of the typed word at a space, or null to leave it. */
    public final String word;
    public final List<String> others;
    /** Whether the typed word is one that everybody knows. */
    public final boolean known;
    /** How many times likelier, as a natural log, a word that no list has is meant for another. */
    final float doubt;

    Fix(String word, List<String> others, boolean known, float doubt) {
      this.word = word;
      this.others = others;
      this.known = known;
      this.doubt = doubt;
    }
  }

  /** A way to read the taps: its text, its letter keys and what it costs. */
  private record Guess(String text, String keys, float cost) {}

  private final EnglishWords english;
  private final Phrases phrases;
  private final LetterModel letters;
  private final Mistakes mistakes;
  final LanguageProfile profile;
  /** What a word in small letters costs more for the open one. */
  private float small;
  /** What the words before the typed one make likely, and what the first of two words does. */
  private final Likely here, next;
  /** Looks at a finished word again once the next one is known. */
  public final LookBack again;

  EnglishFixer(EnglishWords english, Phrases phrases, LetterModel letters, Mistakes mistakes) {
    this(english, phrases, letters, mistakes, LanguageProfile.of("en"));
  }

  /** @param letters how words look that no list has */
  public EnglishFixer(
      EnglishWords english,
      Phrases phrases,
      LetterModel letters,
      Mistakes mistakes,
      LanguageProfile profile) {
    this.english = english;
    this.phrases = phrases;
    this.letters = letters;
    this.mistakes = mistakes;
    this.profile = profile;
    here = new Likely(phrases, english.words);
    next = new Likely(phrases, english.words);
    again = new LookBack.English(english, phrases, mistakes, this, profile);
  }

  /**
   * @param typed the word as typed, with its capitals
   * @param taps its letter keys and where they were tapped
   * @param before the text before the word, at least the last two words
   * @param own the user's own words
   */
  public Fix fix(String typed, Taps taps, String before, List<WordMemory.Own> own) {
    boolean capital = !typed.isEmpty() && Character.isUpperCase(typed.charAt(0));
    return fix(typed, taps, before, own, capital && !starts(before));
  }

  /** @param named whether the word is likely a name, and so none in small letters */
  public synchronized Fix fix(String typed, Taps taps, String before, List<WordMemory.Own> own, boolean named) {
    if (typed.isEmpty()) return Fix.NONE;
    String[] elided = profile.splitElision(typed);
    if (elided != null && (english.find(elided[0], true) >= 0 || english.find(typed, false) < 0)) {
      String prefix = elided[0], stem = elided[1];
      String prefixKeys = LetterModel.keys(prefix.replace("'", "").replace("\u2019", ""));
      if (taps.size() > prefixKeys.length() && profile.splitElision(stem) == null) {
        Taps stemTaps = taps.part(prefixKeys.length(), taps.size());
        String stemBefore = appendContext(before, prefix);
        Fix stemFix = fix(stem, stemTaps, stemBefore, own, Character.isUpperCase(stem.codePointAt(0)));
        String fullWord = stemFix.word == null ? null : prefix + cased(stem, stemFix.word);
        List<String> fullOthers = new ArrayList<>(stemFix.others.size());
        for (String other : stemFix.others) fullOthers.add(prefix + cased(stem, other));
        return new Fix(fullWord, List.copyOf(fullOthers), stemFix.known, stemFix.doubt);
      }
    }
    String keys = taps.keys;
    if (!validKeys(keys)) return Fix.NONE;
    WordTree words = english.words;
    int[] context = english.context(before);
    here.after(context[0], context[1]);
    float tapped = taps.asTyped();
    String plain = typed.toLowerCase(Locale.ROOT).replace('\u2019', '\''), meant = mistakes.meant(keys);
    // "ID" and "iOS" are written so on purpose.
    boolean capitals = typed.length() > 1 && !typed.substring(1).equals(typed.substring(1).toLowerCase(Locale.ROOT));
    small = named ? CAPITAL : 0;

    // Typed as meant: the same letters in a list, or a new word.
    float asTyped = unlisted(keys, meant, named);
    boolean known = false, usual = false, exactly = false;
    float listed = Float.POSITIVE_INFINITY;
    float literal = Float.POSITIVE_INFINITY;
    Guess same = null;
    int node = words.tree.find(keys);
    if (node > 0)
      for (int e = words.first(node); e < words.first(node + 1); e++) {
        String text = english.text(e);
        float cost = here.word(e);
        known = true;
        usual |= english.usual(e);
        listed = Math.min(listed, cost);
        exactly |= capitals && text.equals(typed);
        if (text.equals(plain) || text.equals(typed)) literal = Math.min(literal, cost);
        if (!english.rude(e) && !text.endsWith("'") && (same == null || cost < same.cost()))
          same = new Guess(text, keys, cost);
      }
    if (known) asTyped = Math.min(listed, asTyped + LISTED);
    else if (profile.possessive()) same = possessive(keys);
    // Whoever went to the other page of the keyboard for an apostrophe meant it: "child's" is no "children".
    if (profile.possessive()
        && plain.endsWith("'s")
        && literal == Float.POSITIVE_INFINITY
        && owner(keys.substring(0, keys.length() - 1)))
      return new Fix(null, List.of(), true, 0);
    asTyped += tapped;

    List<Guess> guesses = new ArrayList<>();
    KeyDecoder decoder = new KeyDecoder(taps, mistakes);
    // Most words are found close by, which takes a fraction of the time of looking everywhere.
    float most = Math.min(FURTHEST + tapped, asTyped - (known ? 0 : TYPO));
    for (float limit = here.cost(0) + NEAR; guesses.isEmpty(); limit += FURTHER) {
      search(decoder, Math.min(limit, most), guesses);
      if (limit >= most) break;
    }
    int whole = meant == null ? -1 : words.tree.find(meant);
    if (whole > 0)
      for (int e = words.first(whole); e < words.first(whole + 1); e++) {
        float cost = tapped + MISSPELLED + here.word(e) + (named(e) ? 0 : small);
        add(guesses, new Guess(english.text(e), meant, cost));
      }
    for (WordMemory.Own word : own) {
      String path = LetterModel.keys(word.text());
      float cost = decoder.cost(path) + OWN;
      if (cost < asTyped) add(guesses, new Guess(word.text(), path, cost));
    }

    String fix = null;
    Guess best = null;
    for (Guess guess : guesses)
      if (!guess.keys().equals(keys) && (guess.keys().length() > 1 || keys.length() == 1)) {
        best = guess;
        break;
      }
    float written = known ? literal : asTyped - tapped, doubt = known || best == null ? 0 : asTyped - best.cost();
    if (same != null
        && !same.text().equals(plain)
        && written - same.cost() >= SPELLED + (exactly ? CAPITALS : 0)) {
      fix = same.text();
      asTyped = Math.min(asTyped, tapped + same.cost());
    }
    float margin = !known ? TYPO : best != null && slips(best.keys(), taps) ? TYPO_KNOWN : EDIT_KNOWN;
    if (known && best != null && profile.englishMorphology() && forms(keys, best.keys())) margin += FORM;
    if (capitals) margin += CAPITALS;
    if (keys.length() == 1 && best != null && best.keys().length() > 1) margin = SINGLE;
    if (best != null && asTyped - best.cost() >= margin) {
      fix = best.text();
      asTyped = best.cost() + SPLIT;
    }
    if (!known && !capitals && keys.length() > 2) {
      Splitter.Word two = Splitter.split(taps, asTyped - SPLIT, pieces(context[1]));
      if (two != null) {
        fix = two.text();
        doubt = Math.max(doubt, written - (two.cost() - tapped) - SPLIT);
      }
    }
    if (node > 0) complete(node, keys, tapped, guesses);
    List<String> others = new ArrayList<>();
    for (Guess guess : guesses) {
      String text = guess.text();
      if (others.size() < SHOWN && !text.equals(fix) && !text.equals(plain)) others.add(text);
    }
    return new Fix(fix, others, usual, doubt);
  }

  /**
   * Whether a word looks like a misspelling of a usual one wherever it stands: "falculty", but not
   * slang, a name, or Vietnamese without its marks. Typed often, it is still no word of the user's own.
   */
  public boolean misspelled(String word, KeyTargets targets) {
    String keys = word.toLowerCase(Locale.ROOT);
    if (!validKeys(keys) || (profile.telexGuard() && Telex.unmarked(keys))) return false;
    int[][] middles = targets.middles(keys);
    // A capital may only be the start of a sentence, so it does not make a name.
    return fix(keys, targets.read(keys, middles[0], middles[1]), "", List.of(), false).doubt >= SURELY;
  }

  private boolean validKeys(String keys) {
    return profile.acceptsEnye() ? KeyTree.isKeySequence(keys) : TelexKeys.letters(keys);
  }

  /** A word with the capital that the typed one begins with: "l'Etat" is "l'État", as "l'état" is something else. */
  static String cased(String typed, String word) {
    int first = word.codePointAt(0);
    return Character.isUpperCase(typed.codePointAt(0)) && Character.isLowerCase(first)
        ? new StringBuilder().appendCodePoint(Character.toUpperCase(first)).append(word, Character.charCount(first), word.length()).toString()
        : word;
  }

  static String appendContext(String before, String token) {
    if (before.isEmpty() || Character.isWhitespace(before.charAt(before.length() - 1))) return before + token;
    return before + " " + token;
  }

  /** The words most likely to come after a text, best first. */
  List<String> next(String before, int limit) {
    int[] context = english.context(before);
    List<Guess> guesses = new ArrayList<>();
    phrases
        .after(context[0], context[1])
        .each(
            (word, cost) -> {
              if (word < EnglishWords.FIRST) return;
              if (guesses.size() == limit && guesses.get(limit - 1).cost() <= cost) return;
              int entry = english.words.way(english.words.firstWay(word));
              if (!english.target(entry)) return;
              add(guesses, new Guess(english.text(entry), "", cost));
              if (guesses.size() > limit) guesses.remove(limit);
            });
    List<String> result = new ArrayList<>();
    for (Guess guess : guesses) result.add(guess.text());
    return result;
  }

  /** Whether a sentence starts after this text, where the keyboard sets a capital by itself. */
  public static boolean starts(String before) {
    int end = before.length();
    while (end > 0 && before.charAt(end - 1) == ' ') end--;
    return end == 0 || ".!?\n".indexOf(before.charAt(end - 1)) >= 0;
  }

  private boolean named(int entry) {
    return Character.isUpperCase(english.text(entry).charAt(0));
  }

  /** Adds the words that explain the taps for less than the limit, or the best few of them. */
  private void search(KeyDecoder decoder, float most, List<Guess> guesses) {
    WordTree words = english.words;
    float[] limit = {most};
    decoder.search(
        words.tree,
        here,
        most,
        (node, length, cost) -> {
          for (int e = words.first(node); e < words.first(node + 1); e++) {
            float whole = cost + here.word(e) + (named(e) ? 0 : small);
            if (whole < limit[0] && english.target(e))
              add(guesses, new Guess(english.text(e), decoder.path(length), whole));
          }
          if (guesses.size() > SHOWN) limit[0] = Math.min(limit[0], guesses.get(SHOWN).cost());
          return limit[0];
        });
  }

  /** The cost of a word that no list has, which may be made of a listed one or be a misspelling. */
  float unlisted(String keys) {
    return unlisted(keys, mistakes.meant(keys), false);
  }

  private float unlisted(String keys, String meant, boolean name) {
    float cost = novel(keys, name);
    float derived = profile.englishMorphology() ? made(keys) : Float.POSITIVE_INFINITY;
    return meant == null ? Math.min(cost, derived) : cost + NOT_NEW;
  }

  /** The cost of a word without a like. */
  private float novel(String keys, boolean name) {
    float strange = STRANGE + STRANGE_KEY * keys.length();
    return cost(NOVEL * (name ? NAME : 1)) + Math.min(cost(letters.start(keys)), strange);
  }

  /** Whether two words are "section" and "sections", "looked" and "looking". */
  private static boolean forms(String a, String b) {
    int same = 0;
    while (same < a.length() && same < b.length() && a.charAt(same) == b.charAt(same)) same++;
    return same >= 4 && FORMS.contains(a.substring(same)) && FORMS.contains(b.substring(same));
  }

  private static final Set<String> FORMS = Set.of("", "s", "es", "d", "ed", "r", "er", "rs", "ers", "ing", "ly");

  /** Whether the taps lie on the keys of a word or next to them, one for each. */
  private static boolean slips(String keys, Taps taps) {
    if (keys.length() != taps.size()) return false;
    for (int i = 0; i < keys.length(); i++) {
      int slot = KeyTree.slot(keys.charAt(i));
      if (slot < 0 || taps.costs[i][slot] >= KeyTargets.ASTRAY) return false;
    }
    return true;
  }

  /** Whether these are the keys of a word in use, which may own something. */
  private boolean owner(String keys) {
    int node = keys.isEmpty() ? 0 : english.words.tree.find(keys);
    if (node > 0)
      for (int e = english.words.first(node); e < english.words.first(node + 1); e++) if (english.usual(e)) return true;
    return false;
  }

  /** "brians" and "todays": a word that no list has, but whose owner is often named so. */
  private Guess possessive(String keys) {
    int end = keys.length() - 1;
    if (end < 2 || keys.charAt(end) != 's') return null;
    WordTree words = english.words;
    int node = words.tree.find(keys.substring(0, end));
    Guess best = null;
    if (node > 0)
      for (int e = words.first(node); e < words.first(node + 1); e++) {
        float ending = here.then(words.word(e), EnglishWords.POSSESSIVE), cost = here.word(e) + ending;
        String text = english.text(e);
        if (ending > WHOSE || text.indexOf('\'') >= 0) continue;
        if (best == null || cost < best.cost()) best = new Guess(text + "'s", keys, cost);
      }
    return best;
  }

  /**
   * The cost of a word that is not listed but whose other form is: "townhome" next to "townhomes",
   * "reconvicted", or the British "neutralise". The forms of common words are listed themselves, so
   * "begining" is no such word.
   */
  private float made(String keys) {
    float least = Float.POSITIVE_INFINITY;
    for (String[] ending : ENDINGS) {
      int at = keys.length() - ending[0].length();
      if (at > 3 && keys.endsWith(ending[0]) && ending[2].indexOf(keys.charAt(at - 1)) < 0)
        least = Math.min(least, rare(keys.substring(0, at) + ending[1], RARE, ending[0].equals("s")));
    }
    for (String[] variant : VARIANTS) {
      int at = keys.indexOf(variant[0]), end = at + variant[0].length();
      if (at >= 0 && end < keys.length())
        least = Math.min(least, rare(keys.substring(0, at) + variant[1] + keys.substring(end), RARE, false));
    }
    for (String prefix : PREFIXES)
      if (keys.length() > prefix.length() + 4 && keys.startsWith(prefix))
        least = Math.min(least, rare(keys.substring(prefix.length()), 0, false));
    return Math.max(MADE, least) + MAKING;
  }

  /**
   * What a listed word costs without any context; infinite for one that costs too little.
   *
   * @param names whether a name will do, which has a plural but no other forms
   */
  private float rare(String keys, float cost, boolean names) {
    WordTree words = english.words;
    int node = words.tree.find(keys);
    float least = Float.POSITIVE_INFINITY;
    if (node > 0)
      for (int e = words.first(node); e < words.first(node + 1); e++)
        if (english.usual(e) && (names || english.text(e).equals(keys))) least = Math.min(least, words.alone(e));
    return least < cost ? Float.POSITIVE_INFINITY : least;
  }

  /**
   * Endings that turn a listed word into another real one: the typed one, the listed one's, and the
   * letters that never stand before the typed one.
   */
  private static final String[][] ENDINGS = {
    {"s", "", "sxzyh"}, {"", "s", "s"}, {"es", "", "ey"}, {"ed", "", "ecsy"}, {"ed", "e", "ey"}, {"d", "", "y"},
    {"ing", "", "ecs"}, {"ing", "e", ""}, {"er", "", "ecsy"}, {"er", "e", "ey"}, {"ers", "", "ecsy"},
    {"ers", "e", "ey"}, {"ly", "", "ecly"}, {"ness", "", "y"}, {"less", "", "y"}, {"ish", "", "ey"}
  };

  /** British spellings with the American ones. */
  private static final String[][] VARIANTS = {
    {"is", "iz"}, {"our", "or"}, {"ys", "yz"}, {"tre", "ter"},
    {"ll", "l"}, {"ae", "e"}, {"oe", "e"}, {"ogue", "og"}
  };

  private static final String[] PREFIXES = {
    "re", "un", "non", "pre", "post", "anti", "counter", "over", "under", "sub", "super", "multi", "micro",
    "mini", "mega", "semi", "inter", "ultra", "hyper", "bio", "eco", "geo", "neo", "cyber", "auto"
  };

  /** Adds the likeliest words that go on from the typed keys. */
  private void complete(int typed, String keys, float tapped, List<Guess> guesses) {
    float limit = guesses.size() > SHOWN ? guesses.get(SHOWN).cost() : Float.POSITIVE_INFINITY;
    longer(typed, tapped + LONGER, limit, guesses);
  }

  private float longer(int parent, float base, float limit, List<Guess> guesses) {
    WordTree words = english.words;
    for (int c = parent + 1; c < words.tree.after(parent); c = words.tree.after(c)) {
      if (base + here.cost(c) >= limit) continue;
      for (int e = words.first(c); e < words.first(c + 1); e++) {
        float cost = base + here.word(e);
        if (cost >= limit || !english.target(e)) continue;
        add(guesses, new Guess(english.text(e), words.keys(c), cost));
        if (guesses.size() > SHOWN) limit = Math.min(limit, guesses.get(SHOWN).cost());
      }
      limit = longer(c, base, limit, guesses);
    }
    return limit;
  }

  /** The words for two that were typed as one. */
  Splitter.Words pieces(int last) {
    WordTree words = english.words;
    return new Splitter.Words() {
      @Override
      public void starts(KeyDecoder decoder, float limit, Splitter.Word[] best) {
        decoder.starts(
            words.tree,
            here,
            limit,
            (node, length, costs, from, to) -> {
              for (int e = words.first(node); e < words.first(node + 1); e++) {
                if (!piece(e, length)) continue;
                float use = here.word(e);
                for (int i = from; i <= to; i++)
                  if (best[i] == null || costs[i] + use < best[i].cost())
                    best[i] = new Splitter.Word(english.text(e), costs[i] + use);
              }
            });
      }

      @Override
      public Splitter.Word rest(Taps rest, String previous, float limit) {
        int entry = english.find(previous, false);
        next.after(last, entry < 0 ? Phrases.UNKNOWN : words.word(entry));
        boolean small = profile.smallWords().contains(previous.toLowerCase(Locale.ROOT));
        Splitter.Word[] best = {null};
        float[] bound = {limit};
        new KeyDecoder(rest)
            .search(
                words.tree,
                next,
                limit,
                (node, length, cost) -> {
                  for (int e = words.first(node); e < words.first(node + 1); e++) {
                    float use = next.word(e), whole = cost + use + (next.lists(e) ? 0 : STRANGERS);
                    if (whole >= bound[0] || !piece(e, length)) continue;
                    String text = english.text(e);
                    if (!small && use > COMPOUND && !profile.smallWords().contains(text.toLowerCase(Locale.ROOT)))
                      continue;
                    bound[0] = whole;
                    best[0] = new Splitter.Word(text, whole);
                  }
                  return bound[0];
                });
        return best[0];
      }
    };
  }

  /** Whether a word may be one of two. */
  private boolean piece(int entry, int length) {
    if (!english.target(entry)) return false;
    if (length > 1) return true;
    return profile.singleLetterPieces().contains(english.text(entry));
  }

  /** Keeps one guess for each text, the cheapest, sorted by cost. */
  private static void add(List<Guess> guesses, Guess guess) {
    for (int i = 0; i < guesses.size(); i++)
      if (guesses.get(i).text().equals(guess.text())) {
        if (guesses.get(i).cost() <= guess.cost()) return;
        guesses.remove(i);
        break;
      }
    int at = guesses.size();
    while (at > 0 && guesses.get(at - 1).cost() > guess.cost()) at--;
    guesses.add(at, guess);
  }

  private static float cost(double probability) {
    return probability <= 0 ? Float.POSITIVE_INFINITY : (float) -Math.log(probability);
  }
}
