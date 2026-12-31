// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.*;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.*;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import hu.keyboard.proof.ui.IosPage.Accessory;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;
import hu.keyboard.proof.dictation.Dictation;
import hu.keyboard.proof.dictation.OnlineDictation;
import hu.keyboard.proof.emoji.EmojiCatalog;
import hu.keyboard.proof.keyboard.KeyboardPreview;
import hu.keyboard.proof.typing.Tally;
import hu.keyboard.proof.typing.TextReplacements;
import hu.keyboard.proof.typing.TypingMemory;
import hu.keyboard.proof.ui.IosPage;
import hu.keyboard.proof.ui.IosSheet;
import hu.keyboard.proof.ui.IosUi;
import hu.keyboard.proof.ui.LiquidSlider;
import hu.keyboard.proof.ui.LiquidTabs;
import hu.keyboard.proof.update.Channel;
import hu.keyboard.proof.update.Updates;
import hu.keyboard.proof.vietnamese.Telex;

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
  final OnBackInvokedCallback backCallback =
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
          ? new BackSwipe()
          : this::navigateBack;
  boolean backRegistered;
  IosSheet donateDialog;
  /** For what takes too long on the main thread, one after the other. It goes on when the phone is turned meanwhile. */
  private static final ExecutorService WORK = Executors.newSingleThreadExecutor(task -> new Thread(task, "settings"));
  private final android.content.SharedPreferences.OnSharedPreferenceChangeListener settingsChanged =
      (prefs, key) -> {
        if ("emoji_font_changed".equals(key) && screen.equals("keyboard")) refresh();
        else if (TextReplacements.CHANGED_KEY.equals(key)) loadReplacements();
      };

  /** The shortcuts, or null as long as they have not been read. */
  private TextReplacements replacements;
  /** The sheet in which a shortcut is added or changed; {@code old} is null for a new one. */
  record Editing(IosSheet sheet, String old, EditText phrase, EditText shortcut) {}

  Editing editing;
  private String replacementSearch = "";
  /** Where the page was before the phone was turned. Without its list it is too short to be scrolled there. */
  private int restoredScroll;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    KeyboardSettings.refreshPhoneLanguage();
    settings = new KeyboardSettings(this);
    ui = new IosUi(this);
    updates = Updates.get(this);
    if (state != null) {
      screen = state.getString(SCREEN, screen);
      ArrayList<String> saved = state.getStringArrayList("stack");
      if (saved != null) stack = saved;
      ArrayList<Integer> positions = state.getIntegerArrayList("offsets");
      if (positions != null) offsets = positions;
      replacementSearch = state.getString("search", "");
      restoredScroll = state.getInt("scroll", 0);
    } else if ("dictation".equals(getIntent().getStringExtra(SCREEN))) screen = "dictation";
    stage = new FrameLayout(this);
    stage.setBackgroundColor(ui.ground);
    setContentView(stage);
    Window window = getWindow();
    window.setDecorFitsSystemWindows(false);
    WindowInsetsController controller = window.getInsetsController();
    int lightBars =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    if (controller != null) controller.setSystemBarsAppearance(ui.dark ? 0 : lightBars, lightBars);
    replace(state == null ? 0 : state.getInt("scroll", 0));
    settings.prefs.registerOnSharedPreferenceChangeListener(settingsChanged);
    loadReplacements();
    String[] entry = state == null ? null : state.getStringArray("entry");
    if (entry != null) stage.post(() -> showReplacementSheet(entry[0], entry[1], entry[2]));
    updates.listen(updated);
    Secret.dropToken(this);
    long last = settings.prefs.getLong("update_checked", 0), now = System.currentTimeMillis();
    boolean due = now - last > CHECK_MS || now < last;
    if (state == null && due && settings.enabled(CHECK, true)) checkForUpdate();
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
    if (java.util.Set.of("home", "setup", "dictation", "update").contains(screen)) refresh();
  }

  @Override
  public void onSaveInstanceState(Bundle state) {
    super.onSaveInstanceState(state);
    state.putString(SCREEN, screen);
    state.putInt("scroll", page.position());
    state.putStringArrayList("stack", stack);
    state.putIntegerArrayList("offsets", offsets);
    state.putString("search", replacementSearch);
    // What was entered and not yet saved comes back with the sheet.
    if (editing != null && !editing.sheet().isClosing())
      state.putStringArray(
          "entry",
          new String[] {
            editing.old(), editing.phrase().getText().toString(), editing.shortcut().getText().toString()
          });
  }

  @Override
  protected void onDestroy() {
    updates.unlisten(updated);
    settings.prefs.unregisterOnSharedPreferenceChangeListener(settingsChanged);
    if (sliding != null) {
      sliding.removeAllListeners(); // What comes after the slide would build a page that nobody sees.
      sliding.cancel();
      sliding = null;
    }
    if (donateDialog != null && donateDialog.isShowing()) donateDialog.dismissNow();
    if (editing != null && editing.sheet().isShowing()) editing.sheet().dismissNow();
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
    dropDraft();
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
    dropDraft();
    syncBackCallback();
    slide(front, page, from, 1, 420, () -> drop(front));
  }

  // The page below the current one, and the slide between the two, while either moves.
  private IosPage under;
  private ValueAnimator sliding;
  /** The page was to be drawn anew while a back swipe held it, which has to end first. */
  private boolean outdated;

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
            catchUp();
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
        catchUp();
      } else leave(gone);
    }
  }

  /** Rebuilds the current screen in place, keeping its scroll position. A back swipe comes first. */
  void refresh() {
    settle();
    if (under != null) outdated = true;
    else replace(page.position());
  }

  /** Rebuilds whatever a back swipe has led to, if something has changed meanwhile. */
  private void catchUp() {
    if (!outdated) return;
    outdated = false;
    refresh();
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
        case "score" -> score();
        case "update" -> updateScreen();
        case "replacements" -> replacementsScreen();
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
          case "score" -> R.string.score;
          case "update" -> R.string.updates;
          case "replacements" -> R.string.text_replacement;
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

  /** A titled segmented control for one setting. */
  private void tabs(
      LinearLayout block,
      int title,
      String key,
      String fallback,
      String[] names,
      String[] spoken,
      String[] values,
      Runnable changed) {
    TextView label = ui.text(getString(title), 17, ui.ink, ui.regular);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, block.getChildCount() == 0 ? 0 : ui.dp(18), 0, ui.dp(10));
    block.addView(label, lp);
    int selected = Math.max(0, List.of(values).indexOf(settings.text(key, fallback)));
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
      case KeyboardSettings.VI_INPUT:
        {
          String chosen = settings.vietnameseMode() == Telex.Mode.VNI ? "vni" : "telex";
          return new Choice(
              getString(R.string.vi_input), new String[] {"Telex", "VNI"}, new String[] {"telex", "vni"}, chosen);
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
  }

  // ---- Screens ----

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
    copy.addView(ui.text(getString(R.string.ime_name), 20, ui.ink, ui.semibold));
    TextView status =
        ui.text(
            getString(selected() ? R.string.active : R.string.keyboard_activate),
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
            : microphone() ? listens() : getString(R.string.permission_needed),
        "", Accessory.PUSH, () -> open("dictation"));

    page.section(null);
    page.row("heart", IosUi.PINK, getString(R.string.donate_title), "", "",
        Accessory.NONE, this::showDonateDialog);

    page.section(null);
    page.row("update", IosUi.GREEN, getString(R.string.updates), updateSummary(), "",
        Accessory.PUSH, () -> open("update"));
    page.row("lock", IosUi.BLUE, getString(R.string.privacy_title), "", "",
        Accessory.PUSH, () -> open("privacy"));
    page.row("sparkle", IosUi.PURPLE, getString(R.string.open_source_licenses), "", "",
        Accessory.PUSH, () -> open("licenses"));
  }

  /** Who takes dictation. */
  private String listens() {
    android.content.ComponentName service = Dictation.service(this);
    boolean google =
        !Secret.GOOGLE.read(this).isEmpty() || (service != null && service.getPackageName().startsWith("com.google."));
    return google ? "Google" : Dictation.available(this) ? Dictation.providerName(this) : getString(R.string.not_installed);
  }

  private void language() {
    page.placard("globe", IosUi.BLUE, getString(R.string.languages_layout));
    page.section(null);
    Choice c = choiceSpec("interface");
    page.row(c.title(), c.names()[Math.max(0, List.of(c.values()).indexOf(c.selected()))], "",
        Accessory.PUSH, () -> open("choice:interface"));
    page.section(getString(R.string.typing_languages));
    languageChecks();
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
    if (settings.languages().contains("vi")) vietnameseInput();
  }

  /**
   * The way Vietnamese is typed, and it at a glance: every letter and tone over the keys that make it. The z in Telex
   * and the 0 in VNI take a tone away.
   */
  private void vietnameseInput() {
    page.section(null);
    Choice way = choiceSpec(KeyboardSettings.VI_INPUT);
    String name = way.names()[List.of(way.values()).indexOf(way.selected())];
    page.row(way.title(), name, "", Accessory.PUSH, () -> open("choice:" + KeyboardSettings.VI_INPUT));
    boolean vni = settings.vietnameseMode() == Telex.Mode.VNI;
    page.section(name);
    LinearLayout block = block();
    page.add(block);
    String[] lines =
        vni
            ? new String[] {"â 6, ă 8, ê 6, ô 6, ơ 7, ư 7, đ 9", "á 1, à 2, ả 3, ã 4, ạ 5, a 0"}
            : new String[] {"â aa, ă aw, ê ee, ô oo, ơ ow, ư w, đ dd", "á s, à f, ả r, ã x, ạ j, a z"};
    block.setContentDescription(String.join(", ", lines));
    for (String line : lines) {
      LinearLayout row = new LinearLayout(this);
      row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      if (block.getChildCount() > 0) lp.topMargin = ui.dp(14);
      block.addView(row, lp);
      String[] pairs = line.split(", ");
      for (int i = 0; i < 7; i++) {
        LinearLayout cell = ui.column();
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        if (i >= pairs.length) continue;
        String[] pair = pairs[i].split(" ");
        cell.addView(ui.text(pair[0], 22, ui.ink, ui.regular), new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams kp = new LinearLayout.LayoutParams(-2, -2);
        kp.topMargin = ui.dp(2);
        cell.addView(ui.text(pair[1], 13, ui.secondary, ui.regular), kp);
      }
    }
    if (vni) page.note(getString(R.string.vni_note));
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
    page.placard("keyboard", IosUi.GREY, getString(R.string.keyboard));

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
    page.toggle(
        getString(R.string.offer_clipboard),
        settings.enabled("clipboard_suggest", true),
        (button, value) -> settings.setClipboardHistory(value));
    page.note(getString(R.string.clipboard_note));

    page.section(getString(R.string.text));
    toggle(R.string.auto_correct, "autocorrect", true);
    if (vietnamese) toggle(R.string.vi_auto_marks, "vi_auto_marks", false);
    toggle(R.string.auto_caps, "auto_caps", true);
    toggle(R.string.double_space, "double_space", true);
    toggle(R.string.key_preview, "key_preview", true);
    page.row(
        getString(R.string.text_replacement),
        replacements == null ? "" : String.valueOf(replacements.size()),
        "",
        Accessory.PUSH,
        () -> open("replacements"));

    page.section(null);
    toggle(R.string.swipe, "swipe", true);
    if (vietnamese) page.note(getString(R.string.swipe_note));

    page.section(null);
    toggle(R.string.dynamic_targets, "dynamic_targets", true);
    toggle(R.string.show_targets, "show_targets", false);
    page.note(getString(R.string.targets_note));

    page.section(null);
    View[] score = new View[1];
    page.toggle(
        getString(R.string.learn_typing),
        settings.enabled("learn_typing", true),
        (button, value) -> {
          settings.prefs.edit().putBoolean("learn_typing", value).apply();
          if (!value) TypingMemory.delete(this);
          IosPage.show(score[0], value);
        });
    score[0] = page.row(getString(R.string.score), "", "", Accessory.PUSH, () -> open("score"));
    IosPage.show(score[0], settings.enabled("learn_typing", true));
    page.note(getString(R.string.learn_note));

    page.section("Emoji");
    LinearLayout skin = block();
    String[] tones = {"", "🏻", "🏼", "🏽", "🏾", "🏿"}, hands = new String[tones.length];
    for (int i = 0; i < tones.length; i++) hands[i] = "👋" + tones[i];
    String[] spoken = {
      getString(R.string.skin_default), getString(R.string.light), getString(R.string.medium_light),
      getString(R.string.medium), getString(R.string.medium_dark), getString(R.string.dark)
    };
    tabs(skin, R.string.skin_tone, "skin", "", hands, spoken, tones, () -> {});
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

  /** How the typing went with this version and the ones before it. */
  private void score() {
    page.placard("keyboard", IosUi.GREY, getString(R.string.score));
    List<Tally.Counts> versions = TypingMemory.score(this).versions();
    String installed = Updates.installed(this);
    // Right after an update only the versions before have numbers.
    if (versions.isEmpty() || !versions.get(0).version().equals(installed)) {
      page.section(getString(R.string.score_version, installed));
      page.paragraph(getString(R.string.score_empty), 15);
    }
    for (Tally.Counts counts : versions) {
      page.section(getString(R.string.score_version, counts.version()));
      number(R.string.score_backspaces, String.format(getResources().getConfiguration().getLocales().get(0), "%.1f", counts.backspacesPerHundred()));
      number(R.string.score_corrected, Math.round(counts.correctedPercent()) + "%");
      number(R.string.score_undone, Math.round(counts.undonePercent()) + "%");
      number(R.string.score_words, String.format(getResources().getConfiguration().getLocales().get(0), "%,d", counts.words()));
    }
    if (!versions.isEmpty()) page.note(getString(R.string.score_note));
  }

  private void number(int title, String value) {
    page.row(getString(title), value, "", Accessory.NONE, null);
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
        "system",
        new String[] {getString(R.string.system), getString(R.string.light), getString(R.string.dark)},
        null,
        new String[] {"system", "light", "dark"},
        sync);
    tabs(
        block,
        R.string.style,
        "style",
        KeyboardSettings.DEFAULT_STYLE,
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
    page.placard("mic", IosUi.RED, getString(R.string.dictation));
    page.section(null);
    toggle(R.string.microphone_dictation, "dictation", true);
    if (!microphone())
      page.row(getString(R.string.microphone_permission), getString(R.string.grant), "", Accessory.PUSH,
          this::askMicrophone);
    if (settings.enabled(MicPermissionActivity.CONSENT_KEY, false))
      page.button(
          getString(R.string.withdraw_consent),
          () -> {
            settings.prefs.edit().remove(MicPermissionActivity.CONSENT_KEY).apply();
            refresh();
          });

    page.section(getString(R.string.online_model));
    secret(
        new SecretEntry(
            Secret.GOOGLE,
            R.string.online_key,
            R.string.secret_hint,
            R.string.online_wrong,
            R.string.online_get,
            "https://aistudio.google.com/apikey",
            keyState,
            this::checkKey,
            () -> {
              keyChecks++; // What Google says about it no longer counts.
              keyState = 0;
            }));
    toggle(R.string.online_smart, OnlineDictation.CORRECT, true);
    page.note(getString(R.string.online_note));

    page.section(getString(R.string.speech_recognition));
    page.row(
        getString(R.string.recognizer),
        Dictation.available(this) ? Dictation.providerName(this) : getString(R.string.not_installed),
        "",
        Accessory.LEAVE,
        () -> Dictation.openSettings(this));
  }

  /**
   * A key or token to enter: what it is called, the hint in its field, what to say to something else, where to
   * get one, what is known about the saved one (or 0), and what happens after one was saved or removed.
   */
  public record SecretEntry(
      Secret secret, int title, int hint, int wrong, int get, String address, int state, Runnable saved, Runnable removed) {}

  /** Whether the key is being replaced, and what was entered so far, for when the page is drawn anew. */
  private boolean changing;
  private String draft = "";

  /** Whoever leaves the page has not entered a key after all. */
  private void dropDraft() {
    changing = false;
    draft = "";
    replacementSearch = "";
  }

  public void secret(SecretEntry entry) {
    if (entry.secret().read(this).isEmpty() || changing) secretField(entry);
    else secretRow(entry);
  }

  /** The saved key, of which only the last letters are shown, with a menu to change or remove it. */
  private void secretRow(SecretEntry entry) {
    String there = entry.secret().read(this);
    View[] row = new View[1];
    row[0] =
        page.row(
            getString(entry.title()),
            "•••• " + there.substring(there.length() - 4),
            entry.state() == 0 ? "" : getString(entry.state()),
            Accessory.MENU,
            () ->
                page.showMenu(
                    row[0],
                    new IosPage.MenuItem(
                        getString(R.string.secret_change),
                        false,
                        () -> {
                          changing = true;
                          draft = "";
                          refresh();
                        }),
                    new IosPage.MenuItem(
                        getString(R.string.online_remove),
                        false,
                        () -> {
                          entry.secret().forget(this);
                          entry.removed().run();
                          refresh();
                        })));
  }

  /** A text field for the key, and where to get one. */
  private void secretField(SecretEntry entry) {
    EditText field = new EditText(this);
    field.setContentDescription(getString(entry.title()));
    field.setHint(getString(entry.hint()));
    field.setHintTextColor(ui.chevron);
    // Shown as it is entered, but treated like a password: nothing is learned or corrected.
    field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    // Android then hides the page from those who watch a shared screen.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
      field.setContentSensitivity(View.CONTENT_SENSITIVITY_SENSITIVE);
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
          String found = entry.secret().find(field.getText().toString());
          if (found.isEmpty()) {
            Toast.makeText(this, entry.wrong(), Toast.LENGTH_LONG).show();
            return;
          }
          entry.secret().save(this, found);
          dropDraft();
          WindowInsetsController controller = field.getWindowInsetsController();
          if (controller != null) controller.hide(WindowInsets.Type.ime());
          entry.saved().run();
        };
    field.setOnEditorActionListener(
        (view, action, event) -> {
          save.run();
          return true;
        });
    page.add(field);
    page.button(getString(R.string.secret_save), save);
    page.row(getString(entry.get()), "", "", Accessory.LEAVE, () -> browse(entry.address()));
  }

  // ---- Updates ----

  private static final String PROJECT = "https://github.com/ducanhdz208/keyboard-ios";
  /** The setting for a check when the settings open, at most once a day. */
  private static final String CHECK = "update_auto";
  private static final long CHECK_MS = 20 * 60 * 60 * 1000L;

  public void checkForUpdate() {
    if (updates.check(Updates.installed(this)))
      settings.prefs.edit().putLong("update_checked", System.currentTimeMillis()).apply();
  }

  /** The row that tells how much of a version is there, as long as that is all that changes; else null. */
  private View downloading;

  private void updateChanged() {
    boolean goesOn = updates.state() == Updates.State.DOWNLOADING;
    if (screen.equals("update") && goesOn && downloading != null) IosPage.value(downloading, updates.percent() + " %");
    // The first page says nothing about a download.
    else if (screen.equals("update") || screen.equals("home") && !goesOn) refresh();
  }

  /** The version to update to, or this one's. */
  private String updateSummary() {
    return updates.state() == Updates.State.AVAILABLE
        ? getString(R.string.update_to, updates.version())
        : Updates.installed(this);
  }

  private void updateScreen() {
    page.placard("update", IosUi.GREEN, getString(R.string.updates));
    page.section(null);
    page.row(getString(R.string.update_version), Updates.installed(this), "", Accessory.NONE, null);
    Updates.State state = updates.state();
    boolean install =
        state == Updates.State.AVAILABLE
            || state == Updates.State.DOWNLOADING
            || state == Updates.State.READY
            || state == Updates.State.CONFIRMING;
    String title = install ? getString(R.string.update_to, updates.version()) : getString(R.string.update_check);
    Runnable action = install ? updates::install : this::checkForUpdate;
    String progress =
        switch (state) {
          case IDLE, AVAILABLE, READY -> "";
          case CHECKING -> getString(R.string.online_checking);
          case CURRENT -> getString(R.string.update_current);
          case DOWNLOADING -> updates.percent() + " %";
          case CONFIRMING -> getString(R.string.update_confirm);
          case OFFLINE -> getString(R.string.update_offline);
          case FAILED -> getString(R.string.update_failed);
        };
    View row = progress.isEmpty() ? page.button(title, action) : page.row(title, progress, "", Accessory.NONE, action);
    downloading = state == Updates.State.DOWNLOADING ? row : null;
    toggle(R.string.update_auto, CHECK, true);
    Channel.settings(this, page);
    news(install);
  }

  /** What is new in the version to update to, or in this one. */
  private void news(boolean coming) {
    LocaleList locales = getResources().getConfiguration().getLocales();
    Languages.Language locale = locales.isEmpty() ? null : Languages.forLocale(locales.get(0).toLanguageTag());
    String text;
    if (coming) {
      text = locale == null ? "" : updates.news(locale.name());
      if (text.isEmpty()) text = updates.news(getString(R.string.language_en));
    } else {
      text = getString(R.string.whats_new);
    }
    if (text.isEmpty()) return;
    page.section(getString(R.string.whats_new_in, coming ? updates.version() : Updates.installed(this)));
    TextView news = ui.text(text, 15, ui.ink, ui.regular);
    news.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
    page.add(news);
  }

  private void browse(String address) {
    try {
      startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(address)));
    } catch (ActivityNotFoundException noBrowser) {
      Toast.makeText(this, address, Toast.LENGTH_LONG).show();
    }
  }

  /** What Google said about the key; 0 before it was asked. */
  private int keyState;
  /** Counts the questions, as only the last one is about the key that is there now. */
  private int keyChecks;

  /** Asks Google at once whether the key that was entered works. */
  private void checkKey() {
    String key = Secret.GOOGLE.read(this);
    int check = ++keyChecks;
    keyState = R.string.online_checking;
    refresh();
    OnlineDictation.check(
        key,
        reason -> {
          if (check != keyChecks || isFinishing() || isDestroyed()) return;
          keyState =
              switch (reason) {
                case 0 -> R.string.online_works;
                case OnlineDictation.KEY_REFUSED -> R.string.online_refused;
                case OnlineDictation.LIMIT_REACHED -> R.string.online_works;
                default -> R.string.online_saved;
              };
          if (screen.equals("dictation")) refresh();
        });
  }

  private static final int MICROPHONE = 31;
  /** Nobody reads a question and answers it this fast. */
  private static final int UNASKED_MS = 1500;
  /** When the microphone was asked for, and whether the user had refused it before and could still be asked. */
  private long askedAt;
  private boolean askedAgain;

  private void askMicrophone() {
    askedAgain = shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO);
    askedAt = android.os.SystemClock.uptimeMillis();
    requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, MICROPHONE);
  }

  /** Whoever has refused twice is not asked any more: Android says no at once, and only its own settings help. */
  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    boolean unasked = askedAt != 0 && android.os.SystemClock.uptimeMillis() - askedAt < UNASKED_MS;
    if (code == MICROPHONE
        && results.length > 0
        && !microphone()
        && !askedAgain
        && unasked
        && !shouldShowRequestPermissionRationale(android.Manifest.permission.RECORD_AUDIO))
      try {
        startActivity(
            new Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", getPackageName(), null)));
      } catch (ActivityNotFoundException without) {
        Toast.makeText(this, R.string.microphone_denied, Toast.LENGTH_LONG).show();
      }
    refresh();
  }

  /** Whether this is the keyboard that Android opens. */
  private boolean selected() {
    return new android.content.ComponentName(this, KeyboardService.class)
        .flattenToShortString()
        .equals(
            android.provider.Settings.Secure.getString(
                getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD));
  }

  private void setup() {
    page.placard("mark", 0, getString(R.string.enable_keyboard));
    page.section(null);
    page.row(
        getString(R.string.setup_step_enable),
        "",
        "",
        Accessory.LEAVE,
        () -> startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)));
    page.row(
        getString(R.string.setup_step_select),
        selected() ? getString(R.string.active) : "",
        "",
        selected() ? Accessory.CHECK : Accessory.MENU,
        () ->
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                .showInputMethodPicker());
    page.note(getString(R.string.setup_warning));
    page.section(null);
    page.row(getString(R.string.try_keyboard), "", "",
        Accessory.PUSH, () -> startActivity(new Intent(this, TypingActivity.class)));
  }

  /** The short version, which can be read offline; PRIVACY.md has all of it. */
  private void privacy() {
    page.placard("lock", IosUi.BLUE, getString(R.string.privacy_title));
    for (String part : getString(R.string.privacy_summary).split("\n\n")) {
      String[] lines = part.split("\n", 2);
      page.section(lines[0]);
      page.paragraph(lines[lines.length - 1], 15);
    }
    page.section(null);
    page.row(getString(R.string.privacy_full), "", "",
        Accessory.LEAVE, () -> browse(PROJECT + "/blob/main/PRIVACY.md"));
  }

  /** The texts in assets/licenses, and what the list calls them. */
  private static final String[][] LICENSES = {
    {"NOTICE.txt", "Keyboard iOS"},
    {"GPL-3.0-only.txt", "GNU GPL 3.0"},
    {"Apache-2.0.txt", "Apache License 2.0"},
    {"OFL-1.1.txt", "SIL Open Font License 1.1"},
    {"Unicode-3.0.txt", "Unicode License 3.0"}
  };

  private void licenses() {
    page.placard("sparkle", IosUi.PURPLE, getString(R.string.open_source_licenses));
    page.section(null);
    page.row(getString(R.string.source_code), "GitHub", "", Accessory.LEAVE, () -> browse(PROJECT));
    page.section(null);
    for (String[] license : LICENSES)
      page.row(license[1], "", "", Accessory.PUSH, () -> open("license:" + license[0]));
  }

  private void license(String file) {
    page.section(null);
    TextView text = page.paragraph("", 13);
    text.setLinkTextColor(ui.link);
    try (var input = getAssets().open("licenses/" + file)) {
      String source = new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
      if (file.equals("NOTICE.txt")) {
        text.setText(NoticeText.format(source, PROJECT));
        text.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
      } else {
        text.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);
        text.setText(source);
      }
    } catch (java.io.IOException missing) {
      throw new IllegalStateException("The app comes without " + file, missing);
    }
  }

  // ---- Text replacement ----

  /** A list is searched from so many entries on. */
  private static final int SEARCHED = 5;
  /** More rows than these would hold up the page; the search still looks through all. */
  private static final int MOST_ROWS = 100;
  /** How much of a phrase its row shows. */
  private static final int PREVIEW = 40;
  /** Tell the answers to the pickers from others. */
  private static final int IMPORT_REPLACEMENTS = 25, EXPORT_REPLACEMENTS = 26;

  private void loadReplacements() {
    TextReplacements.load(this).thenAcceptAsync(this::showReplacements, getMainExecutor());
  }

  /** Draws the pages that show the list anew, if it is another one than before. */
  private void showReplacements(TextReplacements list) {
    if (isDestroyed() || replacements != null && replacements.entries().equals(list.entries())) return;
    boolean first = replacements == null;
    replacements = list;
    if (!screen.equals("replacements") && !screen.equals("keyboard")) return;
    if (first) page.scrollTo(Math.max(page.position(), restoredScroll));
    refresh();
  }

  private void replacementsScreen() {
    page.placard("keyboard", IosUi.BLUE, getString(R.string.text_replacement));
    page.section(null);
    page.button(getString(R.string.replacement_add), () -> showReplacementSheet(null, "", ""));
    page.button(getString(R.string.replacement_import), this::pickReplacements);
    if (replacements == null) return; // The page is drawn again once they have been read.
    if (replacements.isEmpty()) {
      page.note(getString(R.string.replacement_empty));
      return;
    }
    page.button(getString(R.string.replacement_export), this::createReplacementsFile);
    EditText search = null;
    if (replacements.size() >= SEARCHED) {
      page.section(null);
      search = searchField();
      page.add(search);
    } else replacementSearch = "";
    page.section(null);
    IosPage shown = page;
    TextView note = shown.note("");
    listReplacements(shown, note);
    if (search != null)
      search.addTextChangedListener(
          new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable text) {
              replacementSearch = text.toString();
              // Only the list, so that the field stays where it is and keeps its focus.
              shown.emptySection();
              listReplacements(shown, note);
            }
          });
  }

  private EditText searchField() {
    EditText field = new EditText(this);
    field.setContentDescription(getString(R.string.replacement_search));
    field.setHint(getString(R.string.replacement_search));
    field.setHintTextColor(ui.chevron);
    field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_FILTER);
    field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
    field.setSingleLine(true);
    ui.style(field, 17, ui.ink, ui.regular);
    field.setBackground(null);
    field.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
    field.setText(replacementSearch);
    return field;
  }

  /** Fills the last section of a page with the entries that are searched for, and says below if some are not there. */
  private void listReplacements(IosPage into, TextView note) {
    String wanted = folded(replacementSearch);
    int shown = 0, more = 0;
    for (TextReplacements.Entry entry : replacements.entries()) {
      if (!folded(entry.shortcut()).contains(wanted) && !folded(entry.phrase()).contains(wanted)) continue;
      if (shown == MOST_ROWS) {
        more++;
        continue;
      }
      shown++;
      into.row(
          entry.shortcut(),
          preview(entry.phrase()),
          "",
          Accessory.PUSH,
          () -> showReplacementSheet(entry.shortcut(), entry.phrase(), entry.shortcut()));
    }
    note.setText(
        shown == 0 ? getString(R.string.no_results) : more > 0 ? getString(R.string.replacement_more, more) : "");
    note.setVisibility(shown == 0 || more > 0 ? View.VISIBLE : View.GONE);
  }

  private static String folded(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
  }

  /** The start of a phrase, on one line. */
  private static String preview(String phrase) {
    String line = phrase.replaceAll("\\s+", " ").strip();
    if (line.codePointCount(0, line.length()) <= PREVIEW) return line;
    return line.substring(0, line.offsetByCodePoints(0, PREVIEW)) + "…";
  }

  private void showReplacementSheet(String old, String phrase, String shortcut) {
    if (isFinishing() || isDestroyed()) return;
    if (editing != null && editing.sheet().isShowing()) editing.sheet().dismissNow();
    IosSheet sheet =
        new IosSheet(
            ui,
            getString(old == null ? R.string.replacement_add : R.string.replacement_edit),
            getString(R.string.cancel));
    sheet.keepContentClear();
    EditText first =
        sheetField(
            sheet,
            R.string.replacement_phrase,
            R.string.replacement_phrase_hint,
            InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            TextReplacements.MAX_PHRASE,
            phrase);
    // As in the field of a key: no suggestions, no capitals, and no shortcut is replaced while it is entered.
    EditText second =
        sheetField(
            sheet,
            R.string.replacement_shortcut,
            R.string.replacement_shortcut_hint,
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TextReplacements.MAX_SHORTCUT,
            shortcut);
    Editing made = editing = new Editing(sheet, old, first, second);
    View save = sheet.action(R.string.replacement_save, true, done -> saveReplacement(made, done));
    if (old != null)
      sheet.action(
          R.string.replacement_delete,
          false,
          done -> changeReplacements(list -> list.remove(old), sheet, done));
    second.setOnEditorActionListener(
        (view, action, event) -> {
          if (save.isEnabled()) save.performClick();
          return true;
        });
    sheet.show();
  }

  /** A field of the sheet on a card of its own, under its name. */
  private EditText sheetField(IosSheet sheet, int label, int hint, int type, int longest, String value) {
    TextView name = ui.text(getString(label), 15, ui.secondary, ui.semibold);
    name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // The field says it.
    LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
    np.setMargins(ui.dp(16), sheet.content.getChildCount() == 0 ? 0 : ui.dp(18), ui.dp(16), ui.dp(8));
    sheet.content.addView(name, np);
    EditText field = new EditText(this);
    field.setContentDescription(getString(label));
    field.setHint(getString(hint));
    field.setHintTextColor(ui.chevron);
    field.setInputType(type);
    boolean lines = (type & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
    if (!lines) field.setSingleLine(true);
    field.setImeOptions(
        EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | (lines ? 0 : EditorInfo.IME_ACTION_DONE));
    field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(longest)});
    ui.style(field, 17, ui.ink, ui.regular);
    // In the dark the sheet has the colour of a card.
    field.setBackground(ui.shape(ui.dark ? 0xff2c2c2e : ui.card, 26));
    field.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
    field.setText(value);
    sheet.content.addView(field, new LinearLayout.LayoutParams(-1, -2));
    return field;
  }

  private void saveReplacement(Editing entry, IntConsumer done) {
    String old = entry.old();
    String shortcut = entry.shortcut().getText().toString().strip();
    String phrase = entry.phrase().getText().toString();
    try {
      TextReplacements.empty().put(shortcut, phrase);
    } catch (IllegalArgumentException unusable) {
      done.accept(
          shortcut.isEmpty() || phrase.isBlank() ? R.string.replacement_invalid : R.string.replacement_space);
      return;
    }
    // One change, so that a new shortcut takes the old one's place or nothing happens.
    changeReplacements(
        list -> (old == null ? list : list.remove(old)).put(shortcut, phrase), entry.sheet(), done);
  }

  /** Writes a change that was made in the sheet, which stays open with what was entered if that fails. */
  private void changeReplacements(UnaryOperator<TextReplacements> change, IosSheet sheet, IntConsumer done) {
    TextReplacements.update(
        this,
        change,
        written -> {
          if (isDestroyed()) return;
          if (written != null) {
            sheet.dismiss();
            showReplacements(written);
          } else if (sheet.isShowing()) done.accept(R.string.replacement_save_failed);
          else Toast.makeText(this, R.string.replacement_save_failed, Toast.LENGTH_LONG).show();
        });
  }

  private void pickReplacements() {
    // File managers disagree about the type of JSON and of lines with tabs, so every file may be picked.
    Intent anyFile = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
    try {
      startActivityForResult(anyFile, IMPORT_REPLACEMENTS);
    } catch (ActivityNotFoundException noPicker) {
      Toast.makeText(this, R.string.replacement_import_failed, Toast.LENGTH_LONG).show();
    }
  }

  private void createReplacementsFile() {
    Intent file =
        new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "keyboard-ios-shortcuts.json");
    try {
      startActivityForResult(file, EXPORT_REPLACEMENTS);
    } catch (ActivityNotFoundException noPicker) {
      Toast.makeText(this, R.string.replacement_export_failed, Toast.LENGTH_LONG).show();
    }
  }

  /** Adds what a file holds, also if the phone is turned meanwhile. */
  private void importReplacements(android.net.Uri from) {
    Context app = getApplicationContext();
    WORK.execute(
        () -> {
          String text = readReplacements(app, from);
          int[] imported = {0};
          // Without text there is nothing to merge, and that fails like a file without shortcuts.
          TextReplacements.update(
              app,
              list -> {
                TextReplacements.ImportResult result = list.mergeImport(text);
                imported[0] = result.imported();
                return result.merged();
              },
              written -> {
                boolean done = written != null;
                Toast.makeText(
                        app,
                        done
                            ? app.getString(R.string.replacement_imported, imported[0])
                            : app.getString(R.string.replacement_import_failed),
                        done ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG)
                    .show();
                if (done) showReplacements(written);
              });
        });
  }

  /** The text of a file that is not too large to be imported, else null. Not for the main thread. */
  private static String readReplacements(Context app, android.net.Uri from) {
    try (java.io.InputStream in = app.getContentResolver().openInputStream(from)) {
      byte[] bytes = in.readNBytes((int) TextReplacements.MAX_IMPORT_BYTES + 1);
      return bytes.length > TextReplacements.MAX_IMPORT_BYTES ? null : new String(bytes, StandardCharsets.UTF_8);
    } catch (java.io.IOException | RuntimeException unreadable) {
      return null;
    }
  }

  private void exportReplacements(android.net.Uri to) {
    Context app = getApplicationContext();
    // Read anew: the page may have been drawn again meanwhile and not have its list yet.
    TextReplacements.load(app)
        .thenAcceptAsync(
            list -> {
              boolean done = !list.isEmpty() && writeReplacements(app, to, list);
              app.getMainExecutor()
                  .execute(
                      () ->
                          Toast.makeText(
                                  app,
                                  done
                                      ? app.getString(R.string.replacement_exported, list.size())
                                      : app.getString(R.string.replacement_export_failed),
                                  done ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG)
                              .show());
            },
            WORK);
  }

  private static boolean writeReplacements(Context app, android.net.Uri to, TextReplacements list) {
    // "wt" cuts off what is left of an older, longer file.
    try (java.io.OutputStream out = app.getContentResolver().openOutputStream(to, "wt")) {
      out.write(list.toJson().getBytes(StandardCharsets.UTF_8));
    } catch (java.io.IOException | RuntimeException failed) {
      return false;
    }
    return true;
  }

  // ---- Emoji font ----

  /** Tells the answer to {@link #pickFont} from others. */
  private static final int FONT = 24;
  /** A larger file is turned away before it fills the phone. */
  private static final long LARGEST_FONT = 64L << 20;

  private void pickFont() {
    // File managers disagree about the type of a font, so every file may be picked and is looked at afterwards.
    Intent anyFile = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
    try {
      startActivityForResult(anyFile, FONT);
    } catch (ActivityNotFoundException noPicker) {
      Toast.makeText(this, R.string.font_failed, Toast.LENGTH_LONG).show();
    }
  }

  private void resetFont() {
    new java.io.File(getFilesDir(), "emoji-font.ttf").delete();
    fontHasChanged();
  }

  /** Tells whoever listens to the settings, such as this page, that emoji look different now. */
  private void fontHasChanged() {
    settings.prefs.edit().putLong("emoji_font_changed", System.currentTimeMillis()).apply();
  }

  @Override
  protected void onActivityResult(int code, int result, Intent data) {
    super.onActivityResult(code, result, data);
    if (result != RESULT_OK || data == null || data.getData() == null) return;
    android.net.Uri from = data.getData();
    if (code == IMPORT_REPLACEMENTS) importReplacements(from);
    else if (code == EXPORT_REPLACEMENTS) exportReplacements(from);
    if (code != FONT) return;
    WORK.execute(
        () -> {
          boolean there = importFont(from);
          getMainExecutor()
              .execute(
                  () -> {
                    if (there) fontHasChanged();
                    Toast.makeText(
                            getApplicationContext(),
                            getString(there ? R.string.font_imported : R.string.font_failed),
                            there ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG)
                        .show();
                  });
        });
  }

  /** Copies a font and looks whether it is one. It may be large and come from the network, so not on the main thread. */
  private boolean importFont(android.net.Uri from) {
    java.io.File temp = new java.io.File(getFilesDir(), "emoji-font-import.tmp");
    try (java.io.InputStream in = getContentResolver().openInputStream(from);
        java.io.OutputStream out = new java.io.FileOutputStream(temp)) {
      byte[] part = new byte[1 << 16];
      long room = LARGEST_FONT;
      for (int n; (n = in.read(part)) >= 0; room -= n) {
        if (n > room) throw new java.io.IOException(getString(R.string.font_size_error));
        out.write(part, 0, n);
      }
      out.flush();
      if (!EmojiCatalog.isFont(temp)) throw new java.io.IOException("Not a font");
      java.nio.file.Files.move(
          temp.toPath(),
          temp.toPath().resolveSibling("emoji-font.ttf"),
          java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      return true;
    } catch (java.io.IOException | RuntimeException noFont) {
      temp.delete();
      return false;
    }
  }

  // ---- Support / VietQR ----

  private static final String DONATE_BANK = "Techcombank";
  private static final int DONATE_RED = 0xffe51f28;
  private static final float DONATE_TRACKING = -0.02f;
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
    TextView bank = ui.text(DONATE_BANK, 24, DONATE_RED, ui.display);
    bank.setLetterSpacing(DONATE_TRACKING);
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
    sheet.action(R.string.donate_copy_account, false, done -> done.accept(copyDonateAccount()));
    sheet.show();
  }

  private int copyDonateAccount() {
    getSystemService(android.content.ClipboardManager.class)
        .setPrimaryClip(android.content.ClipData.newPlainText(DONATE_BANK, DONATE_ACCOUNT_RAW));
    return R.string.donate_account_copied;
  }

  private void saveDonateQrImage(IntConsumer done) {
    WORK.execute(
        () -> {
          int message = writeDonateQrImage();
          getMainExecutor().execute(() -> done.accept(message));
        });
  }

  /** Writes the QR picture to Photos and returns the message that says how it went. Not for the main thread. */
  private int writeDonateQrImage() {
    int w = 1080, h = 1360;
    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(bmp);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    c.drawColor(0xfff2f2f7);
    p.setColor(Color.WHITE);
    c.drawRoundRect(72, 72, w - 72, h - 72, 56, 56, p);

    p.setTypeface(ui.display);
    p.setTextAlign(Paint.Align.CENTER);
    p.setTextSize(80);
    p.setLetterSpacing(DONATE_TRACKING);
    p.setColor(DONATE_RED);
    c.drawText(DONATE_BANK, w / 2f, 208, p);
    p.setLetterSpacing(0);

    c.save();
    c.translate((w - 765) / 2, 240);
    drawQrMatrix(c, 765, 765, new Paint()); // 17 pixels for each square.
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
    } catch (java.io.IOException | RuntimeException failed) {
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
    // Whole pixels for each square, so that all of them are equally large.
    int unit = Math.max(1, Math.min(w, h) / total);
    int left0 = (w - unit * total) / 2, top0 = (h - unit * total) / 2;
    ink.setStyle(Paint.Style.FILL);
    ink.setColor(Color.WHITE);
    c.drawRect(0, 0, w, h, ink);
    ink.setColor(Color.BLACK);
    for (int r = 0; r < n; r++) {
      String row = VIETQR_MATRIX[r];
      int y = top0 + (r + quiet) * unit;
      for (int col = 0; col < n; col++) {
        if (row.charAt(col) == '1') {
          int x = left0 + (col + quiet) * unit;
          c.drawRect(x, y, x + unit, y + unit, ink);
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
