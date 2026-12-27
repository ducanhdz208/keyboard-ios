// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import org.junit.Test;

public final class TapeTest {
  private static byte[] piece(int number) {
    byte[] pcm = new byte[Microphone.CHUNK];
    pcm[0] = (byte) number;
    return pcm;
  }

  @Test
  public void keepsWhatIsNotSettled() {
    Tape tape = new Tape();
    for (int i = 0; i < 10; i++) tape.add(piece(i));
    tape.forget(3 * Microphone.CHUNK + 10); // The fourth piece is only partly settled.
    assertEquals(3 * Microphone.CHUNK, tape.start());
    assertEquals(7, tape.pieces().size());
    assertEquals(3, tape.pieces().get(0)[0]);
    tape.forget(0);
    assertEquals(7, tape.pieces().size());
    tape.forget(Long.MAX_VALUE);
    assertTrue(tape.pieces().isEmpty());
    assertEquals(10 * Microphone.CHUNK, tape.start());
    tape.add(piece(10));
    assertEquals(10 * Microphone.CHUNK, tape.start());
  }

  /** A piece as loud as this. */
  private static byte[] sound(int peak) {
    byte[] pcm = new byte[Microphone.CHUNK];
    pcm[100] = (byte) peak;
    pcm[101] = (byte) (peak >> 8);
    return pcm;
  }

  @Test
  public void waitsForAVoiceAndKeepsWhatIsJustBefore() {
    Tape tape = new Tape();
    for (int i = 0; i < 20; i++) tape.add(sound(90 + i));
    assertEquals(-1, tape.skipSilence());
    assertEquals("Nothing is thrown away before that", 20, tape.pieces().size());
    tape.add(sound(5000));
    tape.add(sound(100));
    tape.add(sound(6000));
    assertEquals(-1, tape.skipSilence());
    tape.add(sound(7000));
    assertEquals(2, tape.skipSilence());
    assertEquals(18 * Microphone.CHUNK, tape.start());
    assertEquals(6, tape.pieces().size());
  }

  /** The finger on the microphone key is heard too, and the keyboard may buzz. */
  @Test
  public void aTapIsNoVoice() {
    Tape tape = new Tape();
    tape.add(sound(20000));
    tape.add(sound(9000));
    for (int i = 0; i < 12; i++) {
      tape.add(sound(150));
      assertEquals(-1, tape.skipSilence());
    }
    for (int i = 0; i < 3; i++) tape.add(sound(6000));
    assertEquals(2, tape.skipSilence());
    assertEquals(12 * Microphone.CHUNK, tape.start());
  }

  @Test
  public void theNoiseOfALoudRoomIsNoVoice() {
    Tape tape = new Tape();
    tape.add(sound(1500));
    assertFalse(tape.standsOut(sound(2000)));
    assertTrue(tape.standsOut(sound(9000)));
    tape.add(sound(20));
    assertFalse("Too soft for a voice", tape.standsOut(sound(200)));
  }

  /** A microphone starts with nothing at all, and a fan may start later. */
  @Test
  public void onlyTheNoiseOfTheLastSecondsCounts() {
    Tape tape = new Tape();
    for (int i = 0; i < 5; i++) tape.add(sound(8));
    for (int i = 0; i < 10; i++) {
      tape.add(sound(450 + i * 20));
      assertFalse(tape.standsOut(sound(450 + i * 20)));
      assertEquals(-1, tape.skipSilence());
    }
    tape.clear();
    for (int i = 0; i < 40; i++) tape.add(sound(100));
    for (int i = 0; i < 30; i++) tape.add(sound(500));
    assertFalse(tape.standsOut(sound(600)));
    assertTrue(tape.standsOut(sound(1500)));
  }

  @Test
  public void aSoftVoiceStandsOutFromAQuietRoom() {
    Tape tape = new Tape();
    for (int i = 0; i < 10; i++) tape.add(sound(110));
    for (int i = 0; i < 3; i++) tape.add(sound(400));
    assertEquals(2, tape.skipSilence());
    assertEquals(8 * Microphone.CHUNK, tape.start());
  }

  @Test
  public void someoneWhoSpeaksAtOnceOrWhispersLosesNothing() {
    Tape tape = new Tape();
    for (int i = 0; i < 3; i++) tape.add(sound(9000));
    assertEquals(0, tape.skipSilence());
    assertEquals(0, tape.start());
    tape = new Tape();
    for (int i = 0; i < 59; i++) tape.add(sound(120));
    assertEquals(-1, tape.skipSilence());
    tape.add(sound(130));
    assertEquals(2, tape.skipSilence());
    assertEquals(0, tape.start());
  }

  @Test
  public void holdsAMinuteAtMost() {
    Tape tape = new Tape();
    for (int i = 0; i < 700; i++) tape.add(piece(i % 100));
    assertEquals(600, tape.pieces().size());
    assertEquals(100L * Microphone.CHUNK, tape.start());
  }
}
