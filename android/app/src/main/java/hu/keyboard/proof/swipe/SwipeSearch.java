// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.Arrays;
import hu.keyboard.proof.typing.KeyTree;

/**
 * Finds words in what the swipe model read. The model says for each moment of a swipe how likely each
 * key is meant, or none; a word is as likely as all ways together to spread its keys over the moments
 * ("connectionist temporal classification"). A double letter needs a moment without a key in between.
 */
final class SwipeSearch {
  /** No key, then a to z. */
  private static final int KEYS = 1 + KeyTree.LETTERS;
  /** The most beginnings of words that are followed at once, and how far behind the best one may be. */
  private static final int WIDTH = 260;
  private static final float BEHIND = 3e-7f;

  /** Takes the words found. */
  interface Found {
    /** @param log the log-likelihood of the swipe if this word was meant */
    void word(int node, double log);
  }

  /** What is known about the words at and below each node of a tree; for one thread. */
  static final class Tree {
    final KeyTree tree;
    /** A factor for each node: how good the best word there may still turn out. */
    private final float[] promise;
    private final int[] place;

    Tree(KeyTree tree, float[] promise) {
      this.tree = tree;
      this.promise = promise;
      place = new int[tree.size()];
      Arrays.fill(place, -1);
    }
  }

  private final int steps;
  /** For each step and key its chance, against the step's likeliest. */
  private final float[] chance;
  /** The log of what was divided out. No number where the model read something that is none: then no word fits. */
  private final double most;

  /** @param read for each step the log chance of no key and of each key a to z */
  SwipeSearch(float[] read) {
    steps = read.length / KEYS;
    chance = new float[read.length];
    double sum = 0;
    for (int t = 0; t < steps; t++) {
      float best = Float.NEGATIVE_INFINITY;
      for (int k = 0; k < KEYS; k++) best = Math.max(best, read[t * KEYS + k]);
      for (int k = 0; k < KEYS; k++) chance[t * KEYS + k] = (float) Math.exp(read[t * KEYS + k] - best);
      sum += best;
    }
    most = sum;
  }

  private int[] node = new int[4096], nextNode = new int[4096];
  /** The chance of each beginning when the last moment was without a key, and with its last key. */
  private float[] open = new float[4096], shut = new float[4096];
  private float[] nextOpen = new float[4096], nextShut = new float[4096], value = new float[4096];
  private int count;

  /** Finds the words of a tree that fit best. */
  void words(Tree words, Found found) {
    if (!Double.isFinite(most)) return;
    KeyTree tree = words.tree;
    float[] promise = words.promise;
    int[] place = words.place;
    int n = 1;
    node[0] = 0;
    open[0] = 1;
    shut[0] = 0;
    double log = most;
    count = 0;
    try {
      for (int t = 0; t < steps; t++) {
        int row = t * KEYS;
        float none = chance[row];
        count = 0;
        for (int i = 0; i < n; i++) {
          int at = node[i];
          float a = open[i], b = shut[i], all = a + b;
          int own = at == 0 ? -1 : tree.letter(at);
          int here = slot(place, at);
          nextOpen[here] += all * none;
          if (own >= 0) nextShut[here] += b * chance[row + 1 + own];
          for (int c = at + 1, end = tree.after(at); c < end; c = tree.after(c)) {
            int letter = tree.letter(c);
            float to = (letter == own ? a : all) * chance[row + 1 + letter];
            if (!(to > 1e-20f)) continue;
            int there = slot(place, c); // Before the array, which it may exchange for a longer one.
            nextShut[there] += to;
          }
        }
        float best = 0;
        for (int i = 0; i < count; i++) {
          place[nextNode[i]] = -1;
          value[i] = (nextOpen[i] + nextShut[i]) * promise[nextNode[i]];
          best = Math.max(best, value[i]);
        }
        float least = Math.max(best * BEHIND, count > WIDTH ? nth(value, count, WIDTH) : 0);
        float scale = 0;
        n = 0;
        for (int i = 0; i < count; i++) {
          if (value[i] < least) continue;
          node[n] = nextNode[i];
          open[n] = nextOpen[i];
          shut[n] = nextShut[i];
          scale = Math.max(scale, open[n] + shut[n]);
          n++;
        }
        if (!Float.isFinite(scale) || !(scale > 0)) return;
        for (int i = 0; i < n; i++) {
          open[i] /= scale;
          shut[i] /= scale;
        }
        log += Math.log(scale);
      }
    } finally {
      // All swipes share the tree: what an error leaves behind in it would spoil every one that follows.
      for (int i = 0; i < count; i++) place[nextNode[i]] = -1;
    }
    for (int i = 0; i < n; i++)
      if (node[i] != 0 && tree.ends(node[i])) found.word(node[i], log + Math.log(open[i] + shut[i]));
  }

  private int slot(int[] place, int at) {
    int i = place[at];
    if (i >= 0) return i;
    if (count == nextNode.length) {
      int size = 2 * count;
      nextNode = Arrays.copyOf(nextNode, size);
      node = Arrays.copyOf(node, size);
      open = Arrays.copyOf(open, size);
      shut = Arrays.copyOf(shut, size);
      nextOpen = Arrays.copyOf(nextOpen, size);
      nextShut = Arrays.copyOf(nextShut, size);
      value = Arrays.copyOf(value, size);
    }
    i = count++;
    place[at] = i;
    nextNode[i] = at;
    nextOpen[i] = nextShut[i] = 0;
    return i;
  }

  private float[] sorted = new float[4096];

  /** The n-th largest of the first values. */
  private float nth(float[] values, int size, int n) {
    if (sorted.length < size) sorted = new float[values.length];
    System.arraycopy(values, 0, sorted, 0, size);
    int low = 0, high = size - 1, wanted = n - 1;
    while (low < high) {
      float pivot = sorted[(low + high) >>> 1];
      int i = low, j = high;
      while (i <= j) {
        while (sorted[i] > pivot) i++;
        while (sorted[j] < pivot) j--;
        if (i <= j) {
          float swap = sorted[i];
          sorted[i++] = sorted[j];
          sorted[j--] = swap;
        }
      }
      if (wanted <= j) high = j;
      else if (wanted >= i) low = i;
      else break;
    }
    return sorted[wanted];
  }

  /** The log-likelihood of the swipe if exactly these keys were meant. */
  double keys(String keys) {
    int n = keys.length();
    if (n == 0 || n > steps || !Double.isFinite(most) || !KeyTree.isKeySequence(keys))
      return Double.NEGATIVE_INFINITY;
    double log = most;
    // Before the first key, then for each key on it and after it.
    double[] at = new double[2 * n + 1];
    at[0] = 1;
    for (int t = 0; t < steps; t++) {
      double sum = 0;
      for (int s = 2 * n; s >= 0; s--) {
        double from = at[s] + (s > 0 ? at[s - 1] : 0);
        if (s % 2 == 0) from *= chance[t * KEYS];
        else {
          int key = KeyTree.slot(keys.charAt(s / 2));
          if (s > 1 && KeyTree.slot(keys.charAt(s / 2 - 1)) != key) from += at[s - 2];
          from *= chance[t * KEYS + 1 + key];
        }
        at[s] = from;
        sum += from;
      }
      if (sum <= 0) return Double.NEGATIVE_INFINITY;
      for (int s = 0; s <= 2 * n; s++) at[s] /= sum;
      log += Math.log(sum);
    }
    return log + Math.log(at[2 * n] + at[2 * n - 1]);
  }

  /** The keys as they were read, whatever word they make. */
  String literal() {
    StringBuilder keys = new StringBuilder();
    int last = 0;
    for (int t = 0; t < steps; t++) {
      int best = 0;
      for (int k = 1; k < KEYS; k++) if (chance[t * KEYS + k] > chance[t * KEYS + best]) best = k;
      if (best != 0 && best != last) keys.append(KeyTree.letterChar(best - 1));
      last = best;
    }
    return keys.toString();
  }
}
