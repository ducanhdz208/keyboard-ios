// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/**
 * The clipboard sheet shown in place of the keys, styled like an iOS modal inset-grouped sheet:
 * top grabber, centered title with circular dismiss button, elevated grouped cards with inset
 * hairlines, soft pin badges, swipe-left trash action and translucent bottom pill controls.
 */
final class ClipboardPanel extends LinearLayout {
  interface Actions {
    void paste(String text);

    /** The list changed and should be saved. */
    void changed();

    /** Back to the letters. */
    void letters();

    /** Delete one character/grapheme in the active editor. */
    default void delete() {}
  }

  private static final PathInterpolator EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

  private final ClipboardHistory history;
  private final Actions actions;
  private final boolean dark, glass, blurred;
  private final Typeface regular, body, medium, semibold;
  private final int label, secondary, card, rowFill, rowPressed, separator, red, blue, pinBadge,
      pillFill, pillDown, pillStroke, closeBg, closeInk;
  private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final List<LinearLayout> cards = new ArrayList<>();
  private final ScrollView scroll;
  private final LinearLayout list;
  private final LinearLayout bottom;
  private final View abc, delete;
  private final View headerRule;
  private SwipeRow openRow;

  ClipboardPanel(
      Context context, boolean dark, boolean glass, ClipboardHistory history, Actions actions) {
    this(context, dark, glass, glass, history, actions);
  }

  ClipboardPanel(
      Context context,
      boolean dark,
      boolean glass,
      boolean blurred,
      ClipboardHistory history,
      Actions actions) {
    super(context);
    this.dark = dark;
    this.blurred = blurred;
    // Liquid Glass clears the sheet and cuts cards and pills through the board tint, as on iOS.
    this.glass = glass && blurred;
    this.history = history;
    this.actions = actions;
    regular = font(context, 400);
    body = font(context, 450);
    medium = font(context, 520);
    semibold = font(context, 600);
    label = dark ? 0xfff4f4f4 : 0xff1c1c1e;
    secondary = dark ? 0xff9f9f9f : 0xff6d6d72;
    card =
        this.glass
            ? KeyboardProofView.glassFill(dark)
            : dark
                ? (blurred ? 0xe0404040 : 0xff404040)
                : (blurred ? 0xf0ffffff : Color.WHITE);
    // Translucent cards (Liquid Glass or frosted Standard) let the card show through instead of
    // stacking a second row fill.
    rowFill = (this.glass || blurred) ? Color.TRANSPARENT : card;
    rowPressed =
        this.glass
            ? (dark ? 0x2effffff : 0x14000000)
            : blurred
                ? (dark ? 0x22ffffff : 0x14000000)
                : (dark ? 0xff545454 : 0xffe5e5ea);
    separator = dark ? 0x28ffffff : 0x18000000;
    red = dark ? 0xffff453a : 0xffff3b30;
    blue = dark ? 0xff0a84ff : 0xff007aff;
    pinBadge = dark ? 0x2e0a84ff : 0x1a007aff;
    pillFill = this.glass ? KeyboardProofView.glassFill(dark) : dark ? 0xe04f4f4f : 0xdcffffff;
    pillDown = dark ? 0xe8656565 : 0xe6d9d9dc;
    pillStroke = dark ? 0x1affffff : 0x10000000;
    closeBg = dark ? 0x2c808080 : 0x12000000;
    closeInk = dark ? 0xffd9d9d9 : 0xff636366;
    setOrientation(VERTICAL);
    setWillNotDraw(false);

    // Subtle iOS sheet grabber pill at the top center.
    View grabber = new View(context);
    grabber.setBackground(pill(dark ? 0x3dffffff : 0x24000000, 0, 3));
    LayoutParams grabLp = new LayoutParams(dp(36), dp(4.5f));
    grabLp.gravity = Gravity.CENTER_HORIZONTAL;
    grabLp.topMargin = dp(8);
    addView(grabber, grabLp);

    // Navigation header: balanced centered title + iOS circular dismiss button on the right.
    LinearLayout header = new LinearLayout(context);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setPadding(dp(14), dp(2), dp(14), dp(2));
    header.addView(new View(context), new LayoutParams(dp(36), 1));
    TextView title = text(context.getString(R.string.clipboard_title), 16.5f, label, semibold);
    title.setLetterSpacing(-0.02f);
    title.setGravity(Gravity.CENTER);
    title.setAccessibilityHeading(true);
    header.addView(title, new LayoutParams(0, -2, 1));
    CloseButton close = new CloseButton(context, closeBg, closeInk);
    close.setContentDescription(context.getString(R.string.cancel));
    close.setOnClickListener(v -> actions.letters());
    header.addView(close, new LayoutParams(dp(36), dp(36)));
    addView(header, new LayoutParams(-1, dp(42)));

    // Scroll-edge hairline that fades in only when content scrolls underneath the header.
    headerRule = new View(context);
    headerRule.setBackgroundColor(separator);
    headerRule.setAlpha(0f);
    addView(headerRule, new LayoutParams(-1, hairline()));

    scroll = new ScrollView(context);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setOverScrollMode(this.glass ? OVER_SCROLL_NEVER : OVER_SCROLL_IF_CONTENT_SCROLLS);
    scroll.setOnScrollChangeListener(
        (v, x, y, oldX, oldY) -> {
          closeOpenRow();
          headerRule.setAlpha(Math.min(1f, y / (float) dp(12)));
          if (this.glass) invalidate();
        });
    list = new LinearLayout(context);
    list.setOrientation(VERTICAL);
    list.setPadding(dp(16), dp(4), dp(16), dp(10));
    list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (this.glass) invalidate();
    });
    scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
    addView(scroll, new LayoutParams(-1, 0, 1));

    // Symmetrical iOS bottom toolbar: translucent ABC pill, quiet hint, translucent delete pill.
    bottom = new LinearLayout(context);
    bottom.setGravity(Gravity.CENTER_VERTICAL);
    bottom.setPadding(dp(14), dp(4), dp(14), dp(12));

    TextView abcView = text("ABC", 14.5f, label, medium);
    abcView.setGravity(Gravity.CENTER);
    abcView.setPadding(dp(14), 0, dp(14), 0);
    abcView.setMinimumWidth(dp(56));
    abcView.setBackground(
        this.glass ? glassPillTracker() : pillSelector(pillFill, pillDown, pillStroke, 17));
    abcView.setOnClickListener(v -> actions.letters());
    abc = abcView;
    bottom.addView(abcView, new LayoutParams(-2, dp(34)));

    TextView hint = text(context.getString(R.string.clipboard_hint), 11.5f, secondary, regular);
    hint.setGravity(Gravity.CENTER);
    hint.setSingleLine();
    hint.setEllipsize(TextUtils.TruncateAt.END);
    hint.setPadding(dp(8), 0, dp(8), 0);
    bottom.addView(hint, new LayoutParams(0, -2, 1));

    EmojiPanel.CategoryIcon deleteView =
        new EmojiPanel.CategoryIcon(context, "delete", label, 19.5f, 0);
    deleteView.setContentDescription(context.getString(R.string.delete));
    deleteView.setBackground(
        this.glass ? glassPillTracker() : pillSelector(pillFill, pillDown, pillStroke, 17));
    deleteView.setOnClickListener(v -> actions.delete());
    delete = deleteView;
    bottom.addView(deleteView, new LayoutParams(dp(48), dp(34)));

    addView(bottom, new LayoutParams(-1, dp(56)));
    render();
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (getWidth() == 0) return;
    float scale = getWidth() / 1179f;
    canvas.save();
    canvas.scale(scale, scale);
    int tint = KeyboardProofView.boardTint(dark, glass, blurred);
    KeyboardProofView.drawSurface(canvas, 0, getHeight() / scale, tint, dark, false, 1f);
    canvas.restore();
    if (!glass) return;
    glassPaint.setXfermode(KeyboardProofView.REPLACE);
    if (scroll.getWidth() > 0 && scroll.getHeight() > 0 && !cards.isEmpty()) {
      canvas.save();
      canvas.clipRect(scroll.getLeft(), scroll.getTop(), scroll.getRight(), scroll.getBottom());
      float r = dp(16);
      float baseX = scroll.getLeft() + list.getLeft() - scroll.getScrollX();
      float baseY = scroll.getTop() + list.getTop() - scroll.getScrollY();
      glassPaint.setColor(KeyboardProofView.glassFill(dark));
      for (int i = 0; i < cards.size(); i++) {
        LinearLayout group = cards.get(i);
        if (group.getWidth() <= 0 || group.getHeight() <= 0 || group.getParent() != list) continue;
        float left = baseX + group.getLeft() + group.getTranslationX();
        float top = baseY + group.getTop() + group.getTranslationY();
        canvas.drawRoundRect(
            left, top, left + group.getWidth(), top + group.getHeight(), r, r, glassPaint);
      }
      canvas.restore();
    }
    drawGlassPill(canvas, abc);
    drawGlassPill(canvas, delete);
    glassPaint.setXfermode(null);
  }

  private void drawGlassPill(Canvas canvas, View pill) {
    if (pill.getWidth() <= 0 || pill.getHeight() <= 0) return;
    float left = bottom.getLeft() + pill.getLeft();
    float top = bottom.getTop() + pill.getTop();
    float r = dp(17);
    glassPaint.setColor(
        pill.isPressed()
            ? KeyboardProofView.glassFillDown(dark)
            : KeyboardProofView.glassFill(dark));
    canvas.drawRoundRect(
        left, top, left + pill.getWidth(), top + pill.getHeight(), r, r, glassPaint);
  }

  private Drawable glassPillTracker() {
    return new Drawable() {
      @Override
      public void draw(Canvas canvas) {}

      @Override
      public void setAlpha(int alpha) {}

      @Override
      public void setColorFilter(ColorFilter colorFilter) {}

      @Override
      @SuppressWarnings("deprecation")
      public int getOpacity() {
        return PixelFormat.TRANSPARENT;
      }

      @Override
      public boolean isStateful() {
        return true;
      }

      @Override
      protected boolean onStateChange(int[] state) {
        ClipboardPanel.this.invalidate();
        return true;
      }
    };
  }

  private void render() {
    list.removeAllViews();
    cards.clear();
    openRow = null;
    List<ClipboardHistory.Item> items = history.items();
    if (items.isEmpty()) {
      list.setGravity(Gravity.CENTER);
      list.addView(emptyState(), new LayoutParams(-1, -2));
      if (glass) invalidate();
      return;
    }
    list.setGravity(Gravity.TOP);
    int pinned = history.pinnedCount();
    if (pinned > 0) {
      header(R.string.clipboard_pinned, true);
      list.addView(card(items.subList(0, pinned)), new LayoutParams(-1, -2));
    }
    if (items.size() > pinned) {
      if (pinned > 0) header(R.string.clipboard_recent, false);
      list.addView(card(items.subList(pinned, items.size())), new LayoutParams(-1, -2));
    }
    if (glass) invalidate();
  }

  private View emptyState() {
    LinearLayout box = new LinearLayout(getContext());
    box.setOrientation(VERTICAL);
    box.setGravity(Gravity.CENTER_HORIZONTAL);
    box.setPadding(dp(24), 0, dp(24), dp(14));
    FrameLayout badge = new FrameLayout(getContext());
    badge.setBackground(circle(dark ? 0x16ffffff : 0x0c000000));
    FrameLayout.LayoutParams glyphLp = new FrameLayout.LayoutParams(dp(26), dp(30), Gravity.CENTER);
    badge.addView(new ClipboardGlyph(getContext(), secondary), glyphLp);
    box.addView(badge, new LayoutParams(dp(58), dp(58)));
    TextView title = text(getContext().getString(R.string.clipboard_empty_title), 16.5f, label, semibold);
    title.setLetterSpacing(-0.02f);
    title.setGravity(Gravity.CENTER);
    title.setPadding(0, dp(12), 0, dp(4));
    box.addView(title);
    TextView bodyView = text(getContext().getString(R.string.clipboard_empty), 13.5f, secondary, regular);
    bodyView.setGravity(Gravity.CENTER);
    bodyView.setLineSpacing(dp(2), 1);
    box.addView(bodyView);
    return box;
  }

  private void header(int name, boolean first) {
    TextView header =
        text(
            getContext().getString(name).toUpperCase(getResources().getConfiguration().getLocales().get(0)),
            12f,
            secondary,
            medium);
    header.setLetterSpacing(0.04f);
    header.setPadding(dp(16), dp(first ? 4 : 16), dp(16), dp(6));
    header.setAccessibilityHeading(true);
    list.addView(header);
  }

  private LinearLayout card(List<ClipboardHistory.Item> items) {
    LinearLayout group = new LinearLayout(getContext());
    group.setOrientation(VERTICAL);
    group.setBackground(shape(glass ? Color.TRANSPARENT : card, 16));
    group.setClipToOutline(true);
    // No shadow under translucent cards: it would show through their fill.
    if (!dark && !glass && !blurred) {
      group.setElevation(dp(1));
      group.setOutlineAmbientShadowColor(0x10000000);
      group.setOutlineSpotShadowColor(0x16000000);
    }
    group.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (glass) invalidate();
    });
    for (int i = 0; i < items.size(); i++) {
      if (i > 0) group.addView(divider());
      group.addView(new SwipeRow(getContext(), items.get(i), group), new LayoutParams(-1, -2));
    }
    cards.add(group);
    return group;
  }

  private View divider() {
    View line = new View(getContext());
    line.setBackgroundColor(separator);
    LayoutParams params = new LayoutParams(-1, hairline());
    params.setMarginStart(dp(16));
    line.setLayoutParams(params);
    return line;
  }

  private void closeOpenRow() {
    if (openRow != null) openRow.close();
  }

  private String when(long time) {
    long now = System.currentTimeMillis();
    if (now - time < DateUtils.MINUTE_IN_MILLIS) return getContext().getString(R.string.clipboard_now);
    if (now - time < DateUtils.DAY_IN_MILLIS)
      return DateUtils.getRelativeTimeSpanString(
              time, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
          .toString();
    return DateUtils.formatDateTime(
        getContext(),
        time,
        DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_MONTH);
  }

  /** One item; its content slides left over a red iOS trash action. */
  private final class SwipeRow extends FrameLayout {
    private final ClipboardHistory.Item item;
    private final LinearLayout group;
    private final LinearLayout content;
    private final FrameLayout deleteAction;
    private final int action = dp(78);
    private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    private float downX, downY, base;
    private boolean dragging, passedThreshold, removing;
    private ValueAnimator collapseAnimator;

    SwipeRow(Context context, ClipboardHistory.Item item, LinearLayout group) {
      super(context);
      this.item = item;
      this.group = group;
      deleteAction = new FrameLayout(context);
      // Hidden until a swipe, so its red never shows at the card's rounded corners.
      deleteAction.setVisibility(INVISIBLE);
      deleteAction.setBackgroundColor(red);
      deleteAction.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
      TrashGlyph trash = new TrashGlyph(context, Color.WHITE);
      FrameLayout.LayoutParams trashLp =
          new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL | Gravity.END);
      trashLp.setMarginEnd(dp(28));
      deleteAction.addView(trash, trashLp);
      deleteAction.setOnClickListener(v -> remove());
      addView(deleteAction, new LayoutParams(-1, -1));

      content = new LinearLayout(context);
      content.setGravity(Gravity.CENTER_VERTICAL);
      content.setMinimumHeight(dp(56));
      content.setPadding(dp(16), dp(11), dp(14), dp(11));
      StateListDrawable background = new StateListDrawable();
      background.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(rowPressed));
      background.addState(new int[0], new ColorDrawable(rowFill));
      background.setExitFadeDuration(220);
      content.setBackground(background);

      LinearLayout column = new LinearLayout(context);
      column.setOrientation(VERTICAL);
      TextView value = text(item.text().strip(), 15f, label, body);
      value.setLetterSpacing(-0.015f);
      value.setMaxLines(2);
      value.setEllipsize(TextUtils.TruncateAt.END);
      value.setLineSpacing(dp(2.5f), 1);
      column.addView(value);
      TextView time = text(when(item.time()), 12f, secondary, regular);
      time.setPadding(0, dp(3), 0, 0);
      column.addView(time);
      content.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
      if (item.pinned()) {
        FrameLayout badge = new FrameLayout(context);
        badge.setBackground(circle(pinBadge));
        badge.addView(
            new PinGlyph(context, blue),
            new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
        LinearLayout.LayoutParams pin = new LinearLayout.LayoutParams(dp(28), dp(28));
        pin.setMarginStart(dp(12));
        content.addView(badge, pin);
      }
      content.setContentDescription(item.text());
      content.setOnClickListener(
          v -> {
            if (removing) return;
            if (openRow != null) {
              closeOpenRow();
              return;
            }
            actions.paste(item.text());
          });
      content.setOnLongClickListener(
          v -> {
            if (removing) return true;
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            togglePin();
            return true;
          });
      content.setAccessibilityDelegate(
          new AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
              super.onInitializeAccessibilityNodeInfo(host, info);
              info.addAction(
                  new AccessibilityNodeInfo.AccessibilityAction(
                      AccessibilityNodeInfo.ACTION_LONG_CLICK,
                      context.getString(item.pinned() ? R.string.clipboard_unpin : R.string.clipboard_pin)));
              info.addAction(
                  new AccessibilityNodeInfo.AccessibilityAction(R.id.clipboard_delete, context.getString(R.string.delete)));
            }

            @Override
            public boolean performAccessibilityAction(View host, int id, android.os.Bundle args) {
              if (id == R.id.clipboard_delete) {
                remove();
                return true;
              }
              return super.performAccessibilityAction(host, id, args);
            }
          });
      addView(content, new LayoutParams(-1, -2));
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
      if (removing) return false;
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN -> {
          downX = event.getX();
          downY = event.getY();
          base = content.getTranslationX();
          dragging = false;
          passedThreshold = false;
          content.animate().cancel();
        }
        case MotionEvent.ACTION_MOVE -> {
          float dx = event.getX() - downX, dy = event.getY() - downY;
          if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f) {
            dragging = true;
            downX = event.getX();
            revealAction();
            deleteAction.setVisibility(VISIBLE);
            getParent().requestDisallowInterceptTouchEvent(true);
            if (openRow != null && openRow != this) closeOpenRow();
          }
        }
        default -> {}
      }
      return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
      if (removing) return false;
      if (!dragging) return super.onTouchEvent(event);
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_MOVE -> {
          float tx = Math.min(0, base + event.getX() - downX);
          content.setTranslationX(tx);
          revealAction();
          boolean past = tx < -getWidth() * 0.55f;
          if (past != passedThreshold) {
            passedThreshold = past;
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
          }
        }
        case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          dragging = false;
          float x = content.getTranslationX();
          if (x < -getWidth() * 0.55f) remove();
          else if (x < -action / 2f) open();
          else close();
        }
        default -> {}
      }
      return true;
    }

    /**
     * The red action shows only where the row has slid away, so it never tints a translucent row
     * and never peeks out at the card's rounded corners.
     */
    private void revealAction() {
      int w = getWidth(), left = Math.max(0, Math.min(w, Math.round(w + content.getTranslationX())));
      deleteAction.setClipBounds(new android.graphics.Rect(left, 0, w, getHeight()));
    }

    private void open() {
      content.animate().translationX(-action).setDuration(240).setInterpolator(EASE)
          .setUpdateListener(a -> revealAction()).start();
      openRow = this;
    }

    void close() {
      content.animate().translationX(0).setDuration(240).setInterpolator(EASE)
          .setUpdateListener(a -> revealAction())
          .withEndAction(() -> deleteAction.setVisibility(INVISIBLE)).start();
      if (openRow == this) openRow = null;
    }

    private void togglePin() {
      history.togglePin(item.text());
      actions.changed();
      render();
    }

    @Override
    protected void onDetachedFromWindow() {
      if (collapseAnimator != null) {
        // The card is being detached too; finishing here would remove views from it mid-traversal.
        collapseAnimator.removeAllListeners();
        collapseAnimator.cancel();
      }
      super.onDetachedFromWindow();
    }

    private void remove() {
      if (removing) return;
      removing = true;
      if (openRow == this) openRow = null;
      content.animate().cancel();
      history.remove(item.text());
      actions.changed();
      int index = group.indexOfChild(this);
      if (index < 0) return;
      View divider =
          index > 0
              ? group.getChildAt(index - 1)
              : (group.getChildCount() > 1 ? group.getChildAt(1) : null);
      int startHeight = getHeight();
      if (startHeight <= 0) {
        finishRemove(divider);
        return;
      }
      ViewGroup.LayoutParams lp = getLayoutParams();
      lp.height = startHeight;
      setLayoutParams(lp);
      collapseAnimator = ValueAnimator.ofFloat(1f, 0f);
      collapseAnimator.setDuration(260);
      collapseAnimator.setInterpolator(EASE);
      collapseAnimator.addUpdateListener(
          anim -> {
            float t = (float) anim.getAnimatedValue();
            lp.height = Math.max(0, Math.round(startHeight * t));
            setLayoutParams(lp);
            setAlpha(Math.max(0f, (t - 0.15f) / 0.85f));
            if (divider != null) divider.setAlpha(t);
            if (deleteAction.getVisibility() == VISIBLE) revealAction();
            if (glass) ClipboardPanel.this.invalidate();
          });
      collapseAnimator.addListener(
          new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
              finishRemove(divider);
            }
          });
      collapseAnimator.start();
    }

    private void finishRemove(View divider) {
      if (group.indexOfChild(this) >= 0) group.removeView(this);
      if (divider != null && group.indexOfChild(divider) >= 0) group.removeView(divider);
      if (glass) ClipboardPanel.this.invalidate();
      // Post on the panel: this row has just left the window, so its own post() would never run and
      // the empty state or a stale section header would wait for the next time the list opens.
      if (group.getChildCount() == 0) ClipboardPanel.this.post(ClipboardPanel.this::render);
    }
  }

  /** Circular translucent close button (×) styled like an iOS sheet dismiss control. */
  private static final class CloseButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int bg, ink;

    CloseButton(Context context, int bg, int ink) {
      super(context);
      this.bg = bg;
      this.ink = ink;
      setFocusable(true);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float density = getResources().getDisplayMetrics().density;
      float cx = getWidth() / 2f, cy = getHeight() / 2f;
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(bg);
      canvas.drawCircle(cx, cy, 14f * density, paint);
      paint.setStyle(Paint.Style.STROKE);
      paint.setColor(ink);
      paint.setStrokeWidth(2.1f * density);
      paint.setStrokeCap(Paint.Cap.ROUND);
      float arm = 4.5f * density;
      canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, paint);
      canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, paint);
    }
  }

  /** Rounded outline trash icon for the swipe-to-delete action. */
  private static final class TrashGlyph extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    TrashGlyph(Context context, int color) {
      super(context);
      paint.setColor(color);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeJoin(Paint.Join.ROUND);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float s = Math.min(getWidth(), getHeight()) / 24f;
      canvas.save();
      canvas.scale(s, s);
      paint.setStrokeWidth(1.9f);
      canvas.drawLine(4.5f, 6.5f, 19.5f, 6.5f, paint);
      Path handle = new Path();
      handle.moveTo(9, 6.5f);
      handle.lineTo(9, 4.5f);
      handle.quadTo(9, 3, 10.5f, 3);
      handle.lineTo(13.5f, 3);
      handle.quadTo(15, 3, 15, 4.5f);
      handle.lineTo(15, 6.5f);
      canvas.drawPath(handle, paint);
      Path bin = new Path();
      bin.moveTo(6.2f, 6.5f);
      bin.lineTo(7.4f, 19.2f);
      bin.quadTo(7.6f, 21, 9.4f, 21);
      bin.lineTo(14.6f, 21);
      bin.quadTo(16.4f, 21, 16.6f, 19.2f);
      bin.lineTo(17.8f, 6.5f);
      canvas.drawPath(bin, paint);
      canvas.drawLine(10.2f, 10.2f, 10.6f, 17.5f, paint);
      canvas.drawLine(13.8f, 10.2f, 13.4f, 17.5f, paint);
      canvas.restore();
    }
  }

  /** iOS-style clipboard symbol for the strip and empty list. */
  static final class ClipboardGlyph extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    ClipboardGlyph(Context context, int color) {
      super(context);
      paint.setColor(color);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float s = Math.min(getWidth() / 40f, getHeight() / 46f);
      canvas.translate(getWidth() / 2f, getHeight() / 2f);
      canvas.scale(s, s);
      draw(canvas, paint, 3.2f);
    }

    /** Drawn around the origin in a 40 x 46 box, the stroke width in the same units. */
    static void draw(Canvas canvas, Paint paint, float width) {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(width);
      paint.setStrokeCap(Paint.Cap.ROUND);
      paint.setStrokeJoin(Paint.Join.ROUND);
      Path board = new Path();
      board.moveTo(8, -18);
      board.lineTo(12, -18);
      board.quadTo(17, -18, 17, -13);
      board.lineTo(17, 17);
      board.quadTo(17, 22, 12, 22);
      board.lineTo(-12, 22);
      board.quadTo(-17, 22, -17, 17);
      board.lineTo(-17, -13);
      board.quadTo(-17, -18, -12, -18);
      board.lineTo(-8, -18);
      canvas.drawPath(board, paint);
      canvas.drawRoundRect(new RectF(-8, -22.5f, 8, -13.5f), 3.5f, 3.5f, paint);
      for (int i = 0; i < 3; i++) {
        float y = -5 + i * 8.5f;
        canvas.drawLine(-3, y, 9, y, paint);
        canvas.drawPoint(-9, y, paint);
      }
    }
  }

  /** A filled pushpin, tilted like the iOS pin symbol. */
  private static final class PinGlyph extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path head = new Path();
    private final PathEffect rounded = new CornerPathEffect(1.5f);

    PinGlyph(Context context, int color) {
      super(context);
      paint.setColor(color);
      paint.setStrokeCap(Paint.Cap.ROUND);
      head.moveTo(8, 3);
      head.lineTo(16, 3);
      head.lineTo(15, 9.5f);
      head.lineTo(18, 13.5f);
      head.lineTo(6, 13.5f);
      head.lineTo(9, 9.5f);
      head.close();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float s = Math.min(getWidth(), getHeight()) / 24f;
      canvas.scale(s, s);
      canvas.rotate(40, 12, 12);
      paint.setStyle(Paint.Style.FILL);
      paint.setPathEffect(rounded);
      canvas.drawPath(head, paint);
      paint.setPathEffect(null);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(2.2f);
      canvas.drawLine(12, 13.5f, 12, 21.5f, paint);
    }
  }

  private static Typeface font(Context context, int weight) {
    return new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
        .setFontVariationSettings("'wght' " + weight + ", 'opsz' 20")
        .build();
  }

  private TextView text(String value, float size, int color, Typeface typeface) {
    TextView view = new TextView(getContext());
    view.setText(value);
    view.setTextSize(size);
    view.setTextColor(color);
    view.setTypeface(typeface);
    view.setIncludeFontPadding(false);
    return view;
  }

  private GradientDrawable shape(int color, int radius) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setColor(color);
    drawable.setCornerRadius(dp(radius));
    return drawable;
  }

  private GradientDrawable circle(int color) {
    GradientDrawable drawable = new GradientDrawable();
    drawable.setShape(GradientDrawable.OVAL);
    drawable.setColor(color);
    return drawable;
  }

  private GradientDrawable pill(int fill, int strokeColor, int radius) {
    GradientDrawable drawable = shape(fill, radius);
    if (strokeColor != 0) drawable.setStroke(hairline(), strokeColor);
    return drawable;
  }

  private Drawable pillSelector(int normal, int down, int strokeColor, int radius) {
    StateListDrawable states = new StateListDrawable();
    states.addState(new int[] {android.R.attr.state_pressed}, pill(down, strokeColor, radius));
    states.addState(new int[0], pill(normal, strokeColor, radius));
    states.setExitFadeDuration(180);
    return states;
  }

  private int hairline() {
    return Math.max(1, Math.round(getResources().getDisplayMetrics().density / 2f));
  }

  private int dp(float value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
