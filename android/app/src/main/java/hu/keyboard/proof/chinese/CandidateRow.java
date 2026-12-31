// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.animation.AnimationUtils;
import hu.keyboard.proof.chinese.PinyinDecoder.Candidate;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import java.util.List;
import java.util.Locale;

/**
 * The suggestion strip while typing Chinese: one row that a finger moves sideways, and an arrow at its right that opens
 * all of it. It counts in the units of the keyboard, which is 1179 wide.
 */
public final class CandidateRow {
  /** What the row asks of the keyboard. */
  public interface Owner {
    void pick(Candidate value);

    void more();

    void redraw();
  }

  private static final float W = 1179, SIDE = 40, SIZE = 52;
  static final float ARROW = 132;
  /** Where the first one starts: so far in that its round end follows the round corner of the keyboard. */
  private static final float START = 36;
  /** How much of its speed the row keeps in each millisecond after the finger has left it. */
  private static final double GLIDE = 0.996;
  /** The place of the arrow among those that a finger can be on. */
  private static final int MORE = -2, NOTHING = -1;

  private final Owner owner;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
  private List<Candidate> candidates = List.of();
  /** Where each of them starts, and where the last one ends. */
  private float[] starts = {START};
  private float offset, downX, lastX, speed;
  private long lastTime, glided;
  private boolean held, moving;
  private int on = NOTHING;

  public CandidateRow(Owner owner) {
    this.owner = owner;
    chinese(paint);
  }

  /** Sets Chinese as it is written in China: without this a phone may take the Japanese forms. */
  static void chinese(Paint paint) {
    paint.setTypeface(Typeface.DEFAULT);
    paint.setTextLocale(Locale.forLanguageTag("zh-Hans-CN"));
  }

  public void show(List<Candidate> values) {
    if (values.equals(candidates)) return;
    candidates = values;
    starts = new float[values.size() + 1];
    starts[0] = START;
    paint.setTextSize(SIZE);
    for (int i = 0; i < values.size(); i++)
      starts[i + 1] = starts[i] + Math.max(112, paint.measureText(values.get(i).text()) + 2 * SIDE);
    offset = speed = 0;
    letGo();
  }

  public boolean isEmpty() {
    return candidates.isEmpty();
  }

  private float end() {
    return Math.max(0, starts[candidates.size()] + START - (W - ARROW));
  }

  private int at(float x) {
    if (x >= W - ARROW) return MORE;
    for (int i = 0; i < candidates.size(); i++)
      if (x + offset >= starts[i] && x + offset < starts[i + 1]) return i;
    return NOTHING;
  }

  /** @return whether the finger is on the row */
  public boolean down(float x) {
    if (isEmpty()) return false;
    held = true;
    // A touch only stops a row that is still gliding.
    moving = Math.abs(speed) > 0.2f;
    speed = 0;
    downX = lastX = x;
    lastTime = 0;
    on = moving ? NOTHING : at(x);
    return true;
  }

  public boolean held() {
    return held;
  }

  public void move(float x, float slop, long time) {
    if (!moving && Math.abs(x - downX) > slop) {
      moving = true;
      on = NOTHING;
      lastX = x;
    }
    if (!moving) return;
    if (lastTime > 0 && time > lastTime) speed = 0.6f * (lastX - x) / (time - lastTime) + 0.4f * speed;
    offset = Math.max(0, Math.min(end(), offset + lastX - x));
    lastX = x;
    lastTime = time;
  }

  public void up() {
    int tapped = on;
    boolean moved = moving;
    letGo();
    if (moved) {
      glided = AnimationUtils.currentAnimationTimeMillis();
      owner.redraw();
    } else if (tapped == MORE) owner.more();
    else if (tapped != NOTHING) owner.pick(candidates.get(tapped));
  }

  public void letGo() {
    held = moving = false;
    on = NOTHING;
  }

  private void glide() {
    if (held || Math.abs(speed) < 0.02f) return;
    long now = AnimationUtils.currentAnimationTimeMillis(), passed = Math.min(50, Math.max(0, now - glided));
    glided = now;
    float to = offset + speed * passed;
    offset = Math.max(0, Math.min(end(), to));
    speed = offset == to ? speed * (float) Math.pow(GLIDE, passed) : 0;
    if (Math.abs(speed) >= 0.02f) owner.redraw();
  }

  /** @param stretch how much higher than wide the canvas draws; characters stay as they are */
  public void draw(Canvas c, float top, float bottom, float corner, float stretch, boolean dark, boolean glass) {
    glide();
    int ink = dark ? Color.WHITE : 0xff1c1c1e;
    float middle = (top + bottom) / 2;
    // The strip is lower in landscape.
    float size = Math.min(SIZE, (bottom - top) * stretch * 0.8f);
    c.save();
    c.clipRect(0, top, W - ARROW, bottom);
    c.translate(-offset, 0);
    for (int i = 0; i < candidates.size(); i++) {
      if (starts[i + 1] < offset || starts[i] > offset + W) continue;
      Candidate one = candidates.get(i);
      // The first one is what the space bar writes, if there is pinyin for it.
      if (i == on || i == 0 && one.keys() > 0) {
        paint.setColor(
            glass ? KeyboardProofView.glassFill(dark)
                : dark ? i == on ? 0xc0707070 : 0xa05b5b5b : i == on ? 0xe6d9d9dc : 0xe0ffffff);
        if (glass) paint.setXfermode(KeyboardProofView.REPLACE);
        RectF cell = new RectF(starts[i] + 4, top, starts[i + 1] - 4, bottom);
        float round = Math.min((bottom - top) * stretch / 2, 42 * corner);
        c.drawRoundRect(cell, round, round / stretch, paint);
        paint.setXfermode(null);
      }
      write(c, one.text(), (starts[i] + starts[i + 1]) / 2, middle, ink, size, stretch);
    }
    c.restore();
    paint.setColor(dark ? 0x30ffffff : 0x383c3c43);
    c.drawRect(W - ARROW, top + 18, W - ARROW + 2, bottom - 18, paint);
    paint.setColor(on == MORE ? dark ? 0xff9a9a9f : 0xff8e8e93 : ink);
    drawArrow(c, paint, W - ARROW / 2, middle, 8.5f / stretch);
  }

  /** @param depth how far its point is below its middle; less than 0 where it points up */
  static void drawArrow(Canvas c, Paint paint, float x, float y, float depth) {
    Path arrow = new Path();
    arrow.moveTo(x - 17, y - depth);
    arrow.lineTo(x, y + depth);
    arrow.lineTo(x + 17, y - depth);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(5.5f);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
    c.drawPath(arrow, paint);
    paint.setStyle(Paint.Style.FILL);
  }

  private void write(Canvas c, String text, float x, float y, int ink, float size, float stretch) {
    paint.setColor(ink);
    paint.setTextSize(size);
    c.save();
    c.translate(x, y);
    c.scale(1, 1 / stretch);
    c.drawText(text, -paint.measureText(text) / 2, size * 0.36f, paint);
    c.restore();
  }
}
