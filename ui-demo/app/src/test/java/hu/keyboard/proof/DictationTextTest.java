// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import org.junit.Test;

public final class DictationTextTest {
  @Test
  public void beginsASentenceAsHeard() {
    assertEquals("Đi chơi nhé.", DictationText.fit("Đi chơi nhé.", "", false));
    assertEquals("Đi chơi nhé.", DictationText.fit(" đi chơi nhé. ", "", true));
    assertEquals(" Đi chơi nhé.", DictationText.fit("Đi chơi nhé.", "Xong rồi.", false));
    assertEquals("Đi chơi nhé.", DictationText.fit("Đi chơi nhé.", "Xong rồi.\n", false));
  }

  @Test
  public void goesOnInsideASentence() {
    assertEquals(" đi chơi nhé.", DictationText.fit("Đi chơi nhé.", "Tối nay", false));
    assertEquals("đi chơi nhé.", DictationText.fit("Đi chơi nhé.", "Tối nay ", false));
    assertEquals(" but not now.", DictationText.fit("But not now.", "Maybe,", false));
  }

  @Test
  public void namesAndIKeepTheirCapital() {
    assertEquals(" Hà Nội đẹp lắm.", DictationText.fit("Hà Nội đẹp lắm.", "Mình thấy", false));
    assertEquals(" I will go.", DictationText.fit("I will go.", "Tomorrow", false));
    assertEquals(" I'm late.", DictationText.fit("I'm late.", "Sorry,", false));
    assertEquals(" USB nhé.", DictationText.fit("USB nhé.", "Mang theo", false));
    assertEquals(" so I left.", DictationText.fit("So I left.", "It was late,", false));
  }

  @Test
  public void punctuationAndQuotesTakeNoSpace() {
    assertEquals(", rồi sao?", DictationText.fit(", rồi sao?", "Xong", false));
    assertEquals("đi chơi", DictationText.fit("đi chơi", "(", false));
    assertEquals("", DictationText.fit("  ", "Xong", true));
  }
}
