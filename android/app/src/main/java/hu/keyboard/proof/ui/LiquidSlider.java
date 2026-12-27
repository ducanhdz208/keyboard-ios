// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import java.util.function.IntConsumer;
import hu.keyboard.proof.R;

/** The iOS 26 slider: whole steps, a tick at the default value and a glass thumb while held. */
@SuppressLint("ViewConstructor")
public final class LiquidSlider extends View {
  private final IosUi ui;
  private final int min, max, home;
  private final IntConsumer onChange;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final LiquidGlass.Thumb thumb;
  private final LiquidGlass.Spring position;
  private final LiquidGlass.Motion motion;
  private final float slop;
  private int value;
  private float downX, downFraction;
  private boolean dragging, releasing;
  /** Whether a click comes from a finger, which has a place on the track, and not from a screen reader or a key. */
  private boolean tapped;

  public LiquidSlider(IosUi ui, int min, int max, int home, int value, IntConsumer onChange) {
    super(ui.activity);
    this.ui = ui;
    this.min = min;
    this.max = max;
    this.home = home;
    this.value = Math.max(min, Math.min(max, value));
    this.onChange = onChange;
    thumb = new LiquidGlass.Thumb(ui, 40, 24, 1.5f, 1, 0xffffffff, 0x2e000000, false);
    position = new LiquidGlass.Spring(fraction(this.value), 1, 1000);
    motion = new LiquidGlass.Motion(this::frame, position, thumb.press, thumb.swellX, thumb.swellY);
    slop = ViewConfiguration.get(ui.activity).getScaledTouchSlop();
    setFocusable(true);
    setDefaultFocusHighlightEnabled(true);
  }

  private float fraction(int of) {
    return (of - min) / (float) (max - min);
  }

  private void frame() {
    if (releasing && Math.abs(position.target - position.value) < 0.02f) {
      releasing = false;
      thumb.hold(false);
      motion.start();
    }
    invalidate();
  }

  /** Moves to a value with the glass thumb, as when the default is restored. */
  public void glideTo(int to) {
    thumb.hold(true);
    releasing = true;
    change(Math.max(min, Math.min(max, to)));
    position.target = fraction(value);
    motion.start();
  }

  private void change(int to) {
    if (to == value) return;
    boolean landed = to == home || to == min || to == max;
    value = to;
    if (landed) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    onChange.accept(to);
    setStateDescription(null);
  }

  /** The track runs to the edges; the thumb's centre stops a quarter thumb outside its ends. */
  private float trackX(float fraction) {
    float inset = ui.dp(10);
    return inset + (getWidth() - 2 * inset) * fraction;
  }

  /** How long the track is, or 0 where the slider has no room for one. */
  private float length() {
    return Math.max(0, trackX(1) - trackX(0));
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        downX = event.getX();
        downFraction = position.target;
        dragging = false;
        releasing = false;
        if (Math.abs(downX - trackX(position.value)) < ui.dp(34)) {
          thumb.hold(true);
          motion.start();
        }
        return true;
      case MotionEvent.ACTION_MOVE:
        if (!dragging && Math.abs(event.getX() - downX) > slop) {
          dragging = true;
          downX = event.getX();
          getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging && length() > 0) {
          thumb.hold(true);
          float at = downFraction + (event.getX() - downX) / length();
          at = Math.max(0, Math.min(1, at));
          // The default value holds the thumb a little, like the neutral value of an iOS slider.
          if (Math.abs(at - fraction(home)) < 0.018f) at = fraction(home);
          position.target = at;
          change(Math.round(min + at * (max - min)));
          motion.start();
        }
        return true;
      case MotionEvent.ACTION_UP:
        if (dragging) settle();
        else {
          tapped = true;
          performClick();
          tapped = false;
        }
        return true;
      case MotionEvent.ACTION_CANCEL:
        settle();
        return true;
      default:
        return super.onTouchEvent(event);
    }
  }

  private void settle() {
    dragging = false;
    position.target = fraction(value);
    releasing = true;
    motion.start();
  }

  /** A tap on the track sends the thumb there. */
  @Override
  public boolean performClick() {
    super.performClick();
    if (!tapped || length() <= 0) return true;
    float at = (downX - trackX(0)) / length();
    glideTo(Math.round(min + Math.max(0, Math.min(1, at)) * (max - min)));
    return true;
  }

  @Override
  public boolean onKeyDown(int code, KeyEvent event) {
    if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT)
      return super.onKeyDown(code, event);
    glideTo(value + (code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1));
    return true;
  }

  @Override
  public CharSequence getAccessibilityClassName() {
    return SeekBar.class.getName();
  }

  @Override
  public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
    super.onInitializeAccessibilityNodeInfo(info);
    info.setRangeInfo(
        new AccessibilityNodeInfo.RangeInfo(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min, max, value));
    info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
    if (value < max) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    if (value > min) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
  }

  @Override
  public boolean performAccessibilityAction(int action, Bundle arguments) {
    if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) glideTo(value + 1);
    else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) glideTo(value - 1);
    else if (action == android.R.id.accessibilityActionSetProgress && arguments != null)
      glideTo(
          Math.round(
              arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)));
    else return super.performAccessibilityAction(action, arguments);
    return true;
  }

  @Override
  protected void onMeasure(int width, int height) {
    setMeasuredDimension(MeasureSpec.getSize(width), ui.dp(48));
  }

  @Override
  protected void onDetachedFromWindow() {
    motion.stop();
    super.onDetachedFromWindow();
  }

  private void track(Canvas canvas) {
    float y = getHeight() / 2f, half = ui.dp(3), start = 0, end = getWidth();
    paint.setColor(ui.fill);
    canvas.drawRoundRect(start, y - half, end, y + half, half, half, paint);
    paint.setColor(ui.accent);
    canvas.drawRoundRect(start, y - half, trackX(position.value), y + half, half, half, paint);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    track(canvas);
    float y = getHeight() / 2f, tick = trackX(fraction(home));
    paint.setColor(ui.chevron);
    canvas.drawCircle(tick, y + ui.dp(17), ui.dp(2), paint);
    float edge = ui.dp(20), x = trackX(position.value);
    thumb.draw(
        canvas,
        Math.max(edge, Math.min(getWidth() - edge, x)),
        y,
        position.velocity / 10,
        this::track);
  }
}
