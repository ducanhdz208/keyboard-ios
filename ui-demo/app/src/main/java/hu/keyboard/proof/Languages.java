// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The typing languages in one place: letter layouts, long-press accents and the dictation locale. English
 * has word lists of its own, and Vietnamese types through extended Telex (see {@link Telex}).
 */
final class Languages {
  /**
   * @param layouts letter layouts, the first is the default
   * @param accents long-press variants per key, "A ÁÀ|E É" (the key's own letter is added)
   */
  record Language(String code, String name, String speech, List<String> layouts, String accents) {
    Locale locale() {
      return Locale.forLanguageTag(code);
    }

    /** Vietnamese types through extended Telex rather than a binary dictionary. */
    boolean telex() {
      return code.equals("vi");
    }

    /** The typed word in quotation marks, as the iOS suggestion bar shows it. */
    String quote(String word) {
      return "\u201c" + word + "\u201d";
    }

    /** Visible order, including the base key. */
    List<String> popupLabels(String key, boolean rightward) {
      List<String> labels = new java.util.ArrayList<>();
      labels.add(key);
      accentMap().getOrDefault(key, "").codePoints()
          .forEach(cp -> labels.add(new String(Character.toChars(cp))));
      if (!rightward) java.util.Collections.reverse(labels);
      return labels;
    }

    /** Variants for each base letter, without the base letter itself. */
    Map<String, String> accentMap() {
      Map<String, String> result = new LinkedHashMap<>();
      if (accents.isEmpty()) return result;
      for (String group : accents.split("\\|")) {
        String[] parts = group.trim().split(" ", 2);
        result.put(parts[0], parts[1]);
      }
      return result;
    }
  }

  static final List<Language> ALL =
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

  /** Languages the settings and other interface text are translated into. */
  static List<Language> interfaceLanguages() {
    return ALL;
  }

  private Languages() {}

  static Language get(String code) {
    for (Language language : ALL) if (language.code.equals(code)) return language;
    return null;
  }

  /** Maps a locale such as pt-BR or en_GB to a supported language, or null. */
  static Language forLocale(String tag) {
    if (tag == null || tag.isEmpty()) return null;
    return get(tag.replace('_', '-').split("-")[0].toLowerCase(Locale.ROOT));
  }

  /** The phone's language when supported, otherwise English. */
  static String fallback() {
    Language system = forLocale(Locale.getDefault().toLanguageTag());
    return system == null ? "en" : system.code;
  }
}
