// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

/** English and other foreign words in the middle of Vietnamese text. */
final class LoanWords {
  /** Share of single foreign words in Vietnamese sentences. */
  static final double BORROWED = 0.08;
  /** Of those, the words counted in Vietnamese subtitles; the others can be any English word. */
  private static final double COUNTED = 0.4;
  /** Vietnamese sentences borrow "meeting" and "deadline", but hardly "this" or "as". */
  private static final double MOST_BORROWED = 5e-4;

  final KeyTree english, counted;

  LoanWords(KeyTree english, KeyTree counted) {
    this.english = english;
    this.counted = counted;
  }

  /**
   * How likely the next word is this foreign one.
   *
   * @param phrase how likely whole English sentences are here, rather than single words
   */
  double share(String keys, double phrase) {
    double any = english.word(english.find(keys)), here = counted.word(counted.find(keys));
    return BORROWED * (COUNTED * here + (1 - COUNTED) * Math.min(any, MOST_BORROWED)) + phrase * any;
  }

  /** The lowest cost of any English word, for a search of the English list. */
  static double most(double phrase) {
    return BORROWED * (1 - COUNTED) + phrase;
  }
}
