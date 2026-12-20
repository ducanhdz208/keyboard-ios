// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.Arrays;

/**
 * Finds two words typed as one, when the finger missed the space bar or hit a letter above it
 * ("cầuvthang" → "cầu thang").
 */
final class Splitter {
  /** Cost of a space that was not tapped at all. */
  private static final float MISSED = 5;
  /** Shorter pieces are too easily something else. */
  private static final int SHORTEST = 2;
  /** Places looked at for the space, the most promising first. */
  private static final int PLACES = 4;

  /** A word and its whole cost. */
  record Word(String text, float cost) {}

  /** The words of a language. */
  interface Words {
    /** Puts the best word for each number of first taps into {@code best}. */
    void starts(KeyDecoder decoder, float limit, Word[] best);

    /** The best word for all taps after another word, or null. */
    Word rest(Taps taps, String previous, float limit);
  }

  private Splitter() {}

  /** The best two words for the taps that cost less than the limit, or null. */
  static Word split(Taps taps, float limit, Words words) {
    int n = taps.size();
    if (n < 2 * SHORTEST) return null;
    Word[] first = new Word[n + 1];
    words.starts(new KeyDecoder(taps), limit, first);
    // Each place twice: with a tap on the space that became a letter, and without any.
    float[] cost = new float[2 * n];
    Integer[] order = new Integer[2 * n];
    for (int i = 0; i < 2 * n; i++) {
      int at = i / 2, next = at + i % 2;
      order[i] = i;
      cost[i] =
          at < SHORTEST || n - next < SHORTEST || first[at] == null
              ? Float.POSITIVE_INFINITY
              : first[at].cost() + (next > at ? taps.space[at] : MISSED);
    }
    Arrays.sort(order, (a, b) -> Float.compare(cost[a], cost[b]));
    Word best = null;
    for (int k = 0; k < Math.min(PLACES, order.length); k++) {
      int i = order[k], at = i / 2;
      if (cost[i] >= limit) break;
      Word rest = words.rest(taps.part(at + i % 2, n), first[at].text(), limit - cost[i]);
      if (rest == null || cost[i] + rest.cost() >= limit) continue;
      limit = cost[i] + rest.cost();
      best = new Word(first[at].text() + " " + rest.text(), limit);
    }
    return best;
  }
}
