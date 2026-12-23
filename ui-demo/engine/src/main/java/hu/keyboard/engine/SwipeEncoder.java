// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.engine;

/**
 * Reads the path of a finger over the letter keys: for each of {@link #STEPS} moments, how likely each
 * key is meant, or none. Knows no words and no language. For one thread at a time.
 */
public final class SwipeEncoder implements AutoCloseable {
  /** Points of a path that go in, each as x, y and time, all from 0 to 1. */
  public static final int POINTS = 64;
  public static final int STEPS = 32;

  static {
    System.loadLibrary("keyboard_latinime");
  }

  private long handle;

  /** @param model the weights from the app's assets */
  public SwipeEncoder(byte[] model) {
    handle = openNative(model);
    if (handle == 0) throw new IllegalArgumentException("Not a swipe model");
  }

  /**
   * @param points {@link #POINTS} times x, y and time
   * @param keys the middle of each key, x and y, on the same scale
   * @param plain 1 for English on a QWERTY board, which the net knows best, else 0
   * @return for each step the log chance of no key and of each key
   */
  public float[] run(float[] points, float[] keys, float plain) {
    if (handle == 0) throw new IllegalStateException("Closed");
    float[] out = new float[STEPS * (keys.length / 2 + 1)];
    runNative(handle, points, keys, plain, out);
    return out;
  }

  @Override
  public void close() {
    if (handle != 0) closeNative(handle);
    handle = 0;
  }

  private static native long openNative(byte[] model);

  private static native void closeNative(long handle);

  private static native void runNative(long handle, float[] points, float[] keys, float plain, float[] out);
}
