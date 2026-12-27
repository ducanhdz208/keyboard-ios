// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Turns animations on for a test about what happens in the middle of one: test devices have them off. */
public final class Animations implements AutoCloseable {
  private static final String SCALE = "global animator_duration_scale";
  private final String before;

  public Animations() throws IOException {
    before = shell("settings get " + SCALE);
    shell("settings put " + SCALE + " 1");
    for (int i = 0; i < 100 && ValueAnimator.getDurationScale() != 1; i++) SystemClock.sleep(20);
    assertTrue(ValueAnimator.getDurationScale() == 1);
  }

  private static String shell(String command) throws IOException {
    try (var in =
        new ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command))) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
    }
  }

  @Override
  public void close() throws IOException {
    if (before.matches("[0-9.]+")) shell("settings put " + SCALE + " " + before);
    else shell("settings delete " + SCALE);
  }
}
