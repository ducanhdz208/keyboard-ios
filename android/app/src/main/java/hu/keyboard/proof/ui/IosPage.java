// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.annotation.SuppressLint;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.util.Locale;
import hu.keyboard.proof.R;
import hu.keyboard.proof.keyboard.Wallpaper;

/**
 * One screen in the manner of iOS 26: content scrolls edge to edge under a floating glass back
 * button, and the small title fades in once the heading has scrolled beneath the bar.
 */
@SuppressLint("ViewConstructor")
public final class IosPage extends FrameLayout {
  static final int BAR = 56;
  /** The curve and pace of an iOS push. */
  public static final PathInterpolator EASE = new PathInterpolator(0.32f, 0.72f, 0, 1);

  public record MenuItem(String title, boolean checked, Runnable action) {}

  final IosUi ui;
  public final ScrollView scroll;
  final LinearLayout content;
  final LiquidGlass.Backdrop backdrop;
  /** Set while the page slides away, so a late tap does not land on it. */
  public boolean leaving;

  LinearLayout group;
  private final LiquidGlass.ScrollEdge edge;
  private final FrameLayout bar;
  private final TextView navTitle;
  private final View shade;
  private View heading;
  private FrameLayout menu;
  private int top, startAt = -1;
  /** Colour of the headers, which lie on the page itself rather than on a card. */
  private int headerInk;
  private boolean frosted;

  public IosPage(IosUi ui, String title, String backLabel, Runnable onBack) {
    super(ui.activity);
    this.ui = ui;
    headerInk = ui.secondary;
    setBackgroundColor(ui.ground);
    backdrop = new LiquidGlass.Backdrop(ui.activity, ui.ground);
    addView(backdrop, new LayoutParams(-1, -1));
    scroll = new ScrollView(ui.activity);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.setVerticalScrollBarEnabled(false);
    backdrop.addView(scroll, new LayoutParams(-1, -1));
    content = ui.column();
    scroll.addView(content);

    edge = new LiquidGlass.ScrollEdge(ui, backdrop);
    edge.setAlpha(0);
    addView(edge, new LayoutParams(-1, ui.dp(BAR), Gravity.TOP));
    bar = new FrameLayout(ui.activity);
    bar.setClipChildren(false);
    addView(bar, new LayoutParams(-1, ui.dp(BAR), Gravity.TOP));
    setClipChildren(false);
    if (onBack != null) {
      LiquidGlass.Button back =
          new LiquidGlass.Button(ui, backdrop, ui.dark ? 0x59303033 : 0x73ffffff);
      back.addView(
          ui.new Glyph("back", ui.ink), new LayoutParams(ui.dp(22), ui.dp(22), Gravity.CENTER));
      back.setContentDescription(backLabel);
      back.setOnClickListener(v -> onBack.run());
      LayoutParams bp =
          new LayoutParams(ui.dp(44), ui.dp(44), Gravity.START | Gravity.CENTER_VERTICAL);
      bp.setMarginStart(ui.dp(16));
      bar.addView(back, bp);
    }
    navTitle = IosUi.singleLine(ui.text(title, 17, ui.ink, ui.semibold));
    navTitle.setGravity(Gravity.CENTER);
    LayoutParams np = new LayoutParams(-1, -2, Gravity.CENTER_VERTICAL);
    np.setMargins(ui.dp(72), 0, ui.dp(72), 0);
    bar.addView(navTitle, np);

    shade = new View(ui.activity);
    shade.setBackgroundColor(0xff000000);
    shade.setAlpha(0);
    addView(shade, new LayoutParams(-1, -1));
    scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> updateBar());
  }

  /**
   * Lays the page on a picture, with translucent cards; call before adding content. The picture
   * stays put while the content scrolls.
   */
  public void wallpaper(Wallpaper picture) {
    setBackgroundColor(picture.top);
    backdrop.wallpaper(picture, picture.top);
    headerInk = ui.ink;
    frosted = true;
  }

  @Override
  public WindowInsets onApplyWindowInsets(WindowInsets insets) {
    Insets bars =
        insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
    int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
    top = bars.top;
    bar.setPadding(bars.left, 0, bars.right, 0);
    ((LayoutParams) bar.getLayoutParams()).topMargin = top;
    edge.getLayoutParams().height = top + ui.dp(BAR + 14);
    ((MarginLayoutParams) scroll.getLayoutParams()).bottomMargin = keyboard;
    // Rows stay a readable width on tablets and unfolded phones.
    int side = Math.max(ui.dp(16), (getResources().getDisplayMetrics().widthPixels - ui.dp(640)) / 2);
    content.setPadding(
        Math.max(side, bars.left + ui.dp(16)),
        top + ui.dp(BAR),
        Math.max(side, bars.right + ui.dp(16)),
        ui.dp(32) + (keyboard > 0 ? 0 : bars.bottom));
    requestLayout();
    return insets;
  }

  /** Width of the text area of a row, for layouts that depend on what fits. */
  int rowWidth() {
    return Math.min(getResources().getDisplayMetrics().widthPixels - ui.dp(32), ui.dp(640));
  }

  /** Scrolls there as soon as the content has been laid out, before it is first drawn. */
  public void scrollTo(int y) {
    startAt = y;
  }

  /** Where the page is scrolled to, or will be once it has been laid out. */
  public int position() {
    return startAt >= 0 ? startAt : scroll.getScrollY();
  }

  @Override
  protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    super.onLayout(changed, left, top, right, bottom);
    if (startAt >= 0 && scroll.getHeight() > 0) {
      scroll.scrollTo(0, startAt);
      startAt = -1;
    }
    updateBar();
  }

  private void updateBar() {
    int y = scroll.getScrollY();
    edge.setAlpha(Math.max(0, Math.min(1, y / (float) ui.dp(20))));
    if (heading == null) return;
    // Bottom of the heading, measured from the lower edge of the bar.
    android.graphics.Rect at = new android.graphics.Rect();
    content.offsetDescendantRectToMyCoords(heading, at);
    float gone = y - (at.top + heading.getHeight() - top - ui.dp(BAR));
    float shown = Math.max(0, Math.min(1, gone / ui.dp(14) + 1));
    navTitle.setAlpha(shown);
    heading.setAlpha(1 - shown);
  }

  /** Dims the page while another one covers it. */
  public void dim(float amount) {
    shade.setAlpha(amount * (ui.dark ? 0.4f : 0.12f));
  }

  @Override
  public boolean onInterceptTouchEvent(MotionEvent event) {
    return leaving;
  }

  @Override
  @SuppressLint("ClickableViewAccessibility")
  public boolean onTouchEvent(MotionEvent event) {
    return true;
  }

  // ---- Headings, sections and rows ----

  /** The root screen's large title. */
  public void largeTitle(String value) {
    TextView v = ui.text(value, 34, ui.ink, ui.display);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), 0);
    content.addView(v, lp);
    heading(v);
  }

  /** The card that opens a page of iOS Settings: its icon and its name. */
  public void placard(String icon, int tint, String title) {
    section(null);
    group.setGravity(Gravity.CENTER_HORIZONTAL);
    group.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20));
    group.addView(ui.new Tile(icon, tint), new LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)));
    TextView name = ui.text(title, 22, ui.ink, ui.bold);
    name.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-2, -2);
    np.setMargins(0, ui.dp(12), 0, 0);
    group.addView(name, np);
    heading(name);
    group = null;
  }

  private void heading(View v) {
    heading = v;
    navTitle.setAlpha(0);
  }

  /** Starts an inset grouped section; without a header it leaves a plain gap. */
  public void section(String header) {
    if (header != null) {
      TextView h = ui.text(header, 17, headerInk, ui.semibold);
      h.setAccessibilityHeading(true);
      LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
      hp.setMargins(ui.dp(16), ui.dp(28), ui.dp(16), ui.dp(9));
      content.addView(h, hp);
    }
    group = ui.column();
    GradientDrawable card = ui.shape(ui.card, 26);
    if (frosted) {
      card.setColor(ui.dark ? 0x26ffffff : 0x99ffffff);
      card.setStroke(ui.hairline(), ui.dark ? 0x40ffffff : 0xccffffff);
    }
    group.setBackground(card);
    group.setClipToOutline(true);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    boolean first = content.getChildCount() == 0;
    lp.setMargins(0, header != null ? 0 : ui.dp(first ? 8 : 24), 0, 0);
    content.addView(group, lp);
  }

  /** Empties the last section, so that it can be filled anew while the rest of the page stays as it is. */
  public void emptySection() {
    group.removeAllViews();
  }

  /** Footnote under a section: one short sentence, and only for what the rows cannot say. */
  public TextView note(String value) {
    TextView v = ui.text(value, 13, ui.secondary, ui.regular);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(ui.dp(16), ui.dp(9), ui.dp(16), 0);
    content.addView(v, lp);
    return v;
  }

  /** Separator above a row, inset to the row's text and from the card's far edge. */
  private void divider(boolean icon) {
    if (group.getChildCount() == 0) return;
    View line = new View(ui.activity);
    line.setBackgroundColor(ui.rule);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, ui.hairline());
    lp.setMarginStart(ui.dp(icon ? 62 : 16));
    lp.setMarginEnd(ui.dp(16));
    group.addView(line, lp);
  }

  /** Shows or hides a row with the line above it. */
  public static void show(View row, boolean shown) {
    ViewGroup card = (ViewGroup) row.getParent();
    int at = card.indexOfChild(row), visibility = shown ? View.VISIBLE : View.GONE;
    row.setVisibility(visibility);
    if (at > 0) card.getChildAt(at - 1).setVisibility(visibility);
  }

  /** Adds a custom block to the current section. */
  public void add(View block) {
    divider(false);
    group.addView(block, new LinearLayout.LayoutParams(-1, -2));
  }

  private LinearLayout rowShell(boolean icon, Runnable action) {
    divider(icon);
    LinearLayout row = new LinearLayout(ui.activity);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
    row.setMinimumHeight(ui.dp(52));
    if (action != null) {
      row.setBackground(ui.highlight());
      row.setFocusable(true);
      row.setOnClickListener(v -> action.run());
    }
    group.addView(row, new LinearLayout.LayoutParams(-1, -2));
    return row;
  }

  /** What sits at the end of a row, telling what a tap does. */
  public enum Accessory {
    NONE(null, 0),
    PUSH("chevron", 14),
    MENU("updown", 15),
    LEAVE("external", 15),
    CHECK("check", 20);

    final String glyph;
    final int size;

    Accessory(String glyph, int size) {
      this.glyph = glyph;
      this.size = size;
    }
  }

  public View row(String title, String value, String description, Accessory accessory, Runnable action) {
    return row(null, 0, title, value, description, accessory, action);
  }

  /**
   * A list row. Its value stands at the end of the line, or under the title when the two do not fit
   * side by side, as in iOS.
   */
  public View row(
      String icon,
      int tint,
      String title,
      String value,
      String description,
      Accessory accessory,
      Runnable action) {
    LinearLayout row = rowShell(icon != null, action);
    float room = rowWidth() - ui.dp(32 + (icon == null ? 0 : 46) + 12 + 20);
    if (icon != null) {
      LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30));
      ip.setMarginEnd(ui.dp(16));
      row.addView(ui.new Tile(icon, tint), ip);
    }
    LinearLayout labels = ui.column();
    row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
    TextView name = ui.text(title, 17, ui.ink, ui.regular);
    labels.addView(name);
    TextView detail = ui.text(value, 17, ui.secondary, ui.regular);
    boolean stacked =
        !value.isEmpty()
            && name.getPaint().measureText(title) + detail.getPaint().measureText(value) > room;
    if (stacked) {
      ui.style(detail, 15, ui.secondary, ui.regular);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.setMargins(0, ui.dp(3), 0, 0);
      labels.addView(detail, lp);
    } else if (!value.isEmpty()) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.setMarginStart(ui.dp(12));
      row.addView(IosUi.singleLine(detail), lp);
    }
    if (!description.isEmpty()) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.setMargins(0, ui.dp(3), 0, 0);
      labels.addView(ui.text(description, 13, ui.secondary, ui.regular), lp);
    }
    if (accessory.glyph != null) {
      LinearLayout.LayoutParams cp =
          new LinearLayout.LayoutParams(ui.dp(accessory.size), ui.dp(accessory.size));
      cp.setMarginStart(ui.dp(8));
      int color = accessory == Accessory.CHECK ? ui.accent : ui.chevron;
      row.addView(ui.new Glyph(accessory.glyph, color), cp);
    }
    row.setTag(detail);
    return row;
  }

  /** Changes the value of a {@link #row} that has one, without drawing the page anew. */
  public static void value(View row, String value) {
    ((TextView) row.getTag()).setText(value);
  }

  /** A row that does something, in the colour of links, like a button in an iOS list. */
  public View button(String title, Runnable action) {
    LinearLayout row = rowShell(false, action);
    row.addView(ui.text(title, 17, ui.link, ui.regular));
    return row;
  }

  /** A row of a choice list: the selected one carries a checkmark. Returns the checkmark. */
  public View checkRow(String title, boolean checked, Runnable action) {
    LinearLayout row = rowShell(false, action);
    row.addView(ui.text(title, 17, ui.ink, ui.regular), new LinearLayout.LayoutParams(0, -2, 1));
    View check = ui.new Glyph("check", ui.accent);
    check.setVisibility(checked ? VISIBLE : INVISIBLE);
    row.addView(check, new LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)));
    row.setContentDescription(title);
    row.setSelected(checked);
    return check;
  }

  public LiquidSwitch toggle(String title, boolean on, CompoundButton.OnCheckedChangeListener listener) {
    LinearLayout row = rowShell(false, null);
    row.setPadding(ui.dp(16), ui.dp(2), ui.dp(16 - LiquidSwitch.MARGIN), ui.dp(2));
    row.setClipChildren(false);
    row.addView(ui.text(title, 17, ui.ink, ui.regular), new LinearLayout.LayoutParams(0, -2, 1));
    LiquidSwitch control = new LiquidSwitch(ui);
    control.setChecked(on);
    control.setContentDescription(title);
    control.setOnCheckedChangeListener(listener);
    row.addView(control);
    return control;
  }

  /** A card of running text. */
  public TextView paragraph(String value, float size) {
    TextView v = ui.text(value, size, ui.ink, ui.regular);
    v.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
    v.setLineSpacing(ui.dp(3), 1);
    v.setTextIsSelectable(true);
    group.addView(v, new LinearLayout.LayoutParams(-1, -2));
    return v;
  }

  // ---- Menu ----

  /** A glass menu that opens out of the end of a row, over the content it belongs to. */
  public void showMenu(View anchor, MenuItem... items) {
    if (menu != null) return;
    FrameLayout layer = new FrameLayout(ui.activity);
    layer.setClipChildren(false);
    layer.setOnClickListener(v -> closeMenu());
    layer.setContentDescription(
        ui.activity.getString(R.string.cancel).toLowerCase(Locale.getDefault()));
    LiquidGlass.Pane pane =
        new LiquidGlass.Pane(ui, backdrop, 26, 14, 16, 30, ui.dark ? 0xb3262629 : 0xb8fafafa);
    pane.setClickable(true);
    LinearLayout list = ui.column();
    list.setPadding(0, ui.dp(8), 0, ui.dp(8));
    pane.addView(list, new LayoutParams(-1, -2));
    for (MenuItem item : items) {
      LinearLayout row = new LinearLayout(ui.activity);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(ui.dp(18), ui.dp(10), ui.dp(20), ui.dp(10));
      row.setMinimumHeight(ui.dp(46));
      row.setBackground(ui.highlight());
      View check = ui.new Glyph("check", ui.ink);
      check.setVisibility(item.checked() ? VISIBLE : INVISIBLE);
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ui.dp(17), ui.dp(17));
      cp.setMarginEnd(ui.dp(12));
      row.addView(check, cp);
      row.addView(ui.text(item.title(), 17, ui.ink, ui.regular));
      row.setSelected(item.checked());
      row.setOnClickListener(
          v -> {
            closeMenu();
            item.action().run();
          });
      list.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
    int width = ui.dp(268);
    pane.measure(
        MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    int height = pane.getMeasuredHeight();
    android.graphics.Rect at = new android.graphics.Rect(0, 0, anchor.getWidth(), anchor.getHeight());
    offsetDescendantRectToMyCoords(anchor, at);
    boolean below = at.bottom + height + ui.dp(24) < getHeight();
    LayoutParams lp = new LayoutParams(width, height);
    lp.leftMargin = at.right - width - ui.dp(4);
    lp.topMargin = below ? at.bottom - ui.dp(6) : at.top - height + ui.dp(6);
    layer.addView(pane, lp);
    addView(layer, new LayoutParams(-1, -1));
    menu = layer;
    pane.setPivotX(width - ui.dp(24));
    pane.setPivotY(below ? 0 : height);
    pane.setScaleX(0.3f);
    pane.setScaleY(0.3f);
    pane.setAlpha(0);
    pane.animate().alpha(1).setDuration(160).start();
    pane.animate()
        .scaleX(1)
        .scaleY(1)
        .setDuration(380)
        .setInterpolator(new PathInterpolator(0.2f, 1.22f, 0.36f, 1))
        .start();
  }

  public boolean closeMenu() {
    if (menu == null) return false;
    FrameLayout layer = menu;
    menu = null;
    layer.setClickable(false);
    layer
        .getChildAt(0)
        .animate()
        .alpha(0)
        .scaleX(0.5f)
        .scaleY(0.5f)
        .setDuration(180)
        .setInterpolator(EASE)
        .withEndAction(() -> removeView(layer))
        .start();
    return true;
  }
}
