// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;

/**
 * The words of a {@link WordTree} weighed by the words typed before. Knows for each node the least
 * that any word below it costs here, so a search can skip the rest. Holds one context at a time;
 * for one thread.
 */
public final class Likely implements KeyDecoder.Least {
  private final Phrases phrases;
  private final WordTree words;
  /** The least cost of the listed words below each node, infinite where there are none. */
  private final float[] least;
  private int[] touched = new int[1024];
  private int count;
  private Phrases.After after;

  public Likely(Phrases phrases, WordTree words) {
    this.phrases = phrases;
    this.words = words;
    least = new float[words.tree.size()];
    Arrays.fill(least, Float.POSITIVE_INFINITY);
  }

  /** Moves to what follows two words, the older one first. */
  public Likely after(int first, int last) {
    if (after != null && after.first == first && after.last == last) return this;
    for (int i = 0; i < count; i++) least[touched[i]] = Float.POSITIVE_INFINITY;
    count = 0;
    after = phrases.after(first, last);
    after.each(this::list);
    return this;
  }

  private void list(int word, float cost) {
    for (int i = words.firstWay(word); i < words.firstWay(word + 1); i++) {
      int entry = words.way(i);
      float whole = cost + words.typed(entry);
      for (int n = words.node(entry); n >= 0 && whole < least[n]; n = words.parent(n)) {
        if (least[n] == Float.POSITIVE_INFINITY) {
          if (count == touched.length) touched = Arrays.copyOf(touched, 2 * count);
          touched[count++] = n;
        }
        least[n] = whole;
      }
    }
  }

  /** The cost of a word that follows after another one here; infinite when it is not known to. */
  float then(int word, int following) {
    return phrases.after(after.last, word).cost(following, Float.POSITIVE_INFINITY);
  }

  /** Whether an entry's word is known to follow. */
  boolean lists(int entry) {
    return after.lists(words.word(entry));
  }

  @Override
  public int letters(int node) {
    return words.letters(node);
  }

  /** No word at or below this node costs less. */
  @Override
  public float cost(int node) {
    return Math.min(least[node], after.unlisted + words.least(node));
  }

  /** The cost of a word here; {@code alone} is what it costs without any context. */
  public float use(int word, float alone) {
    return after.cost(word, alone);
  }

  /** The cost of an entry's word here and of typing it this way. */
  public float word(int entry) {
    return after.cost(words.word(entry), words.alone(entry)) + words.typed(entry);
  }
}
