// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The typing languages in one place: letter layouts, long-press popups and the dictation locale. English
 * has word lists of its own, and Vietnamese types through extended Telex (see {@link Telex}).
 */
public final class Languages {
  /** What a phone in any other language starts with. */
  private static final String DEFAULT = "en";

  /** Long-press alternates shared across languages on number, symbol and punctuation keys. */
  private static final Map<String, String> SYMBOLS =
      Map.ofEntries(
          Map.entry("0", "\u00B0"),
          Map.entry("-", "_\u2013\u2014\u2022"),
          Map.entry("_", "-\u2013\u2014\u2022"),
          Map.entry("/", "\\"),
          Map.entry("\\", "/"),
          Map.entry("(", "[{<"),
          Map.entry(")", "]}>"),
          Map.entry("&", "\u00A7"),
          Map.entry("\u201D", "\"\u201C\u201E\u00AB\u00BB"),
          Map.entry("\"", "\u201D\u201C\u201E\u00AB\u00BB"),
          Map.entry(".", "\u2026"),
          Map.entry("?", "\u00BF"),
          Map.entry("!", "\u00A1"),
          Map.entry("\u2019", "'\u2018`\u201A"),
          Map.entry("'", "\u2019\u2018`\u201A"),
          Map.entry("%", "\u2030"),
          Map.entry("*", "\u00D7"),
          Map.entry("+", "\u00B1"),
          Map.entry("=", "\u2260\u2248"),
          Map.entry("<", "\u2264"),
          Map.entry(">", "\u2265"),
          // What the keys of signs show while typing Chinese.
          Map.entry("\uFF0C", ","),
          Map.entry("\u3002", ".\u2026"),
          Map.entry("\uFF1F", "?"),
          Map.entry("\uFF01", "!"),
          Map.entry("\uFF1A", ":"),
          Map.entry("\uFF1B", ";"),
          Map.entry("\uFF08", "(\u3010\u300A"),
          Map.entry("\uFF09", ")\u3011\u300B"),
          Map.entry("\u201C", "\"\u300C\u2018"),
          Map.entry("\u300A", "<"),
          Map.entry("\u300B", ">"));

  /**
   * One typing language.
   *
   * @param code the ISO 639 code, which the settings store
   * @param speech the locale that dictation asks a recognizer for
   * @param layouts the letter layouts to choose from, the usual one first
   * @param accents what holding a letter offers: a capital, a space and its accents, with bars between the keys
   * @param currencies currency signs in preference order; holding any one offers the rest
   * @param domains top-level domains offered when holding the period key of an address bar
   */
  public record Language(
      String code,
      String name,
      String speech,
      List<String> layouts,
      String accents,
      String currencies,
      List<String> domains) {
    public Locale locale() {
      return Locale.forLanguageTag(code);
    }

    /** Vietnamese types through extended Telex. */
    boolean telex() {
      return code.equals("vi");
    }

    /** The typed word in quotation marks, as the iOS suggestion bar shows it. */
    public String quote(String word) {
      return '\u201C' + word + '\u201D';
    }

    /** Whether holding this key opens a popup of alternates. */
    public boolean hasPopup(String key) {
      return alternates(key) != null;
    }

    /**
     * The labels of the callout over a held key, from left to right. Letters keep the key itself first;
     * digits, currencies and punctuation list only their alternates so holding and lifting types the first one.
     *
     * @param opensRight whether the default choice comes first; it is last where the callout opens to the left
     */
    public List<String> popupLabels(String key, boolean opensRight) {
      List<String> labels = new ArrayList<>();
      String accented = key == null ? null : accentMap().get(key);
      if (accented != null) {
        labels.add(key);
        for (int i = 0; i < accented.length(); i++) labels.add(accented.substring(i, i + 1));
      } else {
        String offered = symbolAlternates(key);
        if (offered != null)
          for (int i = 0; i < offered.length(); i++) labels.add(offered.substring(i, i + 1));
        else if (key != null) labels.add(key);
      }
      if (!opensRight) Collections.reverse(labels);
      return labels;
    }

    /** The domain suffixes over a held address-bar period, from left to right. */
    public List<String> domainLabels(boolean opensRight) {
      List<String> labels = new ArrayList<>(domains);
      if (!opensRight) Collections.reverse(labels);
      return labels;
    }

    private String alternates(String key) {
      if (key == null || key.isEmpty()) return null;
      String accented = accentMap().get(key);
      return accented != null ? accented : symbolAlternates(key);
    }

    private String symbolAlternates(String key) {
      if (key == null || key.isEmpty()) return null;
      if (key.length() == 1 && currencies.contains(key)) return currencies.replace(key, "");
      return SYMBOLS.get(key);
    }

    /** The accents of each key that has some, by its capital letter. */
    public Map<String, String> accentMap() {
      Map<String, String> byKey = new LinkedHashMap<>();
      for (String group : accents.split("\\|")) {
        int gap = group.indexOf(' ');
        if (gap > 0) byKey.put(group.substring(0, gap), group.substring(gap + 1));
      }
      return byKey;
    }
  }

  /** Typed in pinyin, which {@link hu.keyboard.proof.chinese.PinyinSession} turns into characters. */
  public static final String CHINESE = "zh";

  /** In the order of the settings. */
  public static final List<Language> ALL =
      List.of(
          new Language(
              "en",
              "English",
              "en-US",
              List.of("QWERTY", "QWERTZ", "AZERTY"),
              "A ÀÁÂÄÆÃÅĀ|E ÈÉÊËĒĖĘ|I ÎÏÍĪĮÌ|O ÔÖÒÓŒØŌÕ|U ÛÜÙÚŪ|C ÇĆČ|L Ł|N ÑŃ|S ßŚŠ|Y ŸÝ|Z ŽŹŻ",
              "$\u20AC\u00A3\u00A5\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".net", ".org", ".edu")),
          new Language(
              "vi",
              "Tiếng Việt",
              "vi-VN",
              List.of("QWERTY"),
              "A ĂÂÁÀẢÃẠ|E ÊÉÈẺẼẸ|I ÍÌỈĨỊ|O ÔƠÓÒỎÕỌ|U ƯÚÙỦŨỤ|Y ÝỲỶỸỴ|D Đ",
              "\u20AB$\u20AC\u00A3\u00A5\u20A9\u00A2\u20BD",
              List.of(".com", ".vn", ".net", ".org", ".edu")),
          new Language(
              "es",
              "Español",
              "es-ES",
              List.of("QWERTY-Ñ", "QWERTY"),
              "A ÁÀÂÄÆÃÅĀ|E ÉÈÊËĒĖĘ|I ÍÌÎÏĪĮ|O ÓÒÔÖŒØŌÕ|U ÚÜÙÛŪ|N ÑŃ|C ÇĆČ|S ßŚŠ|Y ŸÝ|Z ŽŹŻ",
              "\u20AC$\u00A3\u00A5\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".es", ".net", ".org", ".edu")),
          new Language(
              "fr",
              "Français",
              "fr-FR",
              List.of("AZERTY", "QWERTY", "QWERTZ"),
              "A ÀÂÆÁÄÃÅĀ|E ÉÈÊËĒĖĘ|I ÎÏÍÌĪĮ|O ÔŒÖÒÓØŌÕ|U ÙÛÜÚŪ|C ÇĆČ|Y ŸÝ|N ÑŃ|S ßŚŠ",
              "\u20AC$\u00A3\u00A5\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".fr", ".net", ".org", ".edu")),
          new Language(
              "de",
              "Deutsch",
              "de-DE",
              List.of("QWERTZ", "QWERTY"),
              "A ÄÀÁÂÆÃÅĀ|O ÖÔÒÓŒØŌÕ|U ÜÛÙÚŪ|S ßŚŠ|E ÈÉÊËĒĖĘ|I ÎÏÍĪĮÌ|C ÇĆČ|N ÑŃ|Y ŸÝ|Z ŽŹŻ",
              "\u20AC$\u00A3\u00A5\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".de", ".net", ".org", ".edu")),
          new Language(
              "pt",
              "Português",
              "pt-BR",
              List.of("QWERTY", "QWERTZ", "AZERTY"),
              "A ÁÀÂÃÄÆÅĀ|E ÉÊÈËĒĖĘ|I ÍÌÎÏĪĮ|O ÓÔÕÒÖŒØŌ|U ÚÜÙÛŪ|C ÇĆČ|N ÑŃ|S ßŚŠ",
              "$\u20AC\u00A3\u00A5\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".br", ".pt", ".net", ".org")),
          new Language(
              "it",
              "Italiano",
              "it-IT",
              List.of("QWERTY", "QWERTZ", "AZERTY"),
              "A ÀÁÂÄÆÃÅĀ|E ÈÉÊËĒĖĘ|I ÌÍÎÏĪĮ|O ÒÓÔÖŒØŌÕ|U ÙÚÛÜŪ|C ÇĆČ|N ÑŃ|S ßŚŠ",
              "\u20AC$\u00A3\u00A5\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".it", ".net", ".org", ".edu")),
          new Language(
              CHINESE,
              "简体中文",
              "zh-CN",
              List.of("QWERTY"),
              "U Ü",
              "\u00A5$\u20AC\u00A3\u20A9\u00A2\u20BD\u20AB",
              List.of(".com", ".cn", ".net", ".org", ".edu")));

  private Languages() {}

  /** Languages the settings and other interface text are translated into. */
  static List<Language> interfaceLanguages() {
    List<Language> translated = new ArrayList<>(ALL);
    translated.remove(get(CHINESE));
    return translated;
  }

  /** The language with exactly this code, or null. */
  public static Language get(String code) {
    for (Language language : ALL) if (language.code().equals(code)) return language;
    return null;
  }

  /** The typing language for a locale such as vi-VN, also in the old spelling vi_VN, or null. */
  static Language forLocale(String tag) {
    return tag == null ? null : get(Locale.forLanguageTag(tag.replace('_', '-')).getLanguage());
  }

  /** The code of the phone's own language where one can type in it, else English. */
  static String fallback() {
    Language phone = forLocale(Locale.getDefault().toLanguageTag());
    return phone == null ? DEFAULT : phone.code();
  }
}
