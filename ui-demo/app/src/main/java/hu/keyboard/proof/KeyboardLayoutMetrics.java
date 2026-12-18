// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.text.InputType;

/** Shared board sizing, landscape glyph scaling, and input-type numpad mapping. */
final class KeyboardLayoutMetrics {
  static final float DESIGN_WIDTH = 1179f;
  static final float BOARD_UNITS = 906f;
  /** Landscape drops the bottom globe/mic bar (y 2404..2556) so key rows grow ~20% larger while clearing the gesture pill. */
  static final float LANDSCAPE_BOARD_UNITS = 754f;
  static final float NUMBER_ROW = 130f;
  static final float SURFACE_RADIUS = 86f;

  enum NumpadMode {
    NONE,
    PLAIN,
    DECIMAL,
    SIGNED,
    SIGNED_DECIMAL,
    PHONE,
    DATETIME
  }

  private KeyboardLayoutMetrics() {}

  static NumpadMode numpadMode(int inputType, boolean searching) {
    if (searching) return NumpadMode.NONE;
    int cls = inputType & InputType.TYPE_MASK_CLASS;
    if (cls == InputType.TYPE_CLASS_PHONE) return NumpadMode.PHONE;
    if (cls == InputType.TYPE_CLASS_DATETIME) return NumpadMode.DATETIME;
    if (cls == InputType.TYPE_CLASS_NUMBER) {
      boolean decimal = (inputType & InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0;
      boolean signed = (inputType & InputType.TYPE_NUMBER_FLAG_SIGNED) != 0;
      if (decimal && signed) return NumpadMode.SIGNED_DECIMAL;
      if (decimal) return NumpadMode.DECIMAL;
      if (signed) return NumpadMode.SIGNED;
      return NumpadMode.PLAIN;
    }
    return NumpadMode.NONE;
  }

  static float boardUnits(boolean numberRow) {
    return boardUnits(numberRow, false);
  }

  static float boardUnits(boolean numberRow, boolean landscape) {
    return (landscape ? LANDSCAPE_BOARD_UNITS : BOARD_UNITS) + (numberRow ? NUMBER_ROW : 0f);
  }

  static int boardPixels(
      int widthPixels, int heightPixels, int heightPercent, boolean numberRow) {
    boolean landscape = widthPixels > heightPixels;
    float units = boardUnits(numberRow, landscape);
    int wanted =
        Math.round(
            widthPixels * units / DESIGN_WIDTH * KeyboardSettings.heightScale(heightPercent));
    if (landscape) {
      float baseCap = numberRow ? 0.57f : 0.54f;
      float scaledCap = Math.max(0.42f, Math.min(0.60f, baseCap * (heightPercent / 100f)));
      return Math.min(wanted, Math.round(heightPixels * scaledCap));
    }
    float cap = 0.46f * units / BOARD_UNITS;
    return Math.min(wanted, Math.round(heightPixels * cap));
  }

  static int boardPixels(int widthPixels, int heightPixels, KeyboardSettings settings) {
    return boardPixels(
        widthPixels,
        heightPixels,
        settings.number("height", KeyboardSettings.DEFAULT_HEIGHT),
        settings.enabled("number_row", false));
  }

  static float cornerFactor(float boardHeight) {
    return Math.min(1f, Math.max(0.05f, boardHeight));
  }

  static float glyphFactor(float boardHeight) {
    return Math.min(1f, Math.max(0.05f, boardHeight) * 1.28f);
  }

  static int surfaceRadiusPixels(int widthPixels, int boardPixels, boolean numberRow) {
    return surfaceRadiusPixels(widthPixels, boardPixels, numberRow, false);
  }

  static int surfaceRadiusPixels(
      int widthPixels, int boardPixels, boolean numberRow, boolean landscape) {
    float minScale =
        Math.min(widthPixels / DESIGN_WIDTH, boardPixels / boardUnits(numberRow, landscape));
    return Math.round(SURFACE_RADIUS * Math.max(0.05f, minScale));
  }
}
