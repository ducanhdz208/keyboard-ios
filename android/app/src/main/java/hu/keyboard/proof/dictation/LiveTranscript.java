// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The text of a dictation with the live model. While someone speaks, the model sends guesses for the
 * words since the last pause, each replacing the one before; at a pause it settles them. The guesses
 * tell which marks were spoken, and only those are shown.
 */
final class LiveTranscript {
  /** So many pieces are enough to understand a correction. */
  private static final int PIECES = 8;

  private final Predicate<String> names;
  /** The text as the model writes it, with punctuation of its own. */
  private String whole = "";
  private SpokenText spoken;
  /** The last guess, with the marks of the ones before it. */
  private String heard = "";
  private final List<String> pieces = new ArrayList<>();

  LiveTranscript(Predicate<String> names) {
    this(names, "");
  }

  LiveTranscript(Predicate<String> names, String language) {
    this.names = names;
    spoken = SpokenText.forLanguage(language);
  }

  void hear(String guess) {
    heard = spoken.mergeGuesses(heard, guess);
  }

  void settle(String text) {
    if (!heard.isBlank()) pieces.add(heard.strip());
    if (pieces.size() > PIECES) pieces.remove(0);
    whole = whole.isEmpty() ? text.strip() : (whole + " " + text.strip()).strip();
    // A piece begins like a sentence, so it is told apart by a full stop that nobody spoke.
    spoken = spoken.settle(heard, spoken.isEmpty() ? text : spoken.text() + ". " + text.strip(), names);
    heard = "";
  }

  /**
   * Puts a corrected text in the place of the one that stood when the correction was asked for.
   *
   * @return false if that one has changed since
   */
  boolean correct(String before, String after) {
    if (!whole.startsWith(before)) return false;
    if (after.equals(before)) return true;
    whole = (after + whole.substring(before.length())).strip();
    spoken = spoken.settle("", whole, names);
    return true;
  }

  /** Whether words are still waiting to be settled. */
  boolean open() {
    return !heard.isBlank();
  }

  /** The settled text as the model wrote it. */
  String whole() {
    return whole;
  }

  /** What was heard, one entry for each pause; the last ones only. */
  List<String> pieces() {
    return List.copyOf(pieces);
  }

  String text() {
    return heard.isBlank() ? spoken.text() : spoken.with(heard, false, names).text();
  }
}
