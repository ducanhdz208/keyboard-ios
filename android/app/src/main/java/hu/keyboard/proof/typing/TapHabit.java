// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;

/**
 * Learns where the user's thumbs land around each letter key, for example a little low and to the
 * right. Keeps sums of offsets per key, never the order of taps or any text.
 */
public final class TapHabit {
  /** How widely taps scatter around a key before anything is learned, in key steps. */
  private static final float SPREAD_X = 0.25f, SPREAD_Y = 0.22f;
  private static final double MARGIN = 1.1;
  /** The learned part never moves a key further than this, in key steps. */
  private static final float REACH = 0.18f;
  /** Taps after which a key's own habit, and the habit shared by all keys, count half. */
  private static final double KEY_TRUST = 40, ALL_TRUST = 60;
  /** Older taps fade, so a new grip or phone case is learned within some days. */
  private static final double KEY_MEMORY = 400, ALL_MEMORY = 6000;
  private static final int KEYS = KeyTree.LETTERS, ALL = KEYS;

  /** Where to expect the taps of each key; does not change once made. */
  public static final class Shift {
    public static final Shift NONE = new Shift(new float[KEYS], new float[KEYS], SPREAD_X, SPREAD_Y);

    private final float[] x, y;
    final float spreadX, spreadY;

    private Shift(float[] x, float[] y, float spreadX, float spreadY) {
      this.x = x;
      this.y = y;
      this.spreadX = spreadX;
      this.spreadY = spreadY;
    }

    float x(char letter) {
      int slot = KeyTree.slot(letter);
      return slot >= 0 ? x[slot] : 0;
    }

    float y(char letter) {
      int slot = KeyTree.slot(letter);
      return slot >= 0 ? y[slot] : 0;
    }
  }

  /** Taps and sums of their offsets for each key, and for all keys together at the end. */
  private final double[] count = new double[KEYS + 1];
  private final double[] sumX = new double[KEYS + 1], sumY = new double[KEYS + 1];
  /** Sums of squared distances from where the tap was expected. */
  private double wideX, wideY;
  private Shift shift = Shift.NONE;

  /** A tap meant for {@code letter} landed this far from the middle of its key, in key steps. */
  void learn(char letter, float dx, float dy) {
    int key = KeyTree.slot(letter);
    // Further off it was a slip or a correction, which says nothing about the habit.
    if (key < 0 || Math.abs(dx) > 0.9f || Math.abs(dy) > 0.8f) return;
    double ex = dx - shift.x(letter), ey = dy - shift.y(letter);
    add(key, dx, dy, KEY_MEMORY);
    double kept = add(ALL, dx, dy, ALL_MEMORY);
    wideX = wideX * kept + ex * ex;
    wideY = wideY * kept + ey * ey;
    shift = null;
    shift();
  }

  private double add(int i, float dx, float dy, double memory) {
    double kept = count[i] >= memory ? 1 - 1 / memory : 1;
    count[i] = count[i] * kept + 1;
    sumX[i] = sumX[i] * kept + dx;
    sumY[i] = sumY[i] * kept + dy;
    return kept;
  }

  Shift shift() {
    if (shift != null) return shift;
    float[] x = new float[KEYS], y = new float[KEYS];
    double allX = sumX[ALL] / (count[ALL] + ALL_TRUST), allY = sumY[ALL] / (count[ALL] + ALL_TRUST);
    for (int i = 0; i < KEYS; i++) {
      x[i] = reach((sumX[i] + KEY_TRUST * allX) / (count[i] + KEY_TRUST));
      y[i] = reach((sumY[i] + KEY_TRUST * allY) / (count[i] + KEY_TRUST));
    }
    return shift = new Shift(x, y, spread(wideX, SPREAD_X), spread(wideY, SPREAD_Y));
  }

  private static float reach(double value) {
    return (float) Math.max(-REACH, Math.min(REACH, value));
  }

  /**
   * The usual scatter counts like a few hundred taps, so careful or hasty days move it slowly.
   * Expecting a little more scatter than was seen leaves fewer typos.
   */
  private float spread(double wide, float usual) {
    double trust = 300, seen = MARGIN * MARGIN * wide;
    double value = Math.sqrt((seen + trust * usual * usual) / (count[ALL] + trust));
    return (float) Math.max(0.6 * usual, Math.min(1.4 * usual, value));
  }

  /** The sums as text, one line for each key and one for all. */
  String save() {
    StringBuilder out = new StringBuilder().append(wideX).append(' ').append(wideY).append('\n');
    for (int i = 0; i <= KEYS; i++)
      out.append(count[i]).append(' ').append(sumX[i]).append(' ').append(sumY[i]).append('\n');
    return out.toString();
  }

  /** Adds what {@link #save} wrote to the taps since then; damaged text adds nothing. */
  void load(String saved) {
    double[][] read = new double[KEYS + 2][];
    try {
      String[] lines = saved.split("\n");
      if (lines.length < 28) return;
      read[0] = parseLine(lines[0], 2);
      if (lines.length == 28) {
        for (int i = 0; i < 26; i++) read[i + 1] = parseLine(lines[i + 1], 3);
        read[27] = new double[3]; // Legacy 26-key save lacks slot 26 ('ñ').
        read[ALL + 1] = parseLine(lines[27], 3);
      } else {
        for (int i = 0; i <= KEYS; i++) read[i + 1] = parseLine(lines[i + 1], 3);
      }
    } catch (RuntimeException damaged) {
      return;
    }
    wideX += read[0][0];
    wideY += read[0][1];
    for (int i = 0; i <= KEYS; i++) {
      count[i] += read[i + 1][0];
      sumX[i] += read[i + 1][1];
      sumY[i] += read[i + 1][2];
    }
    shift = null;
  }

  private static double[] parseLine(String line, int length) {
    String[] values = line.split(" ");
    if (values.length < length) throw new IllegalArgumentException();
    double[] parsed = new double[length];
    for (int k = 0; k < length; k++) parsed[k] = number(values[k]);
    return parsed;
  }

  private static double number(String value) {
    double number = Double.parseDouble(value);
    if (!Double.isFinite(number)) throw new NumberFormatException();
    return number;
  }

  void clear() {
    Arrays.fill(count, 0);
    Arrays.fill(sumX, 0);
    Arrays.fill(sumY, 0);
    wideX = wideY = 0;
    shift = Shift.NONE;
  }
}
