// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.util.ArrayList;
import java.util.List;
import hu.keyboard.proof.typing.Phrases;

/**
 * What a Vietnamese text tends to go on with: the syllables of the {@link VietnameseModel} that were
 * counted after its last two words. After "cảm ơn" that is "anh", "bạn" or "các".
 */
public final class NextSyllables {
  /** A syllable, and what it costs here as a negative log. */
  public record Next(int syllable, float cost) {}

  private final VietnameseModel model;
  private final Phrases phrases;

  public NextSyllables(VietnameseModel model, Phrases phrases) {
    this.model = model;
    this.phrases = phrases;
  }

  /** What follows after the last two words of a text. */
  Phrases.After after(String before) {
    int[] context = model.context(before);
    return phrases.after(context[0], context[1]);
  }

  /** The likeliest syllables to come next, best first. */
  public List<Next> likely(String before, int limit) {
    List<Next> best = new ArrayList<>(limit + 1);
    after(before)
        .each(
            (word, cost) -> {
              int syllable = word - VietnameseModel.number(0);
              if (best.size() == limit && best.get(limit - 1).cost() <= cost) return;
              if (syllable < 0 || !model.real(syllable)) return;
              int at = best.size();
              while (at > 0 && best.get(at - 1).cost() > cost) at--;
              best.add(at, new Next(syllable, cost));
              if (best.size() > limit) best.remove(limit);
            });
    return best;
  }

  /** The same as they are written. */
  List<String> words(String before, int limit) {
    List<String> words = new ArrayList<>(limit);
    for (Next next : likely(before, limit)) words.add(model.text(next.syllable()));
    return words;
  }
}
