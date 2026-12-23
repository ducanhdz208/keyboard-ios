// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import hu.keyboard.proof.IosPage.Accessory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings in the manner of iOS 26: inset grouped lists that scroll under a floating glass back
 * button, pages that push in from the right and follow a back swipe, glass switches, sliders and
 * segmented controls. Every change is saved at once.
 */
public final class SettingsActivity extends Activity {
  /** Names the page to open with; Back then returns to the app before. */
  static final String SCREEN = "screen";

  private KeyboardSettings settings;
  private IosUi ui;
  private Updates updates;
  private final Runnable updated = this::updateChanged;
  private FrameLayout stage;
  private IosPage page;
  private String screen = "home";
  private ArrayList<String> stack = new ArrayList<>();
  /** Scroll position of each page in the stack, restored when Back returns to it. */
  private ArrayList<Integer> offsets = new ArrayList<>();
  private final OnBackInvokedCallback backCallback =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
          ? new BackSwipe()
          : this::navigateBack;
  boolean backRegistered;
  IosSheet donateDialog;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().setDecorFitsSystemWindows(false);
    KeyboardSettings.refreshPhoneLanguage();
    settings = new KeyboardSettings(this);
    ui = new IosUi(this);
    updates = Updates.get(this);
    if (state != null) {
      screen = state.getString("screen", "home");
      ArrayList<String> saved = state.getStringArrayList("stack");
      if (saved != null) stack = saved;
      ArrayList<Integer> positions = state.getIntegerArrayList("offsets");
      if (positions != null) offsets = positions;
    } else if ("dictation".equals(getIntent().getStringExtra(SCREEN))) screen = "dictation";
    stage = new FrameLayout(this);
    stage.setBackgroundColor(ui.ground);
    setContentView(stage);
    WindowInsetsController controller = getWindow().getDecorView().getWindowInsetsController();
    int lightBars =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    if (controller != null) controller.setSystemBarsAppearance(ui.dark ? 0 : lightBars, lightBars);
    replace(state == null ? 0 : state.getInt("scroll", 0));
    updates.listen(updated);
    long last = settings.prefs.getLong("update_checked", 0), now = System.currentTimeMillis();
    if (state == null && (now - last > CHECK_MS || now < last)) checkForUpdate();
    if (state == null) {
      int opens = settings.number("settings_opens", 0) + 1;
      settings.prefs.edit().putInt("settings_opens", opens).apply();
      if (selected() && opens >= 2 && !settings.enabled("donate_prompt_shown", false)) {
        settings.prefs.edit().putBoolean("donate_prompt_shown", true).apply();
        stage.post(this::showDonateDialog);
      }
    }
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (!page.isLaidOut()) return;
    // The keyboard may have been enabled, selected or allowed to record in the meantime.
    if (screen.equals("home") || screen.equals("setup") || screen.equals("dictation")) refresh();
  }

  @Override
  public void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putString("screen", screen);
    state.putInt("scroll", page.scroll.getScrollY());
    state.putStringArrayList("stack", stack);
    state.putIntegerArrayList("offsets", offsets);
  }

  @Override
  protected void onDestroy() {
    updates.unlisten(updated);
    if (donateDialog != null && donateDialog.isShowing()) donateDialog.dismissNow();
    if (backRegistered) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
      backRegistered = false;
    }
    super.onDestroy();
  }

  // ---- Navigation ----

  /**
   * Registers the Android 13+ OnBackInvokedCallback only while inside a sub-page so the root
   * Settings screen keeps Android's native predictive back-to-home animation.
   */
  private void syncBackCallback() {
    boolean subpage = !stack.isEmpty();
    if (subpage && !backRegistered) {
      getOnBackInvokedDispatcher()
          .registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
      backRegistered = true;
    } else if (!subpage && backRegistered) {
      getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
      backRegistered = false;
    }
  }

  /**
   * Fallback for Android 13–15 devices and OEM gesture skins (such as OriginOS) that disable
   * system predictive back or dispatch edge-swipe back through Activity.onBackPressed().
   */
  @Override
  @SuppressWarnings("deprecation")
  @SuppressLint("GestureBackNavigation")
  public void onBackPressed() {
    if (!stack.isEmpty()) {
      navigateBack();
      return;
    }
    super.onBackPressed();
  }

  private void open(String next) {
    settle();
    stack.add(screen);
    offsets.add(page.scroll.getScrollY());
    screen = next;
    changing = null;
    draft = "";
    IosPage front = make(next, 0);
    stage.addView(front);
    under = page;
    page = front;
    slide(1, 0, 480, () -> drop(under));
    syncBackCallback();
  }

  private void navigateBack() {
    if (page.closeMenu()) return;
    if (stack.isEmpty()) {
      finish();
      return;
    }
    settle();
    reveal();
    leave(0);
  }

  /** Puts the previous page under the current one. */
  private void reveal() {
    int last = stack.size() - 1;
    under = make(stack.get(last), offsets.size() > last ? offsets.get(last) : 0);
    stage.addView(under, 0);
    pose(page, under, 0);
  }

  /** Slides the current page off to the right, from as far as a back swipe has taken it. */
  private void leave(float from) {
    IosPage front = page;
    front.leaving = true;
    int last = stack.size() - 1;
    screen = stack.remove(last);
    if (offsets.size() > last) offsets.remove(last);
    page = under;
    syncBackCallback();
    slide(front, page, from, 1, 420, () -> drop(front));
  }

  // The page below the current one, and the slide between the two, while either moves.
  private IosPage under;
  private ValueAnimator sliding;

  private void slide(float from, float to, long duration, Runnable then) {
    slide(page, under, from, to, duration, then);
  }

  private void slide(
      IosPage front, IosPage back, float from, float to, long duration, Runnable then) {
    pose(front, back, from);
    ValueAnimator animator = ValueAnimator.ofFloat(from, to);
    animator.setDuration(duration);
    animator.setInterpolator(IosPage.EASE);
    animator.addUpdateListener(a -> pose(front, back, (float) a.getAnimatedValue()));
    animator.addListener(
        new android.animation.AnimatorListenerAdapter() {
          @Override
          public void onAnimationEnd(android.animation.Animator animation) {
            sliding = null;
            then.run();
            under = null;
          }
        });
    sliding = animator;
    animator.start();
  }

  /** Lays out a push: 0 is the front page in place, 1 is gone to the right. */
  private void pose(IosPage front, IosPage back, float gone) {
    float width = stage.getWidth() > 0 ? stage.getWidth() : getResources().getDisplayMetrics().widthPixels;
    front.setElevation(ui.dp(18));
    front.setTranslationX(width * gone);
    back.setTranslationX(-0.3f * width * (1 - gone));
    back.dim(1 - gone);
  }

  private void drop(IosPage old) {
    stage.removeView(old);
    page.setTranslationX(0);
    page.setElevation(0);
    page.dim(0);
  }

  /** Finishes a slide that is still running, so the next one starts from a page in place. */
  private void settle() {
    if (sliding != null) sliding.end();
  }

  /** Lets the page follow a back swipe, as the edge swipe does on an iPhone. */
  @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private final class BackSwipe implements OnBackAnimationCallback {
    private float startX, gone;
    private boolean swiping;

    @Override
    public void onBackStarted(BackEvent event) {
      settle();
      if (stack.isEmpty()) return;
      startX = event.getTouchX();
      gone = 0;
      swiping = true;
      reveal();
    }

    @Override
    public void onBackProgressed(BackEvent event) {
      if (!swiping) return;
      float moved = Math.abs(event.getTouchX() - startX) / stage.getWidth();
      // A back button reports no position, only progress.
      gone = Float.isNaN(moved) ? event.getProgress() * 0.2f : Math.min(1, moved);
      pose(page, under, gone);
    }

    @Override
    public void onBackCancelled() {
      if (!swiping) return;
      swiping = false;
      IosPage back = under;
      slide(gone, 0, 300, () -> drop(back));
    }

    @Override
    public void onBackInvoked() {
      if (!swiping) {
        navigateBack();
        return;
      }
      swiping = false;
      if (page.closeMenu()) {
        drop(under);
        under = null;
      } else leave(gone);
    }
  }

  /** Rebuilds the current screen in place, keeping its scroll position. */
  private void refresh() {
    settle();
    replace(page.scroll.getScrollY());
  }

  private void replace(int scroll) {
    stage.removeAllViews();
    stage.addView(page = make(screen, scroll));
    syncBackCallback();
  }

  /** Builds a screen; the methods below fill {@link #page}. */
  private IosPage make(String name, int scroll) {
    IosPage current = page;
    IosPage made =
        page =
            new IosPage(
                ui,
                titleOf(name),
                getString(R.string.back_settings),
                name.equals("home") ? null : this::navigateBack);
    if (name.startsWith("choice:")) choiceScreen(name.substring(7));
    else if (name.startsWith("license:")) license(name.substring(8));
    else
      switch (name) {
        case "setup" -> setup();
        case "language" -> language();
        case "keyboard" -> keyboardScreen();
        case "appearance" -> appearanceScreen();
        case "dictation" -> dictation();
        case "privacy" -> privacy();
        case "licenses" -> licenses();
        case "update" -> updateScreen();
        default -> home();
      }
    made.scrollTo(scroll);
    WindowInsets insets = stage.getRootWindowInsets();
    if (insets != null) made.dispatchApplyWindowInsets(insets);
    page = current;
    return made;
  }

  private String titleOf(String name) {
    if (name.startsWith("choice:")) return choiceSpec(name.substring(7)).title();
    if (name.startsWith("license:"))
      for (String[] license : LICENSES)
        if (license[0].equals(name.substring(8))) return license[1];
    return getString(
        switch (name) {
          case "setup" -> R.string.enable_keyboard;
          case "language" -> R.string.languages_layout;
          case "keyboard" -> R.string.keyboard;
          case "appearance" -> R.string.theme_style;
          case "dictation" -> R.string.dictation;
          case "privacy" -> R.string.privacy_title;
          case "licenses" -> R.string.open_source_licenses;
          case "update" -> R.string.updates;
          default -> R.string.settings;
        });
  }

  // ---- Controls bound to a setting ----

  private void toggle(int title, String key, boolean fallback) {
    page.toggle(
        getString(title),
        settings.enabled(key, fallback),
        (button, value) -> settings.prefs.edit().putBoolean(key, value).apply());
  }

  private LinearLayout block() {
    LinearLayout block = ui.column();
    block.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
    block.setClipChildren(false);
    block.setClipToPadding(false);
    return block;
  }

  /** The height slider between a small and a large keyboard, as iOS sets text size. */
  private void height() {
    String title = getString(R.string.height);
    int fallback = KeyboardSettings.DEFAULT_HEIGHT;
    LinearLayout block = block();
    block.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(6));
    page.add(block);
    LinearLayout header = new LinearLayout(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    block.addView(header);
    header.addView(
        ui.text(title, 17, ui.ink, ui.regular), new LinearLayout.LayoutParams(0, -2, 1));
    TextView reset = ui.text(getString(R.string.default_value), 17, ui.link, ui.regular);
    reset.setContentDescription(getString(R.string.default_accessibility, title, fallback, "%"));
    header.addView(reset);
    int now = settings.number("height", fallback);
    TextView value = ui.text(now + " %", 17, ui.secondary, ui.regular);
    value.setFontFeatureSettings("tnum");
    value.setGravity(Gravity.END);
    value.setMinWidth(ui.dp(64));
    header.addView(value);
    reset.setVisibility(now == fallback ? View.INVISIBLE : View.VISIBLE);

    LinearLayout line = new LinearLayout(this);
    line.setGravity(Gravity.CENTER_VERTICAL);
    line.setClipChildren(false);
    line.addView(ui.new Glyph("keyboard", ui.secondary), new LinearLayout.LayoutParams(ui.dp(17), ui.dp(17)));
    LiquidSlider slider =
        new LiquidSlider(
            ui,
            75,
            115,
            fallback,
            now,
            percent -> {
              value.setText(percent + " %");
              reset.setVisibility(percent == fallback ? View.INVISIBLE : View.VISIBLE);
              settings.prefs.edit().putInt("height", percent).apply();
            });
    slider.setContentDescription(title);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -2, 1);
    sp.setMargins(ui.dp(12), 0, ui.dp(12), 0);
    line.addView(slider, sp);
    line.addView(ui.new Glyph("keyboard", ui.secondary), new LinearLayout.LayoutParams(ui.dp(26), ui.dp(26)));
    block.addView(line);
    reset.setOnClickListener(v -> slider.glideTo(fallback));
    reset.setPadding(ui.dp(12), ui.dp(8), ui.dp(4), ui.dp(8));
  }

  /** A titled segmented control for one setting, whose first value is the default. */
  private void tabs(
      LinearLayout block,
      int title,
      String key,
      String[] names,
      String[] spoken,
      String[] values,
      Runnable changed) {
    TextView label = ui.text(getString(title), 17, ui.ink, ui.regular);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, block.getChildCount() == 0 ? 0 : ui.dp(18), 0, ui.dp(10));
    block.addView(label, lp);
    int selected = Math.max(0, List.of(values).indexOf(settings.text(key, values[0])));
    LiquidTabs tabs =
        new LiquidTabs(
            ui,
            names,
            spoken,
            selected,
            index -> {
              settings.prefs.edit().putString(key, values[index]).apply();
              changed.run();
            });
    tabs.setContentDescription(getString(title));
    block.addView(tabs, new LinearLayout.LayoutParams(-1, ui.dp(40)));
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

  /** One checkmark row per option of a choice list, saving the tapped one. */
  private void choiceScreen(String key) {
    Choice c = choiceSpec(key);
    page.section(null);
    List<View> checks = new ArrayList<>();
    for (int i = 0; i < c.values().length; i++) {
      int index = i;
      String value = c.values()[i];
      checks.add(
          page.checkRow(
              c.names()[i],
              value.equals(c.selected()),
              () -> {
                for (View check : checks)
                  check.setVisibility(
                      check == checks.get(index) ? View.VISIBLE : View.INVISIBLE);
                if (key.equals("interface"))
                  getSystemService(LocaleManager.class)
                      .setApplicationLocales(android.os.LocaleList.forLanguageTags(value));
                else settings.prefs.edit().putString(key, value).apply();
              }));
    }
    if (key.startsWith("layout_")) page.note(getString(R.string.dictionary_switch));
  }

  // ---- Screens ----

  private String versionName() {
    try {
      return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (Exception e) {
      return "";
    }
  }

  private String enabledLanguageNames() {
    return settings.languages().stream()
        .map(code -> Languages.get(code).name())
        .collect(java.util.stream.Collectors.joining(", "));
  }

  private void home() {
    page.largeTitle(getString(R.string.settings));
    // The keyboard's own card, like the account card at the top of iOS Settings.
    page.section(null);
    LinearLayout hero = new LinearLayout(this);
    hero.setGravity(Gravity.CENTER_VERTICAL);
    hero.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
    hero.setBackground(ui.highlight());
    hero.addView(ui.new Tile("mark", 0xff191b20), new LinearLayout.LayoutParams(ui.dp(60), ui.dp(60)));
    LinearLayout copy = ui.column();
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
    cp.setMargins(ui.dp(14), 0, ui.dp(8), 0);
    hero.addView(copy, cp);
    copy.addView(ui.text("Keyboard iOS", 20, ui.ink, ui.semibold));
    TextView status =
        ui.text(
            getString(selected() ? R.string.keyboard_active : R.string.keyboard_activate),
            15,
            selected() ? ui.secondary : ui.link,
            ui.regular);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
    sp.setMargins(0, ui.dp(3), 0, 0);
    copy.addView(status, sp);
    hero.addView(ui.new Glyph("chevron", ui.chevron), new LinearLayout.LayoutParams(ui.dp(14), ui.dp(14)));
    hero.setFocusable(true);
    hero.setOnClickListener(v -> open("setup"));
    page.add(hero);

    page.section(null);
    page.row("globe", IosUi.BLUE, getString(R.string.languages_layout), enabledLanguageNames(), "",
        Accessory.PUSH, () -> open("language"));
    page.row("keyboard", IosUi.GREY, getString(R.string.keyboard), "", "",
        Accessory.PUSH, () -> open("keyboard"));
    page.row("mic", IosUi.RED, getString(R.string.dictation),
        !settings.enabled("dictation", true)
            ? getString(R.string.off)
            : microphone() ? "Google" : getString(R.string.permission_needed),
        "", Accessory.PUSH, () -> open("dictation"));

    page.section(null);
    page.row("heart", IosUi.PINK, getString(R.string.donate_title), "",
        getString(R.string.donate_row_subtitle), Accessory.NONE, this::showDonateDialog);

    page.section(null);
    page.row("update", IosUi.GREEN, getString(R.string.updates), updateSummary(), "",
        Accessory.PUSH, () -> open("update"));
    page.row("lock", IosUi.BLUE, getString(R.string.privacy_title), "", "",
        Accessory.PUSH, () -> open("privacy"));
    page.row("sparkle", IosUi.PURPLE, getString(R.string.open_source_licenses), "", "",
        Accessory.PUSH, () -> open("licenses"));
    page.note("Keyboard iOS " + versionName());
  }

  private void language() {
    page.placard("globe", IosUi.BLUE, getString(R.string.languages_layout),
        getString(R.string.language_intro));
    page.section(null);
    Choice c = choiceSpec("interface");
    page.row(c.title(), c.names()[Math.max(0, List.of(c.values()).indexOf(c.selected()))], "",
        Accessory.PUSH, () -> open("choice:interface"));
    page.section(getString(R.string.typing_languages));
    languageChecks();
    page.note(getString(R.string.language_cycle_note));
    // A layout row for each checked language that offers more than one.
    boolean layouts = false;
    for (String code : settings.languages()) {
      Languages.Language language = Languages.get(code);
      if (language.layouts().size() < 2) continue;
      if (!layouts) page.section(getString(R.string.layout));
      layouts = true;
      String key = "layout_" + code;
      page.row(language.name(), settings.text(key, language.layouts().get(0)), "",
          Accessory.PUSH, () -> open("choice:" + key));
    }
    if (layouts) page.note(getString(R.string.dictionary_switch));
    if (settings.languages().contains("vi")) {
      page.section(Languages.get("vi").name());
      page.paragraph(getString(R.string.telex_note), 15);
    }
  }

  /**
   * The one list of typing languages: the globe cycles through the checked ones, and the
   * keyboard types in whichever is current. At least one stays checked.
   */
  private void languageChecks() {
    List<String> enabled = settings.languages();
    for (Languages.Language language : Languages.ALL) {
      boolean on = enabled.contains(language.code());
      page.checkRow(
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

  private void keyboardScreen() {
    boolean vietnamese = settings.languages().contains("vi");
    page.placard("keyboard", IosUi.GREY, getString(R.string.keyboard),
        getString(R.string.keyboard_intro));

    page.section(getString(R.string.appearance));
    page.row(
        getString(R.string.theme_style),
        getString(settings.liquidGlass() ? R.string.liquid_glass : R.string.style_standard),
        "",
        Accessory.PUSH,
        () -> open("appearance"));
    toggle(R.string.number_row, "number_row", false);
    height();

    page.section(getString(R.string.suggestion_strip));
    toggle(R.string.show_suggestions, "suggestions", true);
    toggle(R.string.offer_clipboard, "clipboard_suggest", true);
    page.note(getString(R.string.suggestions_note));

    page.section(getString(R.string.text));
    toggle(R.string.conservative_correction, "autocorrect", true);
    if (vietnamese) toggle(R.string.vi_auto_marks, "vi_auto_marks", false);
    toggle(R.string.auto_caps, "auto_caps", true);
    toggle(R.string.double_space, "double_space", true);
    toggle(R.string.key_preview, "key_preview", true);
    page.note(
        getString(R.string.correction_note)
            + (vietnamese ? " " + getString(R.string.vi_marks_note) : ""));

    page.section(null);
    toggle(R.string.swipe, "swipe", true);
    page.note(getString(R.string.swipe_note));

    page.section(null);
    toggle(R.string.dynamic_targets, "dynamic_targets", true);
    toggle(R.string.show_targets, "show_targets", false);
    page.note(getString(R.string.targets_note));

    page.section(null);
    toggle(R.string.learn_typing, "learn_typing", true);
    page.note(getString(R.string.learn_note));

    page.section("Emoji");
    LinearLayout skin = block();
    String[] tones = {"", "🏻", "🏼", "🏽", "🏾", "🏿"}, hands = new String[tones.length];
    for (int i = 0; i < tones.length; i++) hands[i] = "👋" + tones[i];
    String[] spoken = {
      getString(R.string.skin_default), getString(R.string.light), getString(R.string.medium_light),
      getString(R.string.medium), getString(R.string.medium_dark), getString(R.string.dark)
    };
    tabs(skin, R.string.skin_tone, "skin", hands, spoken, tones, () -> {});
    page.add(skin);
    boolean custom = new java.io.File(getFilesDir(), "emoji-font.ttf").exists();
    View[] row = new View[1];
    row[0] =
        page.row(
            getString(R.string.emoji_font),
            getString(custom ? R.string.custom : R.string.system),
            "",
            Accessory.MENU,
            () ->
                page.showMenu(
                    row[0],
                    new IosPage.MenuItem(getString(R.string.system_font), !custom, this::resetFont),
                    new IosPage.MenuItem(getString(R.string.import_font), custom, this::pickFont)));

    page.section(getString(R.string.feedback));
    toggle(R.string.vibration, "haptic", false);
    toggle(R.string.key_sound, "sound", false);
  }

  /** Theme and style under a live picture of the keyboard, so the two can be compared. */
  private void appearanceScreen() {
    page.section(null);
    LinearLayout block = block();
    block.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(18));
    KeyboardPreview preview = new KeyboardPreview(ui);
    Runnable sync =
        () -> {
          String theme = settings.text("theme", "system");
          preview.show(theme.equals("system") ? ui.dark : theme.equals("dark"), settings.liquidGlass());
        };
    sync.run();
    block.addView(preview);
    tabs(
        block,
        R.string.theme,
        "theme",
        new String[] {getString(R.string.system), getString(R.string.light), getString(R.string.dark)},
        null,
        new String[] {"system", "light", "dark"},
        sync);
    tabs(
        block,
        R.string.style,
        "style",
        new String[] {getString(R.string.style_standard), getString(R.string.liquid_glass)},
        null,
        new String[] {"standard", "glass"},
        sync);
    page.add(block);
  }

  private boolean microphone() {
    return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
        == android.content.pm.PackageManager.PERMISSION_GRANTED;
  }

  private void dictation() {
    page.placard("mic", IosUi.RED, getString(R.string.dictation), getString(R.string.dictation_intro));
    page.section(null);
    toggle(R.string.microphone_dictation, "dictation", true);
    page.note(getString(R.string.dictation_note));

    page.section(getString(R.string.online_model));
    secretRow(
        Secret.GOOGLE, R.string.online_key, R.string.online_wrong, R.string.online_remove,
        keyState == 0 ? "" : getString(keyState), this::checkKey, () -> keyState = 0);
    toggle(R.string.online_smart, OnlineDictation.CORRECT, true);
    page.note(getString(R.string.online_note));

    page.section(getString(R.string.speech_recognition));
    boolean approved = settings.enabled(MicPermissionActivity.CONSENT_KEY, false);
    page.row(
        getString(R.string.recognizer),
        Dictation.available(this) ? Dictation.providerName(this) : getString(R.string.not_installed),
        getString(R.string.external_service),
        Accessory.LEAVE,
        () -> Dictation.openSettings(this));
    page.row(
        getString(R.string.microphone_permission),
        getString(microphone() ? R.string.granted : R.string.grant),
        "",
        microphone() ? Accessory.NONE : Accessory.PUSH,
        microphone()
            ? null
            : () ->
                requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, 31));
    page.row(
        getString(R.string.speech_approval),
        getString(approved ? R.string.approved : R.string.unapproved),
        approved ? getString(R.string.revoke_approval) : "",
        Accessory.NONE,
        !approved
            ? null
            : () -> {
              settings.prefs.edit().remove(MicPermissionActivity.CONSENT_KEY).apply();
              refresh();
            });
  }

  /** The secret that is being replaced, and what was entered so far, for when the page is drawn anew. */
  private Secret changing;
  private String draft = "";

  /**
   * A text field for a key or token. Once saved, only its last letters are shown, and a menu changes or
   * removes it.
   *
   * @param state what is known about the saved one
   */
  private void secretRow(
      Secret secret, int title, int wrong, int remove, String state, Runnable saved, Runnable removed) {
    String there = secret.read(this);
    if (!there.isEmpty() && changing != secret) {
      View[] row = new View[1];
      row[0] =
          page.row(
              getString(title),
              "•••• " + there.substring(there.length() - 4),
              state,
              Accessory.MENU,
              () ->
                  page.showMenu(
                      row[0],
                      new IosPage.MenuItem(
                          getString(R.string.secret_change),
                          false,
                          () -> {
                            changing = secret;
                            draft = "";
                            refresh();
                          }),
                      new IosPage.MenuItem(
                          getString(remove),
                          false,
                          () -> {
                            secret.forget(this);
                            removed.run();
                            refresh();
                          })));
      return;
    }
    EditText field = new EditText(this);
    field.setContentDescription(getString(title));
    field.setHint(getString(R.string.secret_hint));
    field.setHintTextColor(ui.chevron);
    // Shown as it is entered, but treated like a password: nothing is learned or corrected.
    field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
    field.setSingleLine(true);
    ui.style(field, 17, ui.ink, ui.regular);
    field.setBackground(null);
    field.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
    field.setText(draft);
    field.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence text, int start, int before, int count) {}

          @Override
          public void afterTextChanged(Editable text) {
            draft = text.toString();
          }
        });
    Runnable save =
        () -> {
          String found = secret.find(field.getText().toString());
          if (found.isEmpty()) {
            Toast.makeText(this, wrong, Toast.LENGTH_LONG).show();
            return;
          }
          secret.save(this, found);
          changing = null;
          draft = "";
          WindowInsetsController controller = field.getWindowInsetsController();
          if (controller != null) controller.hide(WindowInsets.Type.ime());
          saved.run();
        };
    field.setOnEditorActionListener(
        (view, action, event) -> {
          save.run();
          return true;
        });
    page.row(getString(title), "", "", Accessory.NONE, null);
    page.add(field);
    page.button(getString(R.string.secret_save), save);
  }

  // ---- Updates ----

  /** At most one check a day on its own. */
  private static final long CHECK_MS = 20 * 60 * 60 * 1000L;
  /** GitHub's page for a new token, filled in; the user picks the repository. */
  private static final String NEW_TOKEN =
      "https://github.com/settings/personal-access-tokens/new"
          + "?name=Keyboard+iOS+updates&target_name=ducanhdz208&expires_in=366&contents=read";

  private void checkForUpdate() {
    String token = Secret.GITHUB.read(this);
    if (token.isEmpty()) return;
    settings.prefs.edit().putLong("update_checked", System.currentTimeMillis()).apply();
    updates.check(token, versionName());
  }

  private void updateChanged() {
    if (screen.equals("update") || screen.equals("home")) refresh();
  }

  /** The version to update to, or this one's. */
  private String updateSummary() {
    return updates.state() == Updates.State.AVAILABLE
        ? getString(R.string.update_to, updates.version())
        : versionName();
  }

  private void updateScreen() {
    page.placard("update", IosUi.GREEN, getString(R.string.updates), getString(R.string.updates_intro));
    page.section(null);
    page.row(getString(R.string.update_version), versionName(), "", Accessory.NONE, null);
    Updates.State state = updates.state();
    boolean install =
        state == Updates.State.AVAILABLE || state == Updates.State.DOWNLOADING || state == Updates.State.CONFIRMING;
    if (!Secret.GITHUB.read(this).isEmpty()) {
      Runnable update = () -> updates.install(Secret.GITHUB.read(this));
      if (state == Updates.State.AVAILABLE)
        page.button(getString(R.string.update_to, updates.version()), update);
      else
        page.row(
            install ? getString(R.string.update_to, updates.version()) : getString(R.string.update_check),
            switch (state) {
              case IDLE, AVAILABLE -> "";
              case CHECKING -> getString(R.string.online_checking);
              case CURRENT -> getString(R.string.update_current);
              case DOWNLOADING -> updates.percent() + " %";
              case CONFIRMING -> getString(R.string.update_confirm);
              case REFUSED -> getString(R.string.update_refused);
              case OFFLINE -> getString(R.string.update_offline);
              case FAILED -> getString(R.string.update_failed);
            },
            "",
            Accessory.NONE,
            install ? update : this::checkForUpdate);
    }
    news(install);
    page.section("GitHub");
    secretRow(
        Secret.GITHUB, R.string.update_token, R.string.update_wrong, R.string.update_remove, "",
        this::tokenSaved, updates::reset);
    page.row(getString(R.string.update_create), "", "", Accessory.LEAVE, this::newToken);
    page.note(getString(R.string.update_note));
  }

  /** What is new in the version to update to, or in this one. */
  private void news(boolean coming) {
    boolean vietnamese = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("vi");
    String text =
        coming
            ? updates.news(getString(vietnamese ? R.string.language_vi : R.string.language_en))
            : getString(R.string.whats_new);
    if (text.isEmpty()) return;
    page.section(getString(R.string.whats_new_in, coming ? updates.version() : versionName()));
    TextView news = ui.text(text, 15, ui.ink, ui.regular);
    news.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
    page.add(news);
  }

  private void tokenSaved() {
    updates.reset();
    refresh();
    checkForUpdate();
  }

  private void newToken() {
    try {
      startActivity(
          new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(NEW_TOKEN)));
    } catch (android.content.ActivityNotFoundException noBrowser) {
      Toast.makeText(this, NEW_TOKEN, Toast.LENGTH_LONG).show();
    }
  }

  /** What Google said about the key; 0 before it was asked. */
  private int keyState;

  /** Asks Google at once whether the key that was entered works. */
  private void checkKey() {
    String key = Secret.GOOGLE.read(this);
    keyState = R.string.online_checking;
    refresh();
    OnlineDictation.check(
        key,
        reason -> {
          keyState =
              switch (reason) {
                case 0 -> R.string.online_works;
                case OnlineDictation.KEY_REFUSED -> R.string.online_refused;
                case OnlineDictation.LIMIT_REACHED -> R.string.online_works;
                default -> R.string.online_saved;
              };
          if (!isDestroyed() && screen.equals("dictation")) refresh();
        });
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
    page.placard("mark", 0, getString(R.string.enable_keyboard), getString(R.string.setup_intro));
    page.section(getString(R.string.setup));
    page.row(
        getString(R.string.setup_step_enable),
        "",
        getString(R.string.setup_step_note),
        Accessory.LEAVE,
        () -> startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)));
    page.row(
        getString(R.string.setup_step_select),
        selected() ? getString(R.string.active) : "",
        "",
        selected() ? Accessory.CHECK : Accessory.MENU,
        () ->
            ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .showInputMethodPicker());
    page.note(getString(R.string.setup_warning));
    page.section(null);
    page.row("lock", IosUi.BLUE, getString(R.string.privacy_title), "", "",
        Accessory.PUSH, () -> open("privacy"));
    page.section(getString(R.string.try_it));
    page.row(
        getString(R.string.typing_editing),
        "",
        getString(R.string.typing_fields),
        Accessory.PUSH,
        () -> startActivity(new Intent(this, TypingActivity.class)));
    page.note(getString(R.string.setup_note));
  }

  /** Offline explanation of local typing, external speech and Android's IME warning. */
  private void privacy() {
    page.placard("lock", IosUi.BLUE, getString(R.string.privacy_title),
        getString(R.string.privacy_link_note));
    for (String part : getString(R.string.privacy_summary).split("\n\n")) {
      String[] lines = part.split("\n", 2);
      page.section(lines[0]);
      page.paragraph(lines[lines.length - 1], 15);
    }
  }

  /** License texts travel with the APK and can be read without a network connection. */
  private static final String[][] LICENSES = {
    {"NOTICE.txt", "Keyboard iOS"},
    {"GPL-3.0-only.txt", "GNU GPL 3.0"},
    {"Apache-2.0.txt", "Apache License 2.0"},
    {"OFL-1.1.txt", "SIL Open Font License 1.1"},
    {"Unicode-3.0.txt", "Unicode License 3.0"}
  };

  private void licenses() {
    page.placard("sparkle", IosUi.PURPLE, getString(R.string.open_source_licenses),
        getString(R.string.licenses_intro));
    page.section(null);
    for (String[] license : LICENSES)
      page.row(license[1], "", "", Accessory.PUSH, () -> open("license:" + license[0]));
  }

  private void license(String file) {
    page.section(null);
    TextView text = page.paragraph("", 13);
    text.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);
    text.setLinkTextColor(ui.link);
    try (var input = getAssets().open("licenses/" + file)) {
      text.setText(new String(input.readAllBytes(), StandardCharsets.UTF_8).strip());
    } catch (java.io.IOException error) {
      throw new IllegalStateException("Missing bundled license", error);
    }
  }

  // ---- Emoji font ----

  private void pickFont() {
    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    pick.setType("*/*");
    pick.addCategory(Intent.CATEGORY_OPENABLE);
    startActivityForResult(pick, 24);
  }

  private void resetFont() {
    java.io.File file = new java.io.File(getFilesDir(), "emoji-font.ttf");
    if (file.exists()) file.delete();
    settings.prefs.edit().putLong("emoji_font_changed", System.currentTimeMillis()).apply();
    refresh();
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
      refresh();
    } catch (Exception ex) {
      temp.delete();
      Toast.makeText(this, getString(R.string.font_failed), Toast.LENGTH_LONG).show();
    }
  }

  // ---- Support / VietQR ----

  private static final String DONATE_BANK = "TECHCOMBANK";
  private static final String DONATE_HOLDER = "TRUONG CONG DUC ANH";
  private static final String DONATE_ACCOUNT_DISPLAY = "3602 0920 08";
  private static final String DONATE_ACCOUNT_RAW = "3602092008";
  // Static Techcombank VietQR (Napas 247) Version 6 matrix (41x41), rendered offline on Canvas.
  private static final String[] VIETQR_MATRIX = {
    "11111110001001100101001110100001001111111",
    "10000010101011110100001010111000001000001",
    "10111010000111010110011100001000001011101",
    "10111010110000101000001010111110101011101",
    "10111010000010010010000100011001001011101",
    "10000010110110011110110011011010001000001",
    "11111110101010101010101010101010101111111",
    "00000000010100010000111100000000100000000",
    "11111011100101011110100101011110110101010",
    "00010100010100100001001110100101001010001",
    "01110011100000010010110011010010010000010",
    "00101100010110110000011010110010000010000",
    "11001111001010010010100010111110110101110",
    "01110001000000111001011100000001001011001",
    "01000010111111000100101001110010010111010",
    "01101001001100001010011010110010000010010",
    "00111111111111001110100001011000110101110",
    "10100101110001100101011110100011001010010",
    "00011011110011110100101011010010000010100",
    "10101000101111010110010010010010100010010",
    "00000011101000111000100011011110110101100",
    "10110001001010010011011100100001001010001",
    "00100010111000011010010010011010110010110",
    "00110100111010010011010010010001100010010",
    "11000111100011011110100101001110110101110",
    "10100001001000100001011110100001001010000",
    "01101110001000010010000011110110110110000",
    "10000001111010100000011010010010101010010",
    "00100110000110010010100011011000110101100",
    "11111101011001111001011000100001001010001",
    "10000111111110000110111000011010110000010",
    "10101100101100001010010000111011001110001",
    "10001110111110101110100001011110111111110",
    "00000000110001100101011110100001100010000",
    "11111110101011111100110010010101101011000",
    "10000010011111010111110000010010100010011",
    "10111010101000101000000001011000111111100",
    "10111010111010010011111110100010010101001",
    "10111010101000011010010011010010101010000",
    "10000010111010110010110010001011110010010",
    "11111110110000111110100001001110010011100"
  };

  private void showDonateDialog() {
    if (isFinishing() || isDestroyed()) return;
    if (donateDialog != null && donateDialog.isShowing()) donateDialog.dismissNow();
    IosSheet sheet = donateDialog =
        new IosSheet(ui, getString(R.string.donate_title), getString(R.string.done));
    sheet.content.setGravity(Gravity.CENTER_HORIZONTAL);
    TextView message = ui.text(getString(R.string.donate_message), 15, ui.secondary, ui.regular);
    message.setGravity(Gravity.CENTER);
    sheet.content.addView(message, new LinearLayout.LayoutParams(-1, -2));

    // White in dark mode too: scanners need the contrast.
    LinearLayout code = ui.column();
    code.setGravity(Gravity.CENTER_HORIZONTAL);
    code.setPadding(ui.dp(16), ui.dp(18), ui.dp(16), ui.dp(18));
    code.setBackground(ui.shape(Color.WHITE, 26));
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
    cp.setMargins(0, ui.dp(18), 0, 0);
    sheet.content.addView(code, cp);
    TextView bank = ui.text(DONATE_BANK, 15, 0xffe51f28, ui.bold);
    bank.setLetterSpacing(0.04f);
    code.addView(bank, new LinearLayout.LayoutParams(-2, -2));
    LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(ui.dp(208), ui.dp(208));
    qp.setMargins(0, ui.dp(8), 0, ui.dp(8));
    code.addView(new QrView(), qp);
    code.addView(
        ui.text(DONATE_HOLDER, 17, 0xff000000, ui.semibold),
        new LinearLayout.LayoutParams(-2, -2));
    TextView account = ui.text(DONATE_ACCOUNT_DISPLAY, 15, 0xff6c6c70, ui.regular);
    account.setFontFeatureSettings("tnum");
    LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
    ap.setMargins(0, ui.dp(3), 0, 0);
    code.addView(account, ap);

    sheet.action(R.string.donate_save_qr, true, this::saveDonateQrImage);
    sheet.action(R.string.donate_copy_account, false, this::copyDonateAccount);
    sheet.show();
  }

  private int copyDonateAccount() {
    getSystemService(android.content.ClipboardManager.class)
        .setPrimaryClip(android.content.ClipData.newPlainText(DONATE_BANK, DONATE_ACCOUNT_RAW));
    return R.string.donate_account_copied;
  }

  /** Writes the QR picture to Photos and returns the message that says how it went. */
  private int saveDonateQrImage() {
    int w = 1080, h = 1360;
    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bmp);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    c.drawColor(0xfff2f2f7);
    p.setColor(Color.WHITE);
    c.drawRoundRect(72, 72, w - 72, h - 72, 56, 56, p);

    p.setTypeface(ui.bold);
    p.setTextAlign(Paint.Align.CENTER);
    p.setTextSize(46);
    p.setColor(0xffe51f28);
    c.drawText(DONATE_BANK, w / 2f, 190, p);

    c.save();
    c.translate(160, 240);
    drawQrMatrix(c, 760, 760, new Paint());
    c.restore();

    p.setTypeface(ui.bold);
    p.setTextSize(40);
    p.setColor(0xff111111);
    c.drawText(DONATE_HOLDER, w / 2f, 1085, p);

    p.setTypeface(ui.medium);
    p.setTextSize(38);
    p.setColor(0xff555558);
    c.drawText(DONATE_ACCOUNT_DISPLAY, w / 2f, 1150, p);

    p.setTypeface(ui.regular);
    p.setTextSize(28);
    p.setColor(0xff8a8a8e);
    c.drawText("VietQR · Napas 247 · Keyboard iOS", w / 2f, 1225, p);

    android.content.ContentValues values = new android.content.ContentValues();
    values.put(
        android.provider.MediaStore.Images.Media.DISPLAY_NAME,
        "Keyboard-iOS-VietQR-" + System.currentTimeMillis() + ".png");
    values.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
    values.put(
        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
        android.os.Environment.DIRECTORY_PICTURES + "/Keyboard iOS");
    values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 1);
    android.net.Uri uri = null;
    try {
      uri =
          getContentResolver()
              .insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
      if (uri == null) throw new java.io.IOException("No MediaStore URI");
      try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
        if (out == null || !bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
          throw new java.io.IOException("PNG write failed");
      }
      values.clear();
      values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0);
      getContentResolver().update(uri, values, null, null);
      return R.string.donate_qr_saved;
    } catch (Exception ex) {
      if (uri != null) getContentResolver().delete(uri, null, null);
      return R.string.donate_qr_save_failed;
    } finally {
      bmp.recycle();
    }
  }

  private static void drawQrMatrix(Canvas c, int w, int h, Paint ink) {
    int n = VIETQR_MATRIX.length;
    int quiet = 2;
    int total = n + 2 * quiet;
    float size = Math.min(w, h);
    float left0 = (w - size) / 2f, top0 = (h - size) / 2f;
    ink.setStyle(Paint.Style.FILL);
    ink.setColor(Color.WHITE);
    c.drawRect(0, 0, w, h, ink);
    ink.setColor(Color.BLACK);
    for (int r = 0; r < n; r++) {
      String row = VIETQR_MATRIX[r];
      float y0 = Math.round(top0 + (r + quiet) * size / total);
      float y1 = Math.round(top0 + (r + quiet + 1) * size / total);
      for (int col = 0; col < n; col++) {
        if (row.charAt(col) == '1') {
          float x0 = Math.round(left0 + (col + quiet) * size / total);
          float x1 = Math.round(left0 + (col + quiet + 1) * size / total);
          c.drawRect(x0, y0, x1, y1, ink);
        }
      }
    }
  }

  private final class QrView extends View {
    private final Paint ink = new Paint();

    QrView() {
      super(SettingsActivity.this);
      setBackgroundColor(Color.WHITE);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas c) {
      drawQrMatrix(c, getWidth(), getHeight(), ink);
    }
  }
}
