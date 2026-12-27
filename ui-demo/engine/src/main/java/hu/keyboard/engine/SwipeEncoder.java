// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.engine;

import java.lang.ref.Cleaner;
import java.lang.ref.Reference;

/**
 * Reads the path of a finger over the letter keys: for each of {@link #STEPS} moments, how likely each
 * key is meant, or none. Knows no words and no language. One thread at a time; others wait.
 */
public final class SwipeEncoder implements AutoCloseable {
  /** Points of a path that go in, each as x, y and time, all from 0 to 1. */
  public static final int POINTS = 64;
  public static final int STEPS = 32;
  /** The most keys that a board may have. */
  private static final int KEYS = 64;

  static {
    System.loadLibrary("keyboard_latinime");
  }

  private static final Cleaner CLEANER = Cleaner.create();

  private long handle;
  /** Frees the native memory, at the latest when nobody holds this any more. */
  private final Cleaner.Cleanable memory;

  /** @param model the weights from the app's assets */
  public SwipeEncoder(byte[] model) {
    long opened = model == null ? 0 : openNative(model);
    if (opened == 0) throw new IllegalArgumentException("Not a swipe model");
    handle = opened;
    memory = CLEANER.register(this, () -> closeNative(opened));
  }

  /**
   * @param points {@link #POINTS} times x, y and time
   * @param keys the middle of each key, x and y, on the same scale
   * @param plain 1 for English on a QWERTY board, which the net knows best, else 0
   * @return for each step the log chance of no key and of each key
   * @throws IllegalArgumentException if this is no path over a board, or one of the places is no number
   */
  public synchronized float[] run(float[] points, float[] keys, float plain) {
    if (handle == 0) throw new IllegalStateException("Closed");
    if (points == null || points.length != 3 * POINTS) throw new IllegalArgumentException("Not a path");
    if (keys == null || keys.length < 2 || keys.length % 2 != 0 || keys.length > 2 * KEYS)
      throw new IllegalArgumentException("Not a board");
    float[] out = new float[STEPS * (keys.length / 2 + 1)];
    try {
      runNative(handle, points, keys, plain, out);
    } finally {
      Reference.reachabilityFence(this);
    }
    return out;
  }

  @Override
  public synchronized void close() {
    handle = 0;
    memory.clean();
  }

  private static native long openNative(byte[] model);

  private static native void closeNative(long handle);

  private static native void runNative(long handle, float[] points, float[] keys, float plain, float[] out);
}
