// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;

public final class EmojiWordsTest {
  private static final Map<String, EmojiWords> WORDS = load();

  private static Map<String, EmojiWords> load() {
    try {
      return EmojiWords.load(TypingData.open("emoji/words.tsv"));
    } catch (IOException missing) {
      throw new UncheckedIOException(missing);
    }
  }

  /** What the strip offers for the last word of a text, or "". */
  private static String offered(String language, String text) {
    int start = text.lastIndexOf(' ') + 1;
    EmojiWords.Found found = WORDS.get(language).find(text.substring(0, start), text.substring(start), "");
    return found == null ? "" : found.emoji();
  }

  private static void expect(String language, String emoji, String... texts) {
    for (String text : texts) assertEquals(text, emoji, offered(language, text));
  }

  @Test
  public void wordsOfferTheirEmoji() {
    expect("vi", "❤️", "tim", "Tim", "TIM", "yêu", "trái tim", "tym");
    expect("vi", "🐶", "chó", "con chó");
    expect("vi", "😂", "cười", "haha");
    expect("vi", "☕", "cà phê", "đi cà phê");
    expect("en", "❤️", "love", "heart", "hearts", "I love");
    expect("en", "🍕", "pizza", "Pizza", "pizzas");
    expect("en", "🎄", "christmas", "merry christmas");
  }

  @Test
  public void ordinaryWordsOfferNothing() {
    for (String word : "anh em là có không và của được này cho đã đang con cái người gì ở với thì mà nhưng tôi mình bạn đi".split(" "))
      expect("vi", "", word);
    for (String word : "the a I you and to of in it is that was for on with as have be at not this but from they".split(" "))
      expect("en", "", word);
  }

  @Test
  public void thePhraseCountsBeforeItsLastWord() {
    expect("vi", "🎂", "sinh nhật", "chúc mừng sinh nhật", "Sinh Nhật");
    expect("vi", "🎆", "pháo hoa");
    expect("vi", "🌸", "hoa");
    expect("vi", "🎊", "chúc mừng năm mới");
    expect("vi", "🧋", "trà sữa");
    expect("vi", "🥛", "sữa");
    expect("en", "🎂", "happy birthday");
    expect("en", "🌭", "hot dog");
    assertEquals(new EmojiWords.Found("🎂", 5, false), WORDS.get("vi").find("mai sinh ", "nhật", ""));
    assertEquals(new EmojiWords.Found("🎂", 15, true), WORDS.get("vi").find("chúc mừng sinh ", "nhật", ""));
    assertEquals(new EmojiWords.Found("❤️", 0, false), WORDS.get("vi").find("con chó ", "tim", ""));
    expect("vi", "", "sinh, nhật", "sinh  nhật", "sinh\nnhật");
  }

  @Test
  public void whatIsSaidStaysAndANameGoes() {
    for (String[] text : new String[][] {{"mệt ", "quá"}, {"cảm ", "ơn"}, {"đi ", "học"}, {"di ", "hoc"}})
      assertTrue(text[1], WORDS.get("vi").find(text[0], text[1], "").stays());
    for (String[] text : new String[][] {{"trà ", "sữa"}, {"", "haha"}, {"sinh ", "nhật"}, {"viet ", "nam"}})
      assertFalse(text[1], WORDS.get("vi").find(text[0], text[1], "").stays());
    assertTrue(WORDS.get("en").find("good ", "morning", "").stays());
    assertFalse(WORDS.get("en").find("ice ", "cream", "").stays());
  }

  @Test
  public void aWordInsideAnotherIsNotMeant() {
    expect("vi", "", "chủ nhật", "ý kiến", "thị trường", "đầu tiên", "chăm sóc");
    expect("vi", "📊", "báo cáo");
    expect("vi", "👰", "cô dâu");
  }

  @Test
  public void theOppositeIsNotOffered() {
    expect("vi", "", "không vui", "chưa ngủ", "ko vui", "tao không yêu");
    expect("vi", "👎", "không thích");
    expect("vi", "🤷", "tao không biết");
    expect("en", "", "not happy", "don't love", "don\u2019t love", "never mad");
    expect("en", "🤷", "i don\u2019t know", "I don't know");
  }

  @Test
  public void drawnOutWordsAreTheSameWords() {
    expect("vi", "😂", "hahaha", "hahahahah", "kkk", "kkkkkkk");
    expect("vi", "😭", "huhuhu");
    expect("vi", "❤️", "yêuuu", "iuuuuu");
    expect("vi", "😋", "ngonnnn");
    expect("en", "😴", "zzz", "zzzzzz");
    expect("en", "🤔", "hmm", "hmmmmm");
    expect("en", "", "aaaa", "a", "www");
  }

  @Test
  public void vietnameseWithoutMarksIsUnderstoodWhereItIsClear() {
    expect("vi", "😢", "buon");
    expect("vi", "🎂", "sinh nhat");
    expect("vi", "🇻🇳", "viet nam");
    expect("vi", "", "cho", "but", "con voi toi", "ong noi");
    // "cua" is a crab, but in a text without marks it is "của".
    expect("vi", "🦀", "cua", "ăn cua", "chợ này bán cua");
    expect("vi", "", "ban nay cua", "toi noi ma");
    expect("vi", "❤️", "toi yeu em tim");
  }

  /** People mix both, and Telex leaves most English words alone. */
  @Test
  public void englishWordsCountOnTheVietnameseKeyboard() {
    expect("vi", "❤️", "love", "hôm nay love");
    expect("vi", "🎂", "happy birthday");
    expect("vi", "🍔", "burger");
    expect("vi", "", "man", "cat"); // "mặn" and "cắt" without their marks.
    expect("en", "", "tim", "yêu", "vui", "buon");
  }

  @Test
  public void olderTonePlacementAndSeparateMarksCountToo() {
    expect("vi", "✌️", "hoà bình", "hòa bình");
    for (var form : java.text.Normalizer.Form.values())
      expect("vi", "🎂", java.text.Normalizer.normalize("sinh nhật", form));
  }

  @Test
  public void handsTakeTheSkinToneAndNothingElseDoes() {
    EmojiWords words = WORDS.get("en");
    assertEquals("👍🏼", words.find("", "good", "🏼").emoji());
    assertEquals("✌🏿", words.find("", "peace", "🏿").emoji());
    assertEquals("🧑🏻‍🍳", words.find("", "chef", "🏻").emoji());
    assertEquals("❤️", words.find("", "love", "🏼").emoji());
    assertEquals("👍", words.find("", "good", "").emoji());
  }

  /** The strip may only show what the emoji panel knows, also in every skin tone. */
  @Test
  public void everyEmojiIsInTheCatalog() throws IOException {
    String catalog = new String(TypingData.open("emoji/catalog.json").readAllBytes(), StandardCharsets.UTF_8);
    Set<String> known = new HashSet<>();
    Matcher entries = Pattern.compile("\\{\"emoji\":\"([^\"]+)\"").matcher(catalog);
    while (entries.find()) known.add(entries.group(1));
    int count = 0;
    for (String line :
        new String(TypingData.open("emoji/words.tsv").readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
      if (line.startsWith("#") || line.startsWith("[")) continue;
      count++;
      String emoji = line.substring(0, line.indexOf('\t'));
      if (!emoji.endsWith("~")) assertTrue(emoji, known.contains(emoji));
      else
        for (String tone : List.of("", "🏻", "🏼", "🏽", "🏾", "🏿")) {
          String toned = EmojiWords.toned(emoji.substring(0, emoji.length() - 1), tone);
          assertTrue(toned, known.contains(toned));
        }
    }
    assertTrue("Only " + count, count > 1000);
  }

  /** It runs at every key on the thread that draws, so it must cost next to nothing. */
  @Test
  public void lookingUpIsQuick() {
    String[] before = {"", "mai là sinh ", "hôm nay tôi không ", "chúc mừng sinh nhật bạn nhé, chúc bạn luôn "};
    String[] typed = {"t", "ti", "tim", "nh", "nhậ", "nhật", "vui", "hahahaha", "khôngggg"};
    EmojiWords words = WORDS.get("vi");
    int rounds = 20_000, found = 0;
    long start = 0;
    for (int i = -rounds; i < rounds; i++) {
      if (i == 0) start = System.nanoTime(); // The first half only warms up.
      if (words.find(before[(i & 0xffff) / 9 % before.length], typed[(i & 0xffff) % typed.length], "") != null) found++;
    }
    double micros = (System.nanoTime() - start) / 1000.0 / rounds;
    assertTrue(found > 0);
    assertTrue(micros + " µs for a word", micros < 50);
  }

  /** Vietnamese moves the tone to "reúnion"; English must not. */
  @Test
  public void englishWordsKeepTheirMarks() {
    for (var form : java.text.Normalizer.Form.values()) {
      expect("en", "🇷🇪", java.text.Normalizer.normalize("réunion", form), java.text.Normalizer.normalize("Réunion", form));
      expect("en", "🇨🇼", java.text.Normalizer.normalize("curaçao", form));
      expect("en", "🇹🇷", java.text.Normalizer.normalize("türkiye", form));
    }
  }

  @Test
  public void everyWordOfTheTableIsFoundAsItStandsThere() throws IOException {
    String language = "";
    for (String line :
        new String(TypingData.open("emoji/words.tsv").readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
      if (line.startsWith("[")) language = line.substring(1, line.length() - 1);
      if (!language.equals("en") || line.startsWith("[")) continue;
      String emoji = line.substring(0, line.indexOf('\t')).replace("~", "");
      for (String word : line.substring(line.indexOf('\t') + 1).split("\\|"))
        for (String typed : List.of(word, word.replace('\'', '\u2019')))
          assertEquals(typed, emoji, offered("en", typed.replaceAll("[+?]$", "")));
    }
  }
}
