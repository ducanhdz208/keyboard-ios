// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.widget.TextView;

/**
 * The field of the emoji search. The app's own field keeps the focus, so this one draws a cursor itself: blue,
 * at the end of the text or before the hint, and it fades in and out as on iOS.
 */
@SuppressLint("ViewConstructor")
final class SearchField extends TextView {
  /** How long the cursor shows and is gone, and how long it takes to change. */
  private static final long SHOWN_MS = 560, GONE_MS = 440, FADE_MS = 140;

  private final Paint cursor = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final int color;
  /** When the text last changed; the cursor stands still for a moment then. */
  private long since;

  SearchField(Context context, boolean dark) {
    super(context);
    color = dark ? 0xff0a84ff : 0xff007aff;
    since = SystemClock.uptimeMillis();
  }

  @Override
  protected void onTextChanged(CharSequence text, int start, int before, int count) {
    super.onTextChanged(text, start, before, count);
    since = SystemClock.uptimeMillis();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (getLayout() == null) return;
    long at = (SystemClock.uptimeMillis() - since) % (SHOWN_MS + GONE_MS), left;
    float strength;
    if (at < SHOWN_MS) {
      left = SHOWN_MS - at;
      strength = Math.min(1, (float) left / FADE_MS);
      left -= FADE_MS;
    } else {
      left = SHOWN_MS + GONE_MS - at;
      strength = 1 - Math.min(1, (float) left / FADE_MS);
      left -= FADE_MS;
    }
    float density = getResources().getDisplayMetrics().density;
    float width = 2 * density, height = getTextSize() * 1.3f;
    float end = getText().length() == 0 ? 0 : getLayout().getLineRight(0) + density;
    float x = getCompoundPaddingLeft() + Math.min(end, getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight());
    float top = (getHeight() - height) / 2;
    cursor.setColor(color);
    cursor.setAlpha(Math.round(255 * strength));
    canvas.drawRoundRect(x, top, x + width, top + height, density, density, cursor);
    if (left > 0) postInvalidateDelayed(left);
    else postInvalidateOnAnimation();
  }
}
