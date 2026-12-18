// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.io.FileInputStream;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

public final class VietnameseModelTest {
  private static VietnameseModel model;

  @BeforeClass
  public static void load() throws Exception {
    try (var syllables = new FileInputStream("src/main/assets/vietnamese/syllables.tsv");
        var pairs = new FileInputStream("src/main/assets/vietnamese/pairs.tsv")) {
      model = VietnameseModel.load(syllables, pairs);
    }
  }

  private static List<String> words(String typed, String previous) {
    return model.suggest(typed, previous, 5).stream()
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
  public void previousSyllableChangesTheOrder() {
    assertEquals("ơn", words("ơ", "cảm").get(0));
    assertEquals("việt", words("viet", "tiếng").get(0));
  }

  @Test
  public void predictsTheNextSyllable() {
    assertTrue(model.predict("xin", 3).contains("lỗi"));
    assertTrue(model.predict("cảm", 3).contains("ơn"));
    assertTrue(model.predict("Không", 3).contains("phải"));
    assertTrue(model.predict("qwerty", 3).isEmpty());
  }

  @Test
  public void normalizesToClassicTonePlacement() {
    assertEquals("hòa", VietnameseModel.normalize("hoà"));
    assertEquals("thúy", VietnameseModel.normalize("thuý"));
    assertEquals("tieng", VietnameseModel.fold("Tiếng"));
    assertEquals("dung", VietnameseModel.fold("đúng"));
  }
}
