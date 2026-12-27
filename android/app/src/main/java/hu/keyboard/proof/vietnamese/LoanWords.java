// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.util.Set;
import hu.keyboard.proof.typing.EnglishWords;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.Phrases;

/** English and other foreign words in the middle of Vietnamese text. */
public final class LoanWords {
  /** Share of single foreign words in Vietnamese sentences. */
  public static final double BORROWED = 0.08;
  /** Of those, the words counted in Vietnamese subtitles; the others can be any English word. */
  private static final double COUNTED = 0.4;
  /** Vietnamese sentences borrow "meeting" and "deadline", but hardly "this" or "as". */
  private static final double MOST_BORROWED = 5e-4;

  /** Words that the subtitles hardly know, which are older, and the share of each among Vietnamese words. */
  private static final Set<String> TODAY =
      Set.of("ios", "esim", "reset", "lofi", "nerf", "checkin", "mooc", "sis", "air", "taxi");
  private static final double SHARE_TODAY = 2e-5;

  public final KeyTree english, counted;
  private final EnglishWords words;
  private final Phrases phrases;

  public LoanWords(EnglishWords words, Phrases phrases, KeyTree counted) {
    this.words = words;
    this.phrases = phrases;
    this.english = words.words.tree;
    this.counted = counted;
  }

  /** What English goes on with after a text. */
  public Phrases.After after(String before) {
    int[] context = words.context(before);
    return phrases.after(context[0], context[1]);
  }

  /**
   * How likely the next word is this foreign one.
   *
   * @param phrase how likely whole English sentences are here, rather than single words
   * @param after what English goes on with here
   */
  double share(String keys, double phrase, Phrases.After after) {
    return alone(keys) + phrase * follows(keys, after);
  }

  /** How likely the next word is this foreign one, between Vietnamese words. */
  double alone(String keys) {
    double share = counted(keys) + borrowed(english.word(english.find(keys)));
    return today(keys) ? Math.max(share, SHARE_TODAY) : share;
  }

  /** Whether it is one of the words of today, whose keys make only rare syllables: "reset" is hardly "rết". */
  boolean today(String keys) {
    return TODAY.contains(keys);
  }

  /** The same as far as it was counted in Vietnamese subtitles. */
  public double counted(String keys) {
    return BORROWED * COUNTED * counted.word(counted.find(keys));
  }

  /** How likely an English sentence goes on with this word. */
  double follows(String keys, Phrases.After after) {
    int node = english.find(keys);
    double share = 0;
    if (node > 0)
      for (int e = words.words.first(node); e < words.words.first(node + 1); e++)
        share += Math.exp(-after.cost(words.words.word(e), words.words.alone(e)));
    return share;
  }

  /** Whether an English word is written just as its keys, unlike "Los". */
  boolean plain(String keys) {
    int node = english.find(keys);
    if (node > 0)
      for (int e = words.words.first(node); e < words.words.first(node + 1); e++)
        if (words.usual(e) && words.text(e).equals(keys)) return true;
    return false;
  }

  /** Whether a word may take the place of the other one; a swear word only does when it is commoner. */
  boolean replaces(String keys, String other) {
    int node = english.find(keys);
    if (node <= 0 || english.word(node) >= english.word(english.find(other))) return true;
    for (int e = words.words.first(node); e < words.words.first(node + 1); e++)
      if (words.target(e)) return true;
    return words.words.first(node) == words.words.first(node + 1);
  }

  /** The share of an English word among Vietnamese ones, from its share in English. */
  public static double borrowed(double any) {
    return BORROWED * (1 - COUNTED) * Math.min(any, MOST_BORROWED);
  }

  /** The lowest cost of any English word, for a search of the English list. */
  static double most(double phrase) {
    return BORROWED * (1 - COUNTED) + phrase;
  }
}
