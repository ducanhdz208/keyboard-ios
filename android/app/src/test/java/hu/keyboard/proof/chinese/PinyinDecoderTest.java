// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import static org.junit.Assert.*;

import hu.keyboard.proof.typing.Phrases;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

public class PinyinDecoderTest {
  private static PinyinWords words;
  private static Phrases phrases;

  @BeforeClass
  public static void load() throws IOException {
    Path assets = Path.of("src/main/assets");
    try (InputStream w = Files.newInputStream(assets.resolve("chinese/words.bin"));
        InputStream p = Files.newInputStream(assets.resolve("phrases/zh.bin"))) {
      words = PinyinWords.load(w);
      phrases = Phrases.load(p);
    }
  }

  private static PinyinDecoder typed(String keys) {
    PinyinDecoder decoder = new PinyinDecoder(words, phrases, null);
    for (char c : keys.toCharArray()) decoder.type(c);
    return decoder;
  }

  private static List<String> texts(List<PinyinDecoder.Candidate> candidates) {
    return candidates.stream().map(PinyinDecoder.Candidate::text).collect(Collectors.toList());
  }

  private static String first(String keys) {
    return typed(keys).sentences(1).get(0).text();
  }

  @Test
  public void aWholeSentenceComesFirst() {
    assertEquals("你好吗", first("nihaoma"));
    assertEquals("我们明天去北京", first("womenmingtianqubeijing"));
  }

  @Test
  public void aWordForTheFirstKeysSaysHowManyItTakes() {
    List<PinyinDecoder.Candidate> found = typed("nihaoma").words(20);
    PinyinDecoder.Candidate hello = found.stream().filter(c -> c.text().equals("你好")).findFirst().orElseThrow();
    assertEquals(5, hello.keys());
    assertTrue(texts(found).contains("你"));
  }

  @Test
  public void lettersThatCanBeCutInTwoWaysOfferBoth() {
    List<String> found = texts(typed("xian").words(40));
    assertTrue(found.toString(), found.contains("先") && found.contains("西安"));
  }

  @Test
  public void firstLettersStandForWords() {
    assertTrue(texts(typed("nh").words(10)).contains("你好"));
    assertTrue(texts(typed("zhg").words(10)).contains("中国"));
    assertTrue(texts(typed("zg").words(10)).contains("中国"));
  }

  @Test
  public void anUnfinishedSyllableIsCompleted() {
    assertTrue(texts(typed("niha").sentences(5)).contains("你好"));
    assertTrue(texts(typed("zhonggu").sentences(5)).contains("中国"));
  }

  @Test
  public void umlautIsTypedWithVAndWithU() {
    assertTrue(texts(typed("lv").words(40)).contains("绿"));
    assertTrue(texts(typed("celve").sentences(5)).contains("策略"));
    assertTrue(texts(typed("celue").sentences(5)).contains("策略"));
  }

  @Test
  public void takingKeysBackLeavesNoTrace() {
    PinyinDecoder decoder = typed("nihaom");
    List<PinyinDecoder.Candidate> sentences = decoder.sentences(5), found = decoder.words(20);
    for (char c : "axian".toCharArray()) decoder.type(c);
    for (int i = 0; i < 5; i++) decoder.back();
    assertEquals(sentences, decoder.sentences(5));
    assertEquals(found, decoder.words(20));
    for (int i = 0; i < 20; i++) decoder.back();
    assertEquals(List.of(), decoder.sentences(5));
    assertEquals(List.of(), decoder.words(5));
  }

  @Test
  public void keysThatSpellNothingHaveNoSentence() {
    for (String keys : new String[] {"vvv", "i", "u", "?", "N"}) {
      assertEquals(keys, List.of(), typed(keys).sentences(5));
      assertEquals(keys, List.of(), typed(keys).words(5));
    }
    // What comes before them can still be picked.
    assertTrue(texts(typed("nihaov").words(10)).contains("你好"));
  }

  @Test
  public void theWordsBeforeDecide() {
    PinyinDecoder decoder = new PinyinDecoder(words, phrases, null);
    String alone = null;
    for (String before : new String[] {null, "两"}) {
      decoder.start(Phrases.BREAK, before == null ? Phrases.BREAK : words.number(before));
      for (char c : "ge".toCharArray()) decoder.type(c);
      alone = decoder.sentences(1).get(0).text();
    }
    assertEquals("个", alone);
  }

  @Test(timeout = 20_000)
  public void aVeryLongTextIsNotRefused() {
    PinyinDecoder decoder = typed("womenmingtianqubeijing".repeat(10));
    assertEquals("我们明天去北京".repeat(10).length(), decoder.sentences(1).get(0).text().length());
  }

  @Test
  public void aDamagedListIsRefused() throws IOException {
    byte[] whole = Files.readAllBytes(Path.of("src/main/assets/chinese/words.bin"));
    for (byte[] damaged : new byte[][] {{}, {1, 2, 3, 4}, java.util.Arrays.copyOf(whole, whole.length - 1),
        java.util.Arrays.copyOf(whole, whole.length + 1)})
      assertThrows(IOException.class, () -> PinyinWords.load(new ByteArrayInputStream(damaged)));
  }
}
