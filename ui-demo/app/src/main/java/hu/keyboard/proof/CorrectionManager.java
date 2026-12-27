// SPDX-License-Identifier: Apache-2.0
package hu.keyboard.proof;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import hu.keyboard.engine.LatinImeEngine;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Owns the native engine on a single background worker; never reads an InputConnection. */
final class CorrectionManager implements AutoCloseable {
  private final Context context;
  private final WordMemory memory;
  private final TypingModels models;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final AtomicLong latest = new AtomicLong(), latestWord = new AtomicLong();
  private LatinImeEngine engine;
  private String loadedLanguage = "", loadedLayout = "";
  private volatile boolean closed;

  CorrectionManager(Context context, WordMemory memory, TypingModels models) {
    this.context = context.getApplicationContext();
    this.memory = memory;
    this.models = models;
  }

  /**
   * An empty {@code word} asks for the words likely to come next.
   *
   * @param before the text before the word, as far as it is known
   * @param last the word before it, where that may still change; else null
   */
  synchronized void request(
      String language,
      String layoutName,
      int[][] layout,
      String word,
      String before,
      String previous,
      CompositionSession.Finished last,
      int[] x,
      int[] y,
      KeyTargets targets,
      Consumer<CompositionSession.Result> callback) {
    long token = latest.incrementAndGet();
    if (!word.isEmpty()) latestWord.set(token);
    if (closed) return;
    worker.execute(
        () -> {
          // What comes next is asked for right after a word, whose own answer still counts.
          if (closed || token != (word.isEmpty() ? latest : latestWord).get()) return;
          CompositionSession.Result result = new CompositionSession.Result(false, List.of());
          try {
            EnglishFixer fixer = language.equals("en") ? models.englishFixer() : null;
            result =
                fixer != null
                    ? again(fixer, last, word, x, y, targets, english(fixer, word, before, x, y, targets, memory))
                    : suggest(language, layoutName, layout, word, previous, x, y, targets);
          } catch (Exception | LinkageError failure) {
            android.util.Log.w(
                "KeyboardCorrection", "Engine unavailable: " + failure.getClass().getSimpleName());
            // Fail open to literal typing. Never log editor text or rewrite it after failure.
            if (engine != null) {
              engine.close();
              engine = null;
            }
          }
          final var response = result;
          main.post(
              () -> {
                if (!closed) callback.accept(response);
              });
        });
  }

  /** English has a model of its own, which knows more words, misspellings and the words before. */
  static CompositionSession.Result english(
      EnglishFixer fixer,
      String word,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory) {
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    if (word.isEmpty()) {
      for (String next : fixer.next(before, 3)) candidates.add(new CompositionSession.Candidate(next, 1, true));
      return new CompositionSession.Result(false, List.copyOf(candidates));
    }
    Taps taps = taps(word, x, y, targets);
    // Someone who held a key for an accent meant it.
    if (taps == null) return new CompositionSession.Result(true, List.of());
    memory.sift(word, own -> fixer.misspelled(own, targets));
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
    String keys = LetterModel.keys(letters.toString());
    boolean plain = word.length() == x.length && letters.toString().toLowerCase(Locale.ROOT).equals(keys);
    return plain ? targets.read(keys, tapX, tapY) : null;
  }

  /** The answer for a word, with what it says about the one before. */
  static CompositionSession.Result again(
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

  /** The other languages have the dictionaries of the Android keyboard. */
  private CompositionSession.Result suggest(
      String language,
      String layoutName,
      int[][] layout,
      String word,
      String previous,
      int[] x,
      int[] y,
      KeyTargets targets)
      throws Exception {
    if (engine == null || !loadedLanguage.equals(language)) {
      if (engine != null) {
        engine.close();
        engine = null;
      }
      engine = new LatinImeEngine(dictionary(language), language);
      loadedLanguage = language;
      loadedLayout = "";
    }
    String geometry = language + layoutName;
    if (!loadedLayout.equals(geometry)) {
      // The grid that the corrections were tuned on. It is somewhat taller than the board.
      engine.setLayout(1179, 906, layout[0], layout[1]);
      loadedLayout = geometry;
    }
    int[] straightX = x.clone(), straightY = y.clone();
    targets.straighten(LetterModel.keys(word), straightX, straightY);
    var candidates =
        engine.suggest(
            word.toLowerCase(Locale.ROOT), straightX, straightY, previous.toLowerCase(Locale.ROOT));
    boolean known = engine.contains(word.toLowerCase(Locale.ROOT));
    List<CompositionSession.Candidate> converted = new ArrayList<>();
    for (String own : memory.complete(word, 1)) converted.add(new CompositionSession.Candidate(own, 0, true));
    for (var c : candidates) {
      String text = lowerVariant(engine, c.text(), language);
      converted.add(new CompositionSession.Candidate(text, c.confidence(), engine.contains(text)));
    }
    return new CompositionSession.Result(known, List.copyOf(converted));
  }

  /**
   * The dictionary often holds a sentence-start "Köszönöm" next to "köszönöm", and the capitalised
   * one can rank first. Offer the lowercase form when it is a word too; the session capitalises it
   * again where the typed word is capitalised. Names that exist only capitalised stay as they are.
   */
  static String lowerVariant(LatinImeEngine engine, String text, String language) {
    int first = text.isEmpty() ? 0 : text.codePointAt(0);
    if (text.codePointCount(0, text.length()) < 3 || !Character.isUpperCase(first)) return text;
    String rest = text.substring(Character.charCount(first));
    if (!rest.equals(rest.toLowerCase(Locale.ROOT))) return text;   // iPhone, McDonald
    if (rest.startsWith("'") || rest.startsWith("\u2019")) return text;   // I'm, I'll
    String lower = new String(Character.toChars(first)).toLowerCase(Locale.forLanguageTag(language)) + rest;
    return engine.contains(lower) ? lower : text;
  }

  private File dictionary(String language) throws Exception {
    if (Languages.get(language) == null)
      throw new IllegalArgumentException("Unsupported dictionary");
    JSONObject manifest;
    try (var in = context.getAssets().open("dictionaries/SOURCE.json")) {
      manifest =
          new JSONObject(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }
    String expected =
        manifest.getJSONObject("files").getJSONObject(language + ".dict").getString("sha256");
    File folder = new File(context.getFilesDir(), "dictionaries");
    if (!folder.isDirectory() && !folder.mkdirs())
      throw new IOException("Cannot create dictionary directory");
    File destination = new File(folder, language + "-" + expected + ".dict");
    if (destination.isFile()) return destination;
    File temporary = File.createTempFile(language + "-", ".tmp", folder);
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (var in = context.getAssets().open("dictionaries/" + language + ".dict");
          var out = new FileOutputStream(temporary)) {
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) != -1) {
          digest.update(buffer, 0, n);
          out.write(buffer, 0, n);
        }
      }
      StringBuilder actual = new StringBuilder();
      for (byte b : digest.digest()) actual.append(String.format(Locale.ROOT, "%02x", b & 255));
      if (!actual.toString().equals(expected))
        throw new IOException("Dictionary integrity mismatch");
      Files.move(
          temporary.toPath(),
          destination.toPath(),
          StandardCopyOption.REPLACE_EXISTING,
          StandardCopyOption.ATOMIC_MOVE);
      return destination;
    } finally {
      temporary.delete();
    }
  }

  @Override
  public synchronized void close() {
    if (closed) return;
    closed = true;
    latest.incrementAndGet();
    worker.execute(
        () -> {
          if (engine != null) {
            engine.close();
            engine = null;
          }
        });
    worker.shutdown();
  }
}
