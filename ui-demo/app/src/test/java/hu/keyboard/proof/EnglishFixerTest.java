// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class EnglishFixerTest {
  /** What a space makes of these keys, each tapped in its middle. */
  private static String space(String keys, String... expected) {
    return space(keys, keys, 0, expected);
  }

  /** The same with every tap off its key, part of the way to the key in {@code toward}. */
  private static String space(String keys, String toward, float part, String... expected) {
    String fix = TypingData.ENGLISH_FIXER.fix(TypingData.taps(keys, toward, part), List.of(expected));
    return fix == null ? keys : fix;
  }

  @Test
  public void typosAreFixed() {
    assertEquals("the", space("teh"));
    assertEquals("talk", space("atlk"));
    assertEquals("keyboard", space("keybpard", "keyboard", 0.3f));
    assertEquals("because", space("becuase"));
    assertEquals("tomorrow", space("tomorow"));
    assertEquals("running", space("runnning"));
  }

  @Test
  public void aMissedSpaceSplitsTwoWords() {
    assertEquals("see you", space("seeyou"));
    assertEquals("good morning", space("goodbmorning", "good morning", 0.45f));
  }

  @Test
  public void theWordBeforeDecidesBetweenTwoWords() {
    assertEquals("good", space("goid", "good", "great"));
    assertEquals("gold", space("goid", "gold"));
  }

  @Test
  public void newNamesStay() {
    for (String word : new String[] {"numpy", "pytorch", "vinuni", "momo", "shopee", "xqcvb", "gtx"})
      assertEquals(word, space(word));
  }
}
