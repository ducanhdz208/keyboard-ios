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
    String[] titles = {"Settings", "Cài đặt", "Beállítások", "Einstellungen", "Réglages", "Ajustes",
        "Impostazioni", "Configurações", "Ustawienia", "Instellingen"};
    List<Languages.Language> translated = Languages.interfaceLanguages();
    assertEquals(titles.length, translated.size());
    for (int i = 0; i < translated.size(); i++) {
      Configuration config = new Configuration(target.getResources().getConfiguration());
      config.setLocales(LocaleList.forLanguageTags(translated.get(i).speech()));
      Context localized = target.createConfigurationContext(config);
      assertEquals(translated.get(i).code(), titles[i], localized.getString(R.string.settings));
      String count = localized.getString(R.string.emoji_count, 123, "17.0");
      assertTrue(count, count.contains("123") && count.contains("17.0"));
      assertFalse(count, count.contains("%"));
      assertEquals("No stray resource quotes", count, count.replace("\"", ""));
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
    assertEquals(10, interfaces.size());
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
      prefs.edit().putString("language", "hu").putString("layout_fr", "AZERTY")
          .putString("layout_de", "QWERTZ").commit();
      settings.setLanguages(Arrays.asList("fr", "de", "fr", "unsupported"));
      assertEquals("The cycle follows the order Settings shows", List.of("de", "fr"), settings.languages());
      assertEquals("fr", settings.language());
      assertEquals("AZERTY", settings.layout());
      prefs.edit().putString("language", "de").commit();
      assertEquals("QWERTZ", settings.layout());
      settings.setLanguage("pl");
      assertEquals("pl", settings.language());
      assertEquals(List.of("de", "fr", "pl"), settings.languages());
      settings.setLanguage("de");
      assertEquals("QWERTZ", settings.layout());
      assertEquals(List.of("de", "fr", "pl"), settings.languages());
      try {
        settings.setLanguages(List.of("unsupported"));
        fail("An empty cycle was accepted");
      } catch (IllegalArgumentException expected) {
        assertEquals(List.of("de", "fr", "pl"), settings.languages());
        assertEquals("de", settings.language());
      }
    } finally { target.deleteSharedPreferences(name); }
  }

  @Test
  public void everyLanguageSelectsItsOwnDictionaryLayoutAndEmojiKeywords() {
    String name = "language-assets-test-" + System.nanoTime();
    var prefs = target.getSharedPreferences(name, 0);
    Context isolated = new ContextWrapper(target) {
      @Override public android.content.SharedPreferences getSharedPreferences(String key, int mode) {
        return prefs;
      }
    };
    // Vietnamese has no CLDR keywords bundled yet; English ones apply.
    String[] queries = {"smile", "smile", "mosoly", "lächeln", "sourire", "sonrisa", "sorriso", "sorriso", "uśmiech", "glimlach"};
    try {
      KeyboardSettings settings = new KeyboardSettings(isolated);
      for (int i = 0; i < Languages.ALL.size(); i++) {
        Languages.Language language = Languages.ALL.get(i);
        prefs.edit().putString("language", language.code()).commit();
        assertEquals(language.layouts().get(0), settings.layout());
        if (!language.telex())
          try (var dictionary = target.getAssets().open("dictionaries/" + language.code() + ".dict")) {
            assertTrue(dictionary.read() >= 0);
          } catch (java.io.IOException e) { throw new AssertionError(language.code(), e); }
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

  @Test
  @SuppressWarnings("deprecation")
  public void settingsSubpagesPopOnLegacyOnBackPressedAndFinishOnlyAtRoot() throws Exception {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    new KeyboardSettings(target).prefs.edit().putBoolean("donate_prompt_shown", true).commit();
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
