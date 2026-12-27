// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.typing.Phrases;

/**
 * Puts the marks on Vietnamese that is typed without any: "toi di hoc" is "tôi đi học". Most syllables have
 * several likely ways to mark them, and often only the next word tells which one is meant. So each word is
 * chosen together with the one before it, which may change once more.
 */
final class Marks {
  /** What it costs to mark a word that is one without marks too, such as "ban" or "nam". */
  private static final float MARKED = 0.5f;

  /** A word with its marks, its number in {@link Phrases}, and its cost apart from the words around it. */
  private record Way(String text, int word, float alone, float extra) {}

  private final VietnameseModel model;
  private final TelexKeys telex;
  private final LoanWords foreign;
  private final Phrases phrases;

  Marks(VietnameseModel model, TelexKeys telex, LoanWords foreign, Phrases phrases) {
    this.model = model;
    this.telex = telex;
    this.foreign = foreign;
    this.phrases = phrases;
  }

  /** What the word is with its marks, and what the one before it becomes; that one is null if it stays. */
  record Choice(String word, String before) {}

  /**
   * @param typed the word without marks, in small letters
   * @param before the text before it
   * @param last the word before it, where that may still change; else null
   * @return null where the word has to stay as it is
   */
  Choice choose(String typed, String before, CompositionSession.Finished last) {
    List<Way> now = ways(typed);
    if (now.isEmpty()) return null;
    int[] context = model.context(before);
    String was = last == null ? null : last.text().toLowerCase(Locale.ROOT);
    List<Way> then = was == null || !bare(last.typed()) ? List.of() : ways(VietnameseModel.fold(was));
    if (then.isEmpty()) return new Choice(best(now, phrases.after(context[0], context[1]), null).text(), null);
    int[] earlier = model.context(last.before());
    Phrases.After left = phrases.after(earlier[0], earlier[1]);
    Way word = null, back = null;
    float least = Float.POSITIVE_INFINITY;
    for (Way way : then) {
      float first = left.cost(way.word(), way.alone()) + way.extra();
      if (first >= least) continue;
      float[] cost = new float[1];
      Way next = best(now, phrases.after(earlier[1], way.word()), cost);
      if (first + cost[0] >= least) continue;
      least = first + cost[0];
      word = next;
      back = way;
    }
    return new Choice(word.text(), back.text().equals(was) ? null : back.text());
  }

  /** Whether a word was typed without any marks. */
  static boolean bare(String typed) {
    String text = typed.toLowerCase(Locale.ROOT);
    return TelexKeys.letters(text) && VietnameseModel.fold(text).equals(text);
  }

  private static Way best(List<Way> ways, Phrases.After after, float[] cost) {
    Way best = null;
    float least = Float.POSITIVE_INFINITY;
    for (Way way : ways) {
      float whole = after.cost(way.word(), way.alone()) + way.extra();
      if (best != null && whole >= least) continue;
      least = whole;
      best = way;
    }
    if (cost != null) cost[0] = least;
    return best;
  }

  /** Every syllable with these letters, and the foreign word that they may be. */
  private List<Way> ways(String letters) {
    List<Way> ways = new ArrayList<>();
    if (Teencode.typed(letters)) return ways;
    int node = telex.tree.find(letters);
    if (node <= 0) return ways;
    boolean marked = false;
    for (int e = telex.first(node); e < telex.first(node + 1); e++) {
      int s = telex.syllable(e);
      if (!model.real(s) || !model.skeleton(s).equals(letters)) continue;
      boolean same = model.text(s).equals(letters);
      marked |= !same;
      ways.add(new Way(model.text(s), VietnameseModel.number(s), model.alone(s), same ? 0 : MARKED));
    }
    double loan = foreign.alone(letters);
    if (loan > 0) ways.add(new Way(letters, Phrases.UNKNOWN, (float) -Math.log(loan), 0));
    return marked ? ways : List.of();
  }
}
