// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;

/** The taps of one word, weighed as each letter key and as the space bar. */
public final class Taps {
  /** The letter keys as typed, one for each tap. */
  public final String keys;
  /** For each tap, the cost of reading it as each of the letters a to z. */
  final float[][] costs;
  /** For each tap, the cost of reading it as the space bar. */
  final float[] space;

  Taps(String keys, float[][] costs, float[] space) {
    this.keys = keys;
    this.costs = costs;
    this.space = space;
  }

  public int size() {
    return costs.length;
  }

  Taps part(int from, int to) {
    return new Taps(
        keys.substring(from, to), Arrays.copyOfRange(costs, from, to), Arrays.copyOfRange(space, from, to));
  }

  /** These taps and then the others. */
  Taps and(Taps others) {
    float[][] all = Arrays.copyOf(costs, costs.length + others.costs.length);
    System.arraycopy(others.costs, 0, all, costs.length, others.costs.length);
    float[] bar = Arrays.copyOf(space, all.length);
    System.arraycopy(others.space, 0, bar, space.length, others.space.length);
    return new Taps(keys + others.keys, all, bar);
  }

  /** The cost of the taps when every key was meant as typed. What is no letter from a to z has none. */
  public float asTyped() {
    float cost = 0;
    for (int i = 0; i < costs.length; i++) {
      int letter = keys.charAt(i) - 'a';
      if (letter >= 0 && letter < costs[i].length) cost += costs[i][letter];
    }
    return cost;
  }
}
