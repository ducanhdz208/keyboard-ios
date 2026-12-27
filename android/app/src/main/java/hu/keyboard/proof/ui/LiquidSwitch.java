// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.CompoundButton;
import android.widget.Switch;

/** The iOS 26 switch: its capsule thumb turns into a glass lens while tapped or dragged. */
@SuppressLint("ViewConstructor")
final class LiquidSwitch extends CompoundButton {
  private static final float TRACK_WIDTH = 64, TRACK_HEIGHT = 28, TRAVEL = 20;
  /** Room around the track for the swollen thumb, which also makes a 48 dp touch target. */
  static final float MARGIN = 12;

  private final IosUi ui;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final LiquidGlass.Thumb thumb;
  private final LiquidGlass.Spring position = new LiquidGlass.Spring(0, 1, 450);
  private final LiquidGlass.Motion motion;
  private final float slop;
  private float downX, downPosition;
  private boolean dragging, releasing;

  LiquidSwitch(IosUi ui) {
    super(ui.activity);
    this.ui = ui;
    thumb = new LiquidGlass.Thumb(ui, 40, 24, 1.5f, 0.75f, 0xffffffff, 0x14000000, false);
    motion = new LiquidGlass.Motion(this::frame, position, thumb.press, thumb.swellX, thumb.swellY);
    slop = ViewConfiguration.get(ui.activity).getScaledTouchSlop() / 2f;
    setButtonDrawable(null);
    setBackground(null);
    setClickable(true);
    setFocusable(true);
  }

  private void frame() {
    // The glass holds until the thumb arrives, then settles into the white capsule.
    if (releasing && Math.abs(position.target - position.value) < 0.04f) {
      releasing = false;
      thumb.hold(false);
      motion.start();
    }
    invalidate();
  }

  @Override
  public void setChecked(boolean checked) {
    boolean changed = checked != isChecked();
    super.setChecked(checked);
    if (position == null) return; // Called by the super constructor.
    position.target = checked ? 1 : 0;
    if (!isLaidOut()) position.snap(position.target);
    else if (changed || dragging) {
      thumb.hold(true);
      releasing = true;
      motion.start();
    }
    invalidate();
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    if (!isEnabled()) return false;
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        downX = event.getX();
        downPosition = position.target;
        dragging = false;
        releasing = false;
        thumb.hold(true);
        motion.start();
        return true;
      case MotionEvent.ACTION_MOVE:
        float moved = event.getX() - downX;
        if (!dragging && Math.abs(moved) > slop) {
          dragging = true;
          getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging) {
          position.target = Math.max(0, Math.min(1, downPosition + moved / ui.dp(TRAVEL)));
          motion.start();
        }
        return true;
      case MotionEvent.ACTION_UP:
        if (!dragging) performClick();
        else if (position.target >= 0.5f != isChecked()) toggleWithFeedback();
        else settle();
        dragging = false;
        return true;
      case MotionEvent.ACTION_CANCEL:
        dragging = false;
        settle();
        return true;
      default:
        return super.onTouchEvent(event);
    }
  }

  private void settle() {
    position.target = isChecked() ? 1 : 0;
    releasing = true;
    motion.start();
  }

  private void toggleWithFeedback() {
    feedback(!isChecked());
    toggle();
  }

  @Override
  public boolean performClick() {
    feedback(!isChecked());
    return super.performClick();
  }

  private void feedback(boolean on) {
    performHapticFeedback(
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            ? HapticFeedbackConstants.CLOCK_TICK
            : on ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF);
  }

  @Override
  protected void onMeasure(int width, int height) {
    setMeasuredDimension(ui.dp(TRACK_WIDTH + 2 * MARGIN), ui.dp(48));
  }

  @Override
  public CharSequence getAccessibilityClassName() {
    return Switch.class.getName();
  }

  @Override
  protected void onDetachedFromWindow() {
    motion.stop();
    super.onDetachedFromWindow();
  }

  private void track(Canvas canvas) {
    float h = ui.dp(TRACK_HEIGHT), left = ui.dp(MARGIN), top = (getHeight() - h) / 2;
    float on = Math.max(0, Math.min(1, position.value));
    paint.setColor(IosUi.blend(ui.fill, ui.green, on));
    canvas.drawRoundRect(left, top, getWidth() - left, top + h, h / 2, h / 2, paint);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    track(canvas);
    float x = ui.dp(MARGIN + 2 + 20) + ui.dp(TRAVEL) * position.value;
    thumb.draw(canvas, x, getHeight() / 2f, position.velocity / 50, this::track);
  }
}
