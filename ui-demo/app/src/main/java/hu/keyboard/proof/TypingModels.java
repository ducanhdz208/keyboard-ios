// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/**
 * Loads what the key areas and the Vietnamese suggestions know about each language, once, from the
 * app's assets on a background thread. Until it is there, taps go to the plain key areas.
 */
final class TypingModels implements AutoCloseable {
  /** Everything for typing Vietnamese. */
  record Vietnamese(VietnameseModel syllables, NextKeys next, TelexFixer fixer, EnglishFixer english) {}

  private final Context context;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  /** Main thread only. */
  private final Map<String, NextKeys> ready = new HashMap<>();
  private final Set<String> asked = new HashSet<>();
  private boolean closed;
  /** Guarded by this. */
  private EnglishWords english;
  private Phrases englishPhrases;
  private EnglishFixer englishFixer;
  private LetterModel englishLetters;
  private Vietnamese vietnamese;
  private boolean failed;
  /** Tells names as far as the word data is loaded. */
  private volatile Predicate<String> names = word -> false;

  TypingModels(Context context) {
    this.context = context.getApplicationContext();
  }

  /** What tends to come next in a typing language, or null while it loads. Main thread only. */
  NextKeys next(String language) {
    NextKeys next = ready.get(language);
    if (next != null || closed || !asked.add(language)) return next;
    worker.execute(
        () -> {
          NextKeys loaded = load(language);
          if (loaded != null)
            main.post(
                () -> {
                  if (!closed) ready.put(language, loaded);
                });
        });
    return null;
  }

  private synchronized NextKeys load(String language) {
    if (language.equals("vi")) {
      Vietnamese loaded = vietnamese();
      return loaded == null ? null : loaded.next();
    }
    try {
      if (!language.equals("en")) return new NextKeys(letters(language), null);
      loadEnglish();
      return new NextKeys(englishLetters, english.words.tree);
    } catch (IOException failure) {
      report(failure);
      return null;
    }
  }

  /** Tells names such as Jimmy and Messenger; for any thread, and never waits for the data. */
  Predicate<String> names() {
    return word -> names.test(word);
  }

  /** Loads on first use, so for background threads only. Null when the data cannot be read. */
  synchronized Vietnamese vietnamese() {
    if (vietnamese != null || failed) return vietnamese;
    try (var syllables = context.getAssets().open("vietnamese/syllables.tsv");
        var pairs = context.getAssets().open("vietnamese/pairs.tsv");
        var loans = context.getAssets().open("vietnamese/loans.tsv");
        var phrases = context.getAssets().open("phrases/vi.bin")) {
      VietnameseModel model = VietnameseModel.load(syllables, pairs);
      TelexKeys telex = new TelexKeys(model);
      loadEnglish();
      LoanWords foreign = new LoanWords(english, englishPhrases, KeyTree.load(loans));
      LetterModel letters = letters("vi");
      NextKeys next = new NextKeys(letters, foreign, model, telex);
      TelexFixer fixer = new TelexFixer(model, telex, foreign, next, letters, englishLetters, Phrases.load(phrases));
      vietnamese = new Vietnamese(model, next, fixer, englishFixer);
      names = names(english, model);
    } catch (IOException failure) {
      // Telex keeps working without suggestions.
      failed = true;
      report(failure);
    }
    return vietnamese;
  }

  /** Like {@link #vietnamese}, for English typos. */
  synchronized EnglishFixer englishFixer() {
    try {
      loadEnglish();
    } catch (IOException failure) {
      report(failure);
    }
    return englishFixer;
  }

  private void loadEnglish() throws IOException {
    if (english != null) return;
    englishLetters = letters("en");
    try (var pairs = context.getAssets().open("phrases/en.bin");
        var words = context.getAssets().open("letters/en_words.tsv");
        var spelling = context.getAssets().open("letters/en_mistakes.tsv")) {
      Phrases phrases = Phrases.load(pairs);
      EnglishWords loaded = new EnglishWords(words, phrases);
      englishFixer = new EnglishFixer(loaded, phrases, letters("new_words"), Mistakes.load(spelling));
      englishPhrases = phrases;
      english = loaded;
      names = loaded::name;
    }
  }

  /** A Vietnamese word is no English name: "Mai", "An", "Long". */
  static Predicate<String> names(EnglishWords english, VietnameseModel model) {
    return word -> {
      int syllable = model.find(word.toLowerCase(Locale.ROOT));
      return english.name(word) && (syllable < 0 || !model.real(syllable));
    };
  }

  private LetterModel letters(String language) throws IOException {
    try (var in = context.getAssets().open("letters/" + language + ".txt")) {
      return LetterModel.load(in);
    }
  }

  private static void report(Exception failure) {
    android.util.Log.w("TypingModels", "Unavailable: " + failure.getClass().getSimpleName());
  }

  @Override
  public void close() {
    closed = true;
    ready.clear();
    worker.shutdown();
  }
}
