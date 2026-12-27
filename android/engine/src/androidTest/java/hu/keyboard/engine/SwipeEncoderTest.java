// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.engine;

import static org.junit.Assert.*;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The net itself, with made-up weights: what it must not take, and what it must not do with that. */
@RunWith(AndroidJUnit4.class)
public final class SwipeEncoderTest {
  private static final int WAVES = 8 * 8, INPUTS = 25;

  /** A small model: a kernel of 3, an expansion of 2, blocks 4 and 5 wide, one of each. */
  private static byte[] model() {
    int kernel = 3, expand = 2, early = 4, late = 5;
    int floats = layer(INPUTS, early);
    for (int width : new int[] {early, late})
      floats += kernel * width + width + layer(width, 2 * expand * width) + layer(expand * width, width);
    floats += layer(2 * early, late) + 2 * late + layer(late, WAVES) + layer(late, 1);
    ByteBuffer file = header(kernel, expand, early, late, 1, 1, 2 * floats).putInt(1).putInt(2);
    Random random = new Random(7);
    // 16-bit floats between 2^-6 and 2^-2, of both signs.
    for (int i = 0; i < floats; i++)
      file.putShort((short) (random.nextInt(2) << 15 | (9 + random.nextInt(4)) << 10 | random.nextInt(1024)));
    assertEquals(0, file.remaining());
    return file.array();
  }

  private static int layer(int in, int out) {
    return in * out + out;
  }

  private static ByteBuffer header(int kernel, int expand, int early, int late, int first, int second, int more) {
    ByteBuffer file = ByteBuffer.allocate(28 + 4 * (first + second) + more).order(ByteOrder.LITTLE_ENDIAN);
    return file.put(new byte[] {'S', 'W', 'P', '1'})
        .putInt(kernel).putInt(expand).putInt(early).putInt(late).putInt(first).putInt(second);
  }

  private static float[] path() {
    float[] points = new float[3 * SwipeEncoder.POINTS];
    for (int i = 0; i < SwipeEncoder.POINTS; i++) {
      points[3 * i] = 0.1f + 0.8f * i / 63;
      points[3 * i + 1] = 0.5f;
      points[3 * i + 2] = i / 63f;
    }
    return points;
  }

  private static float[] keys(int count) {
    float[] keys = new float[2 * count];
    for (int i = 0; i < count; i++) {
      keys[2 * i] = (i + 0.5f) / count;
      keys[2 * i + 1] = 0.5f;
    }
    return keys;
  }

  private static void refused(Runnable action) {
    assertThrows(IllegalArgumentException.class, action::run);
  }

  @Test
  public void aModelReadsAPath() {
    try (SwipeEncoder encoder = new SwipeEncoder(model())) {
      for (int count : new int[] {1, 26, 64}) {
        float[] read = encoder.run(path(), keys(count), 1);
        assertEquals(SwipeEncoder.STEPS * (count + 1), read.length);
        for (int t = 0; t < SwipeEncoder.STEPS; t++) {
          double sum = 0;
          for (int k = 0; k <= count; k++) sum += Math.exp(read[t * (count + 1) + k]);
          assertEquals("The chances of a moment", 1, sum, 1e-3);
        }
        assertArrayEquals("The same again", read, encoder.run(path(), keys(count), 1), 0);
      }
    }
  }

  /** Such a header asks for 800 MB before it shows that the file ends right behind it. */
  @Test(timeout = 20_000)
  public void aFileThatPromisesMuchIsRefusedBeforeThereIsMemoryForIt() {
    ByteBuffer file = header(15, 8, 512, 512, 16, 16, 200);
    for (int i = 0; i < 32; i++) file.putInt(1);
    byte[] large = file.array();
    long before = android.os.Debug.getNativeHeapSize();
    for (int i = 0; i < 200; i++) refused(() -> new SwipeEncoder(large));
    assertTrue("The heap grew", android.os.Debug.getNativeHeapSize() - before < 64L << 20);
  }

  @Test
  public void damagedFilesAreRefused() {
    byte[] good = model();
    refused(() -> new SwipeEncoder(null));
    for (int length : new int[] {0, 1, 4, 27, 28, 35, 36, 37, 100, good.length - 2, good.length - 1})
      refused(() -> new SwipeEncoder(Arrays.copyOf(good, length)));
    refused(() -> new SwipeEncoder(Arrays.copyOf(good, good.length + 2)));
    // Infinite, no number, and both of the other sign: as the first weight, one in the middle and the last.
    for (int bits : new int[] {0x7c00, 0x7e00, 0xfc00, 0xffff})
      for (int at : new int[] {36, 36 + (good.length - 36) / 4 * 2, good.length - 2}) {
        byte[] odd = good.clone();
        ByteBuffer.wrap(odd).order(ByteOrder.LITTLE_ENDIAN).putShort(at, (short) bits);
        refused(() -> new SwipeEncoder(odd));
      }
    // Each number of the header out of its bounds.
    for (int at = 4; at < 36; at += 4)
      for (int value : new int[] {-1, 1 << 20, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
        byte[] odd = good.clone();
        ByteBuffer.wrap(odd).order(ByteOrder.LITTLE_ENDIAN).putInt(at, value);
        refused(() -> new SwipeEncoder(odd));
      }
  }

  @Test
  public void whatIsNoPathOverABoardIsRefused() {
    try (SwipeEncoder encoder = new SwipeEncoder(model())) {
      refused(() -> encoder.run(null, keys(26), 0));
      refused(() -> encoder.run(path(), null, 0));
      for (int length : new int[] {0, 3, 191, 193, 384}) refused(() -> encoder.run(new float[length], keys(26), 0));
      for (int length : new int[] {0, 1, 3, 129, 130, 1 << 16}) refused(() -> encoder.run(path(), new float[length], 0));
      for (float odd : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
        for (int at : new int[] {0, 100, 191}) {
          float[] points = path();
          points[at] = odd;
          refused(() -> encoder.run(points, keys(26), 0));
        }
        float[] keys = keys(26);
        keys[51] = odd;
        refused(() -> encoder.run(path(), keys, 0));
        refused(() -> encoder.run(path(), keys(26), odd));
      }
      // Far off, but a number: the net clamps what it can, and nothing worse than nonsense comes out.
      float[] far = path();
      Arrays.fill(far, 0, 30, 1e30f);
      assertEquals(SwipeEncoder.STEPS * 27, encoder.run(far, keys(26), 0).length);
      assertEquals("It goes on", SwipeEncoder.STEPS * 27, encoder.run(path(), keys(26), 0).length);
    }
  }

  /** A keyboard that Android has closed frees the net while the last swipe may still be read. */
  @Test
  public void closingWaitsForTheOneWhoReads() throws Exception {
    byte[] model = model();
    for (int round = 0; round < 60; round++) {
      SwipeEncoder encoder = new SwipeEncoder(model);
      AtomicReference<Throwable> wrong = new AtomicReference<>();
      Thread[] readers = new Thread[3];
      for (int i = 0; i < readers.length; i++)
        (readers[i] =
                new Thread(
                    () -> {
                      try {
                        for (int k = 0; k < 200; k++) encoder.run(path(), keys(26), 1);
                      } catch (IllegalStateException closed) {
                        // That is what it should say.
                      } catch (Throwable other) {
                        wrong.set(other);
                      }
                    }))
            .start();
      Thread.sleep(round % 5);
      encoder.close();
      encoder.close();
      for (Thread reader : readers) reader.join();
      assertNull(wrong.get());
      assertThrows(IllegalStateException.class, () -> encoder.run(path(), keys(26), 1));
    }
  }
}
