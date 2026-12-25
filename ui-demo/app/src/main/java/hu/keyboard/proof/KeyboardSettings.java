// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Shared persistent configuration for settings and the keyboard preview. */
public final class KeyboardSettings {
  /** Default keyboard height percent (100% now equals the former 113% height). */
  public static final int DEFAULT_HEIGHT = 100;
  /** Vertical scale of the 100% base height relative to the 906-unit reference layout. */
  public static final float HEIGHT_BASE = 1.13f;

  public final SharedPreferences prefs;
  private final Context context;

  public KeyboardSettings(Context context) {
    this.context = context;
    prefs = context.getSharedPreferences("keyboard_settings_v1", Context.MODE_PRIVATE);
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

  static float heightScale(int percent) {
    return HEIGHT_BASE * percent / 100f;
  }

  public int number(String key, int fallback) {
    return prefs.getInt(key, fallback);
  }

  public boolean enabled(String key, boolean fallback) {
    return prefs.getBoolean(key, fallback);
  }

  /** Turning the clipboard history off deletes it, also while no keyboard is running that would do so. */
  void setClipboardHistory(boolean enabled) {
    prefs.edit().putBoolean("clipboard_suggest", enabled).apply();
    if (!enabled) KeyboardService.deleteClipboardFile(context);
  }

  public String text(String key, String fallback) {
    return prefs.getString(key, fallback);
  }

  static final String DEFAULT_STYLE = "glass";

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

  /** The active typing language; the phone's language on first use when supported. */
  public String language() {
    String code = text("language", null);
    return code != null && Languages.get(code) != null ? code : fallbackLanguage();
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
    android.os.LocaleList locales = context.getSystemService(android.app.LocaleManager.class).getSystemLocales();
    Languages.Language language = locales.isEmpty() ? null : Languages.forLocale(locales.get(0).toLanguageTag());
    return phoneLanguage = language == null ? "en" : language.code();
  }

  Languages.Language current() {
    return Languages.get(language());
  }

  /** The language that Android has on file for this keyboard, as far as it is known. */
  private static final String ANDROID_LANGUAGE = "android_language";

  /** Typing languages before the user changes the list: English and Vietnamese. */
  static final String DEFAULT_LANGUAGES = "en,vi";

  /** Languages the globe cycles through, in the order Settings lists them; always includes the active one. */
  public List<String> languages() {
    List<String> chosen = List.of(text("languages", DEFAULT_LANGUAGES).split(","));
    List<String> result = new ArrayList<>();
    for (Languages.Language language : Languages.ALL)
      if (chosen.contains(language.code()) || language.code().equals(language()))
        result.add(language.code());
    return result;
  }

  /** Selecting a typing language also keeps it in the language cycle after later switches. */
  public void setLanguage(String code) {
    if (Languages.get(code) == null) throw new IllegalArgumentException("Unsupported language");
    List<String> enabled = languages();
    if (!enabled.contains(code)) enabled.add(code);
    prefs.edit().putString("languages", String.join(",", enabled)).putString("language", code).apply();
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

  /** Persist a nonempty, deduplicated language cycle and keep its active language valid. */
  public void setLanguages(List<String> codes) {
    List<String> valid = new ArrayList<>();
    for (String code : codes)
      if (Languages.get(code) != null && !valid.contains(code)) valid.add(code);
    if (valid.isEmpty()) throw new IllegalArgumentException("Select at least one supported language");
    SharedPreferences.Editor edit = prefs.edit().putString("languages", String.join(",", valid));
    if (!valid.contains(language())) edit.putString("language", valid.get(0));
    edit.apply();
  }

  /** QWERTZ, QWERTY or AZERTY for the active language. */
  public String layout() {
    Languages.Language language = current();
    String chosen = text("layout_" + language.code(), language.layouts().get(0));
    return language.layouts().contains(chosen) ? chosen : language.layouts().get(0);
  }

  public boolean qwerty() {
    return layout().equals("QWERTY");
  }
}
