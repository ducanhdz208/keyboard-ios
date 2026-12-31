// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import hu.keyboard.proof.emoji.EmojiQuery;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.WordMemory;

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

  // Suggestions on the VNI keyboard. There the engine gets the Telex keys of the composed word, which for a word
  // with marks nobody typed, and for a word without marks must not be read as Telex.

  private final WordMemory memory = new WordMemory();

  /** The taps behind a word: the middle of the key for each letter typed, none for the marks. */
  private static int[][] taps(String keys, String raw) {
    String letters = raw.toLowerCase(Locale.ROOT).replaceAll("[0-9]", "");
    int[][] taps = new int[2][keys.length()];
    for (int i = 0, from = 0; i < keys.length(); i++) {
      taps[0][i] = taps[1][i] = CompositionSession.NO_TAP;
      if (from < letters.length() && keys.charAt(i) == letters.charAt(from)) {
        float[] middle = TypingData.middle(letters.charAt(from++));
        taps[0][i] = Math.round(middle[0]);
        taps[1][i] = Math.round(middle[1]);
      }
    }
    return taps;
  }

  private CompositionSession.Result suggest(String before, String raw, boolean vni) {
    String word = vni ? vni(raw) : Telex.compose(raw), keys = vni ? Telex.keys(word) : raw.toLowerCase(Locale.ROOT);
    int[][] taps = taps(keys, raw);
    return VietnameseSuggestions.suggest(
        TypingData.vietnamese(), word, keys, raw, before, taps[0], taps[1], TypingData.TARGETS, memory, true, vni);
  }

  private CompositionSession.Result suggest(String before, String raw) {
    return suggest(before, raw, true);
  }

  /** The fix, if any, and everything offered, in small letters. */
  private static List<String> offered(CompositionSession.Result result) {
    List<String> all = new ArrayList<>();
    if (result.fix() != null) all.add(result.fix().toLowerCase(Locale.ROOT));
    for (CompositionSession.Candidate candidate : result.candidates())
      all.add(candidate.text().toLowerCase(Locale.ROOT));
    return all;
  }

  @Test
  public void plainLettersAreNeverReadAsTelexMarks() {
    for (String word : new String[] {"teen", "cos", "coos", "laf", "tooi", "ddi", "as", "is", "his", "of", "if"})
      for (String before : new String[] {"", "tôi "}) {
        String telex = Telex.compose(word);
        assertNotEquals("Telex makes something of " + word, word, telex);
        CompositionSession.Result result = suggest(before, word);
        assertNotEquals(before + word, telex, result.fix());
        // "teen" and "tooi" may also be "ten" and "toi" with a key hit twice, which a slip does offer.
        if (word.equals("teen") || word.equals("tooi")) continue;
        assertNull(before + word + " " + offered(result), result.fix());
        for (String text : offered(result))
          assertTrue(before + word + " offers " + text, text.chars().allMatch(c -> c < 128));
      }
    assertNull(suggest("", "teen").fix());
    assertNull(suggest("", "tooi").fix());
    assertFalse(offered(suggest("", "teen")).contains("tên"));
  }

  @Test
  public void typingWithoutMarksStillGetsItsUsualHelp() {
    for (String keys : new String[] {"khong", "khpng"})
      for (String before : new String[] {"", "tôi "}) {
        CompositionSession.Result result = suggest(before, keys);
        assertTrue(before + keys + " " + offered(result), offered(result).contains("không"));
      }
    assertEquals("The marks left out in a text that has them", "không", suggest("tôi ", "khong").fix());
    assertEquals("A slip of the finger", "không", suggest("tôi ", "khpng").fix());
  }

  @Test
  public void englishWordsStayOnTheVniKeyboard() {
    for (String word : new String[] {"test", "class", "their"})
      for (String before : new String[] {"", "tôi ", "I think that "}) {
        CompositionSession.Result result = suggest(before, word);
        assertNull(before + word + " " + offered(result), result.fix());
      }
    assertEquals("And their typos are fixed as before", "the", suggest("I live in ", "teh").fix());
  }

  @Test
  public void aMarkedWordNeverBecomesItsKeysOrAForeignWord() {
    String[] typed = {"te1t", "d9c", "cu3a", "tie6ng1", "ho5c", "bu1n", "Te1t", "TE1T", "D9c"};
    // Words that somebody taught the keyboard, spelled like the keys.
    for (String raw : typed) memory.keep(Telex.keys(vni(raw)));
    for (int i = 0; i < 5; i++) memory.typed("test", false);
    for (String raw : typed)
      for (String before : new String[] {"", "tôi ", "có ", "what is the ", "I think that "}) {
        String keys = Telex.keys(vni(raw));
        CompositionSession.Result result = suggest(before, raw);
        for (String text : offered(result)) {
          assertNotEquals(before + raw, keys, text);
          // What is Vietnamese with marks has a letter beyond ASCII; English words and keys have none.
          for (String word : text.split(" "))
            assertTrue(before + raw + " offers " + text, word.chars().anyMatch(c -> c >= 128));
        }
      }
    assertTrue("What the keyboard learned stays learned", memory.knows("test"));
  }

  @Test
  public void aGuessForAMarkedWordKeepsItsToneAndShapes() {
    // "dành" and "giành" sound alike, and so do hỏi and ngã: those stay, whatever their marks.
    assertTrue(offered(suggest("", "trie6u2")).contains("chiều"));
    assertTrue(offered(suggest("chúng ta ", "se3")).contains("sẽ"));
    // But no other word of the key tree with a mark less or more.
    for (String raw : new String[] {"kho6mg", "tie61mg", "d9uo7c6"}) {
      CompositionSession.Result result = suggest("", raw);
      if (result.fix() != null) assertEquals(raw, marks(vni(raw)), marks(result.fix()));
    }
    assertEquals("không", suggest("", "kho6mg").fix());
    assertEquals("tiếng", suggest("", "tie61mg").fix());
    // "ròi" is most likely "rồi" without its 6. That is not added, and nothing less likely takes its place.
    assertNull(suggest("", "ro2i").fix());
  }

  private static String marks(String word) {
    return java.text.Normalizer.normalize(word.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        .chars().filter(c -> c == 'đ' || Character.getType(c) == Character.NON_SPACING_MARK)
        .sorted().collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
  }

  @Test
  public void aSwapInAMarkedWordIsStillFixed() {
    String word = vni("tie61gn");
    assertEquals("tiếgn", word);
    assertEquals("As in Telex", "tiếng", suggest("", Telex.keys(word), false).fix());
    assertEquals("tiếng", suggest("", "tie61gn").fix());
  }

  @Test
  public void twoWordsWithoutMarksAreStillSplit() {
    for (String before : new String[] {"", "tôi "})
      assertEquals("không biết", suggest(before, "khongbiet").fix());
  }

  @Test
  public void aSplitNeverReadsMarksInTheLetters() {
    assertEquals("Telex reads them", "không biết", suggest("", "khoongbieets", false).fix());
    for (String keys : new String[] {"khoongbieets", "tooiddi", "caaufthang", "dduwowcjroif"}) {
      CompositionSession.Result result = suggest("", keys);
      for (String text : offered(result))
        if (text.indexOf(' ') > 0)
          assertEquals(keys + " gives " + text, keys.length(), VietnameseModel.fold(text.replace(" ", "")).length());
    }
  }

  @Test
  public void aFinishedWordIsNotReadAgainInVni() {
    String before = "i think that their ";
    int[][] earlier = taps("their", "their"), now = taps("is", "is");
    var last = new CompositionSession.Finished(
        "their", "their", "their", earlier[0], earlier[1], "i think that ", 589, 630, List.of());
    for (boolean vni : new boolean[] {false, true}) {
      CompositionSession.Result result = VietnameseSuggestions.again(
          TypingData.vietnamese(), last, false, "is", "is", before, now[0], now[1], TypingData.TARGETS,
          new CompositionSession.Result(true, List.of()), vni);
      assertEquals(!vni, result.back() != null);
    }
  }

  @Test
  public void emojiSearchComposesVni() {
    EmojiQuery query = new EmojiQuery();
    for (char key : "cuo7i2".toCharArray()) query.type(String.valueOf(key), true, Telex.Mode.VNI);
    assertEquals("cười", query.text());
    assertEquals("cuo7i2", query.typed());
    query.delete(true);
    assertEquals("cươi", query.text());
    assertEquals("cuo7i", query.typed());
    query.type("2", true, Telex.Mode.VNI);
    query.delete(false);
    assertEquals("cườ", query.text());
    query.delete(false);
    query.delete(false);
    query.delete(false);
    assertEquals("", query.text());
    assertEquals("", query.typed());
  }

  @Test
  public void emojiSearchKeepsDigitsThatMarkNothing() {
    EmojiQuery query = new EmojiQuery();
    for (char key : "covid19 a44 heart".toCharArray()) query.type(String.valueOf(key), true, Telex.Mode.VNI);
    assertEquals("covid19 a4 heart", query.text());
    assertEquals("covid19 a4 heart", query.typed());
    query.clear();
    for (char key : "a1".toCharArray()) query.type(String.valueOf(key), false, Telex.Mode.VNI);
    assertEquals("Only Vietnamese composes", "a1", query.text());
  }
}
