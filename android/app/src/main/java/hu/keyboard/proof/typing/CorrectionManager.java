// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.SuggestionQueue;
import hu.keyboard.proof.vietnamese.TelexKeys;

/**
 * Lets {@link EnglishFixer} look at typed words on a thread of its own and brings its answers back to the main
 * thread, from which everything here is called.
 */
public final class CorrectionManager implements AutoCloseable {
  /** Leaves a word alone and offers nothing. */
  private static final CompositionSession.Result AS_TYPED = new CompositionSession.Result(true, List.of());

  private final WordMemory memory;
  private final TypingModels models;
  private final SuggestionQueue queue;

  public CorrectionManager(WordMemory memory, TypingModels models) {
    this.memory = memory;
    this.models = models;
    queue = new SuggestionQueue("English suggestions", models.main);
  }

  /**
   * An empty {@code word} asks for the words likely to come next. A request that a newer one overtakes before its
   * turn comes gets no answer.
   *
   * @param before the text before the word, as far as it is known
   * @param last the word before it, where that may still change; else null
   * @param learns whether the field is one to learn from: elsewhere the learned words are only read
   */
  public void request(
      String word,
      String before,
      CompositionSession.Finished last,
      boolean learns,
      int[] x,
      int[] y,
      KeyTargets targets,
      Consumer<CompositionSession.Result> callback) {
    queue.submit(word.isEmpty(), () -> answer(word, before, last, learns, x, y, targets), callback);
  }

  /** Typing goes on as it is where the word lists cannot be read. */
  private CompositionSession.Result answer(
      String word,
      String before,
      CompositionSession.Finished last,
      boolean learns,
      int[] x,
      int[] y,
      KeyTargets targets) {
    try {
      EnglishFixer fixer = models.englishFixer();
      return fixer == null
          ? AS_TYPED
          : again(fixer, last, word, x, y, targets, english(fixer, word, before, x, y, targets, memory, learns));
    } catch (RuntimeException | OutOfMemoryError failure) {
      // Not its message, which could tell what was typed.
      Log.w("CorrectionManager", "No answer: " + failure.getClass().getSimpleName());
      return AS_TYPED;
    }
  }

  /** The same for a field to learn from. */
  public static CompositionSession.Result english(
      EnglishFixer fixer,
      String word,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory) {
    return english(fixer, word, before, x, y, targets, memory, true);
  }

  /**
   * English has a model of its own, which knows more words, misspellings and the words before.
   *
   * @param learns whether misspellings may be dropped from the learned words, or these are only read
   */
  public static CompositionSession.Result english(
      EnglishFixer fixer,
      String word,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory,
      boolean learns) {
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    if (word.isEmpty()) {
      for (String next : fixer.next(before, 3)) candidates.add(new CompositionSession.Candidate(next, 1, true));
      return new CompositionSession.Result(false, List.copyOf(candidates));
    }
    Taps taps = taps(word, x, y, targets);
    // Someone who held a key for an accent meant it.
    if (taps == null) return AS_TYPED;
    if (learns) memory.sift(word, own -> fixer.misspelled(own, targets));
    EnglishFixer.Fix fix = fixer.fix(word, taps, before, memory.plain());
    for (String own : WordMemory.complete(memory.plain(), word, 1))
      candidates.add(new CompositionSession.Candidate(own, 0, true));
    for (String other : fix.others) candidates.add(new CompositionSession.Candidate(other, 0, true));
    return new CompositionSession.Result(fix.known, List.copyOf(candidates), fix.word, null);
  }

  /** The taps of an English word, or null when it has other letters than a to z. */
  private static Taps taps(String word, int[] x, int[] y, KeyTargets targets) {
    // An apostrophe has no key of its own among the letters.
    StringBuilder letters = new StringBuilder();
    int[] tapX = new int[x.length], tapY = new int[y.length];
    for (int i = 0; i < Math.min(word.length(), x.length); i++)
      if (word.charAt(i) != '\'' && word.charAt(i) != '\u2019') {
        tapX[letters.length()] = x[i];
        tapY[letters.length()] = y[i];
        letters.append(word.charAt(i));
      }
    String keys = letters.toString().toLowerCase(Locale.ROOT);
    boolean plain = word.length() == x.length && TelexKeys.letters(keys);
    return plain ? targets.read(keys, tapX, tapY) : null;
  }

  /** The answer for a word, with what it says about the one before. */
  public static CompositionSession.Result again(
      EnglishFixer fixer,
      CompositionSession.Finished last,
      String word,
      int[] x,
      int[] y,
      KeyTargets targets,
      CompositionSession.Result result) {
    Taps taps = last == null || word.isEmpty() ? null : taps(word, x, y, targets);
    if (taps == null || taps.size() == 0) return result;
    return result.with(null, fixer.again.look(last, result.written(word), taps, targets));
  }

  @Override
  public void close() {
    queue.close();
  }
}
