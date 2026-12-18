// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.animation.ValueAnimator;
import android.app.*;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Settings in the manner of iOS: inset grouped lists on a grey ground, a large title that folds
 * into the navigation bar while scrolling, coloured row icons, switches and pushed choice lists
 * with checkmarks. Every change is saved at once.
 */
public final class SettingsActivity extends Activity {
  // iOS system colours, chosen per build() from the light/dark mode.
  private int INK, SECONDARY, GROUND, CARD, RULE, ACCENT, GREEN, RED, CHEVRON, PRESSED, SWITCH_OFF;
  private static final int BLUE = 0xff007aff, ORANGE = 0xffff9500, PINK = 0xffff2d55,
      INDIGO = 0xff5856d6, CYAN = 0xff32ade6, YELLOW = 0xffffcc00, GREY = 0xff8e8e93,
      PURPLE = 0xffaf52de, TEAL = 0xff30b0c7;
  private boolean dark;
  private KeyboardSettings settings;
  private LinearLayout content, group;
  private Typeface regular, medium, semibold, bold;
  private String screen = "home";
  private ArrayList<String> stack = new ArrayList<>();
  private final android.window.OnBackInvokedCallback backCallback = this::navigateBack;
  boolean backRegistered;
  private int scrollPosition;
  private ScrollView scroll;
  private TextView navTitle, largeTitle;
  private View navRule;

  @Override
  protected void onResume() {
    super.onResume();
    if (settings != null && (screen.equals("home") || screen.equals("setup"))) {
      if (scroll != null) scrollPosition = scroll.getScrollY();
      build();
    }
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    settings = new KeyboardSettings(this);
    regular = inter(400);
    medium = inter(500);
    semibold = inter(600);
    bold = inter(700);
    if (state != null) {
      screen = state.getString("screen", "home");
      scrollPosition = state.getInt("scroll", 0);
      ArrayList<String> saved = state.getStringArrayList("stack");
      if (saved != null) stack = saved;
    }
    build();
  }

  private Typeface inter(int weight) {
    return new Typeface.Builder(getAssets(), "fonts/Inter.ttf")
        .setFontVariationSettings("'wght' " + weight)
        .build();
  }

  @Override
  public void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putString("screen", screen);
    state.putInt("scroll", scroll == null ? 0 : scroll.getScrollY());
    state.putStringArrayList("stack", stack);
  }

  /**
   * Registers the Android 13+ OnBackInvokedCallback only while inside a sub-page so the root
   * Settings screen keeps Android's native predictive back-to-home animation.
   */
  private void syncBackCallback() {
    boolean subpage = !stack.isEmpty();
    if (subpage && !backRegistered) {
      getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(
              android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
      backRegistered = true;
    } else if (!subpage && backRegistered) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
      backRegistered = false;
    }
  }

  @Override
  protected void onDestroy() {
    if (backRegistered) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
      backRegistered = false;
    }
    super.onDestroy();
  }

  /**
   * Fallback for Android 13–15 devices and OEM gesture skins (such as OriginOS) that disable
   * system predictive back or dispatch edge-swipe back through Activity.onBackPressed().
   */
  @Override
  @SuppressWarnings("deprecation")
  @android.annotation.SuppressLint("GestureBackNavigation")
  public void onBackPressed() {
    if (!stack.isEmpty()) {
      navigateBack();
      return;
    }
    super.onBackPressed();
  }

  private void navigateBack() {
    if (stack.isEmpty()) {
      finish();
      return;
    }
    screen = stack.remove(stack.size() - 1);
    scrollPosition = 0;
    build(-1);
  }

  private void open(String page) {
    stack.add(screen);
    screen = page;
    scrollPosition = 0;
    build(1);
  }

  /** Rebuilds the current screen in place, keeping its scroll position. */
  private void refresh() {
    scrollPosition = scroll == null ? 0 : scroll.getScrollY();
    build();
  }

  private int dp(float value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private int hairline() {
    return Math.max(1, Math.round(getResources().getDisplayMetrics().density / 3));
  }

  /** The round glass of an iOS 26 bar button: a raised white disc in light mode, smoked in dark. */
  private GradientDrawable glassCircle() {
    GradientDrawable d = new GradientDrawable();
    d.setShape(GradientDrawable.OVAL);
    d.setColor(dark ? 0xff2a2a2d : 0xfffdfdfd);
    d.setStroke(Math.max(1, dp(0.7f)), dark ? 0x2effffff : 0x12000000);
    return d;
  }

  private GradientDrawable shape(int color, float radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  /** The iOS cell highlight: a flat grey while pressed that fades out on release. */
  private Drawable highlight() {
    StateListDrawable states = new StateListDrawable();
    states.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(PRESSED));
    states.addState(new int[] {}, new ColorDrawable(Color.TRANSPARENT));
    states.setExitFadeDuration(260);
    return states;
  }

  private LinearLayout column() {
    LinearLayout v = new LinearLayout(this);
    v.setOrientation(LinearLayout.VERTICAL);
    return v;
  }

  private TextView text(String value, float size, int color, Typeface face) {
    TextView v = new TextView(this);
    v.setText(value);
    v.setTextSize(size);
    v.setTextColor(color);
    v.setTypeface(face);
    v.setIncludeFontPadding(false);
    v.setLineSpacing(dp(2), 1);
    return v;
  }

  private void palette() {
    dark =
        (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    INK = dark ? 0xffffffff : 0xff000000;
    SECONDARY = dark ? 0xff98989f : 0xff8a8a8e;
    GROUND = dark ? 0xff000000 : 0xfff2f2f7;
    CARD = dark ? 0xff1c1c1e : 0xffffffff;
    RULE = dark ? 0xff38383a : 0xffc6c6c8;
    ACCENT = dark ? 0xff0a84ff : 0xff007aff;
    GREEN = dark ? 0xff30d158 : 0xff34c759;
    RED = dark ? 0xffff453a : 0xffff3b30;
    CHEVRON = dark ? 0xff5a5a5f : 0xffc4c4c7;
    PRESSED = dark ? 0xff3a3a3c : 0xffd1d1d6;
    SWITCH_OFF = dark ? 0xff39393d : 0xffe9e9eb;
  }

  private void build() {
    build(0);
  }

  /** Draws the current screen; direction 1 pushes it in from the right, -1 returns to it. */
  private void build(int direction) {
    palette();
    LinearLayout shell = column();
    shell.setBackgroundColor(GROUND);
    setContentView(shell);
    syncBackCallback();
    shell.setOnApplyWindowInsetsListener(
        (v, insets) -> {
          android.graphics.Insets bars =
              insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
          shell.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return insets;
        });
    shell.requestApplyInsets();
    WindowInsetsController controller = getWindow().getDecorView().getWindowInsetsController();
    if (controller != null)
      controller.setSystemBarsAppearance(
          dark
              ? 0
              : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                  | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
          WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
              | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);

    boolean inline = screen.startsWith("choice:") || screen.equals("appearance");
    FrameLayout bar = new FrameLayout(this);
    shell.addView(bar, new LinearLayout.LayoutParams(-1, dp(56)));
    // iOS 26: Back is a round glass button holding only the chevron, in the label colour.
    if (!stack.isEmpty()) {
      FrameLayout back = new FrameLayout(this);
      back.setBackground(glassCircle());
      if (!dark) {
        back.setElevation(dp(3));
        back.setOutlineAmbientShadowColor(0x30000000);
        back.setOutlineSpotShadowColor(0x30000000);
      }
      back.addView(new Glyph("back", INK), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
      back.setContentDescription(getString(R.string.back_settings));
      back.setFocusable(true);
      back.setOnClickListener(v -> navigateBack());
      back.setOnTouchListener(
          (v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN)
              v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(160).start();
            else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
              v.animate().scaleX(1).scaleY(1).setDuration(220).start();
            return false;
          });
      FrameLayout.LayoutParams bp =
          new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.START | Gravity.CENTER_VERTICAL);
      bp.setMarginStart(dp(14));
      bar.addView(back, bp);
    }
    navTitle = text(titleOf(screen), 17, INK, semibold);
    navTitle.setSingleLine();
    navTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
    navTitle.setMaxWidth(getResources().getDisplayMetrics().widthPixels - 2 * dp(14 + 44 + 12));
    navTitle.setAlpha(inline ? 1 : 0);
    bar.addView(navTitle, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    navRule = new View(this);
    navRule.setBackgroundColor(RULE);
    navRule.setAlpha(0);
    bar.addView(navRule, new FrameLayout.LayoutParams(-1, hairline(), Gravity.BOTTOM));

    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setClipToPadding(false);
    scroll.setVerticalScrollBarEnabled(false);
    shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    content = column();
    content.setPadding(dp(16), 0, dp(16), dp(44));
    scroll.addView(content);
    largeTitle = text(titleOf(screen), 32, INK, bold);
    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
    tp.setMargins(dp(4), dp(2), dp(4), dp(4));
    if (!inline) content.addView(largeTitle, tp);
    if (screen.startsWith("choice:")) choiceScreen(screen.substring(7));
    else
      switch (screen) {
        case "setup":
          setup();
          break;
        case "language":
          language();
          break;
        case "keyboard":
          keyboardScreen();
          break;
        case "appearance":
          appearanceScreen();
          break;
        case "dictation":
          dictation();
          break;
        default:
          home();
      }
    scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> updateBar(y, inline));
    scroll.post(
        () -> {
          scroll.scrollTo(0, scrollPosition);
          updateBar(scroll.getScrollY(), inline);
        });
    if (direction != 0) {
      float width = getResources().getDisplayMetrics().widthPixels;
      scroll.setTranslationX(direction > 0 ? width : -width * 0.3f);
      scroll
          .animate()
          .translationX(0)
          .setDuration(direction > 0 ? 380 : 300)
          .setInterpolator(new PathInterpolator(0.2f, 0.9f, 0.2f, 1f))
          .start();
      bar.setAlpha(0.3f);
      bar.animate().alpha(1).setDuration(260).start();
    }
  }

  /** The small title and the bar's hairline appear once the large title scrolls under the bar. */
  private void updateBar(int y, boolean inline) {
    if (inline) {
      navRule.setAlpha(y > 0 ? 1 : 0);
      return;
    }
    float edge = largeTitle.getBottom() - dp(10);
    float progress = Math.max(0, Math.min(1, (y - edge + dp(16)) / dp(16)));
    navTitle.setAlpha(progress);
    navRule.setAlpha(progress);
  }

  private String titleOf(String page) {
    if (page.startsWith("choice:")) return choiceSpec(page.substring(7)).title();
    switch (page) {
      case "setup":
        return getString(R.string.enable_keyboard);
      case "language":
        return getString(R.string.languages_layout);
      case "keyboard":
        return getString(R.string.keyboard);
      case "appearance":
        return getString(R.string.theme_style);
      case "dictation":
        return getString(R.string.dictation);
      default:
        return getString(R.string.settings);
    }
  }

  // ---- Building blocks ----

  /** A line of secondary text under the large title. */
  private void intro(String value) {
    TextView v = text(value, 15, SECONDARY, regular);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(dp(4), dp(2), dp(4), dp(4));
    content.addView(v, lp);
  }

  /** Starts an inset grouped section; an empty header leaves a plain gap, as in iOS Settings. */
  private void section(String header) {
    boolean titled = header != null && !header.isEmpty();
    if (titled) {
      TextView h = text(header.toUpperCase(Locale.getDefault()), 13, SECONDARY, regular);
      h.setLetterSpacing(0.02f);
      LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
      hp.setMargins(dp(16), dp(26), dp(16), dp(8));
      content.addView(h, hp);
    }
    group = column();
    group.setBackground(shape(CARD, 26));
    group.setClipToOutline(true);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, titled ? 0 : dp(24), 0, 0);
    content.addView(group, lp);
  }

  /** Footnote under a section. */
  private void note(String value) {
    TextView v = text(value, 13, SECONDARY, regular);
    v.setLineSpacing(dp(2.5f), 1);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(dp(16), dp(8), dp(16), 0);
    content.addView(v, lp);
  }

  /** Separator above a row, inset to the row's text as on iOS. */
  private void divider(boolean icon) {
    if (group.getChildCount() == 0) return;
    View line = new View(this);
    line.setBackgroundColor(RULE);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, hairline());
    lp.setMarginStart(dp(icon ? 62 : 16));
    group.addView(line, lp);
  }

  private void row(String title, String value, String description, Runnable action, boolean destructive) {
    row(null, 0, title, value, description, action, destructive);
  }

  private void row(
      String icon,
      int tint,
      String title,
      String value,
      String description,
      Runnable action,
      boolean destructive) {
    divider(icon != null);
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(icon != null ? 16 : 16), dp(11), dp(14), dp(11));
    row.setMinimumHeight(dp(52));
    if (icon != null) {
      LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(30), dp(30));
      ip.setMarginEnd(dp(16));
      row.addView(new Tile(icon, tint), ip);
    }
    LinearLayout labels = column();
    row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
    labels.addView(text(title, 16.5f, destructive ? RED : INK, regular));
    if (!description.isEmpty()) {
      TextView d = text(description, 13, SECONDARY, regular);
      LinearLayout.LayoutParams dp3 = new LinearLayout.LayoutParams(-1, -2);
      dp3.setMargins(0, dp(4), 0, 0);
      labels.addView(d, dp3);
    }
    if (!value.isEmpty()) {
      TextView detail = text(value, 16, SECONDARY, regular);
      detail.setSingleLine();
      detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
      detail.setMaxWidth(getResources().getDisplayMetrics().widthPixels * 2 / 5);
      detail.setPadding(dp(12), 0, dp(4), 0);
      row.addView(detail);
    }
    if (action != null) {
      if (!destructive) {
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(14), dp(22));
        cp.setMarginStart(dp(4));
        row.addView(new Glyph("chevron", CHEVRON), cp);
      }
      row.setBackground(highlight());
      row.setFocusable(true);
      row.setOnClickListener(v -> action.run());
    }
    group.addView(row);
  }

  /** A row of a choice list: the selected one carries a checkmark. */
  private void checkRow(String title, boolean checked, Runnable action) {
    divider(false);
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(16), dp(11), dp(16), dp(11));
    row.setMinimumHeight(dp(50));
    row.addView(text(title, 16.5f, INK, regular), new LinearLayout.LayoutParams(0, -2, 1));
    Glyph check = new Glyph("check", ACCENT);
    check.setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
    row.addView(check, new LinearLayout.LayoutParams(dp(22), dp(22)));
    row.setBackground(highlight());
    row.setFocusable(true);
    row.setContentDescription(title);
    row.setSelected(checked);
    row.setOnClickListener(v -> action.run());
    group.addView(row);
  }

  private void toggle(String title, String key, boolean fallback) {
    divider(false);
    LinearLayout row = new LinearLayout(this);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(16), dp(10), dp(14), dp(10));
    row.setMinimumHeight(dp(52));
    row.addView(text(title, 16.5f, INK, regular), new LinearLayout.LayoutParams(0, -2, 1));
    IosSwitch control = new IosSwitch();
    control.setChecked(settings.enabled(key, fallback));
    control.setContentDescription(title);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
    sp.setMarginStart(dp(12));
    row.addView(control, sp);
    group.addView(row);
    control.setOnCheckedChangeListener(
        (button, value) -> settings.prefs.edit().putBoolean(key, value).apply());
  }

  /** A slider with its current value on the right, as in iOS Display and Accessibility. */
  private void timing(
      String title, String key, int fallback, int min, int max, String unit, String description) {
    divider(false);
    LinearLayout block = column();
    block.setPadding(dp(16), dp(14), dp(16), dp(6));
    group.addView(block);
    LinearLayout header = new LinearLayout(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    block.addView(header);
    header.addView(text(title, 16.5f, INK, regular), new LinearLayout.LayoutParams(0, -2, 1));
    TextView value = text(settings.number(key, fallback) + " " + unit, 16, SECONDARY, regular);
    value.setFontFeatureSettings("tnum");
    header.addView(value);
    if (!description.isEmpty()) {
      TextView d = text(description, 13, SECONDARY, regular);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.setMargins(0, dp(5), 0, 0);
      block.addView(d, lp);
    }
    SeekBar slider = new SeekBar(this);
    slider.setMin(min);
    slider.setMax(max);
    slider.setProgress(settings.number(key, fallback));
    slider.setPadding(dp(13), 0, dp(13), 0);
    // iOS 26 thumbs are capsules, like the switch knob.
    GradientDrawable thumb = new GradientDrawable();
    thumb.setColor(Color.WHITE);
    thumb.setCornerRadius(dp(12));
    thumb.setStroke(Math.max(1, dp(0.6f)), dark ? 0x00000000 : 0x26000000);
    thumb.setSize(dp(38), dp(24));
    slider.setThumb(thumb);
    slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
    slider.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xff48484a : 0xffd1d1d6));
    slider.setContentDescription(title);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, dp(40));
    sp.setMargins(-dp(13), dp(6), -dp(13), 0);
    block.addView(slider, sp);
    LinearLayout footer = new LinearLayout(this);
    footer.setGravity(Gravity.CENTER_VERTICAL);
    block.addView(footer);
    footer.addView(
        text(min + "–" + max + " " + unit, 12, SECONDARY, regular),
        new LinearLayout.LayoutParams(0, -2, 1));
    TextView reset = text(getString(R.string.default_value), 14, ACCENT, regular);
    reset.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
    reset.setMinHeight(dp(40));
    reset.setPadding(dp(12), 0, 0, 0);
    reset.setContentDescription(getString(R.string.default_accessibility, title, fallback, unit));
    footer.addView(reset);
    reset.setOnClickListener(v -> slider.setProgress(fallback));
    slider.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int progress, boolean user) {
            value.setText(progress + " " + unit);
            settings.prefs.edit().putInt(key, progress).apply();
          }
        });
  }

  // ---- Choice lists ----

  private record Choice(String title, String[] names, String[] values, String selected) {}

  private Choice choiceSpec(String key) {
    switch (key) {
      case "interface":
        {
          List<Languages.Language> translated = Languages.interfaceLanguages();
          String[] names = new String[translated.size() + 1], values = new String[names.length];
          names[0] = getString(R.string.follow_system);
          values[0] = "";
          for (int i = 0; i < translated.size(); i++) {
            names[i + 1] = translated.get(i).name();
            values[i + 1] = translated.get(i).speech();
          }
          android.os.LocaleList chosen = getSystemService(LocaleManager.class).getApplicationLocales();
          String current = "";
          if (!chosen.isEmpty()) {
            Languages.Language language = Languages.forLocale(chosen.get(0).toLanguageTag());
            if (language != null) current = language.speech();
          }
          return new Choice(getString(R.string.interface_language), names, values, current);
        }
      case "theme":
        return new Choice(getString(R.string.theme),
            new String[] {getString(R.string.follow_system), getString(R.string.light), getString(R.string.dark)},
            new String[] {"system", "light", "dark"}, settings.text("theme", "system"));
      case "style":
        return new Choice(getString(R.string.style),
            new String[] {getString(R.string.style_standard), getString(R.string.liquid_glass)},
            new String[] {"standard", "glass"}, settings.text("style", "standard"));
      case "skin":
        return new Choice(getString(R.string.skin_tone),
            new String[] {getString(R.string.skin_default), getString(R.string.light), getString(R.string.medium_light),
                getString(R.string.medium), getString(R.string.medium_dark), getString(R.string.dark)},
            new String[] {"", "🏻", "🏼", "🏽", "🏾", "🏿"}, settings.text("skin", ""));
      default:
        {
          // layout_<language>
          Languages.Language language = Languages.get(key.substring(key.indexOf('_') + 1));
          if (language == null) language = settings.current();
          String[] layouts = language.layouts().toArray(new String[0]);
          String chosen = settings.text(key, layouts[0]);
          return new Choice(getString(R.string.layout), layouts, layouts, chosen);
        }
    }
  }

  /** A row that opens a choice list and shows the current choice. */
  private void choiceRow(String key) {
    Choice c = choiceSpec(key);
    String value = c.names()[0];
    for (int i = 0; i < c.values().length; i++) if (c.values()[i].equals(c.selected())) value = c.names()[i];
    row(c.title(), value, "", () -> open("choice:" + key), false);
  }

  private void choiceScreen(String key) {
    section(null);
    choiceChecks(key);
    if (key.startsWith("layout_")) note(getString(R.string.dictionary_switch));
  }

  /** Theme and style side by side, so the keyboard's look can be switched back and forth. */
  private void appearanceScreen() {
    section(getString(R.string.theme));
    choiceChecks("theme");
    section(getString(R.string.style));
    choiceChecks("style");
  }

  /** One checkmark row per option of a choice list, saving the tapped one. */
  private void choiceChecks(String key) {
    Choice c = choiceSpec(key);
    for (int i = 0; i < c.values().length; i++) {
      String value = c.values()[i];
      checkRow(
          c.names()[i],
          value.equals(c.selected()),
          () -> {
            if (key.equals("interface")) {
              getSystemService(LocaleManager.class)
                  .setApplicationLocales(android.os.LocaleList.forLanguageTags(value));
              return;
            } else settings.prefs.edit().putString(key, value).apply();
            refresh();
          });
    }
  }

  private String enabledLanguageNames() {
    return String.join(
        ", ",
        settings.languages().stream()
            .map(code -> Languages.get(code).name())
            .collect(java.util.stream.Collectors.toList()));
  }

  /**
   * The one list of typing languages: the globe and a held space bar cycle through the checked
   * ones, and the keyboard types in whichever is current. At least one stays checked.
   */
  private void languageChecks() {
    List<String> enabled = settings.languages();
    for (Languages.Language language : Languages.ALL) {
      boolean on = enabled.contains(language.code());
      checkRow(
          language.name(),
          on,
          () -> {
            List<String> next = new ArrayList<>(settings.languages());
            if (on) next.remove(language.code());
            else next.add(language.code());
            if (next.isEmpty()) {
              Toast.makeText(this, R.string.select_one_language, Toast.LENGTH_SHORT).show();
              return;
            }
            settings.setLanguages(next);
            refresh();
          });
    }
  }

  // ---- Screens ----

  private String versionName() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (Exception e) {
      return "";
    }
  }

  private void home() {
    // The keyboard's own card, like the account card at the top of iOS Settings.
    section(null);
    LinearLayout hero = new LinearLayout(this);
    hero.setGravity(Gravity.CENTER_VERTICAL);
    hero.setPadding(dp(16), dp(14), dp(14), dp(14));
    hero.setBackground(highlight());
    hero.addView(new Tile("mark", 0xff191b20), new LinearLayout.LayoutParams(dp(58), dp(58)));
    LinearLayout copy = column();
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
    cp.setMargins(dp(14), 0, dp(8), 0);
    hero.addView(copy, cp);
    copy.addView(text("Keyboard iOS", 20, INK, semibold));
    TextView status =
        text(
            selected() ? getString(R.string.keyboard_active) : getString(R.string.keyboard_activate),
            13.5f,
            selected() ? SECONDARY : ACCENT,
            regular);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
    sp.setMargins(0, dp(4), 0, 0);
    copy.addView(status, sp);
    hero.addView(new Glyph("chevron", CHEVRON), new LinearLayout.LayoutParams(dp(14), dp(22)));
    hero.setFocusable(true);
    hero.setOnClickListener(v -> open("setup"));
    group.addView(hero);

    section(null);
    row("globe", BLUE, getString(R.string.languages_layout), enabledLanguageNames(), "",
        () -> open("language"), false);
    row("keyboard", GREY, getString(R.string.keyboard), "", "", () -> open("keyboard"), false);
    row("mic", RED, getString(R.string.dictation),
        !settings.enabled("dictation", true)
            ? getString(R.string.off)
            : microphone() ? "Google" : getString(R.string.permission_needed),
        "", () -> open("dictation"), false);

    section(null);
    row("lock", BLUE, getString(R.string.privacy_title), "", "",
        () -> startActivity(new Intent(this, PrivacyActivity.class)), false);
    row("sparkle", PURPLE, getString(R.string.open_source_licenses), "", "",
        () -> startActivity(new Intent(this, LicensesActivity.class)), false);
    note("Keyboard iOS " + versionName());
  }

  private void language() {
    intro(getString(R.string.language_intro));
    section(getString(R.string.interface_language));
    choiceRow("interface");
    section(getString(R.string.typing_languages));
    languageChecks();
    note(getString(R.string.language_cycle_note));
    // A layout row for each checked language that offers more than one.
    boolean layouts = false;
    for (String code : settings.languages()) {
      Languages.Language language = Languages.get(code);
      if (language.layouts().size() < 2) continue;
      if (!layouts) section(getString(R.string.layout));
      layouts = true;
      String key = "layout_" + code;
      row(language.name(), settings.text(key, language.layouts().get(0)), "",
          () -> open("choice:" + key), false);
    }
    if (layouts) note(getString(R.string.dictionary_switch));
    if (settings.languages().contains("vi")) {
      section(Languages.get("vi").name());
      note(getString(R.string.telex_note));
    }
  }

  private void keyboardScreen() {
    section(getString(R.string.suggestion_strip));
    toggle(getString(R.string.show_suggestions), "suggestions", true);
    toggle(getString(R.string.conservative_correction), "autocorrect", true);
    if (settings.languages().contains("vi"))
      toggle(getString(R.string.vi_auto_marks), "vi_auto_marks", false);
    toggle(getString(R.string.offer_clipboard), "clipboard_suggest", true);
    note(getString(R.string.suggestions_note));

    section(getString(R.string.text));
    toggle(getString(R.string.auto_caps), "auto_caps", true);
    toggle(getString(R.string.double_space), "double_space", true);
    toggle(getString(R.string.key_preview), "key_preview", true);

    section(getString(R.string.appearance));
    Choice style = choiceSpec("style");
    row(
        getString(R.string.theme_style),
        style.names()[style.values()[1].equals(style.selected()) ? 1 : 0],
        "",
        () -> open("appearance"),
        false);
    toggle(getString(R.string.number_row), "number_row", false);
    timing(getString(R.string.height), "height", KeyboardSettings.DEFAULT_HEIGHT, 75, 115, "%", getString(R.string.height_note));

    section(getString(R.string.feedback));
    toggle(getString(R.string.vibration), "haptic", false);
    toggle(getString(R.string.key_sound), "sound", false);

    section("Emoji");
    choiceRow("skin");
    row(
        getString(R.string.emoji_font),
        new java.io.File(getFilesDir(), "emoji-font.ttf").exists()
            ? getString(R.string.custom)
            : getString(R.string.system),
        getString(R.string.import_font_note),
        this::fontOptions,
        false);
  }


  private boolean microphone() {
    return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
        == android.content.pm.PackageManager.PERMISSION_GRANTED;
  }

  private void dictation() {
    intro(getString(R.string.dictation_intro));
    section(getString(R.string.speech_recognition));
    toggle(getString(R.string.microphone_dictation), "dictation", true);
    row(
        getString(R.string.microphone_permission),
        microphone() ? getString(R.string.granted) : getString(R.string.grant),
        "",
        microphone()
            ? null
            : () -> requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, 31),
        false);
    row(
        getString(R.string.speech_approval),
        settings.enabled(MicPermissionActivity.CONSENT_KEY, false)
            ? getString(R.string.approved)
            : getString(R.string.unapproved),
        getString(R.string.revoke_approval),
        () -> {
          settings.prefs.edit().remove(MicPermissionActivity.CONSENT_KEY).apply();
          refresh();
        },
        false);
    row(
        getString(R.string.recognizer),
        Dictation.available(this) ? Dictation.providerName(this) : getString(R.string.not_installed),
        getString(R.string.external_service),
        () -> Dictation.openSettings(this),
        false);
    note(getString(R.string.dictation_note));
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    refresh();
  }

  private boolean selected() {
    return new android.content.ComponentName(this, KeyboardService.class)
        .flattenToShortString()
        .equals(
            android.provider.Settings.Secure.getString(
                getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD));
  }

  private void setup() {
    intro(getString(R.string.setup_intro));
    note(getString(R.string.setup_warning));
    section(null);
    row("lock", BLUE, getString(R.string.privacy_title), "", getString(R.string.privacy_link_note),
        () -> startActivity(new Intent(this, PrivacyActivity.class)), false);
    section(getString(R.string.setup));
    row(
        getString(R.string.setup_step_enable),
        "",
        getString(R.string.setup_step_note),
        () -> startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)),
        false);
    row(
        getString(R.string.setup_step_select),
        selected() ? getString(R.string.active) : "",
        "",
        () ->
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .showInputMethodPicker(),
        false);
    section(getString(R.string.try_it));
    row(
        getString(R.string.typing_editing),
        "",
        getString(R.string.typing_fields),
        () -> startActivity(new Intent(this, TypingActivity.class)),
        false);
    note(getString(R.string.setup_note));
  }

  private void fontOptions() {
    new AlertDialog.Builder(this)
        .setTitle(getString(R.string.emoji_display))
        .setItems(
            new String[] {getString(R.string.import_font), getString(R.string.system_font)},
            (d, which) -> {
              if (which == 0) {
                Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                pick.setType("*/*");
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(pick, 24);
              } else {
                java.io.File file = new java.io.File(getFilesDir(), "emoji-font.ttf");
                if (file.exists()) file.delete();
                settings
                    .prefs
                    .edit()
                    .putLong("emoji_font_changed", System.currentTimeMillis())
                    .apply();
                build();
              }
            })
        .setNegativeButton(getString(R.string.cancel), null)
        .show();
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != 24 || result != RESULT_OK || data == null || data.getData() == null) return;
    java.io.File temp = new java.io.File(getFilesDir(), "emoji-font-import.tmp");
    try (java.io.InputStream in = getContentResolver().openInputStream(data.getData());
        java.io.FileOutputStream out = new java.io.FileOutputStream(temp)) {
      byte[] buffer = new byte[16384];
      int count, total = 0;
      while ((count = in.read(buffer)) != -1) {
        total += count;
        if (total > 64 * 1024 * 1024)
          throw new java.io.IOException(getString(R.string.font_size_error));
        out.write(buffer, 0, count);
      }
      out.flush();
      new Typeface.Builder(temp).build();
      java.nio.file.Files.move(
          temp.toPath(),
          new java.io.File(getFilesDir(), "emoji-font.ttf").toPath(),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      settings.prefs.edit().putLong("emoji_font_changed", System.currentTimeMillis()).apply();
      Toast.makeText(this, getString(R.string.font_imported), Toast.LENGTH_SHORT).show();
      build();
    } catch (Exception ex) {
      temp.delete();
      Toast.makeText(this, getString(R.string.font_failed), Toast.LENGTH_LONG).show();
    }
  }

  // ---- Controls and icons ----

  /** The iOS switch: a green capsule with a white knob that slides across. */
  private final class IosSwitch extends CompoundButton {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float position;
    private ValueAnimator animator;

    IosSwitch() {
      super(SettingsActivity.this);
      setButtonDrawable(null);
      setBackground(null);
      setClickable(true);
      setFocusable(true);
    }

    @Override
    public void setChecked(boolean checked) {
      boolean changed = checked != isChecked();
      super.setChecked(checked);
      if (animator != null) animator.cancel();
      float target = checked ? 1 : 0;
      if (!changed || !isLaidOut()) {
        position = target;
        invalidate();
        return;
      }
      animator = ValueAnimator.ofFloat(position, target);
      animator.setDuration(240);
      animator.setInterpolator(new PathInterpolator(0.3f, 1.25f, 0.5f, 1f));
      animator.addUpdateListener(
          a -> {
            position = (float) a.getAnimatedValue();
            invalidate();
          });
      animator.start();
    }

    @Override
    protected void onMeasure(int width, int height) {
      setMeasuredDimension(dp(63), dp(28));
    }

    @Override
    public CharSequence getAccessibilityClassName() {
      return Switch.class.getName();
    }

    @Override
    protected void onDraw(Canvas c) {
      // iOS 26: a wider track with a capsule knob instead of a round one.
      float w = getWidth(), h = getHeight(), inset = dp(2);
      float p = Math.max(0, Math.min(1, position));
      paint.setColor(blend(SWITCH_OFF, GREEN, p));
      c.drawRoundRect(0, 0, w, h, h / 2, h / 2, paint);
      float knobH = h - 2 * inset, knobW = dp(38);
      float left = inset + (w - 2 * inset - knobW) * position;
      paint.setColor(Color.WHITE);
      paint.setShadowLayer(dp(2.5f), 0, dp(1f), 0x2a000000);
      c.drawRoundRect(left, inset, left + knobW, inset + knobH, knobH / 2, knobH / 2, paint);
      paint.clearShadowLayer();
    }
  }

  private static int blend(int from, int to, float t) {
    int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t);
    int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
    int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
    int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
    return Color.argb(a, r, g, b);
  }

  /** A single stroked symbol (chevron, back arrow, checkmark) in one colour. */
  private final class Glyph extends View {
    private final String type;
    private final int color;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

    Glyph(String type, int color) {
      super(SettingsActivity.this);
      this.type = type;
      this.color = color;
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas c) {
      float size = Math.min(getWidth(), getHeight());
      c.save();
      c.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
      c.scale(size / 24, size / 24);
      pen.setColor(color);
      pen.setStyle(Paint.Style.STROKE);
      pen.setStrokeCap(Paint.Cap.ROUND);
      pen.setStrokeJoin(Paint.Join.ROUND);
      Path p = new Path();
      switch (type) {
        case "chevron":
          pen.setStrokeWidth(2.6f);
          p.moveTo(8.5f, 4.5f);
          p.lineTo(16, 12);
          p.lineTo(8.5f, 19.5f);
          break;
        case "back":
          pen.setStrokeWidth(2.4f);
          p.moveTo(15.5f, 3.5f);
          p.lineTo(7, 12);
          p.lineTo(15.5f, 20.5f);
          break;
        default:
          pen.setStrokeWidth(2.6f);
          p.moveTo(4.5f, 12.5f);
          p.lineTo(9.8f, 18);
          p.lineTo(20, 6);
      }
      c.drawPath(p, pen);
      c.restore();
    }
  }

  /** A coloured rounded-square icon with a white symbol, as beside each row in iOS Settings. */
  private final class Tile extends View {
    private final String type;
    private final int tint;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    // The app's own icon layers, for the "mark" tile at the top of Settings.
    private final Drawable iconBack, iconFront;
    private final Path corners = new Path();
    private Shader shade;

    Tile(String type, int tint) {
      super(SettingsActivity.this);
      this.type = type;
      this.tint = tint;
      boolean mark = type.equals("mark");
      iconBack = mark ? getDrawable(R.drawable.ic_launcher_background) : null;
      iconFront = mark ? getDrawable(R.drawable.ic_launcher_foreground) : null;
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
      float size = Math.min(w, h), r = size * 0.235f;
      corners.reset();
      corners.addRoundRect(0, 0, size, size, r, r, Path.Direction.CW);
      // iOS 26 Settings icons: a soft light-to-deep fall over the tile's colour.
      shade =
          new LinearGradient(
              0, 0, 0, size, blend(tint, Color.WHITE, 0.2f), blend(tint, Color.BLACK, 0.06f),
              Shader.TileMode.CLAMP);
      if (iconBack != null) {
        int s = Math.round(size), big = Math.round(size * 108 / 72f), off = (s - big) / 2;
        iconBack.setBounds(0, 0, s, s);
        iconFront.setBounds(off, off, off + big, off + big);
      }
    }

    @Override
    protected void onDraw(Canvas c) {
      float size = Math.min(getWidth(), getHeight());
      c.save();
      c.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
      pen.setStyle(Paint.Style.FILL);
      if (iconBack != null) {
        c.save();
        c.clipPath(corners);
        iconBack.draw(c);
        iconFront.draw(c);
        c.restore();
      } else {
        pen.setShader(shade);
        c.drawPath(corners, pen);
        pen.setShader(null);
      }
      if (dark && type.equals("mark")) {
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(Math.max(1, size / 60));
        pen.setColor(0x40ffffff);
        c.drawRoundRect(0.5f, 0.5f, size - 0.5f, size - 0.5f, size * 0.235f, size * 0.235f, pen);
      }
      if (iconBack == null) {
        c.scale(size / 24, size / 24);
        symbol(c);
      }
      c.restore();
    }

    private void stroke(float width) {
      pen.setColor(Color.WHITE);
      pen.setStyle(Paint.Style.STROKE);
      pen.setStrokeWidth(width);
      pen.setStrokeCap(Paint.Cap.ROUND);
      pen.setStrokeJoin(Paint.Join.ROUND);
    }

    private void solid() {
      pen.setColor(Color.WHITE);
      pen.setStyle(Paint.Style.FILL);
    }

    private void symbol(Canvas c) {
      Path p = new Path();
      switch (type) {
        case "keyboard":
          {
            // keyboard.fill: a solid board with the keys cut out of it.
            solid();
            Path board = new Path();
            board.addRoundRect(new RectF(2.4f, 6.2f, 21.6f, 17.8f), 2.8f, 2.8f, Path.Direction.CW);
            Path keys = new Path();
            for (int i = 0; i < 6; i++) key(keys, 4.55f + i * 2.6f, 8.4f, 1.75f);
            for (int i = 0; i < 5; i++) key(keys, 5.85f + i * 2.6f, 11.1f, 1.75f);
            keys.addRoundRect(new RectF(7.6f, 13.85f, 16.4f, 15.6f), 0.7f, 0.7f, Path.Direction.CW);
            board.op(keys, Path.Op.DIFFERENCE);
            c.drawPath(board, pen);
            break;
          }
        case "globe":
          {
            stroke(1.55f);
            float r = 8.1f;
            c.drawCircle(12, 12, r, pen);
            c.drawOval(8.2f, 12 - r, 15.8f, 12 + r, pen);
            c.drawLine(12, 12 - r, 12, 12 + r, pen);
            c.drawLine(12 - r, 12, 12 + r, 12, pen);
            float half = (float) Math.sqrt(r * r - 4.4f * 4.4f);
            p.moveTo(12 - half, 7.6f);
            p.quadTo(12, 8.9f, 12 + half, 7.6f);
            p.moveTo(12 - half, 16.4f);
            p.quadTo(12, 15.1f, 12 + half, 16.4f);
            c.drawPath(p, pen);
            break;
          }
        case "check":
          stroke(2.4f);
          p.moveTo(6.5f, 12.4f);
          p.lineTo(10.4f, 16.3f);
          p.lineTo(17.8f, 8);
          c.drawPath(p, pen);
          break;
        case "textformat":
          {
            solid();
            pen.setTypeface(bold);
            pen.setTextSize(11.5f);
            pen.setTextAlign(Paint.Align.CENTER);
            c.drawText("Aa", 12, 16.1f, pen);
            break;
          }
        case "mic":
          // mic.fill: a solid capsule on its stand.
          solid();
          c.drawRoundRect(8.7f, 2.8f, 15.3f, 14.2f, 3.3f, 3.3f, pen);
          stroke(1.65f);
          p.moveTo(6.1f, 11.2f);
          p.cubicTo(6.1f, 19, 17.9f, 19, 17.9f, 11.2f);
          c.drawPath(p, pen);
          c.drawLine(12, 17.2f, 12, 20.3f, pen);
          c.drawLine(9, 20.5f, 15, 20.5f, pen);
          break;
        case "timer":
          stroke(1.7f);
          c.drawCircle(12, 13.2f, 7.2f, pen);
          c.drawLine(12, 13.2f, 12, 9.4f, pen);
          c.drawLine(10.2f, 3.8f, 13.8f, 3.8f, pen);
          c.drawLine(12, 3.8f, 12, 5.8f, pen);
          break;
        case "contrast":
          stroke(1.7f);
          c.drawCircle(12, 12, 7.6f, pen);
          solid();
          p.addArc(new RectF(4.4f, 4.4f, 19.6f, 19.6f), -90, 180);
          p.close();
          c.drawPath(p, pen);
          break;
        case "smile":
          stroke(1.7f);
          c.drawCircle(12, 12, 8, pen);
          p.moveTo(8.4f, 13.6f);
          p.quadTo(12, 17.6f, 15.6f, 13.6f);
          c.drawPath(p, pen);
          solid();
          c.drawCircle(9.4f, 10, 1.15f, pen);
          c.drawCircle(14.6f, 10, 1.15f, pen);
          break;
        case "lock":
          {
            // lock.fill: shackle over a solid body with a keyhole.
            stroke(2.1f);
            p.moveTo(8.5f, 11);
            p.lineTo(8.5f, 8.2f);
            p.arcTo(new RectF(8.5f, 4.6f, 15.5f, 11.6f), 180, 180);
            p.lineTo(15.5f, 11);
            c.drawPath(p, pen);
            solid();
            Path body = new Path();
            body.addRoundRect(new RectF(5.6f, 10.2f, 18.4f, 20.4f), 2.6f, 2.6f, Path.Direction.CW);
            Path hole = new Path();
            hole.addCircle(12, 14.4f, 1.45f, Path.Direction.CW);
            hole.addRoundRect(new RectF(11.35f, 14.4f, 12.65f, 17.6f), 0.6f, 0.6f, Path.Direction.CW);
            body.op(hole, Path.Op.DIFFERENCE);
            c.drawPath(body, pen);
            break;
          }
        case "sparkle":
          // sparkles: one large, one small and one tiny four-point star.
          solid();
          star(p, 10.2f, 13.4f, 7.4f);
          star(p, 17.8f, 5.6f, 3.3f);
          star(p, 18.4f, 17.6f, 2f);
          c.drawPath(p, pen);
          break;
        case "gear":
          {
            solid();
            Path teeth = new Path();
            teeth.addCircle(12, 12, 6.2f, Path.Direction.CW);
            Matrix turn = new Matrix();
            for (int i = 0; i < 8; i++) {
              Path tooth = new Path();
              tooth.addRoundRect(new RectF(10.6f, 3.2f, 13.4f, 7.5f), 0.8f, 0.8f, Path.Direction.CW);
              turn.setRotate(i * 45, 12, 12);
              tooth.transform(turn);
              teeth.op(tooth, Path.Op.UNION);
            }
            Path hole = new Path();
            hole.addCircle(12, 12, 2.6f, Path.Direction.CW);
            teeth.op(hole, Path.Op.DIFFERENCE);
            c.drawPath(teeth, pen);
            break;
          }
      }
    }

    private void key(Path keys, float x, float y, float size) {
      keys.addRoundRect(new RectF(x, y, x + size, y + size), 0.45f, 0.45f, Path.Direction.CW);
    }

    private void star(Path p, float x, float y, float r) {
      float k = r * 0.14f;
      p.moveTo(x, y - r);
      p.quadTo(x + k, y - k, x + r, y);
      p.quadTo(x + k, y + k, x, y + r);
      p.quadTo(x - k, y + k, x - r, y);
      p.quadTo(x - k, y - k, x, y - r);
      p.close();
    }
  }
}
