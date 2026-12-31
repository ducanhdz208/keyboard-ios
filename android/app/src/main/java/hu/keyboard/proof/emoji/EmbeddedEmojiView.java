// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.R;
import hu.keyboard.proof.keyboard.KeyboardLayoutMetrics;
import hu.keyboard.proof.keyboard.KeyboardProofView;

/** The emoji in place of the letters: the search field, the strip, its categories, and the globe and microphone. */
@SuppressLint("ViewConstructor")
public final class EmbeddedEmojiView extends LinearLayout {
  /** The categories by their number in the catalog, where 0 is for the recent emoji. */
  private static final int[] NAMES = {
    R.string.emoji_recent, R.string.emoji_people, R.string.emoji_nature, R.string.emoji_food, R.string.emoji_activities,
    R.string.emoji_travel, R.string.emoji_objects, R.string.emoji_symbols, R.string.emoji_flags
  };
  private static final int[] SYMBOLS = {
    R.drawable.ic_emoji_recent, R.drawable.ic_emoji_people, R.drawable.ic_emoji_nature, R.drawable.ic_emoji_food,
    R.drawable.ic_emoji_activities, R.drawable.ic_emoji_travel, R.drawable.ic_emoji_objects,
    R.drawable.ic_emoji_symbols, R.drawable.ic_emoji_flags
  };

  private final KeyboardSettings settings;
  /** Whether the category that the user goes to is kept for the next time. */
  private final boolean keeps;
  private final EmojiCatalog catalog;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable erase, letters, searchEnded;
  private final Typeface regular, semibold;
  /** What was searched for, or "", and what that has found, or null while it is under way. */
  private String query;
  private List<EmojiCatalog.Entry> found;
  private final TextView findView;
  private final LinearLayout categories;
  private final EmojiStrip strip;
  private final TextView empty;
  // The category of each strip section, so the bar can follow the scroll.
  private final List<Integer> sectionCategory = new ArrayList<>();
  private int category;
  private final int actionInk, activeInk, mutedInk, pillBg;
  private final boolean dark, glass, blurred;
  private final LinearLayout searchBar;
  private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  /** The emoji whose skin tones are shown, or null, and where the strip stood before. */
  private EmojiCatalog.Entry choosing;
  private float before;

  /**
   * @param keeps whether the panel opens with the same category the next time, or forgets it
   * @param text what was searched for, or ""; {@link #show} brings what that has found
   * @param clear the user has chosen a category in place of the search
   */
  public EmbeddedEmojiView(
      Context context,
      KeyboardSettings settings,
      boolean keeps,
      String text,
      Runnable clear,
      Consumer<String> insert,
      Runnable erase,
      Runnable letters,
      Runnable search,
      Runnable dictate,
      Runnable nextLanguage,
      Runnable keyboardPicker) {
    super(context);
    setOrientation(VERTICAL);
    setWillNotDraw(false);
    this.settings = settings;
    this.keeps = keeps;
    this.erase = erase;
    this.letters = letters;
    catalog = EmojiCatalog.get(context);
    regular = inter(context, 400);
    semibold = inter(context, 600);
    query = text;
    searchEnded = clear;
    category = Math.max(0, Math.min(settings.number("emoji_category", 1), NAMES.length - 1));
    if (category == 0 && emoji(0).isEmpty()) category = 1; // It opens with emoji to choose from.

    dark = settings.dark(getResources());
    blurred = settings.blurActive();
    glass = blurred && settings.liquidGlass();
    actionInk = dark ? 0xffe5e5e5 : 0xff404144;
    activeInk = dark ? Color.WHITE : 0xff1c1c1e;
    mutedInk = dark ? 0xffa6a6a6 : 0xff75757a;
    pillBg = dark ? 0x36818181 : 0x1c000000;

    int hint = dark ? 0xffacacac : 0xff6e6e73;
    findView =
        text(query.isEmpty() ? getContext().getString(R.string.search_emoji) : query, 15.5f, hint, regular);
    findView.setGravity(Gravity.CENTER_VERTICAL);
    findView.setSingleLine(true);
    findView.setEllipsize(TextUtils.TruncateAt.END);
    searchBar = new LinearLayout(context);
    searchBar.setGravity(Gravity.CENTER_VERTICAL);
    searchBar.setPadding(dp(10), 0, 0, 0);
    LayoutParams searchIconLp = new LayoutParams(dp(24), dp(24));
    searchIconLp.setMarginEnd(dp(6));
    searchBar.addView(new EmojiIcon(context, R.drawable.ic_emoji_search, hint, 17f, 0), searchIconLp);
    searchBar.addView(findView, new LayoutParams(0, -1, 1));
    searchBar.setBackground(
        glass
            ? null
            : shape(
                dark
                    ? (blurred ? 0xe0444444 : 0xff444444)
                    : (blurred ? 0xdcf4f4f6 : 0xfff4f4f6),
                20));
    searchBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
      if (glass) invalidate();
    });
    searchBar.setContentDescription(context.getString(R.string.search_emoji));
    searchBar.setOnClickListener(v -> search.run());
    LayoutParams searchLp = new LayoutParams(-1, dp(40));
    searchLp.setMargins(dp(12), dp(11), dp(12), 0);
    addView(searchBar, searchLp);

    strip =
        new EmojiStrip(
            context,
            EmojiCatalog.font(context),
            semibold,
            dark,
            settings.language(),
            new EmojiStrip.Listener() {
              @Override
              public void pick(EmojiCatalog.Entry entry) {
                boolean chosen = choosing != null;
                choosing = null;
                insert.accept(entry.emoji);
                if (!chosen || getParent() == null) return; // The letters may have come back instead.
                render();
                strip.goTo(before);
              }

              @Override
              public void hold(EmojiCatalog.Entry entry) {
                if (catalog.variants(entry).size() < 2) return;
                if (choosing == null) before = strip.place();
                choosing = entry;
                render();
              }

              @Override
              public void section(int index) {
                if (choosing != null || !query.isEmpty() || index >= sectionCategory.size()) return;
                int shown = sectionCategory.get(index);
                if (shown == category) return;
                choose(shown);
                renderCategories();
              }
            });
    empty = text("", 14, mutedInk, regular);
    empty.setGravity(Gravity.CENTER);
    FrameLayout gridFrame = new FrameLayout(context);
    gridFrame.addView(strip, new FrameLayout.LayoutParams(-1, -1));
    gridFrame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
    LayoutParams gl = new LayoutParams(-1, 0, 1);
    gl.setMargins(0, dp(4), 0, 0);
    addView(gridFrame, gl);

    categories = new LinearLayout(context);
    LayoutParams catLp = new LayoutParams(-1, dp(40));
    catLp.setMargins(dp(8), dp(2), dp(8), 0);
    addView(categories, catLp);

    addView(new BottomBar(context, dictate, nextLanguage, keyboardPicker), new LayoutParams(-1, dp(66)));
    render();
  }

  private static Typeface inter(Context context, int weight) {
    return new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
        .setFontVariationSettings("'wght' " + weight)
        .build();
  }

  /** The same board as behind the letters, which is drawn on a width of 1179. */
  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    float scale = getWidth() / 1179f;
    if (scale <= 0) return;
    canvas.save();
    canvas.scale(scale, scale);
    int tint = KeyboardProofView.boardTint(dark, glass, blurred);
    KeyboardProofView.drawSurface(canvas, 0, getHeight() / scale, tint, dark,
        KeyboardLayoutMetrics.landscape(getResources()), 1f);
    canvas.restore();
    if (glass && searchBar.getWidth() > 0 && searchBar.getHeight() > 0) {
      float r = dp(20);
      glassPaint.setColor(KeyboardProofView.glassFill(dark));
      glassPaint.setXfermode(KeyboardProofView.REPLACE);
      canvas.drawRoundRect(
          searchBar.getLeft(),
          searchBar.getTop(),
          searchBar.getRight(),
          searchBar.getBottom(),
          r,
          r,
          glassPaint);
      glassPaint.setXfermode(null);
    }
  }

  private int dp(float value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private GradientDrawable shape(int color, int radius) {
    GradientDrawable rounded = new GradientDrawable();
    rounded.setColor(color);
    rounded.setCornerRadius(dp(radius));
    return rounded;
  }

  private TextView text(String value, float size, int color, Typeface face) {
    TextView label = new TextView(getContext());
    label.setText(value);
    label.setTextSize(size);
    label.setTextColor(color);
    label.setTypeface(face);
    label.setIncludeFontPadding(false);
    return label;
  }

  /** Shows what the search has found, and for which text: Telex may have made another one of the keys. */
  public void show(EmojiCatalog.Found result) {
    if (query.isEmpty()) return; // A category was chosen meanwhile.
    query = result.text();
    found = result.emoji();
    findView.setText(query);
    if (choosing == null) render();
  }

  /** The emoji of a category that this phone can draw. */
  private List<EmojiCatalog.Entry> emoji(int group) {
    return catalog.renderable(getContext(), catalog.filter(settings, group, "", settings.language()));
  }

  /** The panel opens with this category from now on, unless nothing of this field is to be kept. */
  private void choose(int chosen) {
    category = chosen;
    if (keeps) settings.prefs.edit().putInt("emoji_category", chosen).apply();
  }

  /**
   * Every category in one strip; a search, a skin-tone choice or a list of recent emoji that is still empty shows only
   * its own.
   */
  private void render() {
    List<EmojiStrip.Section> sections = new ArrayList<>();
    sectionCategory.clear();
    if (choosing != null) {
      sections.add(new EmojiStrip.Section(
          getContext().getString(R.string.skin_variants), catalog.renderable(getContext(), catalog.variants(choosing))));
    } else if (!query.isEmpty()) {
      sections.add(new EmojiStrip.Section("", found == null ? List.of() : found));
    } else {
      for (int i = 0; i < NAMES.length; i++) {
        List<EmojiCatalog.Entry> items = emoji(i);
        if (items.isEmpty() && i == 0 && category == 0) break;
        if (items.isEmpty()) continue;
        sections.add(new EmojiStrip.Section(getContext().getString(NAMES[i]), items));
        sectionCategory.add(i);
      }
    }
    boolean nothing = sections.stream().allMatch(section -> section.items().isEmpty());
    empty.setText(query.isEmpty() ? R.string.no_recent_emoji : R.string.no_results);
    empty.setVisibility(nothing && (query.isEmpty() || found != null) ? VISIBLE : GONE);
    strip.setSections(nothing ? List.of() : sections);
    int start = sectionCategory.indexOf(category);
    if (start < 0 && !sectionCategory.isEmpty()) {
      start = 0;
      for (int i = 0; i < sectionCategory.size(); i++) if (sectionCategory.get(i) <= category) start = i;
    }
    if (start >= 0) strip.showSection(start, false);
    renderCategories();
  }

  /** iOS category row: ABC on the left, category icons in the middle, delete on the right. */
  private void renderCategories() {
    categories.removeAllViews();
    TextView abc = text("ABC", 15f, actionInk, regular);
    abc.setGravity(Gravity.CENTER);
    abc.setContentDescription(getContext().getString(R.string.back_letters));
    abc.setOnClickListener(v -> letters.run());
    categories.addView(abc, new LayoutParams(dp(44), dp(40)));
    for (int i = 0; i < NAMES.length; i++) {
      int selected = i;
      boolean on = category == i && query.isEmpty() && choosing == null;
      EmojiIcon icon =
          new EmojiIcon(getContext(), SYMBOLS[i], on ? activeInk : mutedInk, 18.5f, on ? pillBg : 0);
      icon.setContentDescription(getContext().getString(NAMES[i]));
      icon.setSelected(on);
      icon.setOnClickListener(v -> open(selected));
      categories.addView(icon, new LayoutParams(0, dp(40), 1));
    }
    EmojiIcon delete = new EmojiIcon(getContext(), R.drawable.ic_emoji_delete, actionInk, 21f, 0);
    delete.setContentDescription(getContext().getString(R.string.delete));
    delete.setOnClickListener(v -> erase.run());
    delete.setOnTouchListener(new Repeat(erase));
    categories.addView(delete, new LayoutParams(dp(42), dp(40)));
  }

  /** Goes to a category, out of a search or a choice of skin tones as well. */
  private void open(int selected) {
    choose(selected);
    int section = query.isEmpty() && choosing == null ? sectionCategory.indexOf(selected) : -1;
    if (section >= 0) {
      strip.showSection(section, true);
      renderCategories();
      return;
    }
    if (!query.isEmpty()) {
      query = "";
      findView.setText(R.string.search_emoji);
      searchEnded.run();
    }
    found = null;
    choosing = null;
    render();
  }

  /**
   * Bottom row matching the main keyboard: globe on the left (tap for next language, hold for
   * keyboard picker) and microphone on the right, placed at the same screen coordinates.
   */
  private final class BottomBar extends FrameLayout {
    private final View globe, mic;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean globeDown;

    BottomBar(Context context, Runnable dictate, Runnable nextLanguage, Runnable keyboardPicker) {
      super(context);
      int glyphColor = KeyboardProofView.bottomGlyphColor(dark);
      long holdMs = Math.max(450, settings.number("long_press", 360));
      Runnable holdFeedback =
          () -> {
            if (globeDown && settings.enabled("haptic", false))
              performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
          };

      globe =
          new View(context) {
            @Override
            protected void onDraw(Canvas canvas) {
              float scale = glyphScale();
              canvas.save();
              canvas.translate(getWidth() / 2f, getHeight() / 2f);
              KeyboardProofView.drawGlobeGlyph(
                  canvas,
                  paint,
                  KeyboardProofView.GLOBE_RADIUS * scale,
                  glyphColor,
                  KeyboardProofView.GLOBE_STROKE * scale);
              canvas.restore();
            }

            @Override
            public boolean performClick() {
              super.performClick();
              nextLanguage.run();
              return true;
            }
          };
      globe.setFocusable(true);
      globe.setContentDescription(context.getString(R.string.language));
      globe.setOnTouchListener(
          (v, event) -> {
            switch (event.getActionMasked()) {
              case MotionEvent.ACTION_DOWN:
                globeDown = true;
                if (settings.enabled("haptic", false))
                  v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                handler.postDelayed(holdFeedback, holdMs);
                return true;
              case MotionEvent.ACTION_MOVE:
                // A finger that travels means something else, wherever it is lifted.
                if (globeDown && outside(v, event)) {
                  handler.removeCallbacks(holdFeedback);
                  globeDown = false;
                }
                return true;
              case MotionEvent.ACTION_UP:
                handler.removeCallbacks(holdFeedback);
                if (!globeDown) return true;
                globeDown = false;
                if (event.getEventTime() - event.getDownTime() >= holdMs) keyboardPicker.run();
                else v.performClick();
                return true;
              case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(holdFeedback);
                globeDown = false;
                return true;
              default:
                return false;
            }
          });
      addView(globe);

      mic =
          new View(context) {
            @Override
            protected void onDraw(Canvas canvas) {
              float scale = glyphScale() * KeyboardProofView.MICROPHONE_SCALE;
              canvas.save();
              canvas.translate(getWidth() / 2f, getHeight() / 2f);
              canvas.scale(scale, scale);
              KeyboardProofView.drawMicrophoneOutline(canvas, paint, glyphColor, KeyboardProofView.MICROPHONE_STROKE);
              canvas.restore();
            }
          };
      mic.setFocusable(true);
      mic.setContentDescription(context.getString(R.string.dictation));
      mic.setOnClickListener(v -> dictate.run());
      addView(mic);
    }

    private float glyphScale() {
      int w = getWidth();
      return w > 0 ? Math.min(w / 1179f, dp(1f) * 0.42f) : dp(1f) * 0.35f;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
      int w = right - left, h = bottom - top;
      int size = dp(48), half = size / 2;
      int cy =
          Math.max(
              half,
              Math.min(h - half, h - Math.round(w * KeyboardProofView.BAR_FOOT * settings.heightScale() / 1179f)));
      int globeCx = Math.max(half, Math.round(w * 124f / 1179f));
      int micCx = Math.min(w - half, Math.round(w * 1051f / 1179f));
      globe.layout(globeCx - half, cy - half, globeCx + half, cy + half);
      mic.layout(micCx - half, cy - half, micCx + half, cy + half);
    }

    @Override
    protected void onDetachedFromWindow() {
      globeDown = false;
      handler.removeCallbacksAndMessages(null);
      super.onDetachedFromWindow();
    }
  }

  /** Whether a finger has left a key, with some room for one that only rolls. */
  private static boolean outside(View key, MotionEvent event) {
    int slop = ViewConfiguration.get(key.getContext()).getScaledTouchSlop();
    float x = event.getX(), y = event.getY();
    return x < -slop || y < -slop || x >= key.getWidth() + slop || y >= key.getHeight() + slop;
  }

  /** A key that goes on while it is held, as Backspace does on the letters. */
  private final class Repeat implements OnTouchListener {
    private final Runnable again;
    private boolean went;

    Repeat(Runnable action) {
      again =
          new Runnable() {
            @Override
            public void run() {
              if (!isAttachedToWindow()) return;
              went = true;
              action.run();
              handler.postDelayed(this, settings.number("delete_repeat", 65));
            }
          };
    }

    @Override
    @SuppressLint("ClickableViewAccessibility") // A tap is a click, which the key handles itself.
    public boolean onTouch(View key, MotionEvent event) {
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN -> {
          went = false;
          handler.postDelayed(again, settings.number("delete_delay", 380));
        }
        case MotionEvent.ACTION_MOVE -> {
          if (outside(key, event)) handler.removeCallbacks(again);
        }
        case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          handler.removeCallbacks(again);
          if (went) {
            key.setPressed(false);
            return true; // The last one is gone already.
          }
        }
        default -> {}
      }
      return false;
    }
  }
}
