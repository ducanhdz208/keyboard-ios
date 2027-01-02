// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import hu.keyboard.proof.vietnamese.LoanWords;
import hu.keyboard.proof.vietnamese.NextSyllables;
import hu.keyboard.proof.vietnamese.Teencode;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * How likely each letter key is to come next. Looks at every word of the dictionary that starts
 * with the keys typed so far, weighted by how often people use it, at the words before, and at the
 * user's own words. What no word explains falls back to the {@link LetterModel}.
 */
public final class NextKeys {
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
  /** Weight of the words expected after the previous ones, against all words, and the most of them. */
  private static final double EXPECTED = 0.4;
  private static final int MOST = 40;

  /** The chance that the word is over before it has begun, as with a second space in a row. */
  private static final double NOTHING_TYPED = 0.02;
  /** The chance that a word no list has ends after any of its letters. */
  private static final double NOVEL_ENDS = 0.25;
  /** Chinese: what a word counts of which only the first letter is typed, and how often a text is over after a word. */
  private static final double INITIALS = 0.3, TEXT_ENDS = 0.5;

  /** The chance of each letter key, and that the word ends here; does not change once made. */
  public static final class Odds {
    private final float[] logs;
    /** Natural logs of the probability that the word is over, and that it goes on. */
    final float over, open;

    /** @param ends the share of the words that are over, in the same measure as {@code shares} */
    private Odds(double[] shares, double ends) {
      double total = 0;
      for (double share : shares) total += share;
      logs = new float[shares.length];
      for (int i = 0; i < logs.length; i++)
        logs[i] = (float) Math.log(0.99 * (total > 0 ? shares[i] / total : 0) + 0.01 / KeyTree.LETTERS);
      double end = Math.max(0.01, Math.min(0.99, total + ends > 0 ? ends / (total + ends) : 0.5));
      over = (float) Math.log(end);
      open = (float) Math.log(1 - end);
    }

    /** Natural log of the probability of a lowercase letter key. */
    float log(char letter) {
      int i = LetterModel.slot(letter);
      return i < 0 ? logs[logs.length - 1] : logs[i];
    }

    boolean same(Odds other) {
      return other != null && over == other.over && Arrays.equals(logs, other.logs);
    }
  }

  /** What to expect after a text: the keys of likely next words. */
  public static final class Expected {
    public static final Expected NOTHING = new Expected(List.of(), PHRASE_STARTS);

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
  /** The pinyin of Chinese words, which are typed without spaces; null for all other languages. */
  private final KeyTree pinyin;
  private final VietnameseModel vietnamese;
  private final NextSyllables following;
  private final TelexKeys telex;
  /** The keys of the user's own words, kept while the list stays the same. Main thread only. */
  private List<WordMemory.Own> ownWords = List.of();
  private List<TelexKeys.Way> ownKeys = List.of();

  boolean hasWordTree() {
    return english != null;
  }

  /**
   * @param english every English word, or null for a language that has no such list
   */
  public NextKeys(LetterModel letters, KeyTree english) {
    this(letters, english, null, null, null, null);
  }

  /** For typing Vietnamese: the syllables, {@code telex} for their keys, and foreign words. */
  public NextKeys(
      LetterModel letters, LoanWords foreign, VietnameseModel vietnamese, NextSyllables following, TelexKeys telex) {
    this(letters, foreign.english, foreign.counted, vietnamese, following, telex);
  }

  private NextKeys(
      LetterModel letters,
      KeyTree english,
      KeyTree loans,
      VietnameseModel vietnamese,
      NextSyllables following,
      TelexKeys telex) {
    this.letters = letters;
    this.english = english;
    this.loans = loans;
    this.vietnamese = vietnamese;
    this.following = following;
    this.telex = telex;
    pinyin = null;
  }

  /** For typing Chinese. */
  public NextKeys(KeyTree pinyin) {
    this.pinyin = pinyin;
    letters = null;
    english = loans = null;
    vietnamese = null;
    following = null;
    telex = null;
  }

  /** What tends to follow a text, with the words the English engine predicts, best first. */
  public Expected expect(String before, List<String> predicted) {
    if (vietnamese == null) {
      List<TelexKeys.Way> ways = new ArrayList<>();
      double total = 0;
      for (int i = 0; i < predicted.size(); i++) total += 1.0 / (i + 1);
      for (int i = 0; i < predicted.size(); i++) {
        String keys = LetterModel.keys(predicted.get(i).replace("'", "").replace("\u2019", ""));
        if (KeyTree.isKeySequence(keys)) ways.add(new TelexKeys.Way(keys, 1 / (total * (i + 1))));
      }
      return new Expected(ways, 0);
    }
    if (before.isEmpty()) return Expected.NOTHING;
    List<NextSyllables.Next> likely = following.likely(before, MOST);
    double total = 0;
    for (NextSyllables.Next next : likely) total += Math.exp(-next.cost());
    List<TelexKeys.Way> ways = new ArrayList<>();
    for (NextSyllables.Next next : likely) {
      double share = Math.exp(-next.cost()) / total;
      for (TelexKeys.Way way : TelexKeys.ways(vietnamese.base(next.syllable()), vietnamese.tone(next.syllable())))
        ways.add(new TelexKeys.Way(way.keys(), way.share() * share));
    }
    return new Expected(ways, phrase(before));
  }

  /**
   * How likely it is, while typing Vietnamese, that a text goes on with an English sentence: "car"
   * is "cả" after "tất", but itself after "I washed my". A single English word is only borrowed.
   */
  public double phrase(String before) {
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
   * The chance of each letter key after {@code keys}, which is empty at the start of a word, and that the
   * word ends there. For one thread at a time.
   */
  public Odds after(String keys, Expected expected, List<WordMemory.Own> own) {
    if (pinyin != null) return afterPinyin(keys);
    double[] next = new double[LetterModel.KEYS];
    if (own != ownWords) {
      List<TelexKeys.Way> ways = new ArrayList<>();
      for (WordMemory.Own word : own) ways.add(new TelexKeys.Way(keys(word.text()), word.share()));
      ownWords = own;
      ownKeys = ways;
    }
    double mine = 0, ends = 0;
    for (TelexKeys.Way word : ownKeys) {
      mine += word.share();
      if (word.keys().startsWith(keys)) ends += follow(next, word.keys(), keys.length(), word.share());
    }
    double lists = Math.max(0.5, 1 - mine) * (1 - NOVEL);
    double foreign = vietnamese == null ? 1 : LoanWords.BORROWED + expected.phrase;
    double usual = expected.ways.isEmpty() ? 1 : 1 - EXPECTED;
    if (telex != null) ends += add(next, telex.tree, keys, lists * (1 - foreign) * usual);
    if (loans != null) ends += add(next, loans, keys, lists * foreign / 2);
    if (english != null) ends += add(next, english, keys, lists * foreign * (vietnamese == null ? usual : 0.5));
    double likely = lists * (vietnamese == null ? 1 : 1 - foreign) * EXPECTED;
    for (TelexKeys.Way way : expected.ways)
      if (way.keys().startsWith(keys)) ends += follow(next, way.keys(), keys.length(), likely * way.share());
    double novel = (telex == null && english == null ? 1 : NOVEL) * letters.start(keys);
    double[] usually = letters.after(keys);
    for (int i = 0; i < next.length; i++) next[i] += novel * usually[i];
    ends += novel * NOVEL_ENDS;
    if (keys.isEmpty()) ends = NOTHING_TYPED * Arrays.stream(next).sum();
    return new Odds(next, ends);
  }

  /** The same for pinyin, over all ways to part the keys into words, of which the last may still be open. */
  private Odds afterPinyin(String keys) {
    int n = keys.length();
    double[] next = new double[LetterModel.KEYS], parted = new double[n + 1];
    parted[0] = 1;
    double ends = 0;
    for (int from = 0; from <= n; from++) {
      if (parted[from] == 0) continue;
      int node = 0;
      for (int at = from; at < n && node >= 0; at++) {
        int letter = LetterModel.slot(keys.charAt(at));
        node = letter < 0 ? -1 : pinyin.child(node, letter);
        if (node < 0) break;
        parted[at + 1] += parted[from] * (pinyin.word(node) + (at == from ? INITIALS * pinyin.mass(node) : 0));
      }
      if (node < 0) continue;
      double share = parted[from];
      if (from == n && n > 0) {
        ends = share * TEXT_ENDS;
        share -= ends;
      }
      for (int c = node + 1; c < pinyin.after(node); c = pinyin.after(c))
        next[pinyin.letter(c)] += share * pinyin.mass(c);
    }
    if (n == 0) ends = NOTHING_TYPED;
    return new Odds(next, ends);
  }

  /** The keys of one of the user's own words; a word with marks is typed in Telex. */
  private String keys(String word) {
    if (vietnamese == null) return LetterModel.keys(word);
    Telex.Word parts = Telex.parse(word.toLowerCase(Locale.ROOT));
    return TelexKeys.ways(parts.base(), parts.tone()).get(0).keys();
  }

  /** Adds a word to the letters that may come next; returns its share if it is over instead. */
  private static double follow(double[] next, String keys, int typed, double share) {
    if (typed == keys.length()) return share;
    int letter = LetterModel.slot(keys.charAt(typed));
    if (letter >= 0) next[letter] += share;
    return 0;
  }

  /** The same for all words of a tree. */
  private static double add(double[] next, KeyTree tree, String keys, double share) {
    int node = tree.find(keys);
    if (node < 0) return 0;
    for (int c = node + 1; c < tree.after(node); c = tree.after(c))
      next[tree.letter(c)] += share * tree.mass(c);
    return share * tree.word(node);
  }
}
