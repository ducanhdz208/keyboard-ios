// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import static org.junit.Assert.*;

import org.junit.Test;

public final class VniTest {
  /** What these keys make on the VNI keyboard, typed one after the other. */
  private static String vni(String keys) {
    Telex telex = new Telex(Telex.Mode.VNI);
    String word = "";
    for (int i = 0; i < keys.length(); i++) word = telex.type(word, keys.substring(i, i + 1));
    return word;
  }

  private static void makes(String... keysAndWords) {
    for (int i = 0; i < keysAndWords.length; i += 2)
      assertEquals(keysAndWords[i], keysAndWords[i + 1], vni(keysAndWords[i]));
  }

  private static boolean applies(String word, String key) {
    return new Telex(Telex.Mode.VNI).canApply(word, key);
  }

  @Test
  public void telexIsTheUsualMode() {
    assertEquals(Telex.Mode.TELEX, new Telex().mode());
    assertEquals(Telex.Mode.VNI, new Telex(Telex.Mode.VNI).mode());
    assertEquals("a1", new Telex().type("a", "1"));
    assertFalse(new Telex().canApply("a", "1"));
  }

  @Test
  public void standardVniMarks() {
    makes("a6", "â", "a8", "ă", "e6", "ê", "o6", "ô", "o7", "ơ", "u7", "ư", "d9", "đ", "D9", "Đ", "d9i", "đi");
    makes("A6", "Â", "O7", "Ơ", "D9I", "ĐI");
  }

  @Test
  public void tonesAndTheirRemoval() {
    makes("a1", "á", "a2", "à", "a3", "ả", "a4", "ã", "a5", "ạ", "a10", "a", "a61", "ấ", "a65", "ậ", "o74", "ỡ");
    makes("a0", "a0", "A1", "Á", "a12", "à");
  }

  @Test
  public void everydayVniWords() {
    makes(
        "Vie6t5", "Việt", "tie6ng1", "tiếng", "tieng61", "tiếng", "tieng16", "tiếng", "nguo7i2", "người",
        "d9uo7c5", "được", "duoc975", "được", "ruo7u5", "rượu", "kho6ng", "không", "chao2", "chào",
        "cam3", "cảm", "o7n", "ơn", "mua7", "mưa", "qua1", "quá", "quy1", "quý", "gi2", "gì", "gio72", "giờ",
        "hoa8c5", "hoặc", "ngoai2", "ngoài");
    // No word has ưô, so a 6 after ươ means uô.
    makes("cuoi716", "cuối", "cuo7i16", "cuối");
  }

  @Test
  public void classicTonePlacement() {
    makes("hoa2", "hòa", "hoa2n", "hoàn", "thuy1", "thúy", "khoe3", "khỏe");
  }

  @Test
  public void uoBecomesUowAsTheWordGrows() {
    makes("huo7", "huơ", "thuo7", "thuơ", "thuo7n", "thươn", "nguo7i", "ngươi", "u7o", "ưo", "u7o7", "ươ");
  }

  @Test
  public void aDigitTypedTwiceIsTakenBackAndTyped() {
    makes("a11", "a1", "a44", "a4", "a66", "a6", "o77", "o7", "u77", "u7", "uo77", "uo7", "duoc77", "duoc7",
        "mua77", "mua7", "a88", "a8", "d99", "d9", "D99", "D9");
  }

  @Test
  public void numbersAndForeignWordsStay() {
    makes("2026", "2026", "covid19", "covid19", "b52", "b52", "mp3", "mp3", "4g", "4g", "iphone15", "iphone15");
    assertEquals("HàNội1", new Telex(Telex.Mode.VNI).type("HàNội", "1"));
    assertEquals("HàNội0", new Telex(Telex.Mode.VNI).type("HàNội", "0"));
    assertEquals("café6", new Telex(Telex.Mode.VNI).type("café", "6"));
  }

  @Test
  public void lettersAreOnlyLettersInVni() {
    for (String word :
        new String[] {"teen", "cos", "coos", "laf", "tooi", "ddi", "as", "ass", "is", "his", "of", "if", "aw", "w",
          "ow", "uw", "raw", "six", "fix", "jazz", "zz", "class", "test", "did", "Ww", "[", "a]"})
      assertEquals(word, vni(word));
    // They never take a mark off or move it to another letter's key.
    makes("a1z", "áz", "a1s", "ás", "o7w", "ơw", "d9d", "đd", "e6e", "êe");
  }

  @Test
  public void canApplySaysWhetherADigitMarksTheWord() {
    assertFalse(applies("", "1"));
    assertFalse(applies("2026", "1"));
    assertFalse(applies("covid", "1"));
    assertFalse(applies("covid1", "9"));
    assertFalse(applies("a", "0"));
    assertFalse(applies("a4", "4"));
    assertFalse(applies("a", "s"));
    assertFalse(applies("a", "12"));
    assertFalse(applies("qua", "7"));
    assertTrue(applies("á", "0"));
    assertTrue(applies("a", "4"));
    assertTrue(applies("ã", "4"));
    assertTrue(applies("d", "9"));
    assertTrue(applies("đ", "9"));
    assertTrue(applies("duoc", "7"));
  }

  @Test
  public void canApplyChangesNothing() {
    Telex telex = new Telex(Telex.Mode.VNI);
    assertTrue(telex.canApply("a", "1"));
    assertTrue(telex.canApply("a", "1"));
    assertEquals("á", telex.type("a", "1"));
    // A lone w in Telex gives ư, and another w takes it back, also after a question in between.
    Telex lone = new Telex();
    assertEquals("ư", lone.type("", "w"));
    assertFalse(lone.canApply("ư", "7"));
    assertEquals("w", lone.type("ư", "w"));
  }
}
