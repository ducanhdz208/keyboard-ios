// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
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
    assertEquals(List.of("D", "Đ"), vietnamese.popupLabels("D", true));
    assertEquals(List.of("Đ", "D"), vietnamese.popupLabels("D", false));
  }

  @Test
  public void symbolsAndNumbersOfferAlternatesOnEitherSide() {
    Languages.Language english = Languages.get("en");
    Languages.Language vietnamese = Languages.get("vi");

    for (Languages.Language language : List.of(english, vietnamese)) {
      assertTrue(language.hasPopup("-"));
      assertEquals(List.of("-", "_", "–", "—", "•"), language.popupLabels("-", true));
      assertEquals(List.of("•", "—", "–", "_", "-"), language.popupLabels("-", false));
      assertEquals(List.of("_", "-", "–", "—", "•"), language.popupLabels("_", true));
      assertEquals(List.of("°", "0"), language.popupLabels("0", false));
      assertEquals(List.of("/", "\\"), language.popupLabels("/", true));
      assertEquals(List.of("\\", "/"), language.popupLabels("\\", true));
      assertEquals(List.of("(", "[", "{", "<"), language.popupLabels("(", true));
      assertEquals(List.of(">", "}", "]", ")"), language.popupLabels(")", false));
      assertEquals(List.of("§", "&"), language.popupLabels("&", false));
      assertEquals(List.of("»", "«", "„", "“", "\"", "”"), language.popupLabels("”", false));
      assertEquals(List.of(".", "…"), language.popupLabels(".", true));
      assertEquals(List.of("¿", "?"), language.popupLabels("?", false));
      assertEquals(List.of("¡", "!"), language.popupLabels("!", false));
      assertEquals(List.of("‚", "`", "‘", "'", "’"), language.popupLabels("’", false));
      assertEquals(List.of("‚", "`", "‘", "’", "'"), language.popupLabels("'", false));
      assertEquals(List.of("‰", "%"), language.popupLabels("%", false));
      assertEquals(List.of("×", "*"), language.popupLabels("*", false));
      assertEquals(List.of("±", "+"), language.popupLabels("+", false));
      assertEquals(List.of("≈", "≠", "="), language.popupLabels("=", false));
      assertEquals(List.of("<", "≤"), language.popupLabels("<", true));
      assertEquals(List.of("≥", ">"), language.popupLabels(">", false));

      for (String plain : List.of("1", "5", "9", ":", ";", "@", ",", "#", "^", "|", "~", "•", "[", "]", "{", "}", "B")) {
        assertFalse(plain, language.hasPopup(plain));
      }
    }

    assertEquals(List.of("L", "Ł"), english.popupLabels("L", true));
    assertTrue(english.hasPopup("L"));
    assertFalse(vietnamese.hasPopup("L"));
  }

  @Test
  public void currenciesAndDomainsFollowTheTypingLanguage() {
    Languages.Language english = Languages.get("en");
    Languages.Language vietnamese = Languages.get("vi");

    assertEquals(List.of("₫", "₽", "¢", "₩", "¥", "£", "$", "€"), english.popupLabels("€", false));
    assertEquals(List.of("₫", "₽", "¢", "₩", "¥", "£", "€", "$"), english.popupLabels("$", false));
    assertEquals(List.of("₽", "¢", "₩", "¥", "£", "$", "₫", "€"), vietnamese.popupLabels("€", false));
    assertEquals(List.of("₽", "¢", "₩", "¥", "£", "€", "₫", "$"), vietnamese.popupLabels("$", false));
    assertTrue(english.hasPopup("£"));
    assertTrue(english.hasPopup("¥"));

    assertEquals(List.of(".edu", ".org", ".net", ".com", "."), english.domainLabels(false));
    assertEquals(List.of(".", ".com", ".net", ".org", ".edu"), english.domainLabels(true));
    assertEquals(List.of(".edu", ".org", ".net", ".vn", ".com", "."), vietnamese.domainLabels(false));
  }
}
