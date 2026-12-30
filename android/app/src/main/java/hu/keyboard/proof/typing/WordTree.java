// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;
import java.util.BitSet;

/**
 * A {@link KeyTree} that also knows which words each series of keys types. One word may have
 * several series of keys, as in Telex, and one series several words ("its" and "it's"). Each such
 * way to type a word is an entry; the entries of a node are numbered in a row.
 */
public final class WordTree {
  public final KeyTree tree;
  /** The entries of each node start here and end where those of the next node start. */
  private final int[] first;
  private final int[] node, parent;
  /** The number of an entry's word in {@link Phrases}, and the entries of each number. */
  private final int[] word, firstWay, ways;
  private final float[] typed, alone;
  /** The least that a word below each node costs which may take the place of another. */
  private final float[] least;
  /** The letters that come after each node in such words, as bits. */
  private final int[] letters;

  /**
   * @param keys the letter keys of each entry, in alphabetical order
   * @param word its number in {@link Phrases}
   * @param typed how much it costs to type the word this way
   * @param alone the cost of the word without any context
   * @param kept the entries whose word never takes the place of another
   */
  public WordTree(String[] keys, int[] word, float[] typed, float[] alone, BitSet kept, int words) {
    this.word = word;
    this.typed = typed;
    this.alone = alone;
    KeyTree.Builder builder = new KeyTree.Builder();
    node = new int[keys.length];
    for (int e = 0; e < keys.length; e++) node[e] = builder.add(keys[e], Math.exp(-alone[e] - typed[e]));
    tree = builder.build();
    first = new int[tree.size() + 1];
    for (int n : node) first[n + 1]++;
    for (int n = 0; n < tree.size(); n++) first[n + 1] += first[n];
    parent = new int[tree.size()];
    parent[0] = -1;
    for (int n = 0; n < tree.size(); n++)
      for (int c = n + 1; c < tree.after(n); c = tree.after(c)) parent[c] = n;
    letters = new int[tree.size()];
    least = new float[tree.size()];
    Arrays.fill(least, Float.POSITIVE_INFINITY);
    for (int e = 0; e < keys.length; e++) {
      float cost = alone[e] + typed[e];
      if (kept.get(e)) continue;
      for (int n = node[e]; n >= 0 && cost < least[n]; n = parent[n]) least[n] = cost;
      for (int n = node[e], after = 0; n >= 0; n = parent[n]) {
        letters[n] |= after;
        after = letters[n] | 1 << tree.letter(n);
      }
    }
    firstWay = new int[words + 1];
    for (int w : word) firstWay[w + 1]++;
    for (int w = 0; w < words; w++) firstWay[w + 1] += firstWay[w];
    ways = new int[keys.length];
    int[] next = Arrays.copyOf(firstWay, words);
    for (int e = 0; e < keys.length; e++) ways[next[word[e]]++] = e;
  }

  public int first(int node) {
    return first[node];
  }

  public int entries() {
    return word.length;
  }

  public int node(int entry) {
    return node[entry];
  }

  public int word(int entry) {
    return word[entry];
  }

  public float typed(int entry) {
    return typed[entry];
  }

  public float alone(int entry) {
    return alone[entry];
  }

  /** What the likeliest word at or below a node costs without any context, to type it included. */
  float least(int node) {
    return least[node];
  }

  /** The letters that come after a node in any word below it, as bits. */
  int letters(int node) {
    return letters[node];
  }

  /** The node one key before, or -1 before the first. */
  int parent(int node) {
    return parent[node];
  }

  int firstWay(int word) {
    return firstWay[word];
  }

  /** One of the entries of a word, from its {@link #firstWay} to that of the next word. */
  int way(int place) {
    return ways[place];
  }

  /** The keys that lead to a node. */
  public String keys(int node) {
    StringBuilder keys = new StringBuilder();
    for (int n = node; n > 0; n = parent[n]) keys.append(KeyTree.letterChar(tree.letter(n)));
    return keys.reverse().toString();
  }
}
