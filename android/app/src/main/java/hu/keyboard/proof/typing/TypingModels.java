// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import android.content.Context;
import android.content.res.AssetManager;
import hu.keyboard.engine.SwipeEncoder;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;
import hu.keyboard.proof.emoji.EmojiWords;
import hu.keyboard.proof.swipe.EnglishSwipes;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.swipe.VietnameseSwipes;
import hu.keyboard.proof.vietnamese.LoanWords;
import hu.keyboard.proof.vietnamese.NextSyllables;
import hu.keyboard.proof.vietnamese.TelexFixer;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * Loads what the key areas, the suggestions and the swipes know about each language from the app's
 * assets, on background threads. Until it is there, taps go to the plain key areas.
 *
 * <p>Android makes a new keyboard whenever the user comes back to this one, and may hold on to the old
 * ones for a while. So they all share one copy of the data, and a closed one lets go of it.
 */
public final class TypingModels implements AutoCloseable {
  /** Everything for typing Vietnamese. */
  public record Vietnamese(
      VietnameseModel syllables, NextSyllables following, NextKeys next, TelexFixer fixer, EnglishFixer english) {}

  /** Everything for reading swipes in one language; whoever uses it locks the encoder. */
  public record Swipes(SwipeEncoder encoder, SwipeWords words) {}

  public final Executor main;
  private final ExecutorService loader = Executors.newSingleThreadExecutor(task -> new Thread(task, "typing models"));
  /** Main thread only. */
  private final Map<String, NextKeys> ready = new HashMap<>();
  private final Set<String> asked = new HashSet<>();
  private Map<String, EmojiWords> emoji = Map.of();
  private boolean emojiAsked;
  /** Null once this is closed. */
  private volatile Data data;

  public TypingModels(Context context) {
    main = context.getMainExecutor();
    data = Data.shared(context.getApplicationContext().getAssets());
  }

  /** What tends to come next in a typing language, or null while it loads. Main thread only. */
  public NextKeys next(String language) {
    NextKeys next = ready.get(language);
    if (next != null || data == null || !asked.add(language)) return next;
    loader.execute(
        () -> {
          Data open = data;
          NextKeys loaded = open == null ? null : open.next(language);
          if (loaded != null)
            main.execute(
                () -> {
                  if (data != null) ready.put(language, loaded);
                });
        });
    return null;
  }

  /** The emoji that words of a typing language stand for, or null while they load. Main thread only. */
  public EmojiWords emoji(String language) {
    if (!emojiAsked && data != null) {
      emojiAsked = true;
      loader.execute(
          () -> {
            Data open = data;
            Map<String, EmojiWords> loaded = open == null ? Map.of() : open.emoji();
            main.execute(
                () -> {
                  if (data != null) emoji = loaded;
                });
          });
    }
    return emoji.get(language);
  }

  /** Tells names such as Jimmy and Messenger; for any thread, and never waits for the data. */
  public Predicate<String> names() {
    return word -> {
      Data open = data;
      return open != null && open.names.test(word);
    };
  }

  /** Loads on first use, so for background threads only. Null when the data cannot be read. */
  public Vietnamese vietnamese() {
    Data open = data;
    return open == null ? null : open.vietnamese();
  }

  /** Like {@link #vietnamese}, for English typos. */
  public EnglishFixer englishFixer() {
    Data open = data;
    return open == null ? null : open.englishFixer();
  }

  /** Like {@link #vietnamese}, for what swipes in a language need. */
  public Swipes swipes(String language) {
    Data open = data;
    return open == null ? null : open.swipes(language);
  }

  /** A Vietnamese word is no English name: "Mai", "An", "Long". */
  public static Predicate<String> names(EnglishWords english, VietnameseModel model) {
    return word -> {
      int syllable = model.find(word.toLowerCase(Locale.ROOT));
      return english.name(word) && (syllable < 0 || !model.real(syllable));
    };
  }

  @Override
  public void close() {
    data = null;
    ready.clear();
    emoji = Map.of();
    loader.shutdown();
  }

  /** What was loaded so far: about 45 MB for both languages. */
  private static final class Data {
    /** Gone once no keyboard uses it. Guarded by the class. */
    private static WeakReference<Data> shared = new WeakReference<>(null);

    private final AssetManager assets;
    /** Guarded by this. */
    private EnglishWords english;
    private Phrases englishPhrases;
    private EnglishFixer englishFixer;
    private LetterModel englishLetters, novelLetters;
    private Vietnamese vietnamese;
    private boolean failed;
    private Phrases syllablePhrases;
    private LoanWords loanWords;
    private LetterModel syllableLetters;
    private SwipeEncoder encoder;
    private EnglishSwipes englishSwipes;
    private VietnameseSwipes vietnameseSwipes;
    /** Guarded by a lock of its own, as this small table need not wait for all the words. */
    private Map<String, EmojiWords> emoji;
    private final Object emojiLock = new Object();
    /** Tells names as far as the word data is loaded. */
    volatile Predicate<String> names = word -> false;

    private Data(AssetManager assets) {
      this.assets = assets;
    }

    static synchronized Data shared(AssetManager assets) {
      Data data = shared.get();
      if (data == null) shared = new WeakReference<>(data = new Data(assets));
      return data;
    }

    synchronized NextKeys next(String language) {
      if (language.equals("vi")) {
        Vietnamese loaded = vietnamese();
        return loaded == null ? null : loaded.next();
      }
      try {
        if (!language.equals("en")) return new NextKeys(letters(language), null);
        loadEnglish();
        return new NextKeys(englishLetters, english.words.tree);
      } catch (IOException | OutOfMemoryError failure) {
        report(failure);
        return null;
      }
    }

    synchronized Vietnamese vietnamese() {
      if (vietnamese != null || failed) return vietnamese;
      try (var syllables = assets.open("vietnamese/syllables.tsv");
          var loans = assets.open("vietnamese/loans.tsv");
          var phrases = assets.open("phrases/vi.bin")) {
        VietnameseModel model = VietnameseModel.load(syllables);
        TelexKeys telex = new TelexKeys(model);
        loadEnglish();
        LoanWords foreign = new LoanWords(english, englishPhrases, KeyTree.load(loans));
        LetterModel letters = letters("vi");
        syllablePhrases = Phrases.load(phrases);
        NextSyllables following = new NextSyllables(model, syllablePhrases);
        NextKeys next = new NextKeys(letters, foreign, model, following, telex);
        TelexFixer fixer = new TelexFixer(model, telex, foreign, next, letters, englishLetters, syllablePhrases);
        loanWords = foreign;
        syllableLetters = letters;
        vietnamese = new Vietnamese(model, following, next, fixer, englishFixer);
        names = names(english, model);
      } catch (IOException | OutOfMemoryError failure) {
        // Telex keeps working without suggestions.
        failed = true;
        report(failure);
      }
      return vietnamese;
    }

    synchronized EnglishFixer englishFixer() {
      try {
        loadEnglish();
      } catch (IOException | OutOfMemoryError failure) {
        report(failure);
      }
      return englishFixer;
    }

    synchronized Swipes swipes(String language) {
      try {
        if (encoder == null)
          try (var in = assets.open("swipe/model.bin")) {
            encoder = new SwipeEncoder(in.readAllBytes());
          }
        loadEnglish();
        if (englishSwipes == null) englishSwipes = new EnglishSwipes(english, englishPhrases, novelLetters);
        if (!language.equals("vi")) return new Swipes(encoder, englishSwipes);
        Vietnamese loaded = vietnamese();
        if (loaded == null) return null;
        if (vietnameseSwipes == null)
          vietnameseSwipes =
              new VietnameseSwipes(
                  englishSwipes, loanWords, loaded.syllables(), syllablePhrases, loaded.next(), syllableLetters);
        return new Swipes(encoder, vietnameseSwipes);
      } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError failure) {
        // Tapping works without it.
        report(failure);
        return null;
      }
    }

    private void loadEnglish() throws IOException {
      if (english != null) return;
      englishLetters = letters("en");
      try (var pairs = assets.open("phrases/en.bin");
          var words = assets.open("letters/en_words.tsv");
          var spelling = assets.open("letters/en_mistakes.tsv")) {
        Phrases phrases = Phrases.load(pairs);
        EnglishWords loaded = new EnglishWords(words, phrases);
        novelLetters = letters("new_words");
        englishFixer = new EnglishFixer(loaded, phrases, novelLetters, Mistakes.load(spelling));
        englishPhrases = phrases;
        english = loaded;
        names = loaded::name;
      }
    }

    Map<String, EmojiWords> emoji() {
      synchronized (emojiLock) {
        if (emoji == null)
          try (var words = assets.open("emoji/words.tsv")) {
            emoji = EmojiWords.load(words);
          } catch (IOException missing) {
            emoji = Map.of(); // Words are offered without them.
          }
        return emoji;
      }
    }

    private LetterModel letters(String language) throws IOException {
      try (var in = assets.open("letters/" + language + ".txt")) {
        return LetterModel.load(in);
      }
    }

    /** The next keyboard tries again. */
    private void report(Throwable failure) {
      android.util.Log.w("TypingModels", "Unavailable: " + failure.getClass().getSimpleName());
      synchronized (Data.class) {
        if (shared.get() == this) shared.clear();
      }
    }
  }
}
