// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.view.View;
import android.view.ViewOutlineProvider;
import hu.keyboard.proof.ui.IosUi;

/**
 * A small picture of the keyboard in the chosen theme and style over a colourful chat, so Liquid
 * Glass can be told from Standard before typing. Uses the keyboard's own tints.
 */
@SuppressLint("ViewConstructor")
public final class KeyboardPreview extends View {
  private static final int[] ROWS = {10, 9, 7};
  private final IosUi ui;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private boolean dark, glass;

  public KeyboardPreview(IosUi ui) {
    super(ui.activity);
    this.ui = ui;
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    setOutlineProvider(
        new ViewOutlineProvider() {
          @Override
          public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), ui.dp(18));
          }
        });
    setClipToOutline(true);
  }

  public void show(boolean dark, boolean glass) {
    this.dark = dark;
    this.glass = glass;
    invalidate();
  }

  @Override
  protected void onMeasure(int width, int height) {
    setMeasuredDimension(MeasureSpec.getSize(width), ui.dp(232));
  }

  /** The board's tint over the wallpaper behind it, or one key's, flattened to an opaque colour. */
  private static int over(int tint, int behind) {
    return IosUi.blend(behind | 0xff000000, tint | 0xff000000, Color.alpha(tint) / 255f);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    float w = getWidth(), h = getHeight(), board = h - ui.dp(146);
    int from = dark ? 0xff5b2fd0 : 0xff9f7bff, to = dark ? 0xffc0378f : 0xffff8fc4;
    paint.setColor(Color.WHITE);
    paint.setShader(new LinearGradient(0, 0, w, h, from, to, Shader.TileMode.CLAMP));
    canvas.drawRect(0, 0, w, h, paint);
    paint.setShader(null);
    bubble(canvas, ui.dp(14), ui.dp(14), w * 0.46f, dark ? 0x59000000 : 0xd9ffffff);
    bubble(canvas, w - ui.dp(14) - w * 0.38f, ui.dp(48), w * 0.38f, dark ? 0xff0091ff : 0xff0088ff);

    // The app behind is blurred evenly; its colour reaches the board and, in glass, each key.
    Shader boardShade = tinted(KeyboardProofView.boardTint(dark, glass, true), w, h, from, to);
    int key = glass ? KeyboardProofView.glassFill(dark) : dark ? 0xff5a5a5c : 0xffffffff;
    Shader keyShade = glass ? tinted(key, w, h, from, to) : null;
    paint.setShader(boardShade);
    canvas.drawRoundRect(0, board, w, h + ui.dp(40), ui.dp(16), ui.dp(16), paint);
    float gap = ui.dp(4), side = ui.dp(7), top = board + ui.dp(12);
    float keyW = (w - 2 * side - 9 * gap) / 10, keyH = ui.dp(26), r = ui.dp(6);
    paint.setColor(key | 0xff000000);
    paint.setShader(keyShade);
    for (int row = 0; row < ROWS.length; row++) {
      float x = (w - ROWS[row] * keyW - (ROWS[row] - 1) * gap) / 2;
      float y = top + row * (keyH + ui.dp(7));
      for (int i = 0; i < ROWS[row]; i++, x += keyW + gap)
        canvas.drawRoundRect(x, y, x + keyW, y + keyH, r, r, paint);
      if (row == 2) {
        float wide = keyW * 1.3f;
        canvas.drawRoundRect(side, y, side + wide, y + keyH, r, r, paint);
        canvas.drawRoundRect(w - side - wide, y, w - side, y + keyH, r, r, paint);
      }
    }
    float y = top + 3 * (keyH + ui.dp(7)), wide = keyW * 2.2f + gap;
    canvas.drawRoundRect(side, y, side + wide, y + keyH, r, r, paint);
    canvas.drawRoundRect(side + wide + gap, y, w - side - wide - gap, y + keyH, r, r, paint);
    paint.setShader(null);
    paint.setColor(dark ? 0xff0a84ff : 0xff007aff);
    canvas.drawRoundRect(w - side - wide, y, w - side, y + keyH, r, r, paint);
    letters(canvas, keyW, keyH, gap, top);
  }

  private void letters(Canvas canvas, float keyW, float keyH, float gap, float top) {
    paint.setColor(dark ? Color.WHITE : Color.BLACK);
    paint.setTypeface(ui.regular);
    paint.setTextAlign(Paint.Align.CENTER);
    paint.setTextSize(ui.density * 13.5f);
    String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    float base = keyH / 2 + ui.density * 4.2f;
    for (int row = 0; row < rows.length; row++) {
      int n = rows[row].length();
      float x = (getWidth() - n * keyW - (n - 1) * gap) / 2 + keyW / 2;
      for (int i = 0; i < n; i++, x += keyW + gap)
        canvas.drawText(rows[row], i, i + 1, x, top + row * (keyH + ui.dp(7)) + base, paint);
    }
  }

  private static Shader tinted(int tint, float w, float h, int from, int to) {
    return new LinearGradient(0, 0, w, h, over(tint, from), over(tint, to), Shader.TileMode.CLAMP);
  }

  private void bubble(Canvas canvas, float x, float y, float width, int color) {
    paint.setColor(color);
    canvas.drawRoundRect(x, y, x + width, y + ui.dp(28), ui.dp(14), ui.dp(14), paint);
  }
}
