// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Process;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

/** Records speech while dictation listens and hands it on at once. It keeps nothing. */
public class Microphone {
  static final int RATE = 16000;
  /** 100 ms of 16-bit mono sound. */
  public static final int CHUNK = RATE / 10 * 2;
  /** The last word is still on its way when the user taps the microphone to stop. */
  private static final int TAIL_MS = 300;
  /** The longest wait for the last recording to let go of the microphone, which takes some milliseconds. */
  private static final int HANDOVER_MS = 400;
  /** Peaks above this are more than the noise of a quiet room. */
  private static final int LOUD = 1500;

  /** Called on the recording thread. */
  interface Sink {
    /** A piece of sound; the array is the sink's to keep. An exception ends the recording. */
    void sound(byte[] pcm) throws IOException;

    /** Nothing more comes. */
    void end();

    /** Nobody wants the rest: a {@link #sound} that waits for somebody to take it must end now. For any thread. */
    default void drop() {}
  }

  private final AudioManager audio;
  private final AudioFocusRequest focus =
      new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
          .setAudioAttributes(
              new AudioAttributes.Builder()
                  .setUsage(AudioAttributes.USAGE_ASSISTANT)
                  .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                  .build())
          .build();
  /** What records now, or still takes in the last word: it stays here until its thread is done. Guarded by this. */
  private Recording recording;
  /** The same of all keyboards and recognizers in this process, which share one microphone. Guarded by the class. */
  private static Recording latest;

  Microphone(Context context) {
    audio = context.getSystemService(AudioManager.class);
  }

  /** Returns false when the microphone cannot be opened. */
  @SuppressLint("MissingPermission") // The callers ask first; without it the state below is wrong.
  boolean start(Sink sink) {
    cancel();
    handOver(latest());
    AudioRecord record = null;
    try {
      record =
          new AudioRecord(
              MediaRecorder.AudioSource.VOICE_RECOGNITION,
              RATE,
              AudioFormat.CHANNEL_IN_MONO,
              AudioFormat.ENCODING_PCM_16BIT,
              CHUNK * 10);
      if (record.getState() == AudioRecord.STATE_INITIALIZED) record.startRecording();
    } catch (IllegalArgumentException | IllegalStateException | SecurityException refused) {
      if (record != null) record.release();
      return false;
    }
    if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
      record.release();
      return false;
    }
    if (audio != null) audio.requestAudioFocus(focus); // Music pauses, as on iOS.
    Recording next = new Recording(record, sink);
    synchronized (this) {
      recording = next;
    }
    synchronized (Microphone.class) {
      latest = next;
    }
    next.start();
    return true;
  }

  private synchronized Recording recording() {
    return recording;
  }

  private static synchronized Recording latest() {
    return latest;
  }

  /** Ends the recording after the last word; {@link Sink#end} follows, and until then music waits. */
  void stop() {
    Recording last = recording();
    if (last != null && last.until == Long.MAX_VALUE) last.until = SystemClock.uptimeMillis() + TAIL_MS;
  }

  /** Ends the recording now, also one that still takes in the last word. */
  void cancel() {
    Recording last = recording();
    if (last != null) last.cancel();
  }

  /**
   * Waits until the last recording has let go of the microphone, as two at once would get in each other's way. One that
   * takes longer has been stopped at least. Only its own thread may release what it may still be reading from.
   */
  private static void handOver(Recording last) {
    if (last == null) return;
    last.cancel();
    try {
      last.join(HANDOVER_MS);
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
    }
  }

  /** A recording has let go of the microphone: music goes on, unless the next one has begun. */
  private void over(Recording done) {
    synchronized (Microphone.class) {
      if (latest == done) latest = null;
    }
    synchronized (this) {
      if (recording != done) return;
      recording = null;
      if (audio != null) audio.abandonAudioFocusRequest(focus);
    }
  }

  /** Whether this recording, or the last one, has heard anything like a voice. */
  boolean heard() {
    return loudest.get() > LOUD;
  }

  /** Whether there was nothing at all, not even noise: Android has muted the microphone. */
  boolean mute() {
    return loudest.get() == 0;
  }

  /** The loudest moment. Every recording has one of its own, as the last may still be ending when the next begins. */
  private volatile AtomicInteger loudest = new AtomicInteger();

  private final class Recording extends Thread {
    private final AudioRecord record;
    private final Sink sink;
    private final AtomicInteger peak = new AtomicInteger();
    volatile long until = Long.MAX_VALUE;

    Recording(AudioRecord record, Sink sink) {
      super("dictation");
      this.record = record;
      this.sink = sink;
      loudest = peak;
    }

    /** Whatever its thread waits for, the microphone or somebody to take the sound, it need not wait any longer. */
    void cancel() {
      until = 0;
      try {
        record.stop();
      } catch (IllegalStateException released) {
        // Its thread was faster.
      }
      sink.drop();
    }

    @Override
    public void run() {
      Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
      try {
        while (SystemClock.uptimeMillis() < until) {
          byte[] pcm = new byte[CHUNK];
          int size = record.read(pcm, 0, CHUNK);
          if (size <= 0 || until == 0) break; // Nobody wants what came just before the end was called.
          if (size < CHUNK) pcm = java.util.Arrays.copyOf(pcm, size);
          peak.accumulateAndGet(peak(pcm), Math::max);
          sink.sound(pcm);
        }
      } catch (IOException closed) {
        // The recognizer has stopped listening.
      } finally {
        record.release();
        over(this);
        sink.end();
      }
    }
  }

  /** The loudest moment in 16-bit little-endian sound. */
  static int peak(byte[] pcm) {
    int peak = 0;
    for (int i = 0; i + 1 < pcm.length; i += 2)
      peak = Math.max(peak, Math.abs((pcm[i] & 0xff) | pcm[i + 1] << 8));
    return peak;
  }
}
