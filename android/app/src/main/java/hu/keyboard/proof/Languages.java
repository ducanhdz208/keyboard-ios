// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The typing languages in one place: letter layouts, long-press accents and the dictation locale. English
 * has word lists of its own, and Vietnamese types through extended Telex (see {@link Telex}).
 */
public final class Languages {
  /** What a phone in any other language starts with. */
  private static final String DEFAULT = "en";

  /**
   * One typing language.
   *
   * @param code the ISO 639 code, which the settings store
   * @param speech the locale that dictation asks a recognizer for
   * @param layouts the letter layouts to choose from, the usual one first
   * @param accents what holding a key offers: a capital, a space and its accents, with bars between the keys
   */
  public record Language(String code, String name, String speech, List<String> layouts, String accents) {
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

    /**
     * The labels of the callout over a held key, from left to right.
     *
     * @param opensRight whether the key itself comes first; it is last where the callout opens to the left
     */
    public List<String> popupLabels(String key, boolean opensRight) {
      List<String> labels = new ArrayList<>();
      labels.add(key);
      String accented = accentMap().getOrDefault(key, "");
      for (int i = 0; i < accented.length(); i++) labels.add(accented.substring(i, i + 1));
      if (!opensRight) Collections.reverse(labels);
      return labels;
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

  /** In the order of the settings. */
  public static final List<Language> ALL =
      List.of(
          new Language(
              "en",
              "English",
              "en-US",
              List.of("QWERTY", "QWERTZ", "AZERTY"),
              "A ÀÁÂÄÆÃÅĀ|E ÈÉÊËĒĖĘ|I ÎÏÍĪĮÌ|O ÔÖÒÓŒØŌÕ|U ÛÜÙÚŪ|C ÇĆČ|N ÑŃ|S ßŚŠ|Y ŸÝ|Z ŽŹŻ"),
          new Language(
              "vi",
              "Tiếng Việt",
              "vi-VN",
              List.of("QWERTY"),
              "A ĂÂÁÀẢÃẠ|E ÊÉÈẺẼẸ|I ÍÌỈĨỊ|O ÔƠÓÒỎÕỌ|U ƯÚÙỦŨỤ|Y ÝỲỶỸỴ|D Đ"));

  private Languages() {}

  /** Languages the settings and other interface text are translated into. */
  static List<Language> interfaceLanguages() {
    return ALL;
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
