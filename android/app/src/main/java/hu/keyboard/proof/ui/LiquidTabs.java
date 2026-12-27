// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/**
 * A segmented control whose selection slides under the finger as a glass lens, magnifying the
 * labels it passes over.
 */
@SuppressLint("ViewConstructor")
public final class LiquidTabs extends LinearLayout {
  private final IosUi ui;
  private final IntConsumer onSelect;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final LiquidGlass.Thumb thumb;
  private final LiquidGlass.Spring position;
  private final LiquidGlass.Motion motion;
  private final float slop;
  private int selected;
  private float downX, downPosition;
  private boolean dragging, releasing;

  /**
   * @param spoken what a screen reader says for each label, or null to read the labels
   */
  public LiquidTabs(IosUi ui, String[] names, String[] spoken, int selected, IntConsumer onSelect) {
    super(ui.activity);
    this.ui = ui;
    this.selected = selected;
    this.onSelect = onSelect;
    int face = ui.dark ? 0xff636366 : 0xffffffff;
    thumb = new LiquidGlass.Thumb(ui, 80, 36, 1.22f, 1, face, 0x2e000000, true);
    position = new LiquidGlass.Spring(selected, 0.85f, 420);
    motion = new LiquidGlass.Motion(this::frame, position, thumb.press, thumb.swellX, thumb.swellY);
    slop = ViewConfiguration.get(ui.activity).getScaledTouchSlop();
    setWillNotDraw(false);
    setClipChildren(false);
    int inset = ui.dp(2);
    setPadding(inset, 0, inset, 0);
    for (int i = 0; i < names.length; i++) {
      int index = i;
      TextView label = IosUi.singleLine(ui.text(names[i], 15, ui.ink, ui.medium));
      label.setGravity(Gravity.CENTER);
      label.setPadding(ui.dp(6), 0, ui.dp(6), 0);
      if (spoken != null) {
        label.setContentDescription(spoken[i]);
        label.setTextSize(20);
      }
      label.setFocusable(true);
      label.setOnClickListener(v -> select(index));
      label.setAccessibilityDelegate(
          new AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
              super.onInitializeAccessibilityNodeInfo(host, info);
              info.setClassName(android.widget.RadioButton.class.getName());
              info.setCheckable(true);
              info.setChecked(index == LiquidTabs.this.selected);
            }
          });
      addView(label, new LayoutParams(0, -1, 1));
    }
    mark();
  }

  private void mark() {
    for (int i = 0; i < getChildCount(); i++) {
      TextView label = (TextView) getChildAt(i);
      label.setSelected(i == selected);
      label.setTypeface(i == selected ? ui.semibold : ui.medium);
    }
  }

  private void select(int index) {
    boolean changed = index != selected;
    selected = index;
    position.target = index;
    thumb.hold(true);
    releasing = true;
    motion.start();
    if (!changed) return;
    mark();
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    onSelect.accept(index);
  }

  private void frame() {
    if (releasing && Math.abs(position.target - position.value) < 0.05f) {
      releasing = false;
      thumb.hold(false);
      motion.start();
    }
    invalidate();
  }

  /** The width of one segment. Before the first layout it has none, but nothing may be divided by that. */
  private float slot() {
    return Math.max(1, (getWidth() - 2f * ui.dp(2)) / Math.max(1, getChildCount()));
  }

  private int slotAt(float x) {
    return Math.max(0, Math.min(getChildCount() - 1, (int) ((x - ui.dp(2)) / slot())));
  }

  /** The control tracks the finger itself; its labels only answer to accessibility and keys. */
  @Override
  public boolean onInterceptTouchEvent(MotionEvent event) {
    return true;
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        downX = event.getX();
        downPosition = position.target;
        dragging = false;
        if (slotAt(downX) == selected) {
          releasing = false;
          thumb.hold(true);
          motion.start();
        }
        return true;
      case MotionEvent.ACTION_MOVE:
        if (!dragging && thumb.held() && Math.abs(event.getX() - downX) > slop) {
          dragging = true;
          downX = event.getX();
          getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging) {
          float at = downPosition + (event.getX() - downX) / slot();
          position.target = Math.max(0, Math.min(getChildCount() - 1, at));
          motion.start();
        }
        return true;
      case MotionEvent.ACTION_UP:
        if (dragging) select(Math.round(position.target));
        else performClick();
        dragging = false;
        return true;
      case MotionEvent.ACTION_CANCEL:
        dragging = false;
        select(selected);
        return true;
      default:
        return super.onTouchEvent(event);
    }
  }

  @Override
  public boolean performClick() {
    super.performClick();
    select(slotAt(downX));
    return true;
  }

  @Override
  protected void onDetachedFromWindow() {
    motion.stop();
    super.onDetachedFromWindow();
  }

  private void track(Canvas canvas) {
    float h = getHeight();
    paint.setColor(ui.fill);
    canvas.drawRoundRect(0, 0, getWidth(), h, h / 2, h / 2, paint);
  }

  private float thumbX() {
    return ui.dp(2) + slot() * (position.value + 0.5f);
  }

  @Override
  protected void dispatchDraw(Canvas canvas) {
    if (getWidth() <= 0 || getHeight() <= 0 || getChildCount() == 0) return;
    thumb.width = slot();
    thumb.height = getHeight() - 2 * ui.dp(2);
    float x = thumbX(), y = getHeight() / 2f;
    track(canvas);
    thumb.drawFace(canvas, x, y);
    super.dispatchDraw(canvas);
    thumb.draw(
        canvas,
        x,
        y,
        position.velocity / 30,
        lens -> {
          track(lens);
          super.dispatchDraw(lens);
        });
  }
}
