// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/**
 * The sound whose words are not settled yet. When a connection breaks, the next one hears it again,
 * so that nothing said is lost. Places on it are bytes since dictation began.
 */
final class Tape {
  /** A minute of sound. */
  static final int MAX = 60 * 2 * Microphone.RATE;
  /** So many pieces before the first voice are kept, so that a soft beginning is not cut off. */
  static final int LEAD = 2;
  /** So many of as many pieces are loud when someone speaks. A tap on the glass is over sooner. */
  private static final int LOUD = 3, OF = 4;
  /** Peaks of a voice; a soft one still stands out from the noise of the room. */
  private static final int VOICE = 800, SOFT = 250;
  private static final double STANDS_OUT = 2.5;
  /** Somebody may whisper: after so many pieces everything counts. */
  private static final int PATIENCE = 60;

  /** A microphone that is just starting gives less than any room. */
  private static final int DEAD = 16;

  private final ArrayDeque<byte[]> pieces = new ArrayDeque<>();
  private long start, end;
  /** The peaks of the last three seconds. */
  private final int[] recent = new int[30];
  private int next;

  void add(byte[] pcm) {
    pieces.add(pcm);
    end += pcm.length;
    recent[next++ % recent.length] = Microphone.peak(pcm);
    while (end - start > MAX) drop();
  }

  /**
   * Forgets the silence at the beginning, and clicks in it. A recognizer that hears more than half a
   * second of that first often no longer tells spoken marks from its own.
   *
   * @return how many pieces are left before the voice, {@link #LEAD} at most, or -1 while there is none
   */
  int skipSilence() {
    byte[][] all = pieces.toArray(new byte[0][]);
    boolean[] loud = new boolean[all.length];
    for (int i = 0; i < all.length; i++) loud[i] = Microphone.peak(all[i]) > VOICE || standsOut(all[i]);
    long place = start;
    for (int i = 0; i + LOUD <= all.length; i++) {
      int count = 0;
      for (int k = i; k < Math.min(all.length, i + OF); k++) if (loud[k]) count++;
      if (loud[i] && count >= LOUD) {
        forget(place);
        return Math.min(i, LEAD);
      }
      if (i >= LEAD) place += all[i - LEAD].length;
    }
    return all.length >= PATIENCE ? LEAD : -1;
  }

  /** Whether this piece is a voice and not the noise of the room, which one hears between words. */
  boolean standsOut(byte[] pcm) {
    int noise = Integer.MAX_VALUE;
    for (int peak : recent) if (peak >= DEAD) noise = Math.min(noise, peak);
    int peak = Microphone.peak(pcm);
    return peak > SOFT && peak > STANDS_OUT * noise;
  }

  /** Forgets the sound before this place, whole pieces only. */
  void forget(long until) {
    while (!pieces.isEmpty() && start + pieces.peek().length <= until) drop();
  }

  private void drop() {
    start += pieces.remove().length;
  }

  /** Where the sound that is left begins. */
  long start() {
    return start;
  }

  List<byte[]> pieces() {
    return List.copyOf(pieces);
  }

  void clear() {
    pieces.clear();
    start = end = next = 0;
    Arrays.fill(recent, 0);
  }
}
