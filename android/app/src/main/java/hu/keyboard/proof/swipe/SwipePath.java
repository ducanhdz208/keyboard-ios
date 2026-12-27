// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.Arrays;
import hu.keyboard.proof.typing.KeyTargets;

/** The way of one finger over the keys, in the coordinates of {@link KeyboardProofView.Output#key}. */
public final class SwipePath {
  private static final int POINTS = 64;

  private float[] x = new float[128], y = new float[128];
  private long[] time = new long[128];
  private int size;
  private boolean guessed;

  /** @param guess whether the finger is only expected here, until it is known where it went */
  public void add(float pointX, float pointY, long at, boolean guess) {
    if (guessed) size--;
    guessed = guess;
    // The system repeats a moment now and then; the model wants time to pass.
    if (size > 0 && at <= time[size - 1]) {
      guessed = false;
      return;
    }
    if (size == x.length) {
      x = Arrays.copyOf(x, 2 * size);
      y = Arrays.copyOf(y, 2 * size);
      time = Arrays.copyOf(time, 2 * size);
    }
    x[size] = pointX;
    y[size] = pointY;
    time[size++] = at;
  }

  /** Takes points in the order they came. */
  public interface Points {
    void point(float x, float y, long time);
  }

  public void each(Points points) {
    for (int i = 0; i < size; i++) points.point(x[i], y[i], time[i]);
  }

  /** The path so far, which no longer changes; another thread may read it. */
  SwipePath copy() {
    SwipePath copy = new SwipePath();
    copy.x = Arrays.copyOf(x, size);
    copy.y = Arrays.copyOf(y, size);
    copy.time = Arrays.copyOf(time, size);
    copy.size = size;
    return copy;
  }

  /**
   * The furthest that the finger went from where it came down, in units of width.
   *
   * @param stretch how much higher the keys are drawn than in these units
   */
  public float reach(float stretch) {
    double most = 0;
    for (int i = 1; i < size; i++) most = Math.max(most, Math.hypot(x[i] - x[0], (y[i] - y[0]) * stretch));
    return (float) most;
  }

  /**
   * What the swipe model takes: points spaced evenly by time and by distance, half each, so that neither
   * a pause nor a dash is lost, each as x, y and time from 0 to 1. Null when the finger hardly moved.
   */
  float[] points(KeyTargets board, float stretch) {
    if (size < 3) return null;
    double[] way = new double[size];
    for (int i = 1; i < size; i++)
      way[i] = way[i - 1] + Math.hypot(x[i] - x[i - 1], (y[i] - y[i - 1]) * stretch);
    double length = way[size - 1], lasted = time[size - 1] - time[0];
    // Neither may a place that is no number get into the model.
    if (!Double.isFinite(length) || !(length > 0) || lasted <= 0) return null;
    float[] points = new float[3 * POINTS];
    int i = 0;
    for (int p = 0; p < POINTS; p++) {
      double wanted = p / (POINTS - 1.0);
      while (i < size - 2 && along(i + 1, way, length, lasted) < wanted) i++;
      double from = along(i, way, length, lasted), to = along(i + 1, way, length, lasted);
      float part = to > from ? (float) Math.max(0, Math.min(1, (wanted - from) / (to - from))) : 0;
      points[3 * p] = board.across(x[i] + (x[i + 1] - x[i]) * part);
      points[3 * p + 1] = board.down(y[i] + (y[i + 1] - y[i]) * part);
      points[3 * p + 2] = (float) ((time[i] - time[0] + (time[i + 1] - time[i]) * part) / lasted);
    }
    return points;
  }

  private double along(int i, double[] way, double length, double lasted) {
    return 0.5 * (time[i] - time[0]) / lasted + 0.5 * way[i] / length;
  }
}
