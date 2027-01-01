// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import java.util.function.Predicate;

/** Fits dictated text to what stands before the cursor: the space, and the first letter's case. */
public final class DictationText {
  private DictationText() {}

  /**
   * @param before the text left of the cursor, at least its last line's end
   * @param capital whether the field wants a capital here
   * @param names tells names, which keep their capital; see {@link SpokenText}
   */
  public static String fit(String text, CharSequence before, boolean capital, Predicate<String> names) {
    if (text.isBlank()) return "";
    String value = text.strip();
    int first = value.codePointAt(0), rest = Character.charCount(first);
    if (capital) value = Character.toString(Character.toUpperCase(first)) + value.substring(rest);
    else if (Character.isUpperCase(first) && inSentence(before) && !name(value, names))
      value = Character.toString(Character.toLowerCase(first)) + value.substring(rest);
    // Chinese is written without spaces.
    return (spaced(before) && begins(first) && !Character.isIdeographic(first) ? " " : "") + value;
  }

  /** Whether something new begins with this sign: a word, a quotation, a price or an emoji, but no comma. */
  private static boolean begins(int first) {
    if (Character.isLetterOrDigit(first)) return true;
    return switch (Character.getType(first)) {
      case Character.START_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.CURRENCY_SYMBOL,
          Character.OTHER_SYMBOL -> true;
      default -> false;
    };
  }

  private static boolean spaced(CharSequence before) {
    if (before.length() == 0) return false;
    char last = before.charAt(before.length() - 1);
    return !Character.isWhitespace(last) && "([{“‘\"'/@#".indexOf(last) < 0;
  }

  /** Whether the text so far stops in the middle of a sentence. */
  private static boolean inSentence(CharSequence before) {
    int end = before.length();
    while (end > 0 && before.charAt(end - 1) == ' ') end--;
    if (end == 0) return false;
    char last = before.charAt(end - 1);
    return Character.isLetterOrDigit(last) || last == ',' || last == ';';
  }

  /** Recognizers begin every sentence with a capital, but these words keep theirs anywhere. */
  private static boolean name(String value, Predicate<String> names) {
    String[] words = value.split("\\s+", 3);
    if (SpokenText.name(words[0].replaceAll("[^\\p{L}\\p{N}]+$", ""), names)) return true;
    if (words[0].equals("I") || words[0].startsWith("I'") || words[0].startsWith("I’")) return true;
    // USB, iOS-like spellings, and names of several words such as Hà Nội.
    if (words[0].length() > 1 && Character.isUpperCase(words[0].charAt(1))) return true;
    return words.length > 1
        && !words[0].endsWith(",")
        && Character.isUpperCase(words[1].codePointAt(0))
        && !words[1].equals("I");
  }
}
