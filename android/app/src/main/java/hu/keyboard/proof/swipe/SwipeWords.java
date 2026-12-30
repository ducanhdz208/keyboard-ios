// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.WordMemory;

/**
 * Turns a swipe into words of one language. It weighs how well the path fits the keys of each word, as
 * the swipe model read it, against how likely the word is after the two before it. For one thread.
 */
public abstract class SwipeWords {
  /** Weight of a word's cost against the path, and what each key of a word is worth. */
  public static final float LANGUAGE = 0.85f;
  private static final float KEY = 2.2f;
  /** What a swear word costs on top, as its neighbours are rarely meant to be one. */
  static final float RUDE = 1.5f;
  /** Share of words that no list has, and the most that one can cost whatever its letters. */
  private static final double NOVEL = 0.01;
  private static final float STRANGE = 12, STRANGE_KEY = 1.2f;
  /** What it costs on top to write the keys as read: they fit best of all by their nature. */
  private static final float LITERAL = 8;
  /** The user's own words count at least so much of what is typed. */
  private static final double OWN = 1e-4;

  /**
   * A word that a swipe may stand for.
   *
   * @param listed whether it is in a list, rather than only the keys as they were read
   * @param score how well it does, as a log
   */
  public record Word(String text, boolean listed, double score) {}

  /** The words found so far, each with its best score. */
  static final class Best {
    private final Map<String, Word> words = new HashMap<>();

    /** @param fit how well the path fits the keys of the word, {@code cost} how rare it is here */
    void add(String text, boolean listed, double fit, double cost, int keys) {
      Word word = new Word(text, listed, fit - LANGUAGE * cost + KEY * keys), other = words.get(text);
      if (other == null || (other.listed() == listed ? word.score() > other.score() : listed))
        words.put(text, word);
    }

    List<Word> list(int most) {
      List<Word> result = new ArrayList<>(words.values());
      result.removeIf(word -> !(word.score() > Double.NEGATIVE_INFINITY));
      result.sort((a, b) -> Double.compare(b.score(), a.score()));
      return List.copyOf(result.subList(0, Math.min(most, result.size())));
    }
  }

  /**
   * The words for a swipe, best first.
   *
   * @param before the text before the word
   * @param own the user's own words
   */
  abstract List<Word> find(SwipeSearch swipe, String before, List<WordMemory.Own> own, int most);

  /** 1 where the swipe model may expect English on a usual board, else 0. */
  abstract float plain();

  /** For each node of a tree how good the best word at or below it can be; node and cost by word. */
  static float[] promise(KeyTree tree, int[] nodes, float[] costs) {
    int n = tree.size();
    float[] least = new float[n];
    Arrays.fill(least, Float.POSITIVE_INFINITY);
    for (int e = 0; e < nodes.length; e++) least[nodes[e]] = Math.min(least[nodes[e]], costs[e]);
    int[] depth = new int[n], parent = new int[n];
    for (int at = 0; at < n; at++)
      for (int c = at + 1; c < tree.after(at); c = tree.after(c)) {
        parent[c] = at;
        depth[c] = depth[at] + 1;
      }
    for (int at = n - 1; at > 0; at--) least[parent[at]] = Math.min(least[parent[at]], least[at]);
    float[] promise = new float[n];
    for (int at = 0; at < n; at++) promise[at] = (float) Math.exp(KEY * depth[at] - LANGUAGE * least[at]);
    return promise;
  }

  /** One of the user's own words, swiped over these keys. */
  static void own(Best best, SwipeSearch swipe, WordMemory.Own word, String keys, float way) {
    if (keys.length() > 1 && KeyTree.isKeySequence(keys))
      best.add(word.text(), true, swipe.keys(keys), way + cost(Math.max(word.share(), OWN)), keys.length());
  }

  /** The keys as read, for a name or a word that no list has; nothing if they make a word of these. */
  static void literal(Best best, SwipeSearch swipe, LetterModel letters, float here, KeyTree... lists) {
    literal(best, swipe, letters, here, node -> true, lists);
  }

  /** @param word whether the end of a word in a list is one that can be swiped */
  static void literal(
      Best best, SwipeSearch swipe, LetterModel letters, float here, IntPredicate word, KeyTree... lists) {
    String keys = swipe.literal();
    if (keys.length() < 2) return;
    for (KeyTree list : lists) {
      int node = list.find(keys);
      if (node > 0 && list.ends(node) && word.test(node)) return;
    }
    float cost = Math.min(STRANGE + STRANGE_KEY * keys.length(), cost(NOVEL) + cost(letters.start(keys)));
    best.add(keys, false, swipe.keys(keys), here + cost + LITERAL, keys.length());
  }

  static float cost(double share) {
    return share <= 0 ? Float.POSITIVE_INFINITY : (float) -Math.log(share);
  }
}
