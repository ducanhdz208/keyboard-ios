// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.List;

/** English words for swipes. */
final class EnglishSwipes extends SwipeWords {
  final EnglishWords english;
  final SwipeSearch.Tree tree;
  private final Phrases phrases;
  private final LetterModel newWords;

  /** @param newWords the letters of words that no list has */
  EnglishSwipes(EnglishWords english, Phrases phrases, LetterModel newWords) {
    this.english = english;
    this.phrases = phrases;
    this.newWords = newWords;
    WordTree words = english.words;
    float[] costs = new float[words.entries()];
    int[] nodes = new int[costs.length];
    for (int e = 0; e < costs.length; e++) {
      costs[e] = words.alone(e) + rude(e);
      nodes[e] = words.node(e);
    }
    tree = new SwipeSearch.Tree(words.tree, promise(words.tree, nodes, costs));
  }

  float rude(int entry) {
    return english.rude(entry) ? RUDE : 0;
  }

  @Override
  List<Word> find(SwipeSearch swipe, String before, List<WordMemory.Own> own, int most) {
    int[] context = english.context(before);
    Phrases.After after = phrases.after(context[0], context[1]);
    WordTree words = english.words;
    Best best = new Best();
    swipe.words(
        tree,
        (node, fit) -> {
          int keys = words.keys(node).length();
          for (int e = words.first(node); e < words.first(node + 1); e++)
            best.add(english.text(e), true, fit, after.cost(words.word(e), words.alone(e)) + rude(e), keys);
        });
    for (WordMemory.Own word : own) own(best, swipe, word, LetterModel.keys(word.text()), 0);
    literal(best, swipe, newWords, 0, words.tree);
    return best.list(most);
  }

  @Override
  float plain() {
    return 1;
  }
}
