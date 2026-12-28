// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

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
import java.util.function.Predicate;

/**
 * The user's own words: names and slang typed often, and words kept against a correction. A
 * misspelling is none of them, however often it is typed, unless the user chose it by hand. Holds
 * single words with a count, never sentences or what was typed around them. Used from the main
 * thread and the correction threads.
 */
public final class WordMemory {
  /** Times a word the dictionary lacks must be left as typed before it counts as the user's own. */
  private static final int USUAL = 3;
  private static final int LIMIT = 1500, LONGEST = 24;
  /** Words looked at in one go by {@link #sift}, which runs before each answer. */
  private static final int SIFTED = 4;
  /** Words typed before the counts say much; keeps the first learned words from dominating. */
  private static final double START = 500;

  private static final class Entry {
    String text;
    int count;
    /** Chosen by hand over a correction, so it is right whatever it looks like. */
    boolean chosen;
    /** Known to be no misspelling. */
    boolean checked;
  }

  /** Least recently typed first: {@link #add} puts a word at the end, and looking one up leaves it where it is. */
  private final LinkedHashMap<String, Entry> words = new LinkedHashMap<>();
  private long typed;
  private boolean changed;
  /** The answer of {@link #own}, until a word changes. */
  private List<Own> own;
  /** The answer of {@link #plain}, and the list it was made from. */
  private List<Own> plain, plainFrom;
  /** Whether {@link #sift} has seen all there is. */
  private boolean sifted;

  /** Whether this is one of the user's own words. */
  public synchronized boolean knows(String word) {
    Entry entry = words.get(key(word));
    return entry != null && entry.count >= USUAL;
  }

  /** Whether the user picked this word by hand. */
  public synchronized boolean chose(String word) {
    Entry entry = words.get(key(word));
    return entry != null && entry.chosen;
  }

  /** Forgets a word that was only learned by counting, not one picked by hand. */
  public synchronized void unlearn(String word) {
    if (words.containsKey(key(word)) && !chose(word)) forget(word);
  }

  /** Counts a finished word. Only one that the dictionary lacks is remembered. */
  public synchronized void typed(String word, boolean inDictionary) {
    typed++;
    if (inDictionary && !words.containsKey(key(word))) return;
    add(word, 1);
  }

  /** The user took back a correction, so the word is right as it is unless it is a misspelling. */
  public synchronized void keep(String word) {
    add(word, USUAL);
  }

  /** The user chose the typed word by hand, so it is right even if it looks like a misspelling. */
  public synchronized void choose(String word) {
    Entry entry = add(word, USUAL);
    if (entry != null) entry.chosen = true;
  }

  /** The user chose the correction of a word, so the word was a mistake after all. */
  public synchronized void forget(String word) {
    if (words.remove(key(word)) == null) return;
    changed = true;
    own = null;
  }

  /**
   * Drops misspellings from the user's own words, a few at a time and the typed one first. Not for
   * the main thread, which only waits for the list itself.
   */
  public void sift(String typed, Predicate<String> misspelled) {
    for (String word : unchecked(typed)) {
      boolean mistake = misspelled.test(word);
      synchronized (this) {
        Entry entry = words.get(key(word));
        if (entry == null || entry.chosen) continue;
        if (mistake) forget(word);
        else entry.checked = true;
      }
    }
  }

  private synchronized List<String> unchecked(String typed) {
    if (sifted) return List.of();
    List<String> result = new ArrayList<>();
    String first = key(typed);
    for (Map.Entry<String, Entry> next : words.entrySet()) {
      Entry entry = next.getValue();
      if (entry.count < USUAL || entry.chosen || entry.checked) continue;
      if (next.getKey().equals(first)) result.add(0, entry.text);
      else result.add(entry.text);
    }
    sifted = result.isEmpty();
    return List.copyOf(result.subList(0, Math.min(SIFTED, result.size())));
  }

  private static boolean isWord(String key) {
    int length = key.codePointCount(0, key.length());
    return length >= 2 && length <= LONGEST && key.codePoints().allMatch(Character::isLetter);
  }

  /** The word's entry, or null for what is no word. */
  private Entry add(String word, int times) {
    String key = key(word);
    if (!isWord(key)) return null;
    Entry entry = words.remove(key);
    boolean known = entry != null;
    if (!known) {
      entry = new Entry();
      entry.text = word;
    }
    words.put(key, entry);
    if (!known && words.size() > LIMIT) makeRoom();
    // A capital may only be the start of a sentence; the plainest form seen is the word itself.
    if (capitals(word) < capitals(entry.text)) entry.text = word;
    entry.count = Math.min(entry.count + times, 10000);
    changed = true;
    own = null;
    sifted = false;
    return entry;
  }

  /** Makes room: the oldest word that is not the user's own yet, else the oldest. */
  private void makeRoom() {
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
  public record Own(String text, double share) {}

  /** The user's own words, most typed first. */
  public synchronized List<Own> own() {
    if (own != null) return own;
    List<Own> result = new ArrayList<>();
    for (Entry entry : words.values())
      if (entry.count >= USUAL) result.add(new Own(entry.text, entry.count / (typed + START)));
    result.sort((a, b) -> Double.compare(b.share(), a.share()));
    return own = List.copyOf(result);
  }

  /**
   * The user's own words without any marks, for the English keyboard. One with marks was learned on
   * another keyboard, and English must never turn into it.
   */
  public synchronized List<Own> plain() {
    List<Own> all = own();
    if (plainFrom == all) return plain;
    List<Own> result = new ArrayList<>();
    for (Own word : all) if (word.text().chars().allMatch(c -> c < 128)) result.add(word);
    plainFrom = all;
    return plain = List.copyOf(result);
  }

  /** The user's own words that go on from what is typed, most typed first. */
  public List<String> complete(String start, int limit) {
    return complete(own(), start, limit);
  }

  /** The same from only some of them. */
  public static List<String> complete(List<Own> from, String start, int limit) {
    List<String> result = new ArrayList<>();
    String key = key(start);
    if (key.codePointCount(0, key.length()) < 2) return result;
    for (Own word : from)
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
    words.forEach(
        (key, entry) ->
            out.append(entry.count).append('\t').append(entry.text).append(entry.chosen ? "\t!\n" : "\n"));
    return out.toString();
  }

  synchronized void load(Reader saved) throws IOException {
    BufferedReader reader = new BufferedReader(saved);
    try {
      String line = reader.readLine();
      if (line == null) return;
      long savedTyped = Long.parseLong(line);
      LinkedHashMap<String, Entry> loaded = new LinkedHashMap<>();
      while ((line = reader.readLine()) != null && loaded.size() < LIMIT) {
        String[] parts = line.split("\t", -1);
        Entry entry = new Entry();
        entry.count = Integer.parseInt(parts[0]);
        entry.text = parts[1];
        entry.chosen = parts.length > 2;
        String key = key(entry.text);
        if (!isWord(key)) continue; // Only a damaged file has these, and nobody expects them.
        Entry old = loaded.remove(key);
        if (old != null) {
          entry.count = Math.min(old.count + entry.count, 10000);
          entry.chosen |= old.chosen;
          if (capitals(old.text) < capitals(entry.text)) entry.text = old.text;
        }
        loaded.put(key, entry);
      }
      // Words typed while the file was being read are newer, so they go at the end and are not evicted first.
      for (Map.Entry<String, Entry> recent : words.entrySet()) {
        String key = recent.getKey();
        Entry newer = recent.getValue(), old = loaded.remove(key);
        if (old != null) {
          newer.count = Math.min(old.count + newer.count, 10000);
          newer.chosen |= old.chosen;
          if (capitals(old.text) < capitals(newer.text)) newer.text = old.text;
        }
        loaded.put(key, newer);
      }
      typed += savedTyped;
      words.clear();
      words.putAll(loaded);
      while (words.size() > LIMIT) makeRoom();
      own = null;
      sifted = false;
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
