// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import android.content.Context;
import android.content.res.AssetManager;
import hu.keyboard.engine.SwipeEncoder;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Predicate;
import hu.keyboard.proof.Languages;
import hu.keyboard.proof.emoji.EmojiWords;
import hu.keyboard.proof.swipe.EnglishSwipes;
import hu.keyboard.proof.swipe.PinyinSwipes;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.swipe.VietnameseSwipes;
import hu.keyboard.proof.vietnamese.LoanWords;
import hu.keyboard.proof.vietnamese.NextSyllables;
import hu.keyboard.proof.vietnamese.TelexFixer;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;
import hu.keyboard.proof.chinese.PinyinEngine;
import hu.keyboard.proof.chinese.PinyinWords;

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

  /** Loads on first use, so for background threads only. Null when the data cannot be read. */
  public PinyinEngine.Models chinese() {
    Data open = data;
    return open == null ? null : open.chinese();
  }

  /** Everything for reading swipes in one language; whoever uses it locks the encoder. */
  public record Swipes(SwipeEncoder encoder, SwipeWords words) {}

  /**
   * Bounded access-order LRU cache keeping at most {@code maxTotal} Latin bundles in memory.
   * When a language (such as {@code "en"} for Vietnamese {@link LoanWords}) is pinned, it is
   * protected from eviction and the remaining non-pinned slots shrink accordingly.
   */
  static final class LatinCache<V> {
    private final int maxTotal;
    private final Function<String, V> loader;
    private final LinkedHashMap<String, V> lru = new LinkedHashMap<>(4, 0.75f, true);
    private String pinnedKey;
    private V pinnedValue;
    private volatile Set<String> residentKeys = Set.of();
    private volatile boolean pinned;

    LatinCache(int maxTotal, Function<String, V> loader) {
      this.maxTotal = maxTotal;
      this.loader = loader;
    }

    synchronized V get(String language) {
      if (language.equals(pinnedKey) && pinnedValue != null) return pinnedValue;
      V cached = lru.get(language);
      if (cached != null) return cached;
      V loaded = loader.apply(language);
      if (loaded == null) return null;
      lru.put(language, loaded);
      trim();
      updateSnapshot();
      return loaded;
    }

    synchronized V pin(String language) {
      if (language.equals(pinnedKey) && pinnedValue != null) return pinnedValue;
      V value = lru.remove(language);
      if (value == null) value = loader.apply(language);
      if (value == null) return null;
      pinnedKey = language;
      pinnedValue = value;
      trim();
      updateSnapshot();
      return value;
    }

    private void trim() {
      int limit = Math.max(0, maxTotal - (pinnedValue != null ? 1 : 0));
      while (lru.size() > limit) {
        String eldest = lru.keySet().iterator().next();
        lru.remove(eldest);
      }
    }

    private void updateSnapshot() {
      Set<String> keys = new HashSet<>(lru.keySet());
      if (pinnedKey != null && pinnedValue != null) keys.add(pinnedKey);
      residentKeys = Set.copyOf(keys);
      pinned = pinnedValue != null;
    }

    Set<String> residentKeys() {
      return residentKeys;
    }

    boolean isPinned() {
      return pinned;
    }

    synchronized int size() {
      return lru.size() + (pinnedValue != null ? 1 : 0);
    }

    synchronized int nonPinnedSize() {
      return lru.size();
    }

    synchronized boolean contains(String language) {
      return (language.equals(pinnedKey) && pinnedValue != null) || lru.containsKey(language);
    }

    synchronized void clear() {
      lru.clear();
      pinnedKey = null;
      pinnedValue = null;
      updateSnapshot();
    }
  }

  /**
   * Main-thread {@link NextKeys} cache bounded in lockstep with {@link LatinCache} so evicted Latin
   * word trees are released immediately instead of being pinned on the main thread.
   */
  static final class NextCache {
    private final int maxTotal;
    private final LinkedHashMap<String, NextKeys> latin = new LinkedHashMap<>(4, 0.75f, true);
    private final Set<String> asked = new HashSet<>();
    private NextKeys vietnamese;

    NextCache(int maxTotal) {
      this.maxTotal = maxTotal;
    }

    NextKeys get(String language) {
      return "vi".equals(language) ? vietnamese : latin.get(language);
    }

    boolean shouldLoad(String language) {
      return asked.add(language);
    }

    void put(String language, NextKeys value, Set<String> residentLatin, boolean enPinned) {
      if ("vi".equals(language)) {
        vietnamese = value;
      } else if (value != null) {
        latin.put(language, value);
      }
      prune(residentLatin, enPinned);
    }

    void prune(Set<String> residentLatin, boolean enPinned) {
      boolean pinEn = enPinned || vietnamese != null;
      Iterator<Map.Entry<String, NextKeys>> it = latin.entrySet().iterator();
      while (it.hasNext()) {
        Map.Entry<String, NextKeys> entry = it.next();
        String lang = entry.getKey();
        if (entry.getValue().hasWordTree() && !residentLatin.contains(lang)) {
          it.remove();
          asked.remove(lang);
        }
      }
      int nonEnLimit = Math.max(0, maxTotal - (pinEn ? 1 : 0));
      int nonEnCount = 0;
      for (String lang : latin.keySet()) {
        if (!(pinEn && "en".equals(lang))) nonEnCount++;
      }
      if (nonEnCount > nonEnLimit) {
        Iterator<String> keys = latin.keySet().iterator();
        while (keys.hasNext() && nonEnCount > nonEnLimit) {
          String oldest = keys.next();
          if (pinEn && "en".equals(oldest)) continue;
          keys.remove();
          asked.remove(oldest);
          nonEnCount--;
        }
      }
    }

    int latinSize() {
      return latin.size();
    }

    boolean containsLatin(String language) {
      return latin.containsKey(language);
    }

    void clear() {
      latin.clear();
      vietnamese = null;
      asked.clear();
    }
  }

  private static final int MAX_LATIN_MODELS = 2;

  public final Executor main;
  private final ExecutorService loader = Executors.newSingleThreadExecutor(task -> new Thread(task, "typing models"));
  /** Main thread only: bounded alongside {@link Data#latin} so evicted word trees are not retained. */
  private final NextCache ready = new NextCache(MAX_LATIN_MODELS);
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
    Data open = data;
    if (open != null) ready.prune(open.residentLatin(), open.isEnglishPinned());
    NextKeys next = ready.get(language);
    if (next != null || open == null || !ready.shouldLoad(language)) return next;
    loader.execute(
        () -> {
          Data current = data;
          NextKeys loaded = current == null ? null : current.next(language);
          if (loaded != null)
            main.execute(
                () -> {
                  Data live = data;
                  if (live != null) ready.put(language, loaded, live.residentLatin(), live.isEnglishPinned());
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

  /** Loads on first use, so for background threads only. Null when the data cannot be read. */
  public EnglishFixer fixer(String language) {
    Data open = data;
    return open == null || language == null ? null : open.fixer(language);
  }

  /** Like {@link #vietnamese}, for English typos. */
  public EnglishFixer englishFixer() {
    return fixer("en");
  }

  /** Like {@link #vietnamese}, for what swipes in a language need. */
  public Swipes swipes(String language) {
    Data open = data;
    return open == null ? null : open.swipes(language);
  }

  /** Whether a language is not in memory, be it that it never was or that another one needed the room. */
  public boolean absent(String language) {
    Data open = data;
    if (open == null || !Data.latin(language)) return false;
    return !("vi".equals(language) ? open.isEnglishPinned() : open.residentLatin().contains(language));
  }

  /** Whether two languages fit into memory together. Vietnamese needs English as well, which leaves room for one more. */
  public boolean together(String one, String other) {
    Data open = data;
    boolean kept = one.equals("vi") || one.equals("en") || other.equals("vi") || other.equals("en");
    return kept || open == null || !open.isEnglishPinned();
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

  /** Everything loaded for one Latin language. */
  private static final class LatinBundle {
    final EnglishWords words;
    final Phrases phrases;
    final EnglishFixer fixer;
    final LetterModel letters;
    final LetterModel novelLetters;
    EnglishSwipes swipes;

    LatinBundle(
        EnglishWords words,
        Phrases phrases,
        EnglishFixer fixer,
        LetterModel letters,
        LetterModel novelLetters) {
      this.words = words;
      this.phrases = phrases;
      this.fixer = fixer;
      this.letters = letters;
      this.novelLetters = novelLetters;
    }
  }

  /** What was loaded so far: keeps at most 2 Latin bundles in LRU order (pinning {@code en} when {@code vi} loads). */
  private static final class Data {
    /** Gone once no keyboard uses it. Guarded by the class. */
    private static WeakReference<Data> shared = new WeakReference<>(null);

    private final AssetManager assets;
    /** Guarded by this. */
    private final LatinCache<LatinBundle> latin = new LatinCache<>(MAX_LATIN_MODELS, this::loadLatin);
    private LetterModel novelLetters;
    private Vietnamese vietnamese;
    private boolean failed;
    /** Guarded by a lock of its own, as Chinese need not wait for the words of the other languages. */
    private PinyinEngine.Models chinese;
    private final Object chineseLock = new Object();
    private Phrases syllablePhrases;
    private LoanWords loanWords;
    private LetterModel syllableLetters;
    private SwipeEncoder encoder;
    private VietnameseSwipes vietnameseSwipes;
    private PinyinSwipes pinyinSwipes;
    /** Guarded by a lock of its own, as this small table need not wait for all the words. */
    private Map<String, EmojiWords> emoji;
    private final Object emojiLock = new Object();
    /** Held weakly so evicting {@code en} frees its {@link EnglishWords} and {@link WordTree}. */
    private volatile WeakReference<EnglishWords> englishWords = new WeakReference<>(null);
    /** Tells names as far as the word data is loaded. */
    volatile Predicate<String> names = word -> false;

    private Data(AssetManager assets) {
      this.assets = assets;
    }

    /** Whether a language is written in the letters of its keys, so that it has words to type and to swipe. */
    private static boolean latin(String language) {
      return Languages.get(language) != null && !language.equals(Languages.CHINESE);
    }

    Set<String> residentLatin() {
      return latin.residentKeys();
    }

    boolean isEnglishPinned() {
      return latin.isPinned();
    }

    static synchronized Data shared(AssetManager assets) {
      Data data = shared.get();
      if (data == null) shared = new WeakReference<>(data = new Data(assets));
      return data;
    }

    PinyinEngine.Models chinese() {
      synchronized (chineseLock) {
        if (chinese == null)
          try (var words = assets.open("chinese/words.bin");
              var pairs = assets.open("phrases/zh.bin")) {
            chinese = new PinyinEngine.Models(PinyinWords.load(words), Phrases.load(pairs));
          } catch (IOException | OutOfMemoryError failure) {
            report(failure);
          }
        return chinese;
      }
    }

    synchronized NextKeys next(String language) {
      if ("vi".equals(language)) {
        Vietnamese loaded = vietnamese();
        return loaded == null ? null : loaded.next();
      }
      if (Languages.CHINESE.equals(language)) {
        try {
          PinyinSwipes loaded = pinyinSwipes();
          return loaded == null ? null : new NextKeys(loaded.keys);
        } catch (OutOfMemoryError failure) {
          report(failure);
          return null;
        }
      }
      if (!latin(language)) return null;
      LatinBundle bundle = latin.get(language);
      if (bundle != null) return new NextKeys(bundle.letters, bundle.words.words.tree);
      try {
        return new NextKeys(letters(language), null);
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
        LatinBundle en = latin.pin("en");
        if (en == null) {
          failed = true;
          return null;
        }
        LoanWords foreign = new LoanWords(en.words, en.phrases, KeyTree.load(loans));
        LetterModel letters = letters("vi");
        syllablePhrases = Phrases.load(phrases);
        NextSyllables following = new NextSyllables(model, syllablePhrases);
        NextKeys next = new NextKeys(letters, foreign, model, following, telex);
        TelexFixer fixer = new TelexFixer(model, telex, foreign, next, letters, en.letters, syllablePhrases);
        loanWords = foreign;
        syllableLetters = letters;
        vietnamese = new Vietnamese(model, following, next, fixer, en.fixer);
        names = names(en.words, model);
      } catch (IOException | OutOfMemoryError failure) {
        // Telex keeps working without suggestions.
        failed = true;
        report(failure);
      }
      return vietnamese;
    }

    synchronized EnglishFixer fixer(String language) {
      if ("vi".equals(language) || !latin(language)) return null;
      LatinBundle bundle = latin.get(language);
      return bundle == null ? null : bundle.fixer;
    }

    synchronized Swipes swipes(String language) {
      try {
        if (encoder == null)
          try (var in = assets.open("swipe/model.bin")) {
            encoder = new SwipeEncoder(in.readAllBytes());
          }
        if ("vi".equals(language)) {
          Vietnamese loaded = vietnamese();
          LatinBundle en = latin.pin("en");
          if (loaded == null || en == null) return null;
          if (en.swipes == null) en.swipes = new EnglishSwipes(en.words, en.phrases, en.novelLetters);
          if (vietnameseSwipes == null)
            vietnameseSwipes =
                new VietnameseSwipes(
                    en.swipes, loanWords, loaded.syllables(), syllablePhrases, loaded.next(), syllableLetters);
          return new Swipes(encoder, vietnameseSwipes);
        }
        if (Languages.CHINESE.equals(language)) {
          PinyinSwipes loaded = pinyinSwipes();
          return loaded == null ? null : new Swipes(encoder, loaded);
        }
        if (!latin(language)) return null;
        LatinBundle bundle = latin.get(language);
        if (bundle == null) return null;
        if (bundle.swipes == null)
          bundle.swipes = new EnglishSwipes(bundle.words, bundle.phrases, bundle.novelLetters);
        return new Swipes(encoder, bundle.swipes);
      } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError failure) {
        // Tapping works without it.
        report(failure);
        return null;
      }
    }

    private synchronized PinyinSwipes pinyinSwipes() {
      PinyinEngine.Models loaded = chinese();
      if (pinyinSwipes == null && loaded != null) pinyinSwipes = new PinyinSwipes(loaded.words());
      return pinyinSwipes;
    }

    private LatinBundle loadLatin(String language) {
      if (!latin(language) || "vi".equals(language)) return null;
      LanguageProfile profile = LanguageProfile.of(language);
      try {
        LetterModel langLetters = letters(language);
        LetterModel novel = profile.hasMistakes() ? novel() : langLetters;
        try (var pairs = assets.open("phrases/" + language + ".bin");
            var words = assets.open("letters/" + language + "_words.tsv")) {
          Phrases phrases = Phrases.load(pairs);
          EnglishWords loaded = new EnglishWords(words, phrases, profile);
          Mistakes mistakes = Mistakes.EMPTY;
          if (profile.hasMistakes()) {
            try (var spelling = assets.open("letters/en_mistakes.tsv")) {
              mistakes = Mistakes.load(spelling);
            }
          }
          EnglishFixer fixer = new EnglishFixer(loaded, phrases, novel, mistakes, profile);
          if ("en".equals(language)) {
            englishWords = new WeakReference<>(loaded);
            if (vietnamese == null) names = nameLookup(englishWords);
          }
          return new LatinBundle(loaded, phrases, fixer, langLetters, novel);
        }
      } catch (IOException | OutOfMemoryError failure) {
        report(failure);
        return null;
      }
    }

    private LetterModel novel() throws IOException {
      if (novelLetters == null) novelLetters = letters("new_words");
      return novelLetters;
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

    /** The next keyboard tries again on unexpected errors; missing optional assets do not invalidate loaded models. */
    private void report(Throwable failure) {
      android.util.Log.w("TypingModels", "Unavailable: " + failure.getClass().getSimpleName());
      if (failure instanceof FileNotFoundException) return;
      synchronized (Data.class) {
        if (shared.get() == this) shared.clear();
      }
    }
  }

  static Predicate<String> nameLookup(WeakReference<EnglishWords> englishRef) {
    return word -> {
      EnglishWords en = englishRef.get();
      return en != null && en.name(word);
    };
  }
}
