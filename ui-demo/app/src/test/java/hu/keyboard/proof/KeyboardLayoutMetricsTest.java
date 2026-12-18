// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.text.InputType;
import hu.keyboard.proof.KeyboardLayoutMetrics.NumpadMode;
import org.junit.Test;

public final class KeyboardLayoutMetricsTest {
  @Test
  public void portraitBoardPixelsMatchReferenceProportions() {
    assertEquals(1080 * 906 / 1179f * 1.13f, KeyboardLayoutMetrics.boardPixels(1080, 2400, 100, false), 2f);
    int normal = KeyboardLayoutMetrics.boardPixels(1260, 2800, 100, false);
    int withRow = KeyboardLayoutMetrics.boardPixels(1260, 2800, 100, true);
    assertTrue(withRow > normal);
    assertTrue(normal <= Math.round(2800 * 0.46f));
  }

  @Test
  public void landscapeBoardHeightIsCompactAndRespectsHeightSetting() {
    int landscapeH = 1260;
    int defaultH = KeyboardLayoutMetrics.boardPixels(2800, landscapeH, 100, false);
    int minH = KeyboardLayoutMetrics.boardPixels(2800, landscapeH, 75, false);
    int maxH = KeyboardLayoutMetrics.boardPixels(2800, landscapeH, 115, false);
    int withRow = KeyboardLayoutMetrics.boardPixels(2800, landscapeH, 100, true);

    assertTrue(defaultH <= Math.round(landscapeH * 0.54f));
    assertTrue(withRow <= Math.round(landscapeH * 0.57f));
    assertTrue(minH < defaultH);
    assertTrue(defaultH < maxH);
    assertTrue(maxH <= Math.round(landscapeH * 0.60f));

    int smallLandscape = KeyboardLayoutMetrics.boardPixels(1200, 800, 100, false);
    assertTrue(smallLandscape <= Math.round(800 * 0.54f));
  }

  @Test
  public void portraitGlyphsAndCornersStayFullSizeAcrossSlider() {
    for (int percent = 75; percent <= 115; percent += 5) {
      int w = 1080, h = 2400;
      int boardPx = KeyboardLayoutMetrics.boardPixels(w, h, percent, false);
      float boardHeight = boardPx / (KeyboardLayoutMetrics.BOARD_UNITS * (w / KeyboardLayoutMetrics.DESIGN_WIDTH));
      assertEquals(1f, KeyboardLayoutMetrics.glyphFactor(boardHeight), 0.0001f);
      assertTrue(KeyboardLayoutMetrics.cornerFactor(boardHeight) >= 0.84f);
    }
  }

  @Test
  public void landscapeGlyphsFitInsideKeyHeightAndSurfaceCornersShrink() {
    int w = 2800, h = 1260;
    float scale = w / KeyboardLayoutMetrics.DESIGN_WIDTH;
    int boardPx = KeyboardLayoutMetrics.boardPixels(w, h, 100, false);
    float landscapeUnits = KeyboardLayoutMetrics.boardUnits(false, true);
    assertTrue("Landscape drops the bottom globe/mic bar", landscapeUnits < KeyboardLayoutMetrics.BOARD_UNITS);
    float boardHeight = boardPx / (landscapeUnits * scale);
    float oldBoardHeight = boardPx / (KeyboardLayoutMetrics.BOARD_UNITS * scale);
    float glyphFactor = KeyboardLayoutMetrics.glyphFactor(boardHeight);
    float letterPixelHeight = 66f * scale * glyphFactor;
    float keyPixelHeight = 132f * scale * boardHeight;
    float oldKeyPixelHeight = 132f * scale * oldBoardHeight;
    assertTrue("Dropping the bottom bar makes landscape keys taller", keyPixelHeight > oldKeyPixelHeight * 1.18f);
    assertTrue("Letter glyphs must fit inside landscape keys", letterPixelHeight < keyPixelHeight * 0.72f);

    int portraitRadius =
        KeyboardLayoutMetrics.surfaceRadiusPixels(
            1260, KeyboardLayoutMetrics.boardPixels(1260, 2800, 100, false), false, false);
    int landscapeRadius = KeyboardLayoutMetrics.surfaceRadiusPixels(w, boardPx, false, true);
    assertTrue(landscapeRadius < portraitRadius);
    assertTrue(landscapeRadius > 0);
  }

  @Test
  public void inputTypesMapToExpectedNumpadModes() {
    assertEquals(NumpadMode.PLAIN, KeyboardLayoutMetrics.numpadMode(InputType.TYPE_CLASS_NUMBER, false));
    assertEquals(
        NumpadMode.PLAIN,
        KeyboardLayoutMetrics.numpadMode(
            InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, false));
    assertEquals(
        NumpadMode.DECIMAL,
        KeyboardLayoutMetrics.numpadMode(
            InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, false));
    assertEquals(
        NumpadMode.SIGNED,
        KeyboardLayoutMetrics.numpadMode(
            InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED, false));
    assertEquals(
        NumpadMode.SIGNED_DECIMAL,
        KeyboardLayoutMetrics.numpadMode(
            InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED,
            false));
    assertEquals(NumpadMode.PHONE, KeyboardLayoutMetrics.numpadMode(InputType.TYPE_CLASS_PHONE, false));
    assertEquals(
        NumpadMode.DATETIME, KeyboardLayoutMetrics.numpadMode(InputType.TYPE_CLASS_DATETIME, false));
    assertEquals(NumpadMode.NONE, KeyboardLayoutMetrics.numpadMode(InputType.TYPE_CLASS_TEXT, false));
    assertEquals(
        NumpadMode.NONE,
        KeyboardLayoutMetrics.numpadMode(
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, false));
    assertEquals(
        NumpadMode.NONE,
        KeyboardLayoutMetrics.numpadMode(
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, false));
    assertEquals(NumpadMode.NONE, KeyboardLayoutMetrics.numpadMode(InputType.TYPE_CLASS_NUMBER, true));
  }
}
