// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.OverScroller;
import java.util.List;
import java.util.Locale;

/**
 * The emoji grid as one continuous horizontal strip, as on iOS: every category follows the last,
 * columns fill top to bottom, a small title marks each category and stays at the left edge while
 * its emoji pass under it, and a swipe keeps gliding. Emoji are drawn directly; each visible one
 * is still an accessibility node, so screen readers and tests can find and tap it.
 */
final class EmojiStrip extends View {
  interface Listener {
    void pick(EmojiCatalog.Entry entry);

    /** A long press on an emoji with skin-tone variants. */
    void hold(EmojiCatalog.Entry entry);

    /** The section at the left edge changed, by scrolling or by {@link #showSection}. */
    void section(int index);
  }

  record Section(String title, List<EmojiCatalog.Entry> items) {}

  private final Paint emojiPaint = new Paint(Paint.ANTI_ALIAS_FLAG),
      titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG),
      pressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final RectF pressRect = new RectF();
  private final OverScroller scroller;
  private final int touchSlop, minFling, maxFling;
  private final Listener listener;
  private final String language;
  private List<Section> sections = List.of();
  private float[] starts = new float[0];
  private float offset, maxOffset, cellW, cellH, header, pad, downX, lastX;
  private int rows = 4, current = -1, firstVisible = -1;
  // jumping: gliding to a tapped category, whose icon stays lit on the way.
  private boolean dragging, held, jumping;
  private EmojiCatalog.Entry pressed;
  private VelocityTracker velocity;
  private int pendingSection = -1;
  private final Runnable longPress =
      () -> {
        if (pressed != null && !dragging) {
          held = true;
          EmojiCatalog.Entry entry = pressed;
          pressed = null;
          invalidate();
          EmojiStrip.this.listener.hold(entry);
        }
      };

  EmojiStrip(Context context, Typeface emoji, Typeface titles, boolean dark, String language, Listener listener) {
    super(context);
    this.listener = listener;
    this.language = language;
    scroller = new OverScroller(context);
    ViewConfiguration config = ViewConfiguration.get(context);
    touchSlop = config.getScaledTouchSlop();
    minFling = config.getScaledMinimumFlingVelocity();
    maxFling = config.getScaledMaximumFlingVelocity();
    emojiPaint.setTypeface(emoji);
    emojiPaint.setTextAlign(Paint.Align.CENTER);
    titlePaint.setTypeface(titles);
    titlePaint.setColor(dark ? 0xff9d9d9d : 0xff7b7b80);
    titlePaint.setTextSize(dp(11f));
    titlePaint.setLetterSpacing(0.04f);
    pressPaint.setColor(dark ? 0x33ffffff : 0x1f000000);
    header = dp(18);
    pad = dp(12);
    setFocusable(false);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }

  void setSections(List<Section> value) {
    sections = value;
    scroller.forceFinished(true);
    offset = 0;
    current = pendingSection = -1;
    layoutSections();
    invalidate();
    contentChanged();
  }

  /** Jumps (animated when already shown) so the section starts at the left edge. */
  void showSection(int index, boolean animate) {
    if (index < 0 || index >= sections.size()) return;
    if (!laidOut()) {
      pendingSection = index;
      return;
    }
    float target = clamp(starts[index] - pad);
    scroller.forceFinished(true);
    if (animate && Math.abs(target - offset) > 1) {
      int distance = Math.round(target - offset);
      int duration = (int) Math.min(520, 260 + Math.abs(distance) / (getWidth() / 120f));
      scroller.startScroll(Math.round(offset), 0, distance, 0, duration);
      jumping = true;
      postInvalidateOnAnimation();
    } else {
      offset = target;
      invalidate();
    }
    // The tapped category lights up at once, even if a later, shorter one ends the strip.
    setCurrent(index);
  }

  /** Whether every section has its place. Before the first layout, or in a view without any height, none has. */
  private boolean laidOut() {
    return starts.length == sections.size() && cellW > 0 && cellH > 0;
  }

  private void layoutSections() {
    starts = new float[0];
    if (getWidth() == 0 || getHeight() == 0) return;
    float grid = Math.max(1, getHeight() - header);
    // Four rows match the iOS emoji keyboard in portrait; short landscape panels use three.
    rows = grid < dp(145) ? 3 : 4;
    cellH = grid / rows;
    // Square-ish cells (~7.35 columns visible across width, leaving a peek of the next column).
    cellW = Math.min(cellH * 1.04f, getWidth() / 7.35f);
    // Smaller glyphs with generous spacing inside each cell, as on iOS.
    emojiPaint.setTextSize(Math.min(cellW, cellH) * 0.54f);
    starts = new float[sections.size()];
    float x = pad;
    for (int i = 0; i < sections.size(); i++) {
      starts[i] = x;
      int columns = (sections.get(i).items().size() + rows - 1) / rows;
      x += Math.max(columns * cellW, titleWidth(i) + pad) + pad * 1.3f;
    }
    maxOffset = Math.max(0, x - pad * 0.3f - getWidth());
    offset = clamp(offset);
  }

  private float titleWidth(int i) {
    String title = sections.get(i).title();
    return title.isEmpty() ? 0 : titlePaint.measureText(title.toUpperCase(Locale.getDefault()));
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    super.onSizeChanged(w, h, oldW, oldH);
    layoutSections();
    if (pendingSection >= 0) {
      int section = pendingSection;
      pendingSection = -1;
      showSection(section, false);
    }
  }

  private float clamp(float value) {
    return Math.max(0, Math.min(maxOffset, value));
  }

  @Override
  public void computeScroll() {
    if (scroller.computeScrollOffset()) {
      offset = clamp(scroller.getCurrX());
      boolean done = scroller.isFinished() || (!jumping && (offset <= 0 || offset >= maxOffset));
      if (done) scroller.forceFinished(true);
      postInvalidateOnAnimation();
      scrolled(jumping);
      if (done) jumping = false;
    }
  }

  /** Notes which section is at the left edge; a jump to a tapped category keeps its own choice. */
  private void scrolled(boolean keepSection) {
    if (!keepSection) {
      int at = 0;
      for (int i = 0; i < starts.length; i++) if (starts[i] - pad <= offset + cellW * 0.5f) at = i;
      if (offset >= maxOffset - 1 && current > at) at = current;
      setCurrent(at);
    }
    int first = (int) (offset / Math.max(1, cellW));
    if (first != firstVisible) {
      firstVisible = first;
      contentChanged();
    }
  }

  /** How far the strip has scrolled, to come back to with {@link #goTo}. */
  float place() {
    return offset;
  }

  void goTo(float place) {
    if (!laidOut()) return;
    scroller.forceFinished(true);
    jumping = false;
    offset = clamp(place);
    scrolled(false);
    invalidate();
  }

  private void setCurrent(int index) {
    if (index == current) return;
    current = index;
    listener.section(index);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (sections.isEmpty() || !laidOut()) return;
    Paint.FontMetrics m = emojiPaint.getFontMetrics();
    float baseline = -(m.ascent + m.descent) / 2;
    for (int s = 0; s < sections.size(); s++) {
      List<EmojiCatalog.Entry> items = sections.get(s).items();
      float start = starts[s] - offset;
      float end = start + ((items.size() + rows - 1) / rows) * cellW;
      if (end < 0 || start > getWidth()) continue;
      String title = sections.get(s).title().toUpperCase(Locale.getDefault());
      if (!title.isEmpty()) {
        // The title stays at the left edge while its section scrolls under it.
        float tx = Math.max(start, pad);
        tx = Math.min(tx, Math.max(start, end - titlePaint.measureText(title)));
        canvas.drawText(title, tx + dp(2), header - dp(6), titlePaint);
      }
      int firstColumn = Math.max(0, (int) ((-start) / cellW));
      for (int i = firstColumn * rows; i < items.size(); i++) {
        float x = start + (i / rows) * cellW;
        if (x > getWidth()) break;
        float y = header + (i % rows) * cellH;
        EmojiCatalog.Entry entry = items.get(i);
        if (entry == pressed) {
          float inset = dp(2);
          pressRect.set(x + inset, y + inset, x + cellW - inset, y + cellH - inset);
          canvas.drawRoundRect(pressRect, dp(8), dp(8), pressPaint);
        }
        canvas.drawText(entry.emoji, x + cellW / 2, y + cellH / 2 + baseline, emojiPaint);
      }
    }
  }

  /** The emoji under a point, or null. */
  private EmojiCatalog.Entry at(float px, float py) {
    if (py < header || !laidOut()) return null;
    int row = (int) ((py - header) / cellH);
    if (row < 0 || row >= rows) return null;
    float x = px + offset;
    for (int s = 0; s < sections.size(); s++) {
      List<EmojiCatalog.Entry> items = sections.get(s).items();
      float local = x - starts[s];
      if (local < 0) continue;
      int column = (int) (local / cellW), index = column * rows + row;
      if (column < (items.size() + rows - 1) / rows) return index < items.size() ? items.get(index) : null;
    }
    return null;
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    if (velocity == null) velocity = VelocityTracker.obtain();
    velocity.addMovement(event);
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        boolean wasGliding = !scroller.isFinished();
        scroller.forceFinished(true);
        jumping = false;
        downX = lastX = event.getX();
        dragging = false;
        held = false;
        // A touch that stops a glide only stops it, as on iOS.
        pressed = wasGliding ? null : at(event.getX(), event.getY());
        if (pressed != null) {
          postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
          invalidate();
        }
        return true;
      case MotionEvent.ACTION_MOVE:
        float x = event.getX();
        if (!dragging && Math.abs(x - downX) > touchSlop) {
          dragging = true;
          removeCallbacks(longPress);
          pressed = null;
          lastX = x;
          if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging) {
          offset = clamp(offset - (x - lastX));
          lastX = x;
          scrolled(false);
          invalidate();
        }
        return true;
      case MotionEvent.ACTION_UP:
        removeCallbacks(longPress);
        if (dragging) {
          velocity.computeCurrentVelocity(1000, maxFling);
          float vx = velocity.getXVelocity();
          if (Math.abs(vx) > minFling) {
            scroller.fling(Math.round(offset), 0, Math.round(-vx), 0, 0, Math.round(maxOffset), 0, 0);
            postInvalidateOnAnimation();
          }
        } else if (pressed != null && !held) {
          EmojiCatalog.Entry entry = pressed;
          pressed = null;
          invalidate();
          listener.pick(entry);
        }
        dragging = false;
        pressed = null;
        invalidate();
        recycle();
        return true;
      case MotionEvent.ACTION_CANCEL:
        removeCallbacks(longPress);
        dragging = false;
        pressed = null;
        invalidate();
        recycle();
        return true;
      default:
        return true;
    }
  }

  private void recycle() {
    if (velocity != null) {
      velocity.recycle();
      velocity = null;
    }
  }

  @Override
  protected void onDetachedFromWindow() {
    removeCallbacks(longPress);
    scroller.forceFinished(true);
    recycle();
    super.onDetachedFromWindow();
  }

  private float dp(float value) {
    return value * getResources().getDisplayMetrics().density;
  }

  // ---- Accessibility: each visible emoji is a virtual, clickable node ----

  private void contentChanged() {
    AccessibilityManager manager = getContext().getSystemService(AccessibilityManager.class);
    if (manager == null || !manager.isEnabled() || getParent() == null) return;
    AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    event.setContentChangeTypes(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
    event.setSource(this);
    getParent().requestSendAccessibilityEvent(this, event);
  }

  /** Virtual ids: the section in the high bits, the emoji's index in the low ones. */
  private static int id(int section, int index) {
    return (section << 16) | index;
  }

  /** The emoji's rectangle in this view, or null when it is not on screen. */
  private RectF bounds(int section, int index) {
    if (!laidOut() || section >= sections.size() || index >= sections.get(section).items().size()) return null;
    float x = starts[section] - offset + (index / rows) * cellW, y = header + (index % rows) * cellH;
    if (x + cellW <= 0 || x >= getWidth()) return null;
    return new RectF(x, y, x + cellW, y + cellH);
  }

  private final AccessibilityNodeProvider provider =
      new AccessibilityNodeProvider() {
        @Override
        public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualId) {
          int[] screen = new int[2];
          getLocationOnScreen(screen);
          if (virtualId == View.NO_ID) {
            AccessibilityNodeInfo host = AccessibilityNodeInfo.obtain(EmojiStrip.this);
            onInitializeAccessibilityNodeInfo(host);
            host.setClassName("android.widget.HorizontalScrollView");
            host.setScrollable(true);
            if (offset > 0) host.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            if (offset < maxOffset) host.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            for (int s = 0; laidOut() && s < sections.size(); s++)
              for (int i = 0; i < sections.get(s).items().size(); i++) {
                RectF r = bounds(s, i);
                if (r != null) host.addChild(EmojiStrip.this, id(s, i));
                else if (starts[s] - offset + (i / rows) * cellW > getWidth()) break;
              }
            return host;
          }
          int s = virtualId >>> 16, i = virtualId & 0xffff;
          RectF r = bounds(s, i);
          if (r == null) return null;
          EmojiCatalog.Entry entry = sections.get(s).items().get(i);
          AccessibilityNodeInfo node = AccessibilityNodeInfo.obtain(EmojiStrip.this, virtualId);
          node.setParent(EmojiStrip.this);
          node.setPackageName(getContext().getPackageName());
          node.setClassName("android.widget.Button");
          node.setText(entry.emoji);
          node.setContentDescription(entry.emoji + " " + entry.keywords(language));
          Rect local = new Rect(Math.round(r.left), Math.round(r.top), Math.round(r.right), Math.round(r.bottom));
          local.intersect(0, 0, getWidth(), getHeight());
          node.setBoundsInParent(local);
          Rect onScreen = new Rect(local);
          onScreen.offset(screen[0], screen[1]);
          node.setBoundsInScreen(onScreen);
          node.setVisibleToUser(true);
          node.setEnabled(true);
          node.setClickable(true);
          node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
          return node;
        }

        @Override
        public boolean performAction(int virtualId, int action, Bundle arguments) {
          if (virtualId == View.NO_ID) {
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
              float page = getWidth() - cellW;
              offset = clamp(offset + (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? page : -page));
              scrolled(false);
              invalidate();
              return true;
            }
            return performAccessibilityAction(action, arguments);
          }
          int s = virtualId >>> 16, i = virtualId & 0xffff;
          if (action != AccessibilityNodeInfo.ACTION_CLICK || bounds(s, i) == null) return false;
          listener.pick(sections.get(s).items().get(i));
          return true;
        }
      };

  @Override
  public AccessibilityNodeProvider getAccessibilityNodeProvider() {
    return provider;
  }

}
