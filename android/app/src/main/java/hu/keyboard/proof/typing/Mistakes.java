// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How people misspell words they mean to type: "ie" for "ei", "seperate", "untill". Each rule says
 * which letters get written instead of which and what that costs. Made by
 * tools/auto_correct from a list of real misspellings.
 */
public final class Mistakes {
  /** Empty misspelling rules for languages without a curated mistake table. */
  public static final Mistakes EMPTY = new Mistakes();
  /** The longest letters written by a rule, with the edges of the word. */
  private static final int LONGEST = 5;

  /** Letters written instead of others; "^" and "$" are the start and the end of the word. */
  private record Rule(String meant, float cost) {}

  /** A rule whose letters stand in a typed word. */
  static final class Hit {
    /** The letters that were meant, without the edges of the word. */
    final String meant;
    final boolean start, end;
    /** The taps that the rule explains, and its cost with theirs. */
    final int from, to;
    final float cost;

    private Hit(Rule rule, int from, int to, float cost) {
      String letters = rule.meant();
      start = letters.startsWith("^");
      end = letters.endsWith("$");
      meant = letters.substring(start ? 1 : 0, letters.length() - (end ? 1 : 0));
      this.from = from;
      this.to = to;
      this.cost = cost;
    }
  }

  private final Map<String, List<Rule>> written = new HashMap<>();
  /** Common misspellings of whole words, with the keys of what was meant. */
  private final Map<String, String> words = new HashMap<>();

  private Mistakes() {}

  /** Reads "letters meant, tab, letters written, tab, cost in tenths". */
  static Mistakes load(InputStream in) throws IOException {
    Mistakes mistakes = new Mistakes();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.startsWith("#")) continue;
        String[] parts = line.split("\t");
        if (parts.length == 2) {
          mistakes.words.put(parts[0], parts[1]);
          continue;
        }
        mistakes.written
            .computeIfAbsent(parts[1], k -> new ArrayList<>())
            .add(new Rule(parts[0], Integer.parseInt(parts[2]) / 10f));
      }
    } catch (RuntimeException invalid) {
      throw new IOException("Invalid table of misspellings", invalid);
    }
    return mistakes;
  }

  /** The keys that were meant by a common misspelling, or null. */
  String meant(String keys) {
    return words.get(keys);
  }

  /** The rules that may be behind the typed keys, by the first tap they explain, the cheapest first. */
  Hit[][] in(Taps taps) {
    int n = taps.size();
    if (written.isEmpty()) {
      Hit[][] empty = new Hit[n + 1][];
      for (int i = 0; i <= n; i++) empty[i] = new Hit[0];
      return empty;
    }
    List<List<Hit>> hits = new ArrayList<>();
    float[] typed = new float[n + 1];
    for (int i = 0; i <= n; i++) {
      hits.add(new ArrayList<>());
      if (i < n) {
        int slot = KeyTree.slot(taps.keys.charAt(i));
        typed[i + 1] = typed[i] + (slot >= 0 ? taps.costs[i][slot] : 0);
      }
    }
    String text = "^" + taps.keys + "$";
    for (int from = 0; from <= text.length(); from++)
      for (int to = from; to <= Math.min(text.length(), from + LONGEST); to++) {
        List<Rule> rules = written.get(text.substring(from, to));
        int first = Math.max(0, from - 1), last = Math.min(n, to - 1);
        if (rules == null || first > last) continue;
        for (Rule rule : rules)
          hits.get(first).add(new Hit(rule, first, last, rule.cost() + typed[last] - typed[first]));
      }
    Hit[][] sorted = new Hit[n + 1][];
    for (int i = 0; i <= n; i++) {
      hits.get(i).sort((a, b) -> Float.compare(a.cost, b.cost));
      sorted[i] = hits.get(i).toArray(new Hit[0]);
    }
    return sorted;
  }
}
