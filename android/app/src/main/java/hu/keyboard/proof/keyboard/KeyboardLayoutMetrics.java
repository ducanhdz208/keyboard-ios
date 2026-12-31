// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.text.InputType;
import android.util.DisplayMetrics;
import hu.keyboard.proof.KeyboardSettings;

/** Shared board sizing, landscape glyph scaling, and input-type numpad mapping. */
public final class KeyboardLayoutMetrics {
  static final float DESIGN_WIDTH = 1179f;
  /** The rows of keys and the bar of the globe and microphone below them, which is shorter than on an iPhone. */
  static final float BOARD_UNITS = 876f;
  /** Landscape drops the bottom globe/mic bar (y 2404..2526) so key rows grow ~16% larger while clearing the gesture pill. */
  static final float LANDSCAPE_BOARD_UNITS = 754f;
  static final float NUMBER_ROW = 130f;
  static final float SURFACE_RADIUS = 86f;
  /** Android's sw600dp tablet breakpoint; wider screens have room for the full board sideways. */
  static final int TABLET_WIDTH_DP = 600;

  public enum NumpadMode {
    NONE,
    PLAIN,
    DECIMAL,
    SIGNED,
    SIGNED_DECIMAL,
    PHONE,
    DATETIME
  }

  private KeyboardLayoutMetrics() {}

  /**
   * Whether the board drops its globe/mic bar, emoji key and idle strip to save height. Only phones
   * on their side are that short: a tablet keeps the full board in both orientations.
   */
  public static boolean compactLandscape(int widthPixels, int heightPixels, int smallestWidthDp) {
    return widthPixels > heightPixels && smallestWidthDp < TABLET_WIDTH_DP;
  }

  public static boolean compactLandscape(Resources resources) {
    DisplayMetrics dm = resources.getDisplayMetrics();
    return compactLandscape(
        dm.widthPixels, dm.heightPixels, resources.getConfiguration().smallestScreenWidthDp);
  }

  public static boolean landscape(Resources resources) {
    return resources.getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
  }

  public static int landscapeSidePadding(Resources resources, int sideInset) {
    if (!landscape(resources)) return 0;
    int width = resources.getDisplayMetrics().widthPixels;
    return Math.min(width / 4, Math.max(Math.round(width * 0.05f), sideInset));
  }

  public static NumpadMode numpadMode(int inputType, boolean searching) {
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

  public static int boardPixels(
      int widthPixels,
      int heightPixels,
      int heightPercent,
      boolean numberRow,
      boolean landscape) {
    float units = boardUnits(numberRow, landscape);
    int wanted =
        Math.round(
            widthPixels * units / DESIGN_WIDTH * KeyboardSettings.heightScale(heightPercent));
    if (landscape) {
      float baseCap = numberRow ? 0.57f : 0.54f;
      float scaledCap = Math.max(0.42f, Math.min(0.60f, baseCap * (heightPercent / 100f)));
      return Math.min(wanted, Math.round(heightPixels * scaledCap));
    }
    float cap = 0.445f * units / BOARD_UNITS;
    return Math.min(wanted, Math.round(heightPixels * cap));
  }

  public static int boardPixels(
      int widthPixels, int heightPixels, KeyboardSettings settings, boolean landscape) {
    return boardPixels(
        widthPixels,
        heightPixels,
        settings.number("height", KeyboardSettings.DEFAULT_HEIGHT),
        settings.showsNumberRow(),
        landscape);
  }

  static float cornerFactor(float boardHeight) {
    return Math.min(1f, Math.max(0.05f, boardHeight));
  }

  static float glyphFactor(float boardHeight) {
    return Math.min(1f, Math.max(0.05f, boardHeight) * 1.28f);
  }

  public static int surfaceRadiusPixels(int widthPixels, int boardPixels, boolean numberRow) {
    return surfaceRadiusPixels(widthPixels, boardPixels, numberRow, false);
  }

  public static int surfaceRadiusPixels(
      int widthPixels, int boardPixels, boolean numberRow, boolean landscape) {
    if (landscape) return 0;
    float minScale =
        Math.min(widthPixels / DESIGN_WIDTH, boardPixels / boardUnits(numberRow));
    return Math.round(SURFACE_RADIUS * Math.max(0.05f, minScale));
  }
}
