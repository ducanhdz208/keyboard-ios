// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every English word: the letter keys that type it, how it is written ("im" types "I'm", "london"
 * types "London") and how often it is used. Made by tools/auto_correct.
 */
final class EnglishWords {
  /** The ending of "John's", in {@link Phrases}. */
  static final int POSSESSIVE = 3;
  /** The first number of a word itself. */
  static final int FIRST = 4;
  /** Most people leave out the apostrophe, which takes another page of the keyboard, and capitals. */
  private static final float NO_APOSTROPHE = 0.22f, NO_CAPITAL = 0.1f;

  final WordTree words;
  /** How the words are written whose keys do not say it, by entry. */
  private final Map<Integer, String> written = new HashMap<>();
  private final BitSet kept = new BitSet(), rare = new BitSet();

  /**
   * Reads "keys, tab, uses per billion[, tab, how it is written[, tab, mark]]" in alphabetical
   * order. The mark is ! for a word that never takes the place of another one, and ? for one that
   * is only known to exist.
   */
  EnglishWords(InputStream in, Phrases phrases) throws IOException {
    List<String> keys = new ArrayList<>(1 << 17);
    List<Integer> uses = new ArrayList<>(1 << 17);
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.startsWith("#")) continue;
        String[] parts = line.split("\t");
        if (parts.length > 2 && !parts[2].isEmpty()) written.put(keys.size(), parts[2]);
        boolean seen = parts.length > 3 && parts[3].equals("?");
        if (seen) rare.set(keys.size());
        if (parts.length > 3 || !vowel(parts[0])) kept.set(keys.size());
        keys.add(parts[0]);
        uses.add(Integer.parseInt(parts[1]));
      }
    } catch (RuntimeException invalid) {
      throw new IOException("Invalid word list", invalid);
    }
    int n = keys.size(), number = FIRST;
    int[] word = new int[n];
    float[] typed = new float[n], alone = new float[n];
    for (int e = 0; e < n; e++) {
      boolean numbered = uses.get(e) >= phrases.floor && !rare.get(e) && number < phrases.words;
      word[e] = numbered ? number++ : Phrases.UNKNOWN;
      alone[e] = (float) -Math.log(uses.get(e) * 1e-9);
      String text = written.get(e);
      typed[e] = text == null ? 0 : text.indexOf('\'') >= 0 ? NO_APOSTROPHE : NO_CAPITAL;
    }
    words = new WordTree(keys.toArray(new String[0]), word, typed, alone, kept, phrases.words);
  }

  /** How an entry's word is written. */
  String text(int entry) {
    String text = written.get(entry);
    return text == null ? words.keys(words.node(entry)) : text;
  }

  /**
   * Whether the word may take the place of another one. Swear words never do, nor do abbreviations
   * and words that are only known to exist, so that they are left as typed.
   */
  boolean target(int entry) {
    return !kept.get(entry);
  }

  /** Whether the word is more than known to exist. */
  boolean usual(int entry) {
    return !rare.get(entry);
  }

  private static boolean vowel(String keys) {
    for (int i = 0; i < keys.length(); i++) if ("aeiouy".indexOf(keys.charAt(i)) >= 0) return true;
    return false;
  }

  /** The entry of a written word, or -1. A word that starts a sentence is rather no name. */
  int find(String text, boolean starts) {
    String plain = text.replace('\u2019', '\''), keys = plain.replace("'", "").toLowerCase(Locale.ROOT);
    if (!TelexKeys.letters(keys)) return -1;
    int node = words.tree.find(keys), found = -1;
    if (node < 0) return -1;
    for (int e = words.first(node); e < words.first(node + 1); e++) {
      String own = text(e);
      if (!own.equalsIgnoreCase(plain)) continue;
      if (own.equals(starts ? plain.toLowerCase(Locale.ROOT) : plain)) return e;
      found = e;
    }
    return found;
  }

  /** Whether a word is a name: about as often written with a capital as without, or more often. */
  boolean name(String text) {
    String keys = text.replace("\u2019", "").replace("'", "").toLowerCase(Locale.ROOT);
    int node = TelexKeys.letters(keys) ? words.tree.find(keys) : -1;
    if (node <= 0) return false;
    double capital = 0, small = 0;
    for (int e = words.first(node); e < words.first(node + 1); e++)
      if (Character.isUpperCase(text(e).codePointAt(0))) capital += Math.exp(-words.alone(e));
      else small += Math.exp(-words.alone(e));
    return capital > small / 3;
  }

  /** The numbers in {@link Phrases} of the last two words of a text, the older one first. */
  int[] context(String before) {
    int[] context = {Phrases.BREAK, Phrases.BREAK};
    int from = 0;
    boolean starts = true;
    for (int i = 0; i <= before.length(); i++) {
      char c = i < before.length() ? before.charAt(i) : ' ';
      if (Character.isLetterOrDigit(c) || ((c == '\'' || c == '\u2019') && i > from)) continue;
      if (i > from) {
        String word = before.substring(from, i);
        boolean first = starts;
        starts = false;
        if (Character.isDigit(word.charAt(0))) push(context, Phrases.NUMBER);
        else {
          int entry = find(word, first), quote = Math.max(word.lastIndexOf('\''), word.lastIndexOf('\u2019'));
          if (entry < 0 && quote > 0) {
            entry = find(word.substring(0, quote), first);
            push(context, entry < 0 ? Phrases.UNKNOWN : words.word(entry));
            boolean possessive = word.length() == quote + 2 && word.charAt(quote + 1) == 's';
            push(context, possessive ? POSSESSIVE : Phrases.UNKNOWN);
          } else push(context, entry < 0 ? Phrases.UNKNOWN : words.word(entry));
        }
      }
      from = i + 1;
      if (c != ' ') {
        context[0] = context[1] = Phrases.BREAK;
        starts = true;
      }
    }
    return context;
  }

  private static void push(int[] context, int word) {
    context[0] = context[1];
    context[1] = word;
  }
}
