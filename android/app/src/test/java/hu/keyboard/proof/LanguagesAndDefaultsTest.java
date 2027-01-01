// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class LanguagesAndDefaultsTest {
  @Test
  public void allLanguagesHaveValidMetadataAndSingleCharCurrencies() {
    assertEquals(
        List.of("en", "vi", "es", "fr", "de", "pt", "it", "zh"),
        Languages.ALL.stream().map(Languages.Language::code).toList());
    assertEquals("One can type Chinese, but the app itself is not in it",
        Languages.ALL.subList(0, 7), Languages.interfaceLanguages());

    for (Languages.Language lang : Languages.ALL) {
      assertFalse(lang.code(), lang.layouts().isEmpty());
      assertFalse(lang.code(), lang.domains().isEmpty());
      assertFalse(lang.code(), lang.accents().isEmpty());
      assertFalse(lang.code(), lang.accentMap().isEmpty());
      assertFalse(lang.code(), lang.currencies().contains("R")); // no multi-char R$
      assertEquals(lang.code(), 8, lang.currencies().length());
      for (int i = 0; i < lang.currencies().length(); i++) {
        String sign = lang.currencies().substring(i, i + 1);
        assertTrue(lang.code() + " currency " + sign, lang.hasPopup(sign));
        assertEquals(7, lang.popupLabels(sign, true).size());
      }
      assertEquals(lang, Languages.forLocale(lang.speech()));
      assertEquals(lang, Languages.forLocale(lang.speech().replace('-', '_')));
    }

    assertNull(Languages.forLocale(null));
    assertNull(Languages.forLocale("ja-JP"));

    Languages.Language es = Languages.get("es");
    assertEquals("Español", es.name());
    assertEquals("es-ES", es.speech());
    assertEquals(List.of("QWERTY-Ñ", "QWERTY"), es.layouts());
    assertEquals(List.of(".com", ".es", ".net", ".org", ".edu"), es.domains());
    assertTrue(es.accentMap().get("N").startsWith("Ñ"));

    Languages.Language fr = Languages.get("fr");
    assertEquals("Français", fr.name());
    assertEquals("fr-FR", fr.speech());
    assertEquals(List.of("AZERTY", "QWERTY", "QWERTZ"), fr.layouts());
    assertEquals(List.of(".com", ".fr", ".net", ".org", ".edu"), fr.domains());
    assertTrue(fr.accentMap().get("A").startsWith("À"));

    Languages.Language de = Languages.get("de");
    assertEquals("Deutsch", de.name());
    assertEquals("de-DE", de.speech());
    assertEquals(List.of("QWERTZ", "QWERTY"), de.layouts());
    assertEquals(List.of(".com", ".de", ".net", ".org", ".edu"), de.domains());
    assertTrue(de.accentMap().get("A").startsWith("Ä"));
    assertTrue(de.accentMap().get("S").startsWith("ß"));

    Languages.Language pt = Languages.get("pt");
    assertEquals("Português", pt.name());
    assertEquals("pt-BR", pt.speech());
    assertEquals(List.of("QWERTY", "QWERTZ", "AZERTY"), pt.layouts());
    assertEquals(List.of(".com", ".br", ".pt", ".net", ".org"), pt.domains());
    assertEquals('$', pt.currencies().charAt(0));

    Languages.Language it = Languages.get("it");
    assertEquals("Italiano", it.name());
    assertEquals("it-IT", it.speech());
    assertEquals(List.of("QWERTY", "QWERTZ", "AZERTY"), it.layouts());
    assertEquals(List.of(".com", ".it", ".net", ".org", ".edu"), it.domains());
    assertTrue(it.accentMap().get("A").startsWith("À"));
  }

  @Test
  public void freshInstallDefaultsRespectPhoneLocaleAndExistingPrefsStayIntact() {
    assertEquals("en,vi", KeyboardSettings.defaultLanguagesFor("vi"));
    assertEquals("en", KeyboardSettings.defaultLanguagesFor("en"));
    assertEquals("en,es", KeyboardSettings.defaultLanguagesFor("es"));
    assertEquals("en,fr", KeyboardSettings.defaultLanguagesFor("fr"));
    assertEquals("en,de", KeyboardSettings.defaultLanguagesFor("de"));
    assertEquals("en,pt", KeyboardSettings.defaultLanguagesFor("pt"));
    assertEquals("en,it", KeyboardSettings.defaultLanguagesFor("it"));
    assertEquals("en", KeyboardSettings.defaultLanguagesFor("ja"));
    assertEquals("en", KeyboardSettings.defaultLanguagesFor(""));
    assertEquals("en", KeyboardSettings.defaultLanguagesFor(null));

    // Fresh install (no stored "languages" pref): resolves from phone locale in Languages.ALL order.
    assertEquals(List.of("en"), KeyboardSettings.resolveLanguages(null, "en", "en"));
    assertEquals(List.of("en"), KeyboardSettings.resolveLanguages(null, "en", "ja"));
    assertEquals(List.of("en", "vi"), KeyboardSettings.resolveLanguages(null, "vi", "vi"));
    assertEquals(List.of("en", "es"), KeyboardSettings.resolveLanguages(null, "es", "es"));
    assertEquals(List.of("en", "fr"), KeyboardSettings.resolveLanguages(null, "fr", "fr"));
    assertEquals(List.of("en", "de"), KeyboardSettings.resolveLanguages(null, "de", "de"));
    assertEquals(List.of("en", "pt"), KeyboardSettings.resolveLanguages(null, "pt", "pt"));
    assertEquals(List.of("en", "it"), KeyboardSettings.resolveLanguages(null, "it", "it"));

    // Existing users with saved "languages" keep their exact cycle intact.
    assertEquals(List.of("en", "vi"), KeyboardSettings.resolveLanguages("en,vi", "en", "es"));
    assertEquals(List.of("en", "es", "fr"), KeyboardSettings.resolveLanguages("fr,es", "en", "en"));

    InMemoryPreferences prefs = new InMemoryPreferences();
    prefs.edit().putString("language", "en").putString("languages", "en,vi").commit();
    KeyboardSettings existing = new KeyboardSettings(contextWithPrefs(prefs));
    assertEquals(List.of("en", "vi"), existing.languages());

    existing.setLanguage("es");
    assertEquals("es", existing.language());
    assertEquals(List.of("en", "vi", "es"), existing.languages());
    assertEquals("QWERTY-Ñ", existing.layout());
    assertTrue(existing.qwerty());

    existing.prefs.edit().putString("layout_es", "QWERTY").apply();
    assertEquals("QWERTY", existing.layout());
    assertTrue(existing.qwerty());

    existing.setLanguage("fr");
    assertEquals("AZERTY", existing.layout());
    assertFalse(existing.qwerty());

    existing.setLanguage("de");
    assertEquals("QWERTZ", existing.layout());
    assertFalse(existing.qwerty());
  }

  @Test
  public void xmlConfigsAndSubtypeLabelsCoverAllLanguages() throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setNamespaceAware(true);
    String androidNs = "http://schemas.android.com/apk/res/android";

    var localesDoc =
        factory.newDocumentBuilder().parse(new File("src/main/res/xml/locales_config.xml"));
    NodeList localeNodes = localesDoc.getElementsByTagName("locale");
    List<String> locales = new ArrayList<>();
    for (int i = 0; i < localeNodes.getLength(); i++) {
      locales.add(((Element) localeNodes.item(i)).getAttributeNS(androidNs, "name"));
    }
    assertEquals(
        Languages.interfaceLanguages().stream().map(Languages.Language::code).toList(), locales);

    var imeDoc = factory.newDocumentBuilder().parse(new File("src/main/res/xml/input_method.xml"));
    NodeList subtypeNodes = imeDoc.getElementsByTagName("subtype");
    assertEquals(Languages.ALL.size(), subtypeNodes.getLength());
    List<String> expectedSubtypes = List.of("en_US", "vi_VN", "es_ES", "fr_FR", "de_DE", "pt_BR", "it_IT", "zh_CN");
    for (int i = 0; i < Languages.ALL.size(); i++) {
      Languages.Language lang = Languages.ALL.get(i);
      Element subtype = (Element) subtypeNodes.item(i);
      assertEquals("@string/language_" + lang.code(), subtype.getAttributeNS(androidNs, "label"));
      assertEquals(expectedSubtypes.get(i), subtype.getAttributeNS(androidNs, "imeSubtypeLocale"));
      assertEquals(lang.speech(), subtype.getAttributeNS(androidNs, "languageTag"));
      assertEquals("keyboard", subtype.getAttributeNS(androidNs, "imeSubtypeMode"));
      assertEquals("true", subtype.getAttributeNS(androidNs, "isAsciiCapable"));
    }

    var stringsDoc = factory.newDocumentBuilder().parse(new File("src/main/res/values/strings.xml"));
    NodeList stringNodes = stringsDoc.getElementsByTagName("string");
    Map<String, Element> stringsByName = new HashMap<>();
    for (int i = 0; i < stringNodes.getLength(); i++) {
      Element el = (Element) stringNodes.item(i);
      stringsByName.put(el.getAttribute("name"), el);
    }
    for (Languages.Language lang : Languages.ALL) {
      Element label = stringsByName.get("language_" + lang.code());
      assertNotNull("Missing language_" + lang.code() + " in values/strings.xml", label);
      assertEquals("false", label.getAttribute("translatable"));
      assertEquals(lang.name(), label.getTextContent());
    }
  }

  @Test
  public void spanishQwertyEnyeAndAllDeclaredLayoutsExistInKeyboardProofView() throws Exception {
    String viewSource =
        new String(
            Files.readAllBytes(
                Path.of("src/main/java/hu/keyboard/proof/keyboard/KeyboardProofView.java")),
            StandardCharsets.UTF_8);
    assertTrue(
        viewSource.contains("\"QWERTY-Ñ\", List.of(\"QWERTYUIOP\", \"ASDFGHJKLÑ\", \"ZXCVBNM\")"));
    for (Languages.Language lang : Languages.ALL) {
      for (String layout : lang.layouts()) {
        assertTrue(
            lang.code() + " missing layout " + layout + " in KeyboardProofView.ROWS",
            viewSource.contains("\"" + layout + "\", List.of("));
      }
    }
  }

  private static Context contextWithPrefs(SharedPreferences prefs) {
    return new ContextWrapper(null) {
      @Override
      public SharedPreferences getSharedPreferences(String name, int mode) {
        return prefs;
      }
    };
  }

  private static final class InMemoryPreferences implements SharedPreferences {
    private final Map<String, Object> data = new HashMap<>();

    @Override
    public Map<String, ?> getAll() {
      return new HashMap<>(data);
    }

    @Override
    public String getString(String key, String defValue) {
      Object v = data.get(key);
      return v instanceof String s ? s : defValue;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String key, Set<String> defValues) {
      Object v = data.get(key);
      return v instanceof Set<?> s ? new HashSet<>((Set<String>) s) : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
      Object v = data.get(key);
      return v instanceof Integer i ? i : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
      Object v = data.get(key);
      return v instanceof Long l ? l : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
      Object v = data.get(key);
      return v instanceof Float f ? f : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
      Object v = data.get(key);
      return v instanceof Boolean b ? b : defValue;
    }

    @Override
    public boolean contains(String key) {
      return data.containsKey(key);
    }

    @Override
    public Editor edit() {
      return new Editor() {
        private final Map<String, Object> pending = new HashMap<>();
        private final Set<String> removals = new HashSet<>();
        private boolean clear;

        @Override
        public Editor putString(String key, String value) {
          pending.put(key, value);
          return this;
        }

        @Override
        public Editor putStringSet(String key, Set<String> values) {
          pending.put(key, values == null ? null : new HashSet<>(values));
          return this;
        }

        @Override
        public Editor putInt(String key, int value) {
          pending.put(key, value);
          return this;
        }

        @Override
        public Editor putLong(String key, long value) {
          pending.put(key, value);
          return this;
        }

        @Override
        public Editor putFloat(String key, float value) {
          pending.put(key, value);
          return this;
        }

        @Override
        public Editor putBoolean(String key, boolean value) {
          pending.put(key, value);
          return this;
        }

        @Override
        public Editor remove(String key) {
          removals.add(key);
          return this;
        }

        @Override
        public Editor clear() {
          clear = true;
          return this;
        }

        @Override
        public boolean commit() {
          if (clear) data.clear();
          for (String key : removals) data.remove(key);
          for (Map.Entry<String, Object> e : pending.entrySet()) {
            if (e.getValue() == null) data.remove(e.getKey());
            else data.put(e.getKey(), e.getValue());
          }
          return true;
        }

        @Override
        public void apply() {
          commit();
        }
      };
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
  }
}
