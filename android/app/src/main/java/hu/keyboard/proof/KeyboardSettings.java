// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.LocaleList;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import hu.keyboard.proof.clipboard.ClipboardFile;
import hu.keyboard.proof.vietnamese.Telex;

/** What the user has chosen, and what follows from it for the keyboard. Kept on this phone only. */
public final class KeyboardSettings {
  /** Default keyboard height percent (100% now equals the former 113% height). */
  public static final int DEFAULT_HEIGHT = 100;
  /** Vertical scale of the 100% base height relative to the reference layout. */
  public static final float HEIGHT_BASE = 1.13f;

  /** The file that every version of the app has used. */
  private static final String FILE = "keyboard_settings_v1";

  public final SharedPreferences prefs;
  private final Context context;

  public KeyboardSettings(Context context) {
    this.context = context;
    prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    keepStyle();
    migrateHeight();
  }

  /** New installs begin in Liquid Glass since 1.5.6. Whoever had the app before keeps the look it had. */
  private void keepStyle() {
    if (prefs.getBoolean("style_v2", false)) return;
    SharedPreferences.Editor edit = prefs.edit().putBoolean("style_v2", true);
    if (!prefs.getAll().isEmpty() && !prefs.contains("style")) edit.putString("style", "standard");
    edit.apply();
  }

  /** Converts a saved pre-recalibration height percent once so existing users keep their height. */
  private void migrateHeight() {
    if (prefs.getBoolean("height_v2", false)) return;
    SharedPreferences.Editor edit = prefs.edit().putBoolean("height_v2", true);
    if (prefs.contains("height")) {
      edit.putInt("height", migrateHeightPercent(prefs.getInt("height", 107)));
    }
    edit.apply();
  }

  static int migrateHeightPercent(int oldPercent) {
    return Math.max(75, Math.min(115, Math.round(oldPercent / HEIGHT_BASE)));
  }

  /** Vertical scale factor applied to the base board units for the active height setting. */
  public float heightScale() {
    return heightScale(number("height", DEFAULT_HEIGHT));
  }

  public static float heightScale(int percent) {
    return HEIGHT_BASE * percent / 100f;
  }

  public int number(String key, int otherwise) {
    return prefs.getInt(key, otherwise);
  }

  public boolean enabled(String key, boolean otherwise) {
    return prefs.getBoolean(key, otherwise);
  }

  public String text(String key, String otherwise) {
    return prefs.getString(key, otherwise);
  }

  /** Turning the clipboard history off deletes it, also while no keyboard is running that would do so. */
  void setClipboardHistory(boolean enabled) {
    prefs.edit().putBoolean("clipboard_suggest", enabled).apply();
    if (!enabled) ClipboardFile.delete(context);
  }

  static final String DEFAULT_STYLE = "glass";

  /** Whether the keyboard is dark now: as the user has chosen, or else as the phone is. */
  public boolean dark(android.content.res.Resources phone) {
    String theme = text("theme", "system");
    return theme.equals("system") ? phone.getConfiguration().isNightModeActive() : theme.equals("dark");
  }

  /**
   * The "Liquid Glass" style: translucent keys over a much clearer board, so the blurred app shows
   * through. It needs the system's cross-window blur; without it the keyboard keeps the standard,
   * opaque tints.
   */
  public boolean liquidGlass() {
    return text("style", DEFAULT_STYLE).equals("glass");
  }

  /** Whether Android currently blurs behind windows (off in battery saver). */
  public boolean blurActive() {
    android.view.WindowManager wm = context.getSystemService(android.view.WindowManager.class);
    return wm != null && wm.isCrossWindowBlurEnabled();
  }

  /** Liquid Glass is chosen and Android currently blurs behind windows (off in battery saver). */
  public boolean glassActive() {
    return liquidGlass() && blurActive();
  }

  /** The code of the language to type in: the one last chosen, or else the phone's. */
  public String language() {
    String chosen = text("language", null);
    return Languages.get(chosen) != null ? chosen : fallbackLanguage();
  }

  /** The phone's language, kept because asking Android costs a call to another process and every
   * drawn key needs it. */
  private static volatile String phoneLanguage;

  /** Asks for the phone's language again the next time, as it may have changed. */
  static void refreshPhoneLanguage() {
    phoneLanguage = null;
  }

  private String fallbackLanguage() {
    String known = phoneLanguage;
    if (known != null) return known;
    LocaleList phone = context.getSystemService(LocaleManager.class).getSystemLocales();
    Languages.Language language = phone.isEmpty() ? null : Languages.forLocale(phone.get(0).toLanguageTag());
    return phoneLanguage = language == null ? "en" : language.code();
  }

  public Languages.Language current() {
    return Languages.get(language());
  }

  /** The language that Android has on file for this keyboard, as far as it is known. */
  private static final String ANDROID_LANGUAGE = "android_language";

  /** Default globe-cycle languages on a fresh install for the given phone language. */
  static String defaultLanguagesFor(String phoneLanguage) {
    if (phoneLanguage != null && !phoneLanguage.equals("en") && Languages.get(phoneLanguage) != null)
      return "en," + phoneLanguage;
    return "en";
  }

  /** Languages the globe cycles through, in the order Settings lists them; always includes the active one. */
  public List<String> languages() {
    String stored = text("languages", null);
    String active = language();
    return resolveLanguages(stored, active, stored != null ? null : fallbackLanguage());
  }

  static List<String> resolveLanguages(String stored, String active, String phoneLanguage) {
    String raw = stored != null ? stored : defaultLanguagesFor(phoneLanguage);
    List<String> chosen = List.of(raw.split(","));
    List<String> result = new ArrayList<>();
    for (Languages.Language language : Languages.ALL)
      if (chosen.contains(language.code()) || language.code().equals(active)) result.add(language.code());
    return result;
  }

  /**
   * Types in this language from now on. The globe comes by it again, also if it was not on the list so far.
   *
   * @throws IllegalArgumentException if there is no such language
   */
  public void setLanguage(String code) {
    if (Languages.get(code) == null) throw new IllegalArgumentException("Not a typing language: " + code);
    List<String> cycle = languages();
    if (!cycle.contains(code)) cycle.add(code);
    prefs.edit().putString("language", code).putString("languages", String.join(",", cycle)).apply();
  }

  /**
   * Keeps the language that Android has on file for this keyboard, without typing in it.
   *
   * @return whether it is another one than before
   */
  boolean noteAndroidLanguage(String tag) {
    Languages.Language named = Languages.forLocale(tag);
    if (named == null || named.code().equals(text(ANDROID_LANGUAGE, null))) return false;
    prefs.edit().putString(ANDROID_LANGUAGE, named.code()).apply();
    return true;
  }

  /**
   * Takes over a language picked in Android's own keyboard list. Android names one at other times too: after a
   * visit to another keyboard it repeats the one it has on file, which the globe key does not change. So only
   * another one than before is a choice.
   *
   * @return whether the typing language is a new one now
   */
  boolean followAndroid(String tag) {
    boolean compared = prefs.contains(ANDROID_LANGUAGE);
    if (!noteAndroidLanguage(tag)) return false;
    String code = Languages.forLocale(tag).code();
    // With nothing to compare it to, a language chosen in this keyboard stays.
    if (!compared && prefs.contains("language") || code.equals(language())) return false;
    setLanguage(code);
    return true;
  }

  /**
   * Lets the globe go through these languages alone. If the active one is not among them, the first one takes over.
   *
   * @throws IllegalArgumentException if one can type in none of them
   */
  public void setLanguages(List<String> codes) {
    List<String> cycle =
        codes.stream().filter(code -> Languages.get(code) != null).distinct().collect(Collectors.toList());
    if (cycle.isEmpty()) throw new IllegalArgumentException("No typing language: " + codes);
    SharedPreferences.Editor edit = prefs.edit().putString("languages", String.join(",", cycle));
    if (!cycle.contains(language())) edit.putString("language", cycle.get(0));
    edit.apply();
  }

  /** The letter layout of the active language, each of which remembers its own. */
  public String layout() {
    Languages.Language language = current();
    String usual = language.layouts().get(0), chosen = text("layout_" + language.code(), usual);
    return language.layouts().contains(chosen) ? chosen : usual;
  }

  /** The setting that says how Vietnamese marks are typed: "telex" or "vni". */
  public static final String VI_INPUT = "vi_input";

  public Telex.Mode vietnameseMode() {
    return text(VI_INPUT, "telex").equals("vni") ? Telex.Mode.VNI : Telex.Mode.TELEX;
  }

  /** Whether the board has a row of numbers: chosen, or needed because VNI types its marks with them. */
  public boolean showsNumberRow() {
    return showsNumberRow(enabled("number_row", false), language(), vietnameseMode());
  }

  static boolean showsNumberRow(boolean numberRow, String language, Telex.Mode mode) {
    return numberRow || language.equals("vi") && mode == Telex.Mode.VNI;
  }

  public boolean qwerty() {
    return layout().startsWith("QWERTY");
  }
}
