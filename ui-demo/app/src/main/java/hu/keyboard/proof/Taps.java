// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.Arrays;

/** The taps of one word, weighed as each letter key and as the space bar. */
final class Taps {
  /** The letter keys as typed, one for each tap. */
  final String keys;
  /** For each tap, the cost of reading it as each of the letters a to z. */
  final float[][] costs;
  /** For each tap, the cost of reading it as the space bar. */
  final float[] space;

  Taps(String keys, float[][] costs, float[] space) {
    this.keys = keys;
    this.costs = costs;
    this.space = space;
  }

  int size() {
    return costs.length;
  }

  Taps part(int from, int to) {
    return new Taps(
        keys.substring(from, to), Arrays.copyOfRange(costs, from, to), Arrays.copyOfRange(space, from, to));
  }

  /** The cost of the taps when every key was meant as typed. */
  float asTyped() {
    float cost = 0;
    for (int i = 0; i < costs.length; i++) cost += costs[i][keys.charAt(i) - 'a'];
    return cost;
  }
}
