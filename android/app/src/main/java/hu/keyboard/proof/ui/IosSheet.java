// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import hu.keyboard.proof.R;

/**
 * An iOS 26 sheet: a card floating just inside the screen's edges, with a grabber, a close button
 * and a swipe down to put it away.
 */
public final class IosSheet extends Dialog {
  public final LinearLayout content;
  final LiquidGlass.Backdrop backdrop;
  private final IosUi ui;
  private final FrameLayout card;
  private final LinearLayout actions;
  private final ColorDrawable dim = new ColorDrawable(Color.BLACK);
  private boolean closing;
  private boolean keepContentClear;

  public IosSheet(IosUi ui, String title, String closeLabel) {
    super(ui.activity, android.R.style.Theme_Translucent_NoTitleBar);
    this.ui = ui;
    Window window = getWindow();
    window.setLayout(-1, -1);
    window.setDecorFitsSystemWindows(false);
    window.setBackgroundDrawable(dim);
    window.setWindowAnimations(0);
    window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
    window.setNavigationBarContrastEnforced(false);
    // A field is not panned into view; the insets make room for the soft keyboard.
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    dim.setAlpha(0);

    Puller root = new Puller();
    root.setOnClickListener(v -> dismiss());
    card = new FrameLayout(ui.activity);
    GradientDrawable ground = ui.shape(ui.dark ? 0xff1c1c1e : 0xfff2f2f7, 36);
    card.setBackground(ground);
    card.setClipToOutline(true);
    card.setClickable(true);
    FrameLayout.LayoutParams cp =
        new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    cp.setMargins(ui.dp(8), 0, ui.dp(8), ui.dp(8));
    root.addView(card, cp);

    backdrop = new LiquidGlass.Backdrop(ui.activity, ui.dark ? 0xff1c1c1e : 0xfff2f2f7);
    card.addView(backdrop, new FrameLayout.LayoutParams(-1, -2));
    ScrollView scroll = new ScrollView(ui.activity);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    backdrop.addView(scroll, new FrameLayout.LayoutParams(-1, -2));
    root.scroll = scroll;
    content = ui.column();
    content.setPadding(ui.dp(20), ui.dp(70), ui.dp(20), ui.dp(20));
    scroll.addView(content);

    View grabber = new View(ui.activity);
    grabber.setBackground(ui.shape(ui.dark ? 0xff5a5a5f : 0xffc4c4c7, 3));
    FrameLayout.LayoutParams gp =
        new FrameLayout.LayoutParams(ui.dp(36), ui.dp(5), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    gp.topMargin = ui.dp(6);
    card.addView(grabber, gp);
    LiquidGlass.Button close =
        new LiquidGlass.Button(ui, backdrop, ui.dark ? 0x80404044 : 0xccffffff);
    close.addView(
        ui.new Glyph("close", ui.ink),
        new FrameLayout.LayoutParams(ui.dp(17), ui.dp(17), Gravity.CENTER));
    close.setContentDescription(closeLabel);
    close.setOnClickListener(v -> dismiss());
    FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(ui.dp(44), ui.dp(44), Gravity.TOP);
    bp.setMargins(ui.dp(16), ui.dp(16), 0, 0);
    card.addView(close, bp);
    TextView name = IosUi.singleLine(ui.text(title, 17, ui.ink, ui.semibold));
    name.setGravity(Gravity.CENTER);
    name.setAccessibilityHeading(true);
    FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-1, ui.dp(44), Gravity.TOP);
    np.setMargins(ui.dp(68), ui.dp(16), ui.dp(68), 0);
    card.addView(name, np);

    actions = ui.column();
    actions.setClipChildren(false);
    actions.setClipToPadding(false);
    card.addView(actions, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    root.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          Insets bars =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          // The soft keyboard covers the navigation bar, and its inset includes that bar.
          int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
          int side = Math.max(ui.dp(8), (root.getResources().getDisplayMetrics().widthPixels - ui.dp(440)) / 2);
          cp.setMargins(side, bars.top + ui.dp(8), side, keyboard + ui.dp(8));
          int foot = Math.max(ui.dp(20), (keyboard > 0 ? 0 : bars.bottom) + ui.dp(8));
          actions.setPadding(ui.dp(20), 0, ui.dp(20), foot);
          // Little is left of a phone that is held sideways: there the actions make way for the fields.
          boolean cramped =
              keyboard > 0 && root.getHeight() > 0 && root.getHeight() - keyboard - bars.top < ui.dp(360);
          actions.setVisibility(cramped ? View.GONE : View.VISIBLE);
          int under = foot + ui.dp(8 + 62 * (cramped ? 0 : actions.getChildCount()));
          FrameLayout.LayoutParams area = (FrameLayout.LayoutParams) scroll.getLayoutParams();
          boolean reserveActions = keepContentClear || keyboard > 0;
          area.topMargin = keepContentClear ? ui.dp(60) : 0;
          area.bottomMargin = reserveActions ? (keepContentClear && cramped ? ui.dp(8) : under) : 0;
          content.setPadding(ui.dp(20), ui.dp(keepContentClear ? 10 : 70), ui.dp(20), reserveActions ? 0 : under);
          card.requestLayout();
          return insets;
        });
    setContentView(root);
    card.setVisibility(View.INVISIBLE);
    setOnShowListener(
        d ->
            card.post(
                () -> {
                  if (closing || !isShowing()) return; // Somebody was faster, and it is on its way out.
                  card.setTranslationY(travel());
                  card.setVisibility(View.VISIBLE);
                  slide(0, 460, null);
                }));
  }

  /**
   * For a sheet with text fields: what it holds scrolls between the close button and the actions instead of under
   * them, where they would hide a field or its name on a low screen or above the soft keyboard. Call before showing.
   */
  public void keepContentClear() {
    keepContentClear = true;
  }

  /**
   * Adds a glass button floating at the bottom of the sheet. Once its action is done, it tells the message that
   * takes the label's place for a moment, so the result shows where the finger is. Returns the button.
   */
  public View action(int label, boolean prominent, Consumer<IntConsumer> action) {
    int tint = prominent ? (ui.accent & 0xffffff) | 0xeb000000 : ui.dark ? 0x80404044 : 0xccffffff;
    LiquidGlass.Button button = new LiquidGlass.Button(ui, backdrop, tint);
    TextView text =
        IosUi.singleLine(
            ui.text(
                ui.activity.getString(label),
                17,
                prominent ? Color.WHITE : ui.ink,
                prominent ? ui.semibold : ui.medium));
    text.setGravity(Gravity.CENTER);
    text.setPadding(ui.dp(20), 0, ui.dp(20), 0);
    button.addView(text, new FrameLayout.LayoutParams(-1, -1));
    Runnable restore = () -> text.setText(label);
    button.setOnClickListener(
        v -> {
          button.setEnabled(false); // Once is enough while it is at it.
          action.accept(
              message -> {
                button.setEnabled(true);
                text.setText(message);
                text.announceForAccessibility(text.getText());
                // The soft keyboard can leave no room for the button.
                if (actions.getVisibility() != View.VISIBLE)
                  Toast.makeText(ui.activity, message, Toast.LENGTH_LONG).show();
                text.removeCallbacks(restore);
                text.postDelayed(restore, 2200);
              });
        });
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ui.dp(50));
    lp.topMargin = ui.dp(12);
    actions.addView(button, lp);
    return button;
  }

  /** Whether it is on its way out, or gone. */
  public boolean isClosing() {
    return closing || !isShowing();
  }

  private float travel() {
    return card.getHeight() + ui.dp(24);
  }

  private void slide(float to, long duration, Runnable then) {
    card.animate().cancel();
    card.animate()
        .translationY(to)
        .setDuration(ValueAnimator.areAnimatorsEnabled() ? duration : 0)
        .setInterpolator(IosPage.EASE)
        .setUpdateListener(a -> dimBehind())
        .withEndAction(
            () -> {
              dimBehind();
              if (then != null) then.run();
            })
        .start();
  }

  private void dimBehind() {
    float shown = 1 - Math.max(0, Math.min(1, card.getTranslationY() / travel()));
    dim.setAlpha(Math.round(shown * (ui.dark ? 128 : 76)));
  }

  /** Slides the sheet away first. */
  @Override
  public void dismiss() {
    if (closing || !isShowing()) return;
    closing = true;
    slide(travel(), 300, super::dismiss);
  }

  /** For a screen that is going away itself and cannot wait for the animation. */
  public void dismissNow() {
    closing = true;
    card.animate().cancel();
    super.dismiss();
  }

  /** Follows a downward drag that the sheet's own scrolling does not need. */
  private final class Puller extends FrameLayout {
    ScrollView scroll;
    private final float slop = ViewConfiguration.get(ui.activity).getScaledTouchSlop();
    private float downX, downY;
    private boolean pulling;
    private VelocityTracker tracker;

    Puller() {
      super(ui.activity);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
      follow(event);
      return pulling;
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent event) {
      boolean wasPulling = pulling;
      follow(event);
      return pulling || wasPulling || super.onTouchEvent(event);
    }

    private void recycle() {
      if (tracker != null) tracker.recycle();
      tracker = null;
    }

    @Override
    protected void onDetachedFromWindow() {
      recycle();
      super.onDetachedFromWindow();
    }

    private void follow(MotionEvent event) {
      if (closing) return;
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          downX = event.getX();
          downY = event.getY();
          pulling = false;
          // Beside the card nobody takes the touch, so it comes by here twice.
          recycle();
          tracker = VelocityTracker.obtain();
          tracker.addMovement(event);
          break;
        case MotionEvent.ACTION_MOVE:
          if (tracker == null) return;
          tracker.addMovement(event);
          float down = event.getY() - downY;
          boolean onCard = downY > card.getTop();
          if (!pulling
              && onCard
              && down > slop
              && down > Math.abs(event.getX() - downX)
              && !scroll.canScrollVertically(-1)) {
            pulling = true;
            downY = event.getY();
            down = 0;
          }
          if (pulling) {
            card.animate().cancel();
            // Upwards the sheet only gives a little, like a rubber band.
            card.setTranslationY(down > 0 ? down : down * 0.12f);
            dimBehind();
          }
          break;
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL:
          if (tracker == null) return;
          tracker.computeCurrentVelocity(1000);
          float speed = tracker.getYVelocity();
          recycle();
          if (!pulling) return;
          pulling = false;
          if (speed > ui.dp(700) || card.getTranslationY() > card.getHeight() * 0.35f) dismiss();
          else slide(0, 340, null);
          break;
        default:
      }
    }
  }
}
