// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.MicPermissionActivity;
import hu.keyboard.proof.SyntheticRecognitionService;

/** The phone's recognizer, played by {@link SyntheticRecognitionService}, gets sound from before the user stopped. */
@RunWith(AndroidJUnit4.class)
public final class DictationTest {
  private static final String SETTING = "secure voice_recognition_service";

  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context target = instrumentation.getTargetContext();
  private final ComponentName recognizer =
      new ComponentName(instrumentation.getContext(), SyntheticRecognitionService.class);
  private final List<String> written = Collections.synchronizedList(new ArrayList<>());
  private volatile Integer end;
  private int opened;
  private String before;
  private SharedPreferences prefs;

  /** It would record if it were asked to. */
  private final Microphone microphone =
      new Microphone(target) {
        @Override
        boolean start(Sink sink) {
          opened++;
          return true;
        }
      };

  @Before
  public void choose() throws Exception {
    assumeTrue(
        "Not on a phone, whose recognizer this changes",
        List.of("goldfish", "ranchu").contains(Build.HARDWARE));
    before = shell("settings get " + SETTING);
    // Android may go back to a recognizer of its own a moment later.
    long deadline = SystemClock.uptimeMillis() + 5000;
    for (int kept = 0; kept < 8 && SystemClock.uptimeMillis() < deadline; kept++, SystemClock.sleep(100))
      if (!recognizer.flattenToShortString().equals(shell("settings get " + SETTING))) {
        shell("settings put " + SETTING + " " + recognizer.flattenToShortString());
        kept = 0;
      }
    for (Context each : List.of(target, instrumentation.getContext()))
      instrumentation.getUiAutomation().grantRuntimePermission(
          each.getPackageName(), android.Manifest.permission.RECORD_AUDIO);
    prefs = target.getSharedPreferences("dictation-test-" + System.nanoTime(), 0);
    prefs.edit().putBoolean(MicPermissionActivity.CONSENT_KEY, true).commit();
  }

  @After
  public void putBack() throws Exception {
    if (before == null) return;
    shell("am force-stop " + instrumentation.getContext().getPackageName());
    if (before.isEmpty() || before.equals("null")) shell("settings delete " + SETTING);
    else shell("settings put " + SETTING + " " + before);
  }

  private String shell(String command) throws IOException {
    try (var in = new ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.getUiAutomation().executeShellCommand(command))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
    }
  }

  private Dictation dictation(boolean takesSound) {
    Context context =
        new ContextWrapper(target) {
          @Override
          public SharedPreferences getSharedPreferences(String file, int mode) {
            return prefs;
          }
        };
    Dictation[] made = new Dictation[1];
    instrumentation.runOnMainSync(
        () ->
            made[0] =
                new Dictation(
                    context,
                    new Dictation.Listener() {
                      public void status(String value) {}
                      public void partial(String text) {}
                      public void piece(String text) { written.add(text); }
                      public void finished(int error) { end = error; }
                    },
                    name -> false,
                    microphone,
                    service -> takesSound && recognizer.equals(service)));
    return made[0];
  }

  @Test
  public void whatWasSaidIsReadWithTheMicrophoneOff() {
    Dictation dictation = dictation(true);
    // Three seconds, which is more than the pipe holds at once.
    List<byte[]> said = Collections.nCopies(30, new byte[Microphone.CHUNK]);
    instrumentation.runOnMainSync(() -> assertTrue(dictation.read("en-US", said)));
    long deadline = SystemClock.uptimeMillis() + 10000;
    while (end == null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20);
    assertEquals("All of it and a moment of silence", List.of("Heard 31"), written);
    assertEquals(0, (int) end);
    assertFalse("It goes on although all is read", dictation.active());
    assertEquals("The microphone came back on", 0, opened);
  }

  @Test
  public void aRecognizerWithAMicrophoneOfItsOwnIsNotAsked() {
    Dictation dictation = dictation(false);
    instrumentation.runOnMainSync(
        () -> assertFalse(dictation.read("en-US", List.of(new byte[Microphone.CHUNK]))));
    assertFalse("It waits for something", dictation.active());
    assertNull("Nobody has begun to listen", end);
    assertEquals(0, opened);
  }
}
