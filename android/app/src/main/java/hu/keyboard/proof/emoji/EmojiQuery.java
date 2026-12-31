// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import hu.keyboard.proof.vietnamese.Telex;

/**
 * What stands in the emoji search field. In Vietnamese it holds the words that Telex or VNI makes of the keys, and
 * next to them the keys themselves, as someone may look for an English word too.
 */
public final class EmojiQuery {
  /** A word that is done, as it is written and as its keys, or what was typed after one. */
  private record Part(String text, String keys, boolean word) {}

  private final List<Part> before = new ArrayList<>();
  /** The last word, in both ways. */
  private String word = "", keys = "";
  private Telex telex = new Telex();

  public void clear() {
    before.clear();
    word = keys = "";
    telex.reset();
  }

  boolean isEmpty() {
    return before.isEmpty() && word.isEmpty();
  }

  public void type(String value, boolean vietnamese) {
    type(value, vietnamese, Telex.Mode.TELEX);
  }

  /** @param mode how Vietnamese marks are typed; in VNI a digit that marks the word belongs to it */
  public void type(String value, boolean vietnamese, Telex.Mode mode) {
    if (value.isEmpty()) return;
    if (telex.mode() != mode) telex = new Telex(mode);
    boolean digit = vietnamese && telex.canApply(word, value);
    if (digit
        || vietnamese && value.length() == 1
            && (Character.isLetter(value.charAt(0)) || mode == Telex.Mode.TELEX && Telex.composes(value))) {
      word = telex.type(word, value);
      keys += value;
      // A digit taken back stands behind its word, which is done then: an open word holds no digit.
      if (digit && word.endsWith(value)) {
        before.add(new Part(word, word, false));
        word = keys = "";
      }
      return;
    }
    if (!word.isEmpty()) before.add(new Part(word, keys, true));
    before.add(new Part(value, value, false));
    word = keys = "";
    telex.reset();
  }

  /**
   * Takes off the last letter that the field shows.
   *
   * @param byKeys whether it shows the keys, "hearts", and not what Telex makes of them, "heát"
   */
  public void delete(boolean byKeys) {
    if (isEmpty()) return;
    telex.reset();
    if (word.isEmpty()) {
      String left = shorter(before.remove(before.size() - 1).text());
      if (!left.isEmpty()) before.add(new Part(left, left, false));
      else if (!before.isEmpty() && before.get(before.size() - 1).word()) {
        // Nothing stands after this word any more, so it goes on.
        Part open = before.remove(before.size() - 1);
        word = open.text();
        keys = open.keys();
      }
      return;
    }
    if (byKeys) {
      keys = shorter(keys);
      word = "";
      for (int i = 0; i < keys.length(); i++) word = telex.type(word, keys.substring(i, i + 1));
      return;
    }
    String left = Telex.shortened(shorter(word)), made = "", kept = left;
    // Without its b, "heảtb" is what the keys "heart" make, so these are still the keys.
    for (int i = 0; i < keys.length(); i++) {
      made = telex.type(made, keys.substring(i, i + 1));
      if (made.equals(left)) kept = keys.substring(0, i + 1);
    }
    word = left;
    keys = kept;
    telex.reset();
  }

  private static String shorter(String text) {
    return text.substring(0, text.offsetByCodePoints(text.length(), -1));
  }

  /** The text as Telex writes it. */
  public String text() {
    StringBuilder text = new StringBuilder();
    for (Part part : before) text.append(part.text());
    return text.append(word).toString();
  }

  /** The same with the words as they were typed, "heart" rather than "heảt". */
  public String typed() {
    StringBuilder typed = new StringBuilder();
    for (Part part : before) typed.append(part.word() ? part.keys().toLowerCase(Locale.ROOT) : part.text());
    return typed.append(keys.toLowerCase(Locale.ROOT)).toString();
  }
}
