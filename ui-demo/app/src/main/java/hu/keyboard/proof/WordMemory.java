// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The user's own words: names and slang typed often, and words kept against a correction. Holds
 * single words with a count, never sentences or what was typed around them. Used from the main
 * thread and the correction threads.
 */
final class WordMemory {
  /** Times a word the dictionary lacks must be left as typed before it counts as the user's own. */
  private static final int USUAL = 3;
  private static final int LIMIT = 1500, LONGEST = 24;
  /** Words typed before the counts say much; keeps the first learned words from dominating. */
  private static final double START = 500;

  private static final class Entry {
    String text;
    int count;
  }

  /** Least recently typed first. */
  private final LinkedHashMap<String, Entry> words = new LinkedHashMap<>(64, 0.75f, true);
  private long typed;
  private boolean changed;
  /** The answer of {@link #own}, until a word changes. */
  private List<Own> own;

  /** Whether this is one of the user's own words. */
  synchronized boolean knows(String word) {
    Entry entry = words.get(key(word));
    return entry != null && entry.count >= USUAL;
  }

  /** Counts a finished word. Only one that the dictionary lacks is remembered. */
  synchronized void typed(String word, boolean inDictionary) {
    typed++;
    if (inDictionary && !words.containsKey(key(word))) return;
    add(word, 1);
  }

  /** The user took back a correction or chose the typed form, so the word is right as it is. */
  synchronized void keep(String word) {
    add(word, USUAL);
  }

  private void add(String word, int times) {
    String key = key(word);
    int length = key.codePointCount(0, key.length());
    if (length < 2 || length > LONGEST || !key.codePoints().allMatch(Character::isLetter)) return;
    Entry entry = words.get(key);
    if (entry == null) {
      entry = new Entry();
      entry.text = word;
      words.put(key, entry);
      if (words.size() > LIMIT) forget();
    }
    // A capital may only be the start of a sentence; the plainest form seen is the word itself.
    if (capitals(word) < capitals(entry.text)) entry.text = word;
    entry.count = Math.min(entry.count + times, 10000);
    changed = true;
    own = null;
  }

  /** Makes room: the oldest word that is not the user's own yet, else the oldest. */
  private void forget() {
    Iterator<Map.Entry<String, Entry>> oldest = words.entrySet().iterator();
    String first = null;
    for (int i = 0; i < LIMIT; i++) {
      Map.Entry<String, Entry> next = oldest.next();
      if (first == null) first = next.getKey();
      if (next.getValue().count < USUAL) {
        oldest.remove();
        return;
      }
    }
    words.remove(first);
  }

  /** One of the user's own words, and its share of everything typed. */
  record Own(String text, double share) {}

  /** The user's own words, most typed first. */
  synchronized List<Own> own() {
    if (own != null) return own;
    List<Own> result = new ArrayList<>();
    for (Entry entry : words.values())
      if (entry.count >= USUAL) result.add(new Own(entry.text, entry.count / (typed + START)));
    result.sort((a, b) -> Double.compare(b.share(), a.share()));
    return own = List.copyOf(result);
  }

  /** The user's own words that go on from what is typed, most typed first. */
  List<String> complete(String start, int limit) {
    List<String> result = new ArrayList<>();
    String key = key(start);
    if (key.codePointCount(0, key.length()) < 2) return result;
    for (Own word : own())
      if (result.size() < limit && word.text().length() > start.length() && key(word.text()).startsWith(key))
        result.add(word.text());
    return result;
  }

  synchronized boolean isEmpty() {
    return words.isEmpty() && typed == 0;
  }

  synchronized void clear() {
    words.clear();
    typed = 0;
    changed = true;
    own = null;
  }

  /** Everything worth saving, or null when nothing changed since the last call. */
  synchronized String save() {
    if (!changed) return null;
    changed = false;
    StringBuilder out = new StringBuilder().append(typed).append('\n');
    words.forEach((key, entry) -> out.append(entry.count).append('\t').append(entry.text).append('\n'));
    return out.toString();
  }

  synchronized void load(Reader saved) throws IOException {
    BufferedReader reader = new BufferedReader(saved);
    try {
      String line = reader.readLine();
      if (line == null) return;
      typed += Long.parseLong(line);
      while ((line = reader.readLine()) != null && words.size() < LIMIT) {
        int tab = line.indexOf('\t');
        Entry entry = new Entry();
        entry.count = Integer.parseInt(line.substring(0, tab));
        entry.text = line.substring(tab + 1);
        Entry newer = words.remove(key(entry.text));
        if (newer != null) entry.count += newer.count;
        words.put(key(entry.text), entry);
      }
      own = null;
    } catch (RuntimeException damaged) {
      throw new IOException("Damaged word memory", damaged);
    }
  }

  private static String key(String word) {
    return Normalizer.normalize(word, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
  }

  private static long capitals(String word) {
    return word.codePoints().filter(Character::isUpperCase).count();
  }
}
