// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.util.Locale;

/**
 * What stands in the emoji search field. In Vietnamese it holds the words that Telex makes of the keys, and
 * next to them the keys themselves, as someone may look for an English word too.
 */
final class EmojiQuery {
  /** The words before the last, and the last one as Telex writes it and as its keys. */
  private String before = "", word = "", keys = "";
  private final Telex telex = new Telex();

  void clear() {
    before = word = keys = "";
    telex.reset();
  }

  boolean isEmpty() {
    return text().isEmpty();
  }

  void type(String value, boolean vietnamese) {
    if (vietnamese && value.length() == 1 && (Character.isLetter(value.charAt(0)) || Telex.composes(value))) {
      word = telex.type(word, value);
      keys += value;
      return;
    }
    before = text() + value;
    word = keys = "";
    telex.reset();
  }

  void delete() {
    String text = text();
    if (text.isEmpty()) return;
    String left = text.substring(0, text.offsetByCodePoints(text.length(), -1));
    int start = left.length();
    while (start > 0 && Character.isLetter(left.charAt(start - 1))) start--;
    before = left.substring(0, start);
    word = keys = left.substring(start);
    telex.reset();
  }

  /** The text as Telex writes it. */
  String text() {
    return before + word;
  }

  /** The same with the last word as it was typed, "heart" rather than "heảt". */
  String typed() {
    return before + keys.toLowerCase(Locale.ROOT);
  }
}
