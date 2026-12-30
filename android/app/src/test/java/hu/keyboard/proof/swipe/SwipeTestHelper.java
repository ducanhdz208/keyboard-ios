// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.List;
import hu.keyboard.proof.typing.EnglishWords;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.Phrases;

/** Package-bridge for unit tests outside {@code hu.keyboard.proof.swipe} to exercise real {@link EnglishSwipes}. */
public final class SwipeTestHelper {
  private SwipeTestHelper() {}

  public static List<SwipeWords.Word> decode(
      EnglishWords words, Phrases phrases, LetterModel letters, String keys, String before) {
    EnglishSwipes swipes = new EnglishSwipes(words, phrases, letters);
    return swipes.find(SwipeWordsTest.read(keys), before, List.of(), 5);
  }
}
