// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * How likely each letter key is to come next. Looks at every word of the dictionary that starts
 * with the keys typed so far, weighted by how often people use it, at the word before, and at the
 * user's own words. What no word explains falls back to the {@link LetterModel}.
 */
final class NextKeys {
  /** Share of words that no list has, such as a new name. */
  private static final double NOVEL = 0.03;
  /**
   * Share of English sentences while typing Vietnamese: where a text starts, after a Vietnamese
   * word, and once in one.
   */
  private static final double PHRASE_STARTS = 0.08, PHRASE_INSIDE = 0.001, PHRASE_GOES_ON = 0.9;
  /**
   * What a chat word such as "dc" says for Vietnamese, against its share in a chat: little, as "ok" and
   * "hello" open English sentences too.
   */
  private static final double CHAT = 0.01;
  /** The last words that tell the language, and the share of a word that a language does not list. */
  private static final int TELLING = 8;
  private static final double UNLISTED = 1e-7;
  /** Weight of the words expected after the previous one, against all words. */
  private static final double EXPECTED = 0.4;

  /** The chance of each letter key; does not change once made. */
  static final class Odds {
    private final float[] logs;

    private Odds(double[] shares) {
      double total = 0;
      for (double share : shares) total += share;
      logs = new float[shares.length];
      for (int i = 0; i < logs.length; i++)
        logs[i] = (float) Math.log(0.99 * (total > 0 ? shares[i] / total : 0) + 0.01 / KeyTree.LETTERS);
    }

    /** Natural log of the probability of a lowercase letter key. */
    float log(char letter) {
      int i = LetterModel.slot(letter);
      return i < 0 ? logs[logs.length - 1] : logs[i];
    }

    boolean same(Odds other) {
      return other != null && Arrays.equals(logs, other.logs);
    }
  }

  /** What to expect after one word: the keys of likely next words. */
  static final class Expected {
    static final Expected NOTHING = new Expected(List.of(), PHRASE_STARTS);

    final List<TelexKeys.Way> ways;
    /** How likely an English sentence is while typing Vietnamese. */
    final double phrase;

    private Expected(List<TelexKeys.Way> ways, double phrase) {
      this.ways = ways;
      this.phrase = phrase;
    }
  }

  private final LetterModel letters;
  private final KeyTree english, loans;
  private final VietnameseModel vietnamese;
  private final TelexKeys telex;
  /** The keys of the user's own words, kept while the list stays the same. Main thread only. */
  private List<WordMemory.Own> ownWords = List.of();
  private List<TelexKeys.Way> ownKeys = List.of();

  /**
   * @param english every English word, or null for a language that has no such list
   */
  NextKeys(LetterModel letters, KeyTree english) {
    this(letters, english, null, null, null);
  }

  /** For typing Vietnamese: the syllables, {@code telex} for their keys, and foreign words. */
  NextKeys(LetterModel letters, LoanWords foreign, VietnameseModel vietnamese, TelexKeys telex) {
    this(letters, foreign.english, foreign.counted, vietnamese, telex);
  }

  private NextKeys(
      LetterModel letters, KeyTree english, KeyTree loans, VietnameseModel vietnamese, TelexKeys telex) {
    this.letters = letters;
    this.english = english;
    this.loans = loans;
    this.vietnamese = vietnamese;
    this.telex = telex;
  }

  /** What tends to follow a text, with the words the English engine predicts, best first. */
  Expected expect(String before, List<String> predicted) {
    if (vietnamese == null) {
      List<TelexKeys.Way> ways = new ArrayList<>();
      double total = 0;
      for (int i = 0; i < predicted.size(); i++) total += 1.0 / (i + 1);
      for (int i = 0; i < predicted.size(); i++) {
        String keys = LetterModel.keys(predicted.get(i).replace("'", ""));
        if (!keys.isEmpty()) ways.add(new TelexKeys.Way(keys, 1 / (total * (i + 1))));
      }
      return new Expected(ways, 0);
    }
    if (before.isEmpty()) return Expected.NOTHING;
    VietnameseModel.Following following = vietnamese.following(CompositionSession.contextWord(before));
    List<TelexKeys.Way> ways = new ArrayList<>();
    for (int i = 0; i < following.ids.length; i++) {
      int id = following.ids[i];
      for (TelexKeys.Way way : TelexKeys.ways(vietnamese.base(id), vietnamese.tone(id)))
        ways.add(new TelexKeys.Way(way.keys(), way.share() * following.share(i)));
    }
    return new Expected(ways, phrase(before));
  }

  /**
   * How likely it is, while typing Vietnamese, that a text goes on with an English sentence: "car"
   * is "cả" after "tất", but itself after "I washed my". A single English word is only borrowed.
   */
  double phrase(String before) {
    double share = PHRASE_STARTS;
    String[] words = before.split("[^\\p{L}\\p{M}]+");
    for (int i = Math.max(0, words.length - TELLING); i < words.length; i++) {
      if (words[i].isEmpty()) continue;
      String keys = LetterModel.keys(words[i]);
      int syllable = vietnamese.find(words[i]);
      boolean plain = TelexKeys.letters(words[i].toLowerCase(Locale.ROOT));
      double any = plain ? english.word(english.find(keys)) : 0;
      double english = share * (UNLISTED + any);
      double spoken = syllable < 0 ? 0 : vietnamese.probability(syllable);
      // Vietnamese typed without its marks is no English either: "hom nay toi di hoc".
      if (plain) spoken = Math.max(spoken, telex.tree.word(telex.tree.find(keys)));
      spoken = Math.max(spoken, CHAT * Teencode.share(words[i].toLowerCase(Locale.ROOT)));
      double other = (1 - share) * (UNLISTED + LoanWords.borrowed(any) + spoken);
      share = english / (english + other);
      share = share * PHRASE_GOES_ON + (1 - share) * PHRASE_INSIDE;
    }
    return share;
  }

  /**
   * The chance of each letter key after {@code keys}, which is empty at the start of a word. For
   * one thread at a time.
   */
  Odds after(String keys, Expected expected, List<WordMemory.Own> own) {
    double[] next = new double[LetterModel.KEYS];
    if (own != ownWords) {
      List<TelexKeys.Way> ways = new ArrayList<>();
      for (WordMemory.Own word : own) ways.add(new TelexKeys.Way(keys(word.text()), word.share()));
      ownWords = own;
      ownKeys = ways;
    }
    double mine = 0;
    for (TelexKeys.Way word : ownKeys) {
      mine += word.share();
      if (word.keys().startsWith(keys)) follow(next, word.keys(), keys.length(), word.share());
    }
    double lists = Math.max(0.5, 1 - mine) * (1 - NOVEL);
    double foreign = vietnamese == null ? 1 : LoanWords.BORROWED + expected.phrase;
    double usual = expected.ways.isEmpty() ? 1 : 1 - EXPECTED;
    if (telex != null) add(next, telex.tree, keys, lists * (1 - foreign) * usual);
    if (loans != null) add(next, loans, keys, lists * foreign / 2);
    if (english != null) add(next, english, keys, lists * foreign * (vietnamese == null ? usual : 0.5));
    double likely = lists * (vietnamese == null ? 1 : 1 - foreign) * EXPECTED;
    for (TelexKeys.Way way : expected.ways)
      if (way.keys().startsWith(keys)) follow(next, way.keys(), keys.length(), likely * way.share());
    double novel = (telex == null && english == null ? 1 : NOVEL) * letters.start(keys);
    double[] usually = letters.after(keys);
    for (int i = 0; i < next.length; i++) next[i] += novel * usually[i];
    return new Odds(next);
  }

  /** The keys of one of the user's own words; a word with marks is typed in Telex. */
  private String keys(String word) {
    if (vietnamese == null) return LetterModel.keys(word);
    Telex.Word parts = Telex.parse(word.toLowerCase(Locale.ROOT));
    return TelexKeys.ways(parts.base(), parts.tone()).get(0).keys();
  }

  private static void follow(double[] next, String keys, int typed, double share) {
    int letter = typed < keys.length() ? LetterModel.slot(keys.charAt(typed)) : -1;
    if (letter >= 0) next[letter] += share;
  }

  private static void add(double[] next, KeyTree tree, String keys, double share) {
    int node = tree.find(keys);
    if (node < 0) return;
    for (int c = node + 1; c < tree.after(node); c = tree.after(c))
      next[tree.letter(c)] += share * tree.mass(c);
  }
}
