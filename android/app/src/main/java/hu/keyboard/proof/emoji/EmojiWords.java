// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * The emoji that words stand for, which the strip offers while they are typed: ❤️ for "tim" and 🎂 for "sinh nhật".
 * It is asked at every key, so it only looks words up in a table and keeps those before the open one. Main thread only.
 */
public final class EmojiWords {
  /**
   * @param before how many letters of the text before the word belong to the phrase, as "sinh " does to "nhật"
   * @param stays whether the emoji goes after the phrase, "mệt quá 😫", and not in its place
   */
  public record Found(String emoji, int before, boolean stays) {}

  /**
   * @param toned whether the emoji has skin tones
   * @param doubtful whether the word mostly means another one in a text without marks, as "cua" does "của"
   */
  private record Entry(String emoji, boolean toned, boolean stays, boolean doubtful) {}

  /** A phrase has at most this many words; see tools/build_emoji_words.py. */
  static final int MOST = 4;

  /** "không vui" is not 😊, per typing language so words like Italian "mai" or Portuguese "no" do not collide. */
  private static final Set<String> EN_NOT =
      Set.of(
          "not", "no", "never", "without", "don't", "dont", "doesn't", "didn't", "isn't", "wasn't", "aren't", "won't",
          "can't", "cannot");
  private static final Set<String> VI_NOT =
      merge(EN_NOT, "không", "ko", "hông", "hong", "chẳng", "chả", "chưa", "đừng", "khong", "chua", "dung");
  private static final Map<String, Set<String>> NOT =
      Map.of(
          "en", EN_NOT,
          "vi", VI_NOT,
          "es", Set.of("no", "nunca", "sin", "jamás", "jamas", "tampoco"),
          "fr", Set.of("ne", "pas", "jamais", "sans", "aucun", "aucune"),
          "de", Set.of("nicht", "kein", "keine", "keinen", "keinem", "keiner", "nie", "ohne"),
          "pt", Set.of("não", "nao", "nunca", "sem", "jamais"),
          "it", Set.of("non", "mai", "senza", "nessun", "nessuno", "nessuna"));

  private static Set<String> merge(Set<String> base, String... extra) {
    Set<String> merged = new java.util.HashSet<>(base);
    java.util.Collections.addAll(merged, extra);
    return Set.copyOf(merged);
  }

  private final Map<String, Entry> entries = new HashMap<>();
  /** Whether a tone goes to its usual place, "hoà" as "hòa". Other languages keep theirs: "réunion". */
  private final boolean vietnamese;
  private final Set<String> negations;

  /** The words right before the open one, the nearest first, and how far from it each begins. */
  private final String[] earlier = new String[MOST];
  private final int[] starts = new int[MOST];
  private int count;
  /** The text that these are from, and whether it goes without marks. */
  private String known = "";
  private boolean plain;

  private EmojiWords(String language) {
    vietnamese = language.equals("vi");
    negations = NOT.getOrDefault(language, EN_NOT);
  }

  /** Reads the words of all languages from assets/emoji/words.tsv, by the codes of the languages. */
  public static Map<String, EmojiWords> load(InputStream in) throws IOException {
    Map<String, EmojiWords> languages = new HashMap<>();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      EmojiWords words = null;
      for (String line = reader.readLine(); line != null; line = reader.readLine()) {
        if (line.startsWith("[")) {
          String language = line.substring(1, line.length() - 1);
          languages.put(language, words = new EmojiWords(language));
        } else if (words != null) words.add(line);
      }
    }
    return languages;
  }

  private void add(String line) {
    int tab = line.indexOf('\t');
    boolean toned = line.charAt(tab - 1) == '~';
    String emoji = line.substring(0, toned ? tab - 1 : tab);
    Entry goes = new Entry(emoji, toned, false, false),
        stays = new Entry(emoji, toned, true, false),
        doubtful = new Entry(emoji, toned, false, true);
    for (int from = tab + 1, to; from < line.length(); from = to + 1) {
      to = line.indexOf('|', from);
      if (to < 0) to = line.length();
      char sign = line.charAt(to - 1);
      Entry entry = sign == '+' ? stays : sign == '?' ? doubtful : goes;
      entries.put(line.substring(from, entry == goes ? to : to - 1), entry);
    }
  }

  /**
   * What a word stands for, together with the words before it where they make a phrase, or null.
   *
   * @param before the text before the word
   * @param tone the skin tone for hands and people, or ""
   */
  public Found find(String before, String word, String tone) {
    if (word.isEmpty()) return null;
    if (!before.equals(known)) read(before);
    for (String form : forms(usual(word))) {
      Entry best = entries.get(form);
      int used = 0;
      String phrase = form;
      for (int i = 0; i < Math.min(count, MOST - 1); i++) {
        phrase = earlier[i] + " " + phrase;
        Entry longer = entries.get(phrase);
        if (longer == null) continue;
        best = longer;
        used = i + 1;
      }
      if (best == null) continue;
      if (used < count && negations.contains(earlier[used]) || best.doubtful() && plain) return null;
      return new Found(
          best.toned() ? toned(best.emoji(), tone) : best.emoji(), used == 0 ? 0 : starts[used - 1], best.stays());
    }
    return null;
  }

  /** Takes the last words of a text, as far as nothing but single spaces stands between them. */
  private void read(String before) {
    known = before;
    count = 0;
    for (int end = before.length(); count < MOST && end > 0 && before.charAt(end - 1) == ' '; ) {
      int start = end - 1;
      while (start > 0 && inWord(before.codePointBefore(start))) start = before.offsetByCodePoints(start, -1);
      if (start == end - 1) break;
      earlier[count] = usual(before.substring(start, end - 1));
      starts[count++] = before.length() - start;
      end = start;
    }
    // One word may well have no marks of its own.
    plain = count > 1 && before.chars().noneMatch(c -> c >= 128 && Character.isLetter(c));
  }

  private static boolean inWord(int cp) {
    return Character.isLetter(cp) || cp == '\'' || cp == '\u2019' || Character.getType(cp) == Character.NON_SPACING_MARK;
  }

  /** A word in small letters, with its marks and apostrophes as the table has them. */
  private String usual(String word) {
    String small = word.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
    for (int i = 0; i < small.length(); i++)
      if (small.charAt(i) >= 128)
        return vietnamese ? VietnameseModel.normalize(small) : Normalizer.normalize(small, Normalizer.Form.NFC);
    return small;
  }

  /** The word itself, and what it is the drawn-out form of: "hahaha" of "haha", "yêuuu" of "yêu", "kkkkk" of "kkk". */
  private static List<String> forms(String word) {
    int length = word.length();
    boolean repeats = length > 4;
    for (int i = 2; i < length && repeats; i++) repeats = word.charAt(i) == word.charAt(i - 2);
    if (repeats && word.charAt(0) != word.charAt(1)) return List.of(word, word.substring(0, 4));
    int end = length;
    while (end > 1 && word.charAt(end - 1) == word.charAt(end - 2)) end--;
    if (length - end < 2) return List.of(word);
    String once = word.substring(0, end), last = word.substring(length - 1);
    return List.of(word, once, once + last, once + last + last);
  }

  /** The same emoji in a skin tone, which goes right after its first sign. */
  static String toned(String emoji, String tone) {
    if (tone.isEmpty()) return emoji;
    int first = Character.charCount(emoji.codePointAt(0));
    String rest = emoji.substring(first);
    return emoji.substring(0, first) + tone + (rest.startsWith("\ufe0f") ? rest.substring(1) : rest);
  }
}
