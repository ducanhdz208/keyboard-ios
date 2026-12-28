// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** The microphone of the device itself. What it hears does not matter, only when it is on. */
@RunWith(AndroidJUnit4.class)
public final class MicrophoneTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();
  private final AudioManager audio = context.getSystemService(AudioManager.class);
  private Microphone microphone;

  /** Counts what comes, and when that was. */
  private static class Ear implements Microphone.Sink {
    final AtomicInteger pieces = new AtomicInteger();
    final CountDownLatch ended = new CountDownLatch(1);
    volatile long last;

    @Override
    public void sound(byte[] pcm) throws IOException {
      last = SystemClock.uptimeMillis();
      pieces.incrementAndGet();
    }

    @Override
    public void end() {
      ended.countDown();
    }
  }

  @Before
  public void allow() {
    instrumentation.getUiAutomation().grantRuntimePermission(
        context.getPackageName(), android.Manifest.permission.RECORD_AUDIO);
    microphone = new Microphone(context);
  }

  @After
  public void close() {
    instrumentation.runOnMainSync(microphone::cancel);
  }

  private static void await(String what, BooleanSupplier done) {
    long deadline = SystemClock.uptimeMillis() + 5000;
    while (!done.getAsBoolean()) {
      assertTrue("Timed out: " + what, SystemClock.uptimeMillis() < deadline);
      SystemClock.sleep(5);
    }
  }

  private Ear listen(Ear ear) {
    boolean[] started = {false};
    instrumentation.runOnMainSync(() -> started[0] = microphone.start(ear));
    assertTrue("The device has no microphone", started[0]);
    return ear;
  }

  private Ear listen() {
    Ear ear = listen(new Ear());
    await("sound", () -> ear.pieces.get() > 1);
    return ear;
  }

  @Test
  public void afterStoppingTheLastWordStillComes() throws Exception {
    Ear ear = listen();
    instrumentation.runOnMainSync(microphone::stop);
    long stopped = SystemClock.uptimeMillis();
    assertTrue(ear.ended.await(3, TimeUnit.SECONDS));
    assertTrue("It took in the end of a word", ear.last > stopped);
    await("the microphone is off", () -> audio.getActiveRecordingConfigurations().isEmpty());
  }

  /** Whoever begins to type right after the tap on the microphone wants it off now. */
  @Test
  public void cancellingWhileTheLastWordComesEndsItAtOnce() throws Exception {
    Ear ear = listen();
    int[] pieces = {0};
    instrumentation.runOnMainSync(
        () -> {
          microphone.stop();
          microphone.cancel();
          pieces[0] = ear.pieces.get();
        });
    assertTrue(ear.ended.await(3, TimeUnit.SECONDS));
    // The last word would take three more, a tenth of a second each.
    assertTrue("At most the piece that was under way", ear.pieces.get() <= pieces[0] + 1);
    await("the microphone is off", () -> audio.getActiveRecordingConfigurations().isEmpty());
  }

  @Test
  public void theNextRecordingWaitsForTheLastOne() throws Exception {
    Ear before = listen();
    Ear[] next = {null};
    boolean[] over = {false};
    for (int i = 0; i < 5; i++) {
      instrumentation.runOnMainSync(
          () -> {
            microphone.stop();
            Ear last = next[0] == null ? before : next[0];
            assertTrue(microphone.start(next[0] = new Ear()));
            over[0] = last.ended.getCount() == 0;
          });
      assertTrue("Two recordings at once", over[0]);
      assertTrue(audio.getActiveRecordingConfigurations().size() <= 1);
      Ear now = next[0];
      await("sound of recording " + i, () -> now.pieces.get() > 0);
    }
  }

  /** Dictation has a microphone for each way to dictate, and Android a new keyboard now and then. */
  @Test
  public void anotherKeyboardTakesTheMicrophoneOver() throws Exception {
    Ear here = listen(), there = new Ear();
    Microphone other = new Microphone(context);
    boolean[] over = {false};
    try {
      instrumentation.runOnMainSync(
          () -> {
            assertTrue(other.start(there));
            over[0] = here.ended.getCount() == 0;
          });
      assertTrue(over[0]);
      await("sound", () -> there.pieces.get() > 0);
    } finally {
      instrumentation.runOnMainSync(other::cancel);
    }
  }

  /** The recognizer hangs: the pipe to it is full, and nobody reads from the other end. */
  @Test
  public void aRecognizerThatTakesNothingDoesNotKeepTheMicrophoneOn() throws Exception {
    ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
    OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);
    AtomicInteger waiting = new AtomicInteger();
    try {
      Ear ear =
          listen(
              new Ear() {
                @Override
                public void sound(byte[] pcm) throws IOException {
                  waiting.incrementAndGet();
                  out.write(new byte[1 << 17]); // More than a pipe holds.
                  waiting.decrementAndGet();
                }

                @Override
                public void drop() {
                  try {
                    out.close();
                  } catch (IOException gone) {
                    throw new AssertionError(gone);
                  }
                }
              });
      await("the recording is stuck", () -> waiting.get() == 1);
      SystemClock.sleep(200);
      long[] took = {0};
      instrumentation.runOnMainSync(
          () -> {
            long start = SystemClock.uptimeMillis();
            microphone.stop();
            microphone.cancel();
            took[0] = SystemClock.uptimeMillis() - start;
          });
      assertTrue("Still stuck", ear.ended.await(1, TimeUnit.SECONDS));
      assertTrue("The main thread waited " + took[0] + " ms", took[0] < 400);
      await("the microphone is off", () -> audio.getActiveRecordingConfigurations().isEmpty());
    } finally {
      out.close();
      pipe[0].close();
    }
  }

  /**
   * A recording hangs longer than the next one waits for it. It has been stopped by then, but only its own thread may
   * let go of what it still reads from.
   */
  @Test
  public void aRecordingThatHangsLetsGoOfItsRecorderItself() throws Exception {
    CountDownLatch go = new CountDownLatch(1);
    Ear stuck =
        listen(
            new Ear() {
              @Override
              public void sound(byte[] pcm) throws IOException {
                super.sound(pcm);
                try {
                  go.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException stopped) {
                  throw new IOException(stopped);
                }
              }
            });
    try {
      await("the recording is stuck", () -> stuck.pieces.get() == 1);
      var latest = Microphone.class.getDeclaredField("latest");
      latest.setAccessible(true);
      Object recording = latest.get(null);
      var field = recording.getClass().getDeclaredField("record");
      field.setAccessible(true);
      AudioRecord record = (AudioRecord) field.get(recording);
      Ear next = listen();
      assertEquals("Taken away from it", AudioRecord.STATE_INITIALIZED, record.getState());
      assertEquals("It still records", AudioRecord.RECORDSTATE_STOPPED, record.getRecordingState());
      go.countDown();
      assertTrue(stuck.ended.await(1, TimeUnit.SECONDS));
      assertEquals(AudioRecord.STATE_UNINITIALIZED, record.getState());
      int heard = next.pieces.get();
      await("the next one goes on", () -> next.pieces.get() > heard);
    } finally {
      go.countDown();
    }
  }
}
