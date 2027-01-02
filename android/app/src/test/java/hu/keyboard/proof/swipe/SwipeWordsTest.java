// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import hu.keyboard.proof.chinese.PinyinWords;
import hu.keyboard.proof.typing.EnglishWords;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.LanguageProfile;
import hu.keyboard.proof.typing.Phrases;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.vietnamese.LoanWords;

/** Words for swipes that the model read clearly; how well it reads real ones is measured in tools/swipe. */
public final class SwipeWordsTest {
  private static final EnglishSwipes ENGLISH;
  private static final VietnameseSwipes VIETNAMESE;

  static {
    try {
      Phrases phrases = Phrases.load(TypingData.open("phrases/en.bin"));
      LoanWords loans =
          new LoanWords(TypingData.ENGLISH_WORDS, phrases, KeyTree.load(TypingData.open("vietnamese/loans.tsv")));
      ENGLISH = new EnglishSwipes(TypingData.ENGLISH_WORDS, phrases, TypingData.letters("new_words"));
      VIETNAMESE =
          new VietnameseSwipes(
              ENGLISH,
              loans,
              TypingData.SYLLABLES,
              Phrases.load(TypingData.open("phrases/vi.bin")),
              TypingData.VIETNAMESE,
              TypingData.letters("vi"));
    } catch (IOException missing) {
      throw new UncheckedIOException(missing);
    }
  }

  /** A swipe over these keys as the model reads a careful one: each key for a while, then none. */
  static SwipeSearch read(String keys) {
    int cols = 1 + KeyTree.LETTERS;
    float[] read = new float[32 * cols];
    java.util.Arrays.fill(read, (float) Math.log(0.002));
    int each = 32 / keys.length();
    for (int t = 0; t < 32; t++) {
      int key = Math.min(t / each, keys.length() - 1);
      int meant =
          t < each * keys.length() && t % each < Math.max(1, each - 1)
              ? 1 + KeyTree.slot(keys.charAt(key))
              : 0;
      read[t * cols + meant] = (float) Math.log(0.95);
    }
    return new SwipeSearch(read);
  }

  private static String english(String keys, String before) {
    return ENGLISH.find(read(keys), before, List.of(), 5).get(0).text();
  }

  public static String vietnamese(String keys, String before) {
    return VIETNAMESE.find(read(keys), before, List.of(), 5).get(0).text();
  }

  @Test
  public void aToneIsSwipedAsItsKeyAndShapesAreLeftOut() {
    assertEquals("không", vietnamese("khong", ""));
    assertEquals("chào", vietnamese("chaof", ""));
    assertEquals("chân", vietnamese("chan", "bàn "));
    assertEquals("được", vietnamese("duocj", "không "));
    assertEquals("người", vietnamese("nguoif", "mọi "));
    assertEquals("đi", vietnamese("di", "t "));
    assertEquals("tiếng", vietnamese("tiengs", ""));
    assertEquals("ở", vietnamese("or", "đang "));
  }

  /** Many type the tone before the last letter, by habit or because it is on the way. */
  @Test
  public void theToneMayComeBeforeTheLastLetter() {
    for (String keys : List.of("gwri", "guri", "gwir", "guir")) assertEquals(keys, "gửi", vietnamese(keys, "đã "));
    assertEquals("gửi", vietnamese("gwri", ""));
    assertEquals("chào", vietnamese("chafo", ""));
    assertEquals("người", vietnamese("nguofi", "mọi "));
    assertEquals("người", vietnamese("ngwofi", "mọi "));
    assertEquals("được", vietnamese("duojc", "không "));
    assertEquals("tiếng", vietnamese("tiesng", ""));
    assertEquals("của", vietnamese("cura", "bạn "));
    assertEquals("trường", vietnamese("truofng", ""));
    assertEquals("nữa", vietnamese("nuxa", "lần "));
  }

  @Test
  public void withoutAToneKeyTheSyllableHasNoTone() {
    assertEquals("ban", vietnamese("ban", ""));
    assertEquals("bạn", vietnamese("banj", ""));
    assertEquals("ma", vietnamese("ma", ""));
    assertEquals("mà", vietnamese("maf", ""));
    // Unless there is no such word, or the text says so clearly.
    assertEquals("được", vietnamese("duoc", "không "));
    assertEquals("chào", vietnamese("chao", "xin "));
  }

  @Test
  public void allOfTelexMayBeSwipedToo() {
    assertEquals("được", vietnamese("duwowcj", ""));
    assertEquals("trường", vietnamese("truongwf", ""));
    assertEquals("chưa", vietnamese("chwa", ""));
    // The second key of a pair at the end tells "nhân" from "nhan" and "nhanh".
    assertEquals("nhân", vietnamese("nhana", ""));
  }

  @Test
  public void teencodeStaysAsItIs() {
    for (String word : List.of("vcl", "vkl", "ntn", "cx", "ko", "nma", "haha", "clm", "vch", "sml", "bic", "khum"))
      assertEquals(word, vietnamese(word, ""));
    for (String before : List.of("", "rồi ", "t ")) assertEquals("mò", vietnamese("mof", before));
    assertEquals("mồ", vietnamese("mof", "đổ "));
    assertEquals("hỉu", vietnamese("hiur", "hok "));
    assertEquals("đcm", vietnamese("dcm", ""));
    assertEquals("vcl", vietnamese("vcl", "đẹp "));
    assertEquals("đc", vietnamese("dc", "ko "));
    assertEquals("đm", vietnamese("dm", ""));
  }

  @Test
  public void teencodeGivesWayToTheUsualWord() {
    assertEquals("hôm", vietnamese("hom", "chào bạn "));
    assertEquals("hôm", vietnamese("hom", ""));
    assertEquals("không", vietnamese("khong", "t "));
    assertEquals("buồn", vietnamese("buonf", "t "));
    assertEquals("hút", vietnamese("hust", ""));
    assertEquals("thôi", vietnamese("thoi", "thế "));
  }

  @Test
  public void theBareKeysOfAWordAreNoChoice() {
    for (SwipeWords.Word word : VIETNAMESE.find(read("minhf"), "", List.of(), 5)) assertTrue(word.text(), word.listed());
  }

  @Test
  public void theUsersChoiceComesFirst() {
    List<WordMemory.Own> own = List.of(new WordMemory.Own("dm", 0.006), new WordMemory.Own("Jimmy", 0.004));
    assertEquals("dm", VIETNAMESE.find(read("dm"), "", own, 5).get(0).text());
    assertEquals("Jimmy", VIETNAMESE.find(read("jimmy"), "", own, 5).get(0).text());
  }

  @Test
  public void englishWordsInVietnameseText() {
    assertEquals("deadline", vietnamese("deadline", "sắp tới "));
    assertEquals("meeting", vietnamese("meeting", "có "));
  }

  @Test
  public void theWordsBeforeDecideInEnglish() {
    assertEquals("hello", english("hello", ""));
    assertEquals("don't", english("dont", "I "));
    assertEquals("I'm", english("im", ""));
    assertEquals("to", english("to", "I want "));
    assertEquals("London", english("london", "in "));
  }

  @Test
  public void aWordThatNoListHasIsWrittenAsSwiped() {
    SwipeWords.Word word = ENGLISH.find(read("qzxvk"), "", List.of(), 5).get(0);
    assertEquals("qzxvk", word.text());
    assertFalse(word.listed());
  }

  @Test
  public void englishNeverTurnsIntoVietnamese() {
    for (String keys : List.of("khong", "chaof", "duocj", "tieengs", "dd", "aa"))
      for (SwipeWords.Word word : ENGLISH.find(read(keys), "", List.of(), 5))
        assertTrue(word.text(), word.text().chars().allMatch(c -> c < 128));
  }

  @Test
  public void waysToSwipeASyllable() {
    Map<String, Double> ways = VietnameseSwipes.ways("ngươi", 2);
    assertEquals(1, ways.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
    assertTrue(ways.get("nguoif") > ways.get("nguofi"));
    assertTrue(ways.get("nguofi") > 0.2);
    assertTrue(ways.get("nguoi") < 0.05);
    assertEquals("xong", VietnameseSwipes.once("xoong"));
  }

  @Test
  public void searchFindsWhatTheExactSumFinds() {
    SwipeSearch swipe = read("hello");
    double[] found = {Double.NaN};
    swipe.words(
        ENGLISH.tree,
        (node, log) -> {
          if (TypingData.ENGLISH_WORDS.words.keys(node).equals("hello")) found[0] = log;
        });
    assertEquals(swipe.keys("hello"), found[0], 0.01);
    assertEquals("helo", read("helo").literal());
  }

  private static int found(SwipeSearch swipe, SwipeSearch.Tree tree) {
    int[] found = {0};
    swipe.words(tree, (node, log) -> found[0]++);
    return found[0];
  }

  private static SwipeSearch.Tree tree() {
    KeyTree words = TypingData.ENGLISH_WORDS.words.tree;
    float[] promise = new float[words.size()];
    java.util.Arrays.fill(promise, 1);
    return new SwipeSearch.Tree(words, promise);
  }

  /** No comparison with such a value is true, so none of the limits held, and the search went through all words. */
  @Test
  public void aReadingThatIsNoNumberFindsNothing() {
    SwipeSearch.Tree tree = tree();
    for (float odd : new float[] {Float.NaN, Float.POSITIVE_INFINITY}) {
      int cols = 1 + KeyTree.LETTERS;
      float[] read = new float[32 * cols];
      java.util.Arrays.fill(read, (float) Math.log(0.002));
      read[5 * cols + 3] = odd;
      SwipeSearch swipe = new SwipeSearch(read);
      assertEquals(0, found(swipe, tree));
      assertEquals(Double.NEGATIVE_INFINITY, swipe.keys("hello"), 0);
      assertEquals(List.of(), ENGLISH.find(swipe, "", List.of(), 5));
    }
    assertTrue(found(read("hello"), tree) > 0);
  }

  /** The tree is one for all swipes: what a failure leaves in it would spoil them all. */
  @Test
  public void aFailureInTheMiddleLeavesTheTreeClean() throws Exception {
    KeyTree words = TypingData.ENGLISH_WORDS.words.tree;
    SwipeSearch.Tree broken = new SwipeSearch.Tree(words, new float[1]);
    assertThrows(IndexOutOfBoundsException.class, () -> found(read("hello"), broken));
    var place = SwipeSearch.Tree.class.getDeclaredField("place");
    place.setAccessible(true);
    for (int at : (int[]) place.get(broken)) assertEquals(-1, at);
  }

  /** Words that were learned in a chat, where people hold a key to stress it. */
  @Test(timeout = 20000)
  public void aDrawnOutWordOfTheUserHoldsUpNoSwipe() {
    List<WordMemory.Own> own = new java.util.ArrayList<>();
    for (String word : List.of("ươ".repeat(12), "ư".repeat(24), "ưa".repeat(12), "ă".repeat(24))) {
      Map<String, Double> ways = VietnameseSwipes.ways(word, 2);
      assertTrue(word + " has " + ways.size(), ways.size() < 20);
      assertEquals(1, ways.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
      own.add(new WordMemory.Own(word, 0.001));
    }
    assertEquals("không", VIETNAMESE.find(read("khong"), "", own, 5).get(0).text());
  }

  /** Without its dot below, which is a tone here, this L is one letter and a mark that stands on its own. */
  @Test
  public void aLetterOfAnotherLanguageSpoilsNoSwipe() {
    List<WordMemory.Own> own = new java.util.ArrayList<>();
    for (String word : List.of("\u1e39a", "\u1e5da", "k\u1e39\u01b0", "\u01b0\u1e5d")) own.add(new WordMemory.Own(word, 0.001));
    assertEquals("không", VIETNAMESE.find(read("khong"), "", own, 5).get(0).text());
    assertEquals("chào", VIETNAMESE.find(read("chaof"), "", own, 5).get(0).text());
  }

  @Test
  public void chineseIsSwipedAsThePinyinOfAWord() throws Exception {
    PinyinSwipes chinese = new PinyinSwipes(PinyinWords.load(TypingData.open("chinese/words.bin")));
    for (String keys : List.of("nihao", "women", "zhongguo", "xiexie", "ma", "shenme", "lve"))
      assertEquals(keys, chinese.find(read(keys), "", List.of(), 5).get(0).text());
  }

  @Test
  public void nonEnglishSwipesDisableEnglishPlainBiasAndSkipElisionPrefixTokens() throws Exception {
    assertEquals(1f, ENGLISH.plain(), 1e-6f);
    // Minimal KBPH binary with 0 floor, 8 words, 0 pairs/triples.
    ByteBuffer header = ByteBuffer.allocate(24 + 8 + 16).putInt(0x4b425048).putInt(0).putInt(8).putInt(0).putInt(0).putInt(0);
    for (int i = 0; i < 8; i++) header.put((byte) 12);
    Phrases empty = Phrases.load(new ByteArrayInputStream(header.array()));
    String itTsv = "bonjour\t5000000\ndell\t8000000\tdell'\t!\nelle\t5000000\nl\t8000000\tl'\t!\n";
    EnglishWords itWords =
        new EnglishWords(
            new ByteArrayInputStream(itTsv.getBytes(StandardCharsets.UTF_8)), empty, LanguageProfile.of("it"));
    EnglishSwipes itSwipes = new EnglishSwipes(itWords, empty, TypingData.letters("new_words"));
    assertEquals(0f, itSwipes.plain(), 1e-6f);

    for (String code : List.of("es", "fr", "de", "pt", "it")) {
      EnglishWords langWords =
          new EnglishWords(
              new ByteArrayInputStream("hola\t5000000\n".getBytes(StandardCharsets.UTF_8)),
              empty,
              LanguageProfile.of(code));
      assertEquals(code, 0f, new EnglishSwipes(langWords, empty, TypingData.letters("new_words")).plain(), 1e-6f);
    }

    List<SwipeWords.Word> dellFound = itSwipes.find(read("dell"), "", List.of(), 5);
    assertFalse(dellFound.isEmpty());
    for (SwipeWords.Word w : dellFound)
      assertFalse("Elision token must not be a standalone swipe: " + w.text(), w.text().endsWith("'"));
    assertEquals("elle", itSwipes.find(read("elle"), "", List.of(), 5).get(0).text());
  }
}
