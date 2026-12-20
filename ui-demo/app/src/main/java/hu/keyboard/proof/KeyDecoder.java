// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

/**
 * Finds the words whose keys best explain a series of taps. Besides taps that landed on a
 * neighbouring key it allows for a missed key, an extra one, and two keys in the wrong order. Costs
 * are negative logs of probabilities, so they add up.
 */
final class KeyDecoder {
  /** A key was not hit, or only once where a double letter needs two. */
  private static final float MISSED = 5, MISSED_DOUBLE = 4;
  /** A finger hit a key too many: the same one twice, a neighbouring one, or any other. */
  private static final float EXTRA_SAME = 6, EXTRA_NEAR = 8, EXTRA = 9.5f;
  /** Two fingers came down in the wrong order. */
  private static final float SWAPPED = 4.5f;
  private static final int DEEPEST = 32;
  /** How much worse than the typed keys a word may fit the taps: about two slips. */
  private static final float WORST = 13;
  /** The most keys that a word may have more or less than there are taps. */
  private static final int BAND = 3;

  /** Takes the words found, with the cost of their taps. */
  interface Found {
    /** Returns the highest total cost still of interest. */
    float word(int node, int length, float cost);
  }

  private final int taps;
  /** For each tap, the cost of reading it as each letter. */
  private final float[][] costs;
  private final float[] extra;
  private final float[][] rows;
  private final float most;
  private final char[] path = new char[DEEPEST];

  KeyDecoder(Taps read) {
    String keys = read.keys;
    costs = read.costs;
    taps = read.size();
    most = read.asTyped() + WORST;
    extra = new float[taps];
    for (int i = 0; i < taps; i++)
      extra[i] = Math.min(extra(keys, i, i - 1), extra(keys, i, i + 1));
    rows = new float[DEEPEST + 1][taps + 1];
    for (int j = 1; j <= taps; j++) rows[0][j] = rows[0][j - 1] + extra[j - 1];
  }

  private float extra(String keys, int tap, int other) {
    if (other < 0 || other >= taps) return EXTRA;
    if (keys.charAt(other) == keys.charAt(tap)) return EXTRA_SAME;
    return costs[tap][keys.charAt(other) - 'a'] < EXTRA ? EXTRA_NEAR : EXTRA;
  }

  /** The cost of these keys, or infinity when they are far from the taps. */
  float cost(String keys) {
    if (keys.length() > DEEPEST || Math.abs(keys.length() - taps) > BAND) return Float.POSITIVE_INFINITY;
    int before = -1;
    for (int i = 0; i < keys.length(); i++) {
      int letter = keys.charAt(i) - 'a';
      if (letter < 0 || letter >= KeyTree.LETTERS) return Float.POSITIVE_INFINITY;
      step(i + 1, letter, before);
      before = letter;
    }
    return rows[keys.length()][taps];
  }

  /** The keys of the word just found. */
  String path(int length) {
    return new String(path, 0, length);
  }

  /**
   * Fills the costs of the first taps against a path one key longer, for about as many taps as it
   * has keys; returns the lowest.
   */
  private float step(int depth, int letter, int before) {
    float[] up = rows[depth - 1], row = rows[depth], twoUp = depth > 1 ? rows[depth - 2] : null;
    float missed = letter == before ? MISSED_DOUBLE : MISSED, low = Float.POSITIVE_INFINITY;
    int from = Math.max(0, depth - BAND), to = Math.min(taps, depth + BAND);
    if (from > 0) row[from - 1] = Float.POSITIVE_INFINITY;
    if (to < taps) row[to + 1] = Float.POSITIVE_INFINITY;
    for (int j = from; j <= to; j++) {
      float cost = up[j] + missed;
      if (j > 0) {
        cost = Math.min(cost, up[j - 1] + costs[j - 1][letter]);
        cost = Math.min(cost, row[j - 1] + extra[j - 1]);
      }
      if (twoUp != null && j > 1)
        cost = Math.min(cost, twoUp[j - 2] + SWAPPED + costs[j - 2][letter] + costs[j - 1][before]);
      row[j] = cost;
      low = Math.min(low, cost);
    }
    return low;
  }

  /**
   * Visits every word of a tree whose taps and frequency together can cost less than the limit.
   *
   * @param base cost added to every word of this tree
   */
  void search(KeyTree tree, float base, float limit, Found found) {
    this.limit = limit;
    walk(tree, 0, 1, -1, base, found);
  }

  /** Takes the words that explain the first taps of a longer series. */
  interface Started {
    /** @param costs the cost of the word for each number of first taps {@code from}..{@code to} */
    void word(int node, int length, float[] costs, int from, int to);
  }

  /** Visits every word that can explain some of the first taps within the limit. */
  void starts(KeyTree tree, float base, float limit, Started started) {
    begin(tree, 0, 1, -1, base, limit, started);
  }

  private void begin(
      KeyTree tree, int parent, int depth, int before, float base, float limit, Started started) {
    if (depth > DEEPEST) return;
    for (int c = parent + 1; c < tree.after(parent); c = tree.after(c)) {
      int letter = tree.letter(c);
      float low = step(depth, letter, before);
      if (low > most || low + base + tree.cost(c) > limit) continue;
      path[depth - 1] = (char) ('a' + letter);
      if (tree.ends(c))
        started.word(c, depth, rows[depth], Math.max(1, depth - BAND), Math.min(taps, depth + BAND));
      begin(tree, c, depth + 1, letter, base, limit, started);
    }
  }

  private float limit;

  private void walk(KeyTree tree, int parent, int depth, int before, float base, Found found) {
    if (depth > DEEPEST) return;
    for (int c = parent + 1; c < tree.after(parent); c = tree.after(c)) {
      int letter = tree.letter(c);
      float low = step(depth, letter, before);
      // No word below can be more frequent than everything that passes through here.
      if (low > most || low + base + tree.cost(c) > limit) continue;
      path[depth - 1] = (char) ('a' + letter);
      if (tree.ends(c) && Math.abs(depth - taps) <= BAND)
        limit = Math.min(limit, found.word(c, depth, rows[depth][taps]));
      walk(tree, c, depth + 1, letter, base, found);
    }
  }
}
