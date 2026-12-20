// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fixes English typos that the LatinIME engine leaves, such as swapped keys ("atlk"), a key hit
 * twice or a missed space bar. Works like {@link TelexFixer}: the word that was meant must explain
 * the taps much better than a new word would.
 */
final class EnglishFixer {
  /** How many times likelier the other word must be, as a natural log. */
  private static final float TYPO = 2, SPLIT = 3;
  /** Share of words that no list has. */
  private static final double NOVEL = 0.02;
  private static final float STRANGE = 12, STRANGE_KEY = 1.2f;
  /** Weight of the words expected after the previous one. */
  private static final double EXPECTED = 0.3;
  private static final int SHORTEST = 2;

  private final KeyTree english;
  private final LetterModel letters;

  EnglishFixer(KeyTree english, LetterModel letters) {
    this.english = english;
    this.letters = letters;
  }

  /**
   * The keys of the word, or of the two words with a space between, that were meant; null when the
   * typed word is better left alone.
   *
   * @param expected the words that usually follow the previous one, best first
   */
  String fix(Taps taps, List<String> expected) {
    if (taps.size() < SHORTEST || !TelexKeys.letters(taps.keys)) return null;
    float novel = cost(NOVEL) + cost(letters.start(taps.keys));
    float asTyped = Math.min(novel, STRANGE + STRANGE_KEY * taps.size()) + taps.asTyped();
    Map<String, Double> likely = new HashMap<>();
    double total = 0;
    for (int i = 0; i < expected.size(); i++) total += 1.0 / (i + 1);
    for (int i = 0; i < expected.size(); i++)
      likely.merge(LetterModel.keys(expected.get(i).replace("'", "")), 1 / (total * (i + 1)), Double::sum);
    Splitter.Word one = best(taps, likely, asTyped - TYPO);
    Splitter.Word two =
        Splitter.split(
            taps,
            Math.min(asTyped, one == null ? Float.POSITIVE_INFINITY : one.cost() + SPLIT) - SPLIT,
            new Splitter.Words() {
              public void starts(KeyDecoder decoder, float limit, Splitter.Word[] best) {
                decoder.starts(
                    english,
                    0,
                    limit,
                    (node, length, costs, from, to) -> {
                      float use = cost(english.word(node));
                      for (int i = from; i <= to; i++)
                        if (best[i] == null || costs[i] + use < best[i].cost())
                          best[i] = new Splitter.Word(decoder.path(length), costs[i] + use);
                    });
              }

              public Splitter.Word rest(Taps rest, String previous, float limit) {
                return best(rest, Map.of(), limit);
              }
            });
    Splitter.Word fix = two != null ? two : one;
    return fix == null || fix.text().equals(taps.keys) ? null : fix.text();
  }

  private Splitter.Word best(Taps taps, Map<String, Double> likely, float limit) {
    KeyDecoder decoder = new KeyDecoder(taps);
    Splitter.Word[] best = {null};
    double usual = likely.isEmpty() ? 1 : 1 - EXPECTED;
    float[] bound = {limit};
    likely.forEach(
        (keys, share) -> {
          float cost = decoder.cost(keys) + cost(EXPECTED * share + usual * english.word(english.find(keys)));
          if (cost < bound[0]) {
            bound[0] = cost;
            best[0] = new Splitter.Word(keys, cost);
          }
        });
    decoder.search(
        english,
        cost(usual),
        bound[0],
        (node, length, cost) -> {
          float whole = cost + cost(usual * english.word(node));
          if (whole < bound[0]) {
            bound[0] = whole;
            best[0] = new Splitter.Word(decoder.path(length), whole);
          }
          return bound[0];
        });
    return best[0];
  }

  private static float cost(double probability) {
    return probability <= 0 ? Float.POSITIVE_INFINITY : (float) -Math.log(probability);
  }
}
