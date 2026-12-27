// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import static org.junit.Assert.*;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;

public final class VietnameseModelTest {
  private static final VietnameseModel model = TypingData.SYLLABLES;

  private static List<String> words(String typed, String before) {
    return model.suggest(typed, TypingData.FOLLOWING.after(before), 5).stream()
        .map(VietnameseModel.Suggestion::text)
        .collect(Collectors.toList());
  }

  @Test
  public void loadsThousandsOfSyllables() {
    assertTrue(model.size() > 5000);
    assertTrue(model.known("tiếng"));
    assertFalse(model.known("tieng"));
  }

  @Test
  public void addsToneMarksToABareSyllable() {
    assertEquals("tiếng", words("tieng", "").get(0));
    assertEquals("không", words("khong", "").get(0));
    assertEquals("được", words("duoc", "").get(0));
    assertTrue(words("ban", "").indexOf("bạn") < words("ban", "").indexOf("ban"));
  }

  @Test
  public void completesASyllableFromItsStart() {
    assertTrue(words("vie", "tiếng").contains("việt"));
    assertTrue(words("ngu", "").stream().anyMatch(w -> w.startsWith("ng")));
  }

  @Test
  public void keepsTheMarksTheUserTyped() {
    for (String w : words("tiê", "")) assertTrue(w, VietnameseModel.fold(w).startsWith("tie") && w.contains("ê") || w.contains("ế") || w.contains("ề") || w.contains("ể") || w.contains("ễ") || w.contains("ệ"));
    for (String w : words("đi", "")) assertTrue(w, w.startsWith("đ"));
    for (String w : words("tís", "")) assertFalse(w, w.equals("tìm"));
    assertTrue(words("đươ", "").contains("được"));
  }

  @Test
  public void aMarkThatNoSyllableHasFindsNothing() {
    for (String word : List.of("x\u0302", "x\u0302k", "\uFE0Fk", "k\uFE0F", "\u0301")) assertEquals(List.of(), words(word, ""));
  }

  @Test
  public void previousSyllableChangesTheOrder() {
    assertEquals("ơn", words("ơ", "cảm").get(0));
    assertEquals("việt", words("viet", "tiếng").get(0));
  }

  private static List<String> next(String before) {
    return TypingData.FOLLOWING.words(before, 3);
  }

  @Test
  public void predictsTheNextSyllable() {
    assertTrue(next("xin ").contains("lỗi"));
    assertTrue(next("cảm ").contains("ơn"));
    assertTrue(next("Hà ").contains("nội"));
    assertEquals(3, next("qwerty ").size());
  }

  @Test
  public void theLastTwoWordsTellWhatFollows() {
    assertEquals(List.of("anh", "bạn", "các"), next("cảm ơn "));
    assertTrue(next("dạ em ").contains("chào"));
    assertEquals("khí", next("rừng giúp điều hòa không ").get(0));
    assertEquals("Only the last sentence counts", next("anh "), next("cảm ơn. anh "));
    // The same goes for a word that is on its way.
    assertEquals("nội", words("n", "Hà ").get(0));
  }

  @Test
  public void normalizesToClassicTonePlacement() {
    assertEquals("hòa", VietnameseModel.normalize("hoà"));
    assertEquals("thúy", VietnameseModel.normalize("thuý"));
    assertEquals("tieng", VietnameseModel.fold("Tiếng"));
    assertEquals("dung", VietnameseModel.fold("đúng"));
  }
}
