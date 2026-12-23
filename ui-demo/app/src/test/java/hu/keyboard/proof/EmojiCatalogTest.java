// SPDX-License-Identifier: Apache-2.0
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.util.*;
import org.junit.Test;

public final class EmojiCatalogTest {
  private static final EmojiCatalog.Entry CAT =
      new EmojiCatalog.Entry(
          "🐱",
          "cat face",
          Map.of("vi", "mặt mèo | miu", "en", "kitten | pet"),
          2);

  private static boolean matches(String query, String language) {
    return CAT.matches(EmojiCatalog.normalize(query), language);
  }

  @Test
  public void matchesActiveLanguageEnglishAndName() {
    assertTrue(matches("miu", "vi"));
    assertTrue(matches("kitten", "vi"));
    assertTrue(matches("cat face", "vi"));
    assertFalse(matches("miu", "en"));
  }

  @Test
  public void ignoresAccentsAndRegion() {
    assertTrue(matches("MẶT MÈO", "vi"));
    assertTrue(matches("mat meo", "vi-VN"));
    assertTrue(matches("mat meo", "vi_VN"));
  }

  @Test
  public void missingLanguageFallsBackToEnglish() {
    assertTrue(matches("pet", "xx"));
    assertFalse(matches("miu", "xx"));
    assertEquals("kitten | pet | cat face", CAT.keywords("en"));
  }

  @Test
  public void keywordsWithoutALanguageAreEnglish() {
    assertEquals("kitten | pet | cat face", CAT.keywords);
    assertEquals(2, CAT.group);
  }
}
