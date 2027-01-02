// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import hu.keyboard.proof.chinese.PinyinWords;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.WordMemory;

/**
 * The pinyin of Chinese words for swipes. Which characters are meant is up to the pinyin typing, which takes the
 * letters as if they were tapped.
 *
 * <p>shortcut: one swipe is one word of the list and the text before it does not count; ask the pinyin decoder about
 * the best few if similar syllables get mixed up too often.
 */
public final class PinyinSwipes extends SwipeWords {
  /** The pinyin of all words, which the key areas look at too. */
  public final KeyTree keys;
  private final SwipeSearch.Tree tree;
  /** The pinyin that ends at each node, and what it costs. */
  private final String[] pinyin;
  private final float[] costs;

  public PinyinSwipes(PinyinWords words) {
    SortedMap<String, Double> shares = words.spelled();
    KeyTree.Builder builder = new KeyTree.Builder();
    int[] nodes = new int[shares.size()];
    float[] alone = new float[nodes.length];
    int n = 0;
    for (Map.Entry<String, Double> word : shares.entrySet()) {
      nodes[n] = builder.add(word.getKey(), word.getValue());
      alone[n++] = cost(word.getValue());
    }
    keys = builder.build();
    pinyin = new String[keys.size()];
    costs = new float[pinyin.length];
    n = 0;
    for (String word : shares.keySet()) {
      pinyin[nodes[n]] = word;
      costs[nodes[n]] = alone[n++];
    }
    tree = new SwipeSearch.Tree(keys, promise(keys, nodes, alone));
  }

  @Override
  List<Word> find(SwipeSearch swipe, String before, List<WordMemory.Own> own, int most) {
    Best best = new Best();
    swipe.words(tree, (node, fit) -> best.add(pinyin[node], true, fit, costs[node], pinyin[node].length()));
    return best.list(most);
  }

  @Override
  float plain() {
    return 0;
  }
}
