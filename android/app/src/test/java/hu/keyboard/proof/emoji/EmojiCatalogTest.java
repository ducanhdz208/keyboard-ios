// SPDX-License-Identifier: Apache-2.0
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.Test;

public final class EmojiCatalogTest {
  /** An entry as tools/build_emoji_catalog.py writes it: Android's own JSON reader is missing in unit tests. */
  private static final Pattern ENTRY =
      Pattern.compile(
          "\\{\"emoji\":\"([^\"]+)\",\"name\":\"([^\"]+)\",\"kw\":\\{([^}]*)\\},"
              + "\"group\":(\\d+),\"subgroup\":\"([^\"]+)\"");
  private static final Pattern KEYWORD = Pattern.compile("\"([a-z]{2})\":\"((?:\\\\.|[^\"])*)\"");

  /** The emoji that ship with the app, without the skin tones that the panel leaves out too. */
  private static final List<EmojiCatalog.Entry> ALL = all();

  private static List<EmojiCatalog.Entry> all() {
    try {
      byte[] file = Files.readAllBytes(Path.of("src/main/assets/emoji/catalog.json"));
      Matcher entries = ENTRY.matcher(new String(file, StandardCharsets.UTF_8));
      List<EmojiCatalog.Entry> all = new ArrayList<>();
      int count = 0;
      for (; entries.find(); count++) {
        Map<String, String> words = new HashMap<>();
        Matcher kw = KEYWORD.matcher(entries.group(3));
        while (kw.find()) words.put(kw.group(1), kw.group(2).replace("\\\"", "\""));
        EmojiCatalog.Entry entry =
            new EmojiCatalog.Entry(
                entries.group(1), entries.group(2), words, Integer.parseInt(entries.group(4)), entries.group(5));
        if (entry.key.equals(entry.emoji) && entry.group != 9) all.add(entry);
      }
      assertTrue("Only " + count + " entries read", count > 3900);
      return all;
    } catch (java.io.IOException unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  private static List<String> search(String query, String language) {
    return EmojiCatalog.search(ALL, query, language).stream().map(entry -> entry.emoji).collect(Collectors.toList());
  }

  private static List<String> first(int count, String query) {
    List<String> found = search(query, "vi");
    return found.subList(0, Math.min(count, found.size()));
  }

  @Test
  public void flagsAreFoundByTheirCountry() {
    for (String language : List.of("vi", "en")) {
      assertEquals(List.of("🇺🇸"), search("us", language));
      assertEquals(List.of("🇺🇸"), search("usa", language));
      assertEquals("🇬🇧", search("uk", language).get(0));
      assertEquals(List.of("🇯🇵"), search("jp", language));
      assertEquals("🇯🇵", search("japan", language).get(0));
      assertNotEquals("Words come before the codes", "🇩🇴", search("do", language).get(0));
    }
    assertEquals("🇺🇸", first(1, "mỹ").get(0));
    assertTrue("After Myanmar", first(2, "my").contains("🇺🇸"));
    assertEquals("🇬🇧", first(1, "anh").get(0));
    assertEquals("🇻🇳", first(1, "việt nam").get(0));
  }

  @Test
  public void theOtherLanguageHelpsOut() {
    List<String> both = List.of("en", "vi");
    assertEquals(List.of(), EmojiCatalog.search(ALL, "vui", "en"));
    assertEquals(EmojiCatalog.search(ALL, "vui", "vi"), EmojiCatalog.search(ALL, "vui", "en", both));
    assertEquals("Only if the user types in it", List.of(), EmojiCatalog.search(ALL, "vui", "en", List.of("en")));
    assertEquals("Only if nothing else fits",
        EmojiCatalog.search(ALL, "can", "en"), EmojiCatalog.search(ALL, "can", "en", both));
  }

  @Test
  public void everydayVietnameseWordsFindTheirEmoji() {
    assertTrue(first(8, "cười").contains("😂"));
    assertEquals(List.of("🐶", "🐕"), first(2, "chó"));
    assertTrue(first(3, "mèo").contains("🐱"));
    assertEquals("🎂", first(1, "sinh nhật").get(0));
    assertEquals("❤️", first(1, "tim").get(0));
    assertEquals("🍜", first(1, "phở").get(0));
    assertEquals("🐷", first(1, "heo").get(0));
    assertEquals("🧧", first(1, "tết").get(0));
    assertTrue(first(6, "yêu").contains("❤️"));
    assertTrue(first(2, "khóc").contains("😭"));
  }

  @Test
  public void marksSayWhichWordIsMeant() {
    assertFalse("Not the chopsticks", search("chó", "vi").contains("🥢"));
    assertFalse("Nor a haircut", search("chó", "vi").contains("💇"));
    assertTrue(Collections.disjoint(first(5, "tím"), first(5, "tim")));
  }

  @Test
  public void withoutMarksEveryReadingCounts() {
    assertTrue(search("cuoi", "vi").contains("😂"));
    assertTrue("cưới", search("cuoi", "vi").contains("👰"));
    assertTrue(search("do", "vi").contains("❤️")); // đỏ
    assertEquals(search("hoà bình", "vi"), search("hòa bình", "vi"));
  }

  @Test
  public void aWordOnItsWayAlreadyFinds() {
    assertTrue(search("sinh nh", "vi").contains("🎂"));
    assertTrue(search("cư", "vi").contains("😂"));
  }

  @Test
  public void englishWorksInBothLanguages() {
    for (String language : List.of("en", "vi", "vi-VN", "xx")) {
      assertTrue(language, search("birthday", language).contains("🎂"));
      assertEquals(language, "🍕", search("pizza", language).get(0));
    }
    assertEquals("🐕", search("dog", "en").get(0));
    assertTrue("Inside a word only where nothing else fits", search("ancake", "en").contains("🥞"));
    assertTrue("Vietnamese is for Vietnamese", search("cười", "en").isEmpty());
  }

  @Test
  public void keywordsListTheLanguageFirst() {
    EmojiCatalog.Entry cat =
        new EmojiCatalog.Entry("🐱", "cat face", Map.of("vi", "mặt mèo | miu", "en", "kitten | pet"), 2);
    assertEquals("mặt mèo | miu | kitten | pet | cat face", cat.keywords("vi-VN"));
    assertEquals("kitten | pet | cat face", cat.keywords("en"));
    assertEquals(2, cat.group);
  }

  @Test
  public void theOppositeIsNotFound() {
    assertFalse(first(20, "vui").contains("😒"));
    assertFalse(first(20, "hài lòng").contains("😒"));
    assertTrue(first(20, "không vui").contains("😒"));
  }

  @Test
  public void anyKeyMayBeTypedIntoTheSearch() {
    for (String text : "| || dog| |dog \\ * ( [ ? + . , ” ’ € • 1 🐶".split(" ")) search(text, "vi");
    assertEquals("🐶", first(1, "chó|").get(0));
  }

  /** English keywords have few marks, but whoever types them means one of these words. */
  @Test
  public void englishWordsWithMarksAreFound() {
    Map<String, String> words =
        Map.of(
            "crêpe", "🥞", "piña", "🥥", "café", "☕", "gyōza", "🥟", "türkiye", "🇹🇷", "curaçao", "🇨🇼", "réunion", "🇷🇪",
            "Réunion", "🇷🇪", "crê", "🥞");
    for (Map.Entry<String, String> word : words.entrySet())
      for (var form : java.text.Normalizer.Form.values()) {
        String typed = java.text.Normalizer.normalize(word.getKey(), form);
        assertTrue(typed, search(typed, "en").contains(word.getValue()));
      }
    assertTrue("As before without them", search("crepe", "en").contains("🥞"));
    assertTrue(search("reunion", "en").contains("🇷🇪"));
  }

  /** Telex makes these of "heart", "hearts" and "cars". Then the keys themselves are looked for, and no heat. */
  @Test
  public void whatTelexMakesOfAnEnglishWordIsNoOtherEnglishWord() {
    List<String> both = List.of("en", "vi");
    for (String made : List.of("heảt", "heát", "cảs"))
      assertEquals(made, List.of(), EmojiCatalog.search(ALL, made, "vi", both));
    assertEquals("Marks of its own count", "🥞", EmojiCatalog.search(ALL, "crêpe", "vi", both).get(0).emoji);
  }

  @Test
  public void vietnameseWordsAreNotTakenForTheBeginningOfEnglishOnes() {
    List<String> both = List.of("en", "vi");
    assertEquals("No chocolate", List.of(), search("chó", "en"));
    assertEquals("🐶", EmojiCatalog.search(ALL, "chó", "en", both).get(0).emoji);
  }

  /** A mark on its own has no letter left once the marks are taken off. */
  @Test
  public void aMarkAloneFindsNothing() {
    for (String mark : List.of("\u0301", "\u0302\u0323", "\u0301 \u0301")) assertEquals(List.of(), search(mark, "en"));
    for (String mark : List.of("\u0301", "\u0302\u0323")) search(mark, "vi");
  }
}
