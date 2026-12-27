// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.ArrayList;
import java.util.List;

/**
 * How the typing goes, in numbers alone: words, corrections, corrections taken back and presses of Backspace,
 * for each of the last versions of the app, so that the user can see whether a new one is better. Holds no
 * words, times or apps. For one thread at a time.
 */
public final class Tally {
  public enum Event { WORD, CORRECTED, UNDONE, BACKSPACE }

  /** What was counted with one version. */
  public record Counts(String version, long words, long corrected, long undone, long backspaces) {
    /** Presses of Backspace for 100 words: the fewer, the less went wrong. */
    public double backspacesPerHundred() {
      return words == 0 ? 0 : 100.0 * backspaces / words;
    }

    public double correctedPercent() {
      return words == 0 ? 0 : 100.0 * corrected / words;
    }

    public double undonePercent() {
      return corrected == 0 ? 0 : 100.0 * undone / corrected;
    }
  }

  /** Versions that are kept, the current one included. */
  private static final int KEPT = 3;
  private static final int EVENTS = Event.values().length;

  private final String version;
  private final long[] counts = new long[EVENTS];
  /** The versions before this one, newest first. */
  private final List<Counts> earlier = new ArrayList<>();
  private boolean changed;

  Tally(String version) {
    this.version = version;
  }

  void count(Event event) {
    counts[event.ordinal()]++;
    changed = true;
  }

  private Counts current() {
    return new Counts(version, counts[0], counts[1], counts[2], counts[3]);
  }

  /** All versions that something was typed with, newest first. */
  public List<Counts> versions() {
    List<Counts> all = new ArrayList<>();
    if (counts[0] > 0) all.add(current());
    all.addAll(earlier);
    return all;
  }

  void clear() {
    java.util.Arrays.fill(counts, 0);
    earlier.clear();
    changed = true;
  }

  /** The numbers as text, one line for each version, or null when nothing changed since the last call. */
  String save() {
    if (!changed) return null;
    changed = false;
    StringBuilder out = new StringBuilder();
    for (Counts c : versions())
      out.append(c.version()).append(' ').append(c.words()).append(' ').append(c.corrected()).append(' ')
          .append(c.undone()).append(' ').append(c.backspaces()).append('\n');
    return out.toString();
  }

  /** Adds what {@link #save} wrote; a damaged line is left out. */
  void load(String saved) {
    for (String line : saved.split("\n")) {
      String[] parts = line.split(" ");
      long[] read = new long[EVENTS];
      try {
        if (parts.length != EVENTS + 1) continue;
        for (int i = 0; i < EVENTS; i++) read[i] = Math.max(0, Long.parseLong(parts[i + 1]));
      } catch (NumberFormatException damaged) {
        continue;
      }
      if (parts[0].equals(version)) for (int i = 0; i < EVENTS; i++) counts[i] += read[i];
      else if (earlier.size() < KEPT - 1) earlier.add(new Counts(parts[0], read[0], read[1], read[2], read[3]));
    }
  }
}
