// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;

/**
 * Verifies CLDR emoji catalog search and inline emoji strip suggestions for es, fr, de, pt, and it.
 */
public final class MultilingualEmojiTest {
  private static final List<EmojiCatalog.Entry> ALL = loadCatalog();
  private static final Map<String, EmojiWords> WORDS = loadWords();

  private static List<EmojiCatalog.Entry> loadCatalog() {
    try {
      String json = new String(Files.readAllBytes(Path.of("src/main/assets/emoji/catalog.json")), StandardCharsets.UTF_8);
      int pos = json.indexOf("\"entries\":[");
      assertTrue("Missing entries array in catalog.json", pos >= 0);
      pos += "\"entries\":[".length();
      int total = 0;
      List<EmojiCatalog.Entry> entries = new ArrayList<>();
      while (pos < json.length()) {
        char c = json.charAt(pos);
        if (c == ']') break;
        if (c == ',' || Character.isWhitespace(c)) {
          pos++;
          continue;
        }
        assertEquals('{', c);
        pos++;
        String emoji = null, name = null, subgroup = null;
        int group = 0;
        Map<String, String> kw = new HashMap<>();
        while (pos < json.length() && json.charAt(pos) != '}') {
          if (json.charAt(pos) == ',') {
            pos++;
            continue;
          }
          int[] next = {pos};
          String key = readJsonString(json, next);
          pos = next[0];
          assertEquals(':', json.charAt(pos));
          pos++;
          switch (key) {
            case "emoji" -> {
              next[0] = pos;
              emoji = readJsonString(json, next);
              pos = next[0];
            }
            case "name" -> {
              next[0] = pos;
              name = readJsonString(json, next);
              pos = next[0];
            }
            case "subgroup" -> {
              next[0] = pos;
              subgroup = readJsonString(json, next);
              pos = next[0];
            }
            case "group" -> {
              int start = pos;
              while (pos < json.length() && Character.isDigit(json.charAt(pos))) pos++;
              group = Integer.parseInt(json.substring(start, pos));
            }
            case "kw" -> {
              assertEquals('{', json.charAt(pos));
              pos++;
              while (pos < json.length() && json.charAt(pos) != '}') {
                if (json.charAt(pos) == ',') {
                  pos++;
                  continue;
                }
                next[0] = pos;
                String lang = readJsonString(json, next);
                pos = next[0];
                assertEquals(':', json.charAt(pos));
                pos++;
                next[0] = pos;
                String val = readJsonString(json, next);
                pos = next[0];
                kw.put(lang, val);
              }
              assertEquals('}', json.charAt(pos));
              pos++;
            }
            default -> {
              next[0] = pos;
              if (json.charAt(pos) == '"') {
                readJsonString(json, next);
                pos = next[0];
              } else {
                while (pos < json.length() && json.charAt(pos) != ',' && json.charAt(pos) != '}') pos++;
              }
            }
          }
        }
        assertEquals('}', json.charAt(pos));
        pos++;
        total++;
        EmojiCatalog.Entry entry = new EmojiCatalog.Entry(emoji, name, kw, group, subgroup);
        if (entry.key.equals(entry.emoji) && entry.group != 9) entries.add(entry);
      }
      assertTrue("Expected > 3900 total entries, got " + total, total > 3900);
      assertTrue("Expected > 1900 base entries, got " + entries.size(), entries.size() > 1900);
      return entries;
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  private static String readJsonString(String s, int[] pos) {
    assertEquals('"', s.charAt(pos[0]));
    StringBuilder out = new StringBuilder();
    int i = pos[0] + 1;
    while (i < s.length()) {
      char c = s.charAt(i++);
      if (c == '"') {
        pos[0] = i;
        return out.toString();
      }
      if (c == '\\') {
        char esc = s.charAt(i++);
        switch (esc) {
          case '"', '\\', '/' -> out.append(esc);
          case 'n' -> out.append('\n');
          case 'r' -> out.append('\r');
          case 't' -> out.append('\t');
          case 'u' -> {
            out.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
            i += 4;
          }
          default -> out.append(esc);
        }
      } else {
        out.append(c);
      }
    }
    throw new IllegalStateException("Unterminated JSON string");
  }

  private static Map<String, EmojiWords> loadWords() {
    try {
      return EmojiWords.load(TypingData.open("emoji/words.tsv"));
    } catch (IOException missing) {
      throw new UncheckedIOException(missing);
    }
  }

  private static List<String> search(String query, String language) {
    return EmojiCatalog.search(ALL, query, language).stream().map(e -> e.emoji).collect(Collectors.toList());
  }

  private static String offered(String language, String text) {
    EmojiWords words = WORDS.get(language);
    assertNotNull("Missing EmojiWords section for " + language, words);
    int start = text.lastIndexOf(' ') + 1;
    EmojiWords.Found found = words.find(text.substring(0, start), text.substring(start), "");
    return found == null ? null : found.emoji();
  }

  @Test
  public void catalogSearchesEmojiInAllFiveNewLanguages() {
    // Heart search (both accented/ligature and unaccented)
    assertTrue(search("corazón", "es").contains("❤️"));
    assertTrue(search("corazon", "es").contains("❤️"));
    assertTrue(search("coeur", "fr").contains("❤️"));
    assertTrue(search("cœur", "fr").contains("❤️"));
    assertTrue(search("herz", "de").contains("❤️"));
    assertTrue(search("coração", "pt").contains("❤️"));
    assertTrue(search("coracao", "pt").contains("❤️"));
    assertTrue(search("cuore", "it").contains("❤️"));

    // Birthday & non-Vietnamese accent preservation (e.g. réunion must not become reúnion)
    assertTrue(search("cumpleaños", "es").contains("🎂"));
    assertTrue(search("anniversaire", "fr").contains("🎂"));
    assertTrue(search("réunion", "fr").contains("🇷🇪"));
    assertTrue(search("geburtstag", "de").contains("🎂"));
    assertTrue(search("aniversário", "pt").contains("🎂"));
    assertTrue(search("compleanno", "it").contains("🎂"));

    // Flag prefix stripping across all 5 languages
    assertEquals("🇪🇸", search("españa", "es").get(0));
    assertEquals("🇫🇷", search("france", "fr").get(0));
    assertEquals("🇩🇪", search("deutschland", "de").get(0));
    assertEquals("🇧🇷", search("brasil", "pt").get(0));
    assertEquals("🇮🇹", search("italia", "it").get(0));

    // Ligatures and ß folding in catalog search
    assertTrue(search("strasse", "de").contains("🚸"));
    assertTrue(search("straße", "de").contains("🚸"));
    assertTrue(search("espana", "es").contains("🇪🇸"));
    assertTrue(search("noel", "fr").contains("🎄"));
    assertTrue(search("noël", "fr").contains("🎄"));

    // Multi-language fallback search
    assertEquals(
        EmojiCatalog.search(ALL, "corazón", "es"),
        EmojiCatalog.search(ALL, "corazón", "en", List.of("en", "es")));

    // Negated CLDR descriptions do not surface on positive search terms
    assertFalse(search("content", "fr").contains("😒"));
    assertFalse(search("feliz", "pt").contains("😒"));
    assertFalse(search("piace", "it").contains("😠"));
  }

  @Test
  public void inlineEmojiWordsSuggestAndRespectNegationInAllFiveNewLanguages() {
    // es
    assertEquals("❤️", offered("es", "corazón"));
    assertEquals("❤️", offered("es", "corazon"));
    assertEquals("🎂", offered("es", "cumpleaños"));
    assertEquals("🇪🇸", offered("es", "españa"));
    assertNull(offered("es", "no feliz"));
    assertNull(offered("es", "nunca feliz"));
    assertNull(offered("es", "sin amor"));
    assertNull(offered("es", "jamás triste"));
    assertNull(offered("es", "tampoco feliz"));
    assertNull(offered("es", "granada"));

    // fr
    assertEquals("🎂", offered("fr", "anniversaire"));
    assertEquals("❤️", offered("fr", "coeur"));
    assertEquals("❤️", offered("fr", "cœur"));
    assertEquals("🇫🇷", offered("fr", "france"));
    assertNull(offered("fr", "pas heureux"));
    assertNull(offered("fr", "ne pleure"));
    assertNull(offered("fr", "jamais heureux"));
    assertNull(offered("fr", "sans amour"));
    assertNull(offered("fr", "aucun amour"));
    assertNull(offered("fr", "la réunion"));

    // de
    assertEquals("🎂", offered("de", "geburtstag"));
    assertEquals("❤️", offered("de", "herz"));
    assertEquals("🇩🇪", offered("de", "deutschland"));
    assertNull(offered("de", "nicht glücklich"));
    assertNull(offered("de", "kein glück"));
    assertNull(offered("de", "keine liebe"));
    assertNull(offered("de", "nie traurig"));
    assertNull(offered("de", "ohne liebe"));

    // pt
    assertEquals("🎂", offered("pt", "aniversário"));
    assertEquals("❤️", offered("pt", "coração"));
    assertEquals("❤️", offered("pt", "coracao"));
    assertEquals("🇧🇷", offered("pt", "brasil"));
    assertEquals("🇧🇷", offered("pt", "no brasil")); // Portuguese "no" means "in the", not negation
    assertNull(offered("pt", "não feliz"));
    assertNull(offered("pt", "nao feliz"));
    assertNull(offered("pt", "nunca feliz"));
    assertNull(offered("pt", "sem amor"));
    assertNull(offered("pt", "jamais triste"));
    assertNull(offered("pt", "peru"));
    assertNull(offered("pt", "reunião"));

    // it
    assertEquals("🎂", offered("it", "compleanno"));
    assertEquals("❤️", offered("it", "cuore"));
    assertEquals("🇮🇹", offered("it", "italia"));
    assertNull(offered("it", "non felice"));
    assertNull(offered("it", "mai felice"));
    assertNull(offered("it", "senza amore"));
    assertNull(offered("it", "nessun amore"));
    assertNull(offered("it", "riunione"));

    // Existing Vietnamese "mai" (tomorrow) must not be blocked by Italian "mai"
    assertEquals("🎂", offered("vi", "mai sinh nhật"));
  }

  @Test
  public void ordinaryWordsOfferNothingAndStaysFlagsHoldInAllFiveNewLanguages() {
    Map<String, String> ordinary =
        Map.of(
            "es", "el la los las un una de en y que por para con sin es son no sí pero como muy bien",
            "fr", "le la les un une de des et est sont pas pour avec dans sur ne mais oui comme très",
            "de", "der die das ein eine und ist sind nicht für mit auf in zu von oder aber wie uhr bitte",
            "pt", "o a os as um uma de do da em e que por para com sem não sim mas como muito bem",
            "it", "il lo la i gli le un una di da in con su per tra fra e che non sì ma come fatto bene");
    for (Map.Entry<String, String> entry : ordinary.entrySet()) {
      for (String word : entry.getValue().split(" ")) {
        assertNull(entry.getKey() + " should not suggest emoji for " + word, offered(entry.getKey(), word));
      }
    }

    assertTrue(WORDS.get("es").find("feliz ", "cumpleaños", "").stays());
    assertFalse(WORDS.get("es").find("", "cumpleaños", "").stays());
    assertTrue(WORDS.get("fr").find("joyeux ", "anniversaire", "").stays());
    assertFalse(WORDS.get("fr").find("", "anniversaire", "").stays());
    assertTrue(WORDS.get("de").find("alles gute zum ", "geburtstag", "").stays());
    assertFalse(WORDS.get("de").find("", "geburtstag", "").stays());
    assertTrue(WORDS.get("pt").find("feliz ", "aniversário", "").stays());
    assertFalse(WORDS.get("pt").find("", "aniversário", "").stays());
    assertTrue(WORDS.get("it").find("buon ", "compleanno", "").stays());
    assertFalse(WORDS.get("it").find("", "compleanno", "").stays());
  }

  @Test
  public void everyWordInNewLanguageSectionsWorksAsWrittenAndCatalogHasEveryEmoji() throws IOException {
    Set<String> known = ALL.stream().map(e -> e.emoji).collect(Collectors.toSet());
    Set<String> newLangs = Set.of("es", "fr", "de", "pt", "it");
    Map<String, Integer> wordCounts = new HashMap<>();
    String language = "";
    for (String line :
        new String(TypingData.open("emoji/words.tsv").readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
      if (line.startsWith("#") || line.isEmpty()) continue;
      if (line.startsWith("[")) {
        language = line.substring(1, line.length() - 1);
        continue;
      }
      if (!newLangs.contains(language)) continue;
      String emoji = line.substring(0, line.indexOf('\t')).replace("~", "");
      assertTrue(language + " emoji missing from base catalog: " + emoji, known.contains(emoji));
      for (String raw : line.substring(line.indexOf('\t') + 1).split("\\|")) {
        String typed = raw.replaceAll("[+?]$", "");
        assertEquals(language + ": " + typed, emoji, offered(language, typed));
        wordCounts.merge(language, 1, Integer::sum);
      }
    }
    for (String lang : newLangs) {
      int count = wordCounts.getOrDefault(lang, 0);
      assertTrue(lang + " word count too low: " + count, count >= 350);
    }
  }
}
