// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.List;
import hu.keyboard.proof.typing.EnglishWords;
import hu.keyboard.proof.typing.LanguageProfile;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.Phrases;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.typing.WordTree;

/** Latin words for swipes. */
public final class EnglishSwipes extends SwipeWords {
  final EnglishWords english;
  final SwipeSearch.Tree tree;
  private final Phrases phrases;
  private final LetterModel newWords;
  private final LanguageProfile profile;

  /** @param newWords the letters of words that no list has */
  public EnglishSwipes(EnglishWords english, Phrases phrases, LetterModel newWords) {
    this(english, phrases, newWords, english.profile);
  }

  /** @param newWords the letters of words that no list has */
  public EnglishSwipes(EnglishWords english, Phrases phrases, LetterModel newWords, LanguageProfile profile) {
    this.english = english;
    this.phrases = phrases;
    this.newWords = newWords;
    this.profile = profile;
    WordTree words = english.words;
    float[] costs = new float[words.entries()];
    int[] nodes = new int[costs.length];
    for (int e = 0; e < costs.length; e++) {
      // FR/IT elision prefix tokens (e.g. "l'", "dell'") serve phrase context only, never standalone swipes.
      costs[e] = swiped(e) ? words.alone(e) + rude(e) : Float.POSITIVE_INFINITY;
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
          for (int e = words.first(node); e < words.first(node + 1); e++) {
            if (!swiped(e)) continue;
            best.add(english.text(e), true, fit, after.cost(words.word(e), words.alone(e)) + rude(e), keys);
          }
        });
    for (WordMemory.Own word : own) own(best, swipe, word, LetterModel.keys(word.text()), 0);
    literal(best, swipe, newWords, 0, this::whole, words.tree);
    return best.list(most);
  }

  /**
   * Whether a swipe can stand for a word: not for the beginning of an elision ("dell'"), nor, but in English whose list
   * was looked through, for one that is only known to exist. Those come from the web as they are.
   */
  private boolean swiped(int entry) {
    return !english.text(entry).endsWith("'") && (english.usual(entry) || "en".equals(profile.code()));
  }

  /** Whether any word with these keys can be swiped. */
  private boolean whole(int node) {
    WordTree words = english.words;
    for (int e = words.first(node); e < words.first(node + 1); e++) if (swiped(e)) return true;
    return false;
  }

  @Override
  float plain() {
    return "en".equals(profile.code()) ? 1 : 0;
  }
}
