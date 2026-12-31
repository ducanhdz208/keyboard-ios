// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import org.junit.Test;
import hu.keyboard.proof.vietnamese.Telex;

public final class KeyboardSettingsHeightTest {
  @Test
  public void defaultHeightIsOneHundredPercentAtFormerOneThirteenScale() {
    assertEquals(100, KeyboardSettings.DEFAULT_HEIGHT);
    assertEquals(1.13f, KeyboardSettings.heightScale(KeyboardSettings.DEFAULT_HEIGHT), 0.0001f);
  }

  @Test
  public void vniBringsItsNumberRowWithIt() {
    assertTrue(KeyboardSettings.showsNumberRow(false, "vi", Telex.Mode.VNI));
    assertFalse(KeyboardSettings.showsNumberRow(false, "vi", Telex.Mode.TELEX));
    assertFalse(KeyboardSettings.showsNumberRow(false, "en", Telex.Mode.VNI));
    assertTrue(KeyboardSettings.showsNumberRow(true, "en", Telex.Mode.TELEX));
    assertTrue(KeyboardSettings.showsNumberRow(true, "vi", Telex.Mode.VNI));
  }

  @Test
  public void savedHeightPercentsMigrateToNewBase() {
    assertEquals(100, KeyboardSettings.migrateHeightPercent(113));
    assertEquals(95, KeyboardSettings.migrateHeightPercent(107));
    assertEquals(75, KeyboardSettings.migrateHeightPercent(75));
    assertEquals(102, KeyboardSettings.migrateHeightPercent(115));
  }
}
