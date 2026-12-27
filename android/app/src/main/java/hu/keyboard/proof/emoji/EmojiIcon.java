// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

/** A symbol of the emoji panel: of a category, of the search or of Backspace. */
@SuppressLint("ViewConstructor")
final class EmojiIcon extends View {
  private final Drawable symbol;
  private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float size, density;

  /**
   * @param symbol one of the {@code ic_emoji} drawables
   * @param size in dp, or less where there is no room
   * @param disc the color behind the chosen category, or 0
   */
  EmojiIcon(Context context, int symbol, int color, float size, int disc) {
    super(context);
    density = context.getResources().getDisplayMetrics().density;
    this.size = size * density;
    this.disc.setColor(disc);
    this.symbol = context.getDrawable(symbol).mutate();
    this.symbol.setTint(color);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    float x = getWidth() / 2f, y = getHeight() / 2f, room = Math.min(getWidth(), getHeight());
    if (disc.getColor() != 0) canvas.drawCircle(x, y, Math.min(room * 0.44f, 15.5f * density), disc);
    int side = Math.round(Math.min(room, size)), left = Math.round(x - side / 2f), top = Math.round(y - side / 2f);
    symbol.setBounds(left, top, left + side, top + side);
    symbol.draw(canvas);
  }
}
