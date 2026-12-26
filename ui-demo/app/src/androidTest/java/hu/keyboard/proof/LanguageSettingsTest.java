// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.app.LocaleManager;
import android.content.*;
import android.content.res.Configuration;
import android.os.LocaleList;
import android.view.View;
import android.view.inputmethod.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class LanguageSettingsTest {
  private final Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test
  public void everyInterfaceLocaleLoadsItsOwnResourcesAndFormatsArguments() {
    String[] titles = {"Settings", "Cài đặt"};
    List<Languages.Language> translated = Languages.interfaceLanguages();
    assertEquals(titles.length, translated.size());
    for (int i = 0; i < translated.size(); i++) {
      Configuration config = new Configuration(target.getResources().getConfiguration());
      config.setLocales(LocaleList.forLanguageTags(translated.get(i).speech()));
      Context localized = target.createConfigurationContext(config);
      assertEquals(translated.get(i).code(), titles[i], localized.getString(R.string.settings));
      String height = localized.getString(R.string.default_accessibility, "Height", 100, "percent");
      assertTrue(height, height.contains("Height") && height.contains("100") && height.contains("percent"));
      assertFalse(height, height.contains("%"));
      assertEquals("No stray resource quotes", height, height.replace("\"", ""));
      assertTrue(localized.getString(R.string.privacy_summary).contains("GitHub"));
      assertTrue(localized.getString(R.string.speech_consent_message).contains("Google"));
      if (i != 0) {
        Configuration english = new Configuration(config);
        english.setLocales(LocaleList.forLanguageTags("en-US"));
        assertNotEquals(target.createConfigurationContext(english).getString(R.string.speech_consent_message),
            localized.getString(R.string.speech_consent_message));
      }
    }
  }

  @Test
  public void androidExposesExactlyTheTypingSubtypes() {
    String component = new ComponentName(target, KeyboardService.class).flattenToShortString();
    InputMethodInfo keyboard = target.getSystemService(InputMethodManager.class).getInputMethodList()
        .stream().filter(info -> info.getId().equals(component)).findFirst().orElseThrow();
    assertEquals(Languages.ALL.size(), keyboard.getSubtypeCount());
    Set<String> actual = new HashSet<>();
    for (int i = 0; i < keyboard.getSubtypeCount(); i++) {
      InputMethodSubtype subtype = keyboard.getSubtypeAt(i);
      assertTrue(subtype.isAsciiCapable());
      actual.add(subtype.getLanguageTag());
    }
    Set<String> expected = new HashSet<>();
    for (Languages.Language language : Languages.ALL) expected.add(language.speech());
    assertEquals(expected, actual);
    LocaleList interfaces = new android.app.LocaleConfig(target).getSupportedLocales();
    assertNotNull(interfaces);
    assertEquals(2, interfaces.size());
    Set<String> interfaceCodes = new HashSet<>();
    for (int i = 0; i < interfaces.size(); i++) interfaceCodes.add(interfaces.get(i).getLanguage());
    Set<String> typingCodes = new HashSet<>();
    for (Languages.Language language : Languages.interfaceLanguages()) typingCodes.add(language.code());
    assertEquals(typingCodes, interfaceCodes);
  }

  @Test
  public void globeSelectionNormalizesAndRejectsAnEmptyCycleWithoutLosingSettings() {
    String name = "language-test-" + System.nanoTime();
    var prefs = target.getSharedPreferences(name, 0);
    Context isolated = new ContextWrapper(target) {
      @Override public android.content.SharedPreferences getSharedPreferences(String key, int mode) {
        return prefs;
      }
    };
    try {
      KeyboardSettings settings = new KeyboardSettings(isolated);
      if (!List.of("en", "vi").contains(settings.language()))
        prefs.edit().putString("language", "en").commit();
      assertEquals("English leads, Vietnamese follows", List.of("en", "vi"), settings.languages());
      // Settings of older versions may name languages that are gone.
      prefs.edit().putString("language", "hu").putString("languages", "hu,vi,de")
          .putString("layout_en", "AZERTY").commit();
      assertTrue(List.of("en", "vi").contains(settings.language()));
      settings.setLanguages(Arrays.asList("vi", "en", "vi", "unsupported"));
      assertEquals("The cycle follows the order Settings shows", List.of("en", "vi"), settings.languages());
      settings.setLanguage("en");
      assertEquals("AZERTY", settings.layout());
      settings.setLanguages(List.of("vi"));
      assertEquals("vi", settings.language());
      assertEquals("QWERTY", settings.layout());
      settings.setLanguage("en");
      assertEquals(List.of("en", "vi"), settings.languages());
      try {
        settings.setLanguages(List.of("unsupported"));
        fail("An empty cycle was accepted");
      } catch (IllegalArgumentException expected) {
        assertEquals(List.of("en", "vi"), settings.languages());
        assertEquals("en", settings.language());
      }
    } finally { target.deleteSharedPreferences(name); }
  }

  @Test
  public void androidChangesTheLanguageOnlyWhenItNamesAnotherOneThanBefore() {
    String name = "android-language-test-" + System.nanoTime();
    var prefs = target.getSharedPreferences(name, 0);
    Context isolated = new ContextWrapper(target) {
      @Override public android.content.SharedPreferences getSharedPreferences(String key, int mode) {
        return prefs;
      }
    };
    try {
      KeyboardSettings settings = new KeyboardSettings(isolated);
      settings.followAndroid("vi-VN");
      assertEquals("Nothing was chosen here before", "vi", settings.language());

      // An update: the language was chosen in an older version, which did not keep what Android has on file.
      prefs.edit().clear().putString("language", "vi").commit();
      assertFalse(settings.followAndroid("en-US"));
      assertEquals("vi", settings.language());

      settings.setLanguage("en"); // The globe key.
      assertTrue("Picked in Android's list", settings.followAndroid("vi-VN"));
      assertEquals("vi", settings.language());
      settings.setLanguage("en");
      assertFalse("Android repeats itself", settings.followAndroid("vi-VN"));
      assertEquals("en", settings.language());

      settings.setLanguage("vi");
      assertTrue(settings.noteAndroidLanguage("en-US"));
      assertEquals("The keyboard has only started again", "vi", settings.language());
      assertFalse(settings.followAndroid("en-US"));
      assertEquals("vi", settings.language());
      assertFalse("Vietnamese is on already", settings.followAndroid("vi-VN"));
      assertTrue("Picked in Android's list again", settings.followAndroid("en-US"));
      assertEquals("en", settings.language());

      for (String unknown : new String[] {null, "", "hu-HU"}) assertFalse(settings.followAndroid(unknown));
      assertFalse("Still English", settings.followAndroid("en-GB"));
    } finally { target.deleteSharedPreferences(name); }
  }

  @Test
  public void newInstallsBeginInLiquidGlassAndOthersKeepTheirLook() {
    String name = "style-test-" + System.nanoTime();
    var prefs = target.getSharedPreferences(name, 0);
    Context isolated = new ContextWrapper(target) {
      @Override public android.content.SharedPreferences getSharedPreferences(String key, int mode) {
        return prefs;
      }
    };
    try {
      assertTrue("A new install", new KeyboardSettings(isolated).liquidGlass());
      assertTrue("The next start", new KeyboardSettings(isolated).liquidGlass());
      prefs.edit().clear().putBoolean("height_v2", true).commit();
      assertFalse("An update from a version whose default was Standard", new KeyboardSettings(isolated).liquidGlass());
      assertFalse("The start after it", new KeyboardSettings(isolated).liquidGlass());
      prefs.edit().clear().putBoolean("height_v2", true).putString("style", "glass").commit();
      assertTrue("Whoever chose it keeps it", new KeyboardSettings(isolated).liquidGlass());
    } finally { target.deleteSharedPreferences(name); }
  }

  @Test
  public void everyLanguageHasItsLayoutAndEmojiKeywords() {
    String name = "language-assets-test-" + System.nanoTime();
    var prefs = target.getSharedPreferences(name, 0);
    Context isolated = new ContextWrapper(target) {
      @Override public android.content.SharedPreferences getSharedPreferences(String key, int mode) {
        return prefs;
      }
    };
    // Vietnamese has no CLDR keywords bundled yet; English ones apply.
    String[] queries = {"smile", "smile"};
    try {
      KeyboardSettings settings = new KeyboardSettings(isolated);
      for (int i = 0; i < Languages.ALL.size(); i++) {
        Languages.Language language = Languages.ALL.get(i);
        prefs.edit().putString("language", language.code()).commit();
        assertEquals(language.layouts().get(0), settings.layout());
        assertFalse(language.code() + ": " + queries[i],
            EmojiCatalog.get(target).filter(settings, 1, queries[i]).isEmpty());
      }
    } finally { target.deleteSharedPreferences(name); }
  }

  private static boolean hasText(SettingsActivity activity, String label) {
    ArrayList<View> matches = new ArrayList<>();
    activity.getWindow().getDecorView().findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT);
    return !matches.isEmpty();
  }

  private static void clickRow(SettingsActivity activity, String label) {
    ArrayList<View> matches = new ArrayList<>();
    activity.getWindow().getDecorView().findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT);
    View exact = null;
    for (View v : matches) {
      if (v instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView) v).getText())) {
        exact = v;
        break;
      }
    }
    assertNotNull("Missing exact row label: " + label, exact);
    View current = exact;
    while (current != null && !current.isClickable()) {
      current = current.getParent() instanceof View ? (View) current.getParent() : null;
    }
    assertNotNull("No clickable parent for: " + label, current);
    current.performClick();
  }

  /** The search for updates may end at any time, also while a finger holds the page half way out. */
  @Test
  @android.annotation.TargetApi(34)
  public void aPageThatChangesDuringABackSwipeStays() {
    org.junit.Assume.assumeTrue("A back swipe is not reported before", android.os.Build.VERSION.SDK_INT >= 34);
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    new KeyboardSettings(target).prefs.edit()
        .putBoolean("donate_prompt_shown", true).putBoolean("update_auto", false).commit();
    Intent intent = new Intent(target, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    SettingsActivity activity = (SettingsActivity) instrumentation.startActivitySync(intent);
    var back = (android.window.OnBackAnimationCallback) activity.backCallback;
    int edge = android.window.BackEvent.EDGE_LEFT;
    try {
      for (boolean goesBack : new boolean[] {false, true}) {
        String page = activity.getString(R.string.update_auto), home = activity.getString(R.string.languages_layout);
        instrumentation.runOnMainSync(() -> clickRow(activity, activity.getString(R.string.updates)));
        settle(activity);
        instrumentation.runOnMainSync(() -> {
          back.onBackStarted(new android.window.BackEvent(0, 900, 0, edge));
          back.onBackProgressed(new android.window.BackEvent(200, 900, 0.4f, edge));
        });
        settle(activity);
        instrumentation.runOnMainSync(() -> {
          activity.refresh();
          back.onBackProgressed(new android.window.BackEvent(400, 900, 0.8f, edge));
        });
        settle(activity);
        instrumentation.runOnMainSync(() -> {
          assertTrue("The page under the finger", shows(activity, page));
          assertTrue("The one below it", shows(activity, home));
          if (goesBack) back.onBackInvoked();
          else back.onBackCancelled();
        });
        settle(activity);
        instrumentation.runOnMainSync(() -> {
          assertEquals(goesBack, shows(activity, home));
          assertEquals(!goesBack, shows(activity, page));
          if (!goesBack) activity.onBackPressed();
        });
        settle(activity);
      }
    } finally {
      activity.finish();
    }
  }

  /** Waits for a slide between two pages. */
  private static void settle(SettingsActivity activity) {
    android.os.SystemClock.sleep(700);
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
  }

  /** Whether a text is on a page that is laid out in the window. */
  private static boolean shows(SettingsActivity activity, String text) {
    ArrayList<View> matches = new ArrayList<>();
    activity.getWindow().getDecorView().findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
    return matches.stream().anyMatch(view -> view.isAttachedToWindow() && view.getWidth() > 0);
  }

  @Test
  @SuppressWarnings("deprecation")
  public void settingsSubpagesPopOnLegacyOnBackPressedAndFinishOnlyAtRoot() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    new KeyboardSettings(target).prefs.edit()
        .putBoolean("donate_prompt_shown", true).putBoolean("update_auto", false).commit();
    Intent intent = new Intent(target, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    SettingsActivity activity = (SettingsActivity) instrumentation.startActivitySync(intent);
    try {
      instrumentation.runOnMainSync(() -> {
        assertFalse(activity.backRegistered);

        clickRow(activity, activity.getString(R.string.keyboard));
        assertTrue(activity.backRegistered);
        assertFalse(activity.isFinishing());
        assertTrue(hasText(activity, activity.getString(R.string.show_suggestions)));

        clickRow(activity, activity.getString(R.string.theme_style));
        assertTrue(activity.backRegistered);
        assertFalse(activity.isFinishing());
        assertTrue(hasText(activity, activity.getString(R.string.liquid_glass)));

        activity.onBackPressed();
        assertTrue(activity.backRegistered);
        assertFalse(activity.isFinishing());
        assertTrue(hasText(activity, activity.getString(R.string.show_suggestions)));

        activity.onBackPressed();
        assertFalse(activity.backRegistered);
        assertFalse(activity.isFinishing());
        assertTrue(hasText(activity, activity.getString(R.string.languages_layout)));

        clickRow(activity, activity.getString(R.string.donate_title));
        assertNotNull(activity.donateDialog);
        assertTrue(activity.donateDialog.isShowing());
        activity.donateDialog.dismiss();
      });

      instrumentation.runOnMainSync(activity::onBackPressed);
      boolean exited = false;
      for (int i = 0; i < 50; i++) {
        if (activity.isFinishing() || activity.isDestroyed() || !activity.hasWindowFocus()) {
          exited = true;
          break;
        }
        Thread.sleep(50);
      }
      assertTrue("Root onBackPressed should exit or background SettingsActivity", exited);
    } finally {
      activity.finish();
    }
  }
}
