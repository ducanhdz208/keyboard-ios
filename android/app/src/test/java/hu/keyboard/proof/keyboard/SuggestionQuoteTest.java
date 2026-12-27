// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import hu.keyboard.proof.Languages;

public final class SuggestionQuoteTest {
  @Test
  public void typedWordStandsInCurlyQuotes() {
    for (Languages.Language language : Languages.ALL) assertEquals("“iPhone”", language.quote("iPhone"));
  }

  @Test
  public void accentsStartFromTheKeyOnEitherSide() {
    Languages.Language vietnamese = Languages.get("vi");
    assertEquals("ăâáàảãạ".toUpperCase(java.util.Locale.ROOT), vietnamese.accentMap().get("A"));
    assertEquals(java.util.List.of("D", "Đ"), vietnamese.popupLabels("D", true));
    assertEquals(java.util.List.of("Đ", "D"), vietnamese.popupLabels("D", false));
  }
}
