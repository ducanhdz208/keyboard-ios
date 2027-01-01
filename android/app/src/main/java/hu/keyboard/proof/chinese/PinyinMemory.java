// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Chinese texts that the user chose by hand, and the keys they typed for each. Only what the keyboard itself
 * offered can get in. Used from the main thread and the one that looks words up.
 */
public final class PinyinMemory {
  /** The most texts it keeps, and the most keys of one. */
  private static final int LIMIT = 2000, LONGEST = 30;
  /** What a text costs that was chosen once, and how much less it can come to cost. */
  private static final float ONCE = 6f, OFTEN = 3f;

  /** How often each was chosen, by its keys, a tab and the text. The one not chosen for the longest time is first. */
  private final LinkedHashMap<String, Integer> chosen = new LinkedHashMap<>();
  /** The same by the keys alone. */
  private final Map<String, Map<String, Integer>> byKeys = new java.util.HashMap<>();
  private boolean changed;
  /** Goes up with every change. */
  private volatile int version;

  /** Takes a text that was chosen, with its cost for {@link PinyinDecoder}. */
  interface Taker {
    void text(String text, float cost);
  }

  synchronized void each(String keys, Taker taker) {
    byKeys.getOrDefault(keys, Map.of())
        .forEach((text, times) -> taker.text(text, ONCE - Math.min(OFTEN, (float) Math.log(times))));
  }

  public synchronized void choose(String keys, String text) {
    if (keys.length() > LONGEST || !keys.matches("[a-z]+") || !text.codePoints().allMatch(Character::isIdeographic))
      return;
    add(keys, text, 1);
    changed = true;
  }

  private void add(String keys, String text, int times) {
    version++;
    String entry = keys + '\t' + text;
    Integer before = chosen.remove(entry);
    int sum = Math.min(1000, times + (before == null ? 0 : before));
    chosen.put(entry, sum);
    byKeys.computeIfAbsent(keys, key -> new LinkedHashMap<>()).put(text, sum);
    if (chosen.size() <= LIMIT) return;
    Iterator<String> eldest = chosen.keySet().iterator();
    String[] gone = eldest.next().split("\t");
    eldest.remove();
    Map<String, Integer> same = byKeys.get(gone[0]);
    same.remove(gone[1]);
    if (same.isEmpty()) byKeys.remove(gone[0]);
  }

  /** What there is to write since the last time, or null. */
  public synchronized String save() {
    if (!changed) return null;
    changed = false;
    StringBuilder out = new StringBuilder();
    chosen.forEach((entry, times) -> out.append(times).append('\t').append(entry).append('\n'));
    return out.toString();
  }

  /** Adds what {@link #save} wrote to what was chosen since. */
  public synchronized void load(Reader in) throws IOException {
    Map<String, Integer> since = new LinkedHashMap<>(chosen);
    boolean pending = changed;
    clear();
    try (BufferedReader reader = new BufferedReader(in)) {
      for (String line; (line = reader.readLine()) != null; ) {
        String[] row = line.split("\t");
        if (row.length != 3 || row[1].isEmpty() || row[2].isEmpty()) throw new IOException("Damaged list");
        add(row[1], row[2], Math.max(1, Integer.parseInt(row[0])));
      }
    } catch (NumberFormatException damaged) {
      throw new IOException(damaged);
    } finally {
      since.forEach((entry, times) -> {
        List<String> parts = List.of(entry.split("\t"));
        add(parts.get(0), parts.get(1), times);
      });
      changed = pending;
    }
  }

  int version() {
    return version;
  }

  public synchronized void clear() {
    version++;
    chosen.clear();
    byKeys.clear();
    changed = false;
  }
}
