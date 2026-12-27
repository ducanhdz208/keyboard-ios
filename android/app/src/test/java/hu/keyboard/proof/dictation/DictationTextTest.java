// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.TypingModels;

public final class DictationTextTest {
  private static final java.util.function.Predicate<String> NAMES =
      TypingModels.names(TypingData.ENGLISH_WORDS, TypingData.SYLLABLES);

  private static String fit(String text, String before, boolean capital) {
    return DictationText.fit(text, before, capital, NAMES);
  }

  @Test
  public void beginsASentenceAsHeard() {
    assertEquals("Đi chơi nhé.", fit("Đi chơi nhé.", "", false));
    assertEquals("Đi chơi nhé.", fit(" đi chơi nhé. ", "", true));
    assertEquals(" Đi chơi nhé.", fit("Đi chơi nhé.", "Xong rồi.", false));
    assertEquals("Đi chơi nhé.", fit("Đi chơi nhé.", "Xong rồi.\n", false));
  }

  @Test
  public void goesOnInsideASentence() {
    assertEquals(" đi chơi nhé.", fit("Đi chơi nhé.", "Tối nay", false));
    assertEquals("đi chơi nhé.", fit("Đi chơi nhé.", "Tối nay ", false));
    assertEquals(" but not now.", fit("But not now.", "Maybe,", false));
  }

  @Test
  public void namesAndIKeepTheirCapital() {
    assertEquals(" Hà Nội đẹp lắm.", fit("Hà Nội đẹp lắm.", "Mình thấy", false));
    assertEquals(" I will go.", fit("I will go.", "Tomorrow", false));
    assertEquals(" I'm late.", fit("I'm late.", "Sorry,", false));
    assertEquals(" USB nhé.", fit("USB nhé.", "Mang theo", false));
    assertEquals(" so I left.", fit("So I left.", "It was late,", false));
  }

  @Test
  public void aNameOfOneWordKeepsItsCapitalToo() {
    for (String name : new String[] {"Linh", "Nguyễn", "Google", "Linh, mai đi", "Google thôi"})
      assertEquals(" " + name, fit(name, "Hỏi", false));
    assertEquals("Still no name", " maybe", fit("Maybe", "Well", false));
    assertEquals(" mai", fit("Mai", "Để", false));
  }

  @Test
  public void whatBeginsSomethingNewIsSetApart() {
    for (String text : new String[] {"(tạm thời)", "“Xin chào”", "[1]", "$5", "€20", "₫", "😀", "❤️ em", "🇻🇳"})
      assertEquals(" " + text, fit(text, "Xong", false));
    for (String text : new String[] {".", "!", ")", "”", "…", ":", "%"}) assertEquals(text, fit(text, "Xong", false));
    assertEquals("No second space", "$5", fit("$5", "Hết ", false));
    assertEquals("(", fit("(", "", false));
  }

  @Test
  public void punctuationAndQuotesTakeNoSpace() {
    assertEquals(", rồi sao?", fit(", rồi sao?", "Xong", false));
    assertEquals("đi chơi", fit("đi chơi", "(", false));
    assertEquals("", fit("  ", "Xong", true));
  }
}
