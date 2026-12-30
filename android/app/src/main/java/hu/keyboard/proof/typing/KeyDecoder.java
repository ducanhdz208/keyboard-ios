// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;

/**
 * Finds the words whose keys best explain a series of taps. Besides taps that landed on a
 * neighbouring key it allows for a missed key, an extra one, two keys in the wrong order, and for
 * {@link Mistakes} in spelling. Costs are negative logs of probabilities, so they add up.
 */
public final class KeyDecoder {
  /** A key was not hit, or only once where a double letter needs two. */
  private static final float MISSED = 5, MISSED_DOUBLE = 4;
  /** A finger hit a key too many: the same one twice, a neighbouring one, or any other. */
  private static final float EXTRA_SAME = 6, EXTRA_NEAR = 8, EXTRA = 9.5f;
  /** Two fingers came down in the wrong order. */
  private static final float SWAPPED = 6;
  private static final int DEEPEST = 32;
  /**
   * How much worse than the typed keys a word may fit the taps: about two slips, and more for each
   * key beyond six where words may be misspelled.
   */
  private static final float WORST = 13, WORST_KEY = 1;
  /** What more it costs to write the first letter of a word wrong. */
  private static final float FIRST = 3, FIRST_MISSED = 1;
  /** The most keys that a word may have more or less than there are taps. */
  private static final int BAND = 3;

  /** What is known about the words at and below a node. */
  public interface Least {
    /** The least that any of them costs, without its taps. */
    float cost(int node);

    /** The letters that come after the node in any of them, as bits. */
    default int letters(int node) {
      return ~0;
    }
  }

  /** Takes the words found, with the cost of their taps. */
  public interface Found {
    /** Returns the highest total cost still of interest. */
    float word(int node, int length, float cost);
  }

  private final int taps;
  /** For each tap, the cost of reading it as each letter. */
  private final float[][] costs;
  private final float[] extra;
  private final float[][] rows;
  private final float most;
  private final float first;
  private final char[] path = new char[DEEPEST];
  /** The misspellings that fit the taps, by their first tap, the cheapest first; null without any. */
  private final Mistakes.Hit[][] mistakes;
  /**
   * Misspellings on their way through the tree: the node where the letters end that were meant, how
   * many taps that explains, and the cost so far.
   */
  private int[] leapNode = new int[64], leapTaps = new int[64];
  private float[] leapCost = new float[64];
  private boolean[] leapEnds = new boolean[64];
  private int leaps;
  /**
   * For each tap the letters that explain it best, as bits, their costs, and what it costs at
   * least where none of them comes any more.
   */
  private final int[][] likely;
  private final float[][] likelyCost;
  private final float[] astray;

  public KeyDecoder(Taps read) {
    this(read, null);
  }

  /** @param spelling the misspellings to allow for, or null for slips of the finger only */
  public KeyDecoder(Taps read, Mistakes spelling) {
    String keys = read.keys;
    costs = read.costs;
    taps = read.size();
    most = read.asTyped() + WORST + (spelling == null ? 0 : WORST_KEY * Math.max(0, taps - 6));
    extra = new float[taps];
    for (int i = 0; i < taps; i++)
      extra[i] = Math.min(extra(keys, i, i - 1), extra(keys, i, i + 1));
    rows = new float[DEEPEST + 1][taps + 1];
    first = spelling == null ? 0 : FIRST;
    for (int j = 1; j <= taps; j++) rows[0][j] = rows[0][j - 1] + extra[j - 1] + (j == 1 ? first : 0);
    mistakes = spelling == null ? null : spelling.in(read);
    astray = extra.clone();
    if (mistakes != null)
      for (Mistakes.Hit[] hits : mistakes)
        for (Mistakes.Hit hit : hits)
          for (int i = hit.from; i < hit.to; i++) astray[i] = Math.min(astray[i], hit.cost / (hit.to - hit.from));
    likely = new int[taps][];
    likelyCost = new float[taps][];
    for (int i = 0; i < taps; i++) order(i);
  }

  private void order(int tap) {
    int count = 0;
    int[] bits = new int[KeyTree.LETTERS];
    float[] sorted = new float[KeyTree.LETTERS];
    for (int l = 0; l < KeyTree.LETTERS; l++) {
      float cost = costs[tap][l];
      if (cost >= astray[tap]) continue;
      int at = count++;
      for (; at > 0 && sorted[at - 1] > cost; at--) {
        sorted[at] = sorted[at - 1];
        bits[at] = bits[at - 1];
      }
      sorted[at] = cost;
      bits[at] = 1 << l;
    }
    likely[tap] = Arrays.copyOf(bits, count);
    likelyCost[tap] = Arrays.copyOf(sorted, count);
  }

  /** The least that a tap costs where only these letters are still to come. */
  private float least(int tap, int letters) {
    int[] bits = likely[tap];
    for (int i = 0; i < bits.length; i++) if ((letters & bits[i]) != 0) return likelyCost[tap][i];
    return astray[tap];
  }

  /** The least that all taps cost for a word that goes on with these letters. */
  private float least(int depth, int letters, float limit) {
    int from = Math.max(0, depth - BAND), to = Math.min(taps, depth + BAND), letter = KeyTree.slot(path[depth - 1]);
    float rest = 0, best = Float.POSITIVE_INFINITY;
    for (int j = taps; j >= from && rest <= limit; j--) {
      if (j <= to) {
        best = Math.min(best, rows[depth][j] + rest);
        // The letter may also have come too late, with the one before it still to follow.
        if (j > 1 && j > from) {
          float swapped = rows[depth - 1][j - 2] + SWAPPED + costs[j - 1][letter];
          best = Math.min(best, swapped + least(j - 2, letters) + rest);
        }
      }
      if (j > 0) rest += least(j - 1, letters);
    }
    return best;
  }

  private float extra(String keys, int tap, int other) {
    if (other < 0 || other >= taps) return EXTRA;
    if (keys.charAt(other) == keys.charAt(tap)) return EXTRA_SAME;
    int slot = KeyTree.slot(keys.charAt(other));
    return slot >= 0 && costs[tap][slot] < EXTRA ? EXTRA_NEAR : EXTRA;
  }

  /** The cost of these keys, or infinity when they are far from the taps. */
  float cost(String keys) {
    int length = keys.length();
    if (length > DEEPEST || Math.abs(length - taps) > BAND || !KeyTree.isKeySequence(keys))
      return Float.POSITIVE_INFINITY;
    leaps = 0;
    for (int depth = 0, before = -1; depth < length; depth++) {
      if (mistakes != null)
        for (int j = Math.max(0, depth - BAND); j <= Math.min(taps, depth + BAND); j++)
          for (Mistakes.Hit hit : mistakes[j]) {
            int end = depth + hit.meant.length();
            if ((!hit.start || depth == 0) && (!hit.end || end == length) && keys.startsWith(hit.meant, depth))
              leap(end, hit, rows[depth][j] + hit.cost);
          }
      int letter = KeyTree.slot(keys.charAt(depth));
      step(depth + 1, letter, before, depth + 1);
      before = letter;
    }
    float cost = end(length, length);
    leaps = 0;
    return cost;
  }

  private void leap(int node, Mistakes.Hit hit, float cost) {
    if (leaps == leapNode.length) {
      leapNode = Arrays.copyOf(leapNode, 2 * leaps);
      leapTaps = Arrays.copyOf(leapTaps, 2 * leaps);
      leapCost = Arrays.copyOf(leapCost, 2 * leaps);
      leapEnds = Arrays.copyOf(leapEnds, 2 * leaps);
    }
    leapNode[leaps] = node;
    leapTaps[leaps] = hit.to;
    leapCost[leaps] = cost;
    leapEnds[leaps++] = hit.end;
  }

  /** The cost of all taps for a word that ends at this node. */
  private float end(int depth, int node) {
    float cost = rows[depth][taps];
    for (int i = 0; i < leaps; i++)
      if (leapNode[i] == node && leapEnds[i]) cost = Math.min(cost, leapCost[i]);
    return cost;
  }

  /** The keys of the word just found. */
  public String path(int length) {
    return new String(path, 0, length);
  }

  /**
   * Fills the costs of the first taps against a path one key longer, for about as many taps as it
   * has keys; returns the lowest.
   */
  private float step(int depth, int letter, int before, int node) {
    path[depth - 1] = KeyTree.letterChar(letter);
    float[] up = rows[depth - 1], row = rows[depth], twoUp = depth > 1 ? rows[depth - 2] : null;
    float missed = letter == before ? MISSED_DOUBLE : MISSED, low = Float.POSITIVE_INFINITY;
    int from = Math.max(0, depth - BAND), to = Math.min(taps, depth + BAND);
    if (from > to) return Float.POSITIVE_INFINITY;
    if (from > 0) row[from - 1] = Float.POSITIVE_INFINITY;
    if (to < taps) row[to + 1] = Float.POSITIVE_INFINITY;
    for (int j = from; j <= to; j++) {
      float cost = up[j] + missed + (depth == 1 && j == 0 && first > 0 ? FIRST_MISSED : 0);
      if (j > 0) {
        float key = costs[j - 1][letter];
        boolean start = depth == 1 && j == 1 && key >= KeyTargets.ASTRAY;
        cost = Math.min(cost, up[j - 1] + key + (start ? first : 0));
      }
      if (twoUp != null && j > 1)
        cost = Math.min(cost, twoUp[j - 2] + SWAPPED + costs[j - 2][letter] + costs[j - 1][before]);
      row[j] = cost;
    }
    for (int i = 0; i < leaps; i++)
      if (leapNode[i] == node && !leapEnds[i]) row[leapTaps[i]] = Math.min(row[leapTaps[i]], leapCost[i]);
    for (int j = from; j <= to; j++) {
      if (j > from) row[j] = Math.min(row[j], row[j - 1] + extra[j - 1]);
      low = Math.min(low, row[j]);
    }
    return low;
  }

  /**
   * Visits every word of a tree whose taps and frequency together can cost less than the limit.
   *
   * @param base cost added to every word of this tree
   */
  public void search(KeyTree tree, float base, float limit, Found found) {
    search(tree, node -> base + tree.cost(node), limit, found);
  }

  /** The same, where something else than the frequency tells what the words cost. */
  public void search(KeyTree tree, Least least, float limit, Found found) {
    this.limit = limit;
    leaps = 0;
    walk(tree, 0, 1, -1, least, found);
  }

  /** Takes the words that explain the first taps of a longer series. */
  public interface Started {
    /** @param costs the cost of the word for each number of first taps {@code from}..{@code to} */
    void word(int node, int length, float[] costs, int from, int to);
  }

  /** Visits every word that can explain some of the first taps within the limit. */
  public void starts(KeyTree tree, Least least, float limit, Started started) {
    begin(tree, 0, 1, -1, least, limit, started);
  }

  private void begin(
      KeyTree tree, int parent, int depth, int before, Least least, float limit, Started started) {
    if (depth > DEEPEST) return;
    for (int c = parent + 1; c < tree.after(parent); c = tree.after(c)) {
      int letter = tree.letter(c);
      float low = step(depth, letter, before, c);
      if (low > most || low + least.cost(c) > limit) continue;
      if (tree.ends(c))
        started.word(c, depth, rows[depth], Math.max(1, depth - BAND), Math.min(taps, depth + BAND));
      begin(tree, c, depth + 1, letter, least, limit, started);
    }
  }

  private float limit;

  private void walk(KeyTree tree, int parent, int depth, int before, Least least, Found found) {
    if (depth > DEEPEST) return;
    int open = leaps;
    if (mistakes != null) leap(tree, parent, depth - 1, least);
    for (int c = parent + 1; c < tree.after(parent); c = tree.after(c)) {
      int letter = tree.letter(c);
      float low = step(depth, letter, before, c);
      float left = limit - least.cost(c);
      boolean possible = low <= most && least(depth, least.letters(c), left) <= left;
      for (int i = 0; i < leaps && !possible; i++)
        possible = leapNode[i] >= c && leapNode[i] < tree.after(c) && leapCost[i] + least.cost(leapNode[i]) <= limit;
      if (!possible) continue;
      if (tree.ends(c) && Math.abs(depth - taps) <= BAND)
        limit = Math.min(limit, found.word(c, depth, end(depth, c)));
      walk(tree, c, depth + 1, letter, least, found);
    }
    leaps = open;
  }

  /** Follows each misspelling that may start at a node to where the letters end that were meant. */
  private void leap(KeyTree tree, int node, int depth, Least least) {
    float rest = least.cost(node);
    for (int j = Math.max(0, depth - BAND); j <= Math.min(taps, depth + BAND); j++)
      for (Mistakes.Hit hit : mistakes[j]) {
        float cost = rows[depth][j] + hit.cost;
        if (cost > most || cost + rest > limit) break;
        if ((hit.start && depth > 0) || Math.abs(depth + hit.meant.length() - hit.to) > BAND) continue;
        int at = node;
        for (int i = 0; i < hit.meant.length() && at >= 0; i++) at = tree.child(at, KeyTree.slot(hit.meant.charAt(i)));
        if (at < 0 || (hit.end && !tree.ends(at))) continue;
        int letters = least.letters(at);
        float all = cost + least.cost(at);
        for (int tap = hit.to; tap < taps && all <= limit; tap++) all += least(tap, letters);
        if (all <= limit) leap(at, hit, cost);
      }
  }
}
