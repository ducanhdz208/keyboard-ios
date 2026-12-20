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
  /** Too low for a correction, but still a suggestion. */
  private static final float UNSURE = 0.1f;

  private final Context context;
  private final WordMemory memory;
  private final TypingModels models;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final AtomicLong latest = new AtomicLong();
  private LatinImeEngine engine;
  private String loadedLanguage = "", loadedLayout = "";
  private volatile boolean closed;

  CorrectionManager(Context context, WordMemory memory, TypingModels models) {
    this.context = context.getApplicationContext();
    this.memory = memory;
    this.models = models;
  }

  synchronized void request(
      String language,
      String layoutName,
      int[][] layout,
      String word,
      String previous,
      int[] x,
      int[] y,
      KeyTargets targets,
      List<String> expected,
      Consumer<CompositionSession.Result> callback) {
    long token = latest.incrementAndGet();
    if (closed) return;
    worker.execute(
        () -> {
          if (closed || token != latest.get()) return;
          CompositionSession.Result result = new CompositionSession.Result(false, List.of());
          try {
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
              engine.setLayout(1179, 906, layout[0], layout[1]);
              loadedLayout = geometry;
            }
            int[] straightX = x.clone(), straightY = y.clone();
            String keys = LetterModel.keys(word);
            targets.straighten(keys, straightX, straightY);
            var candidates =
                engine.suggest(
                    word.toLowerCase(Locale.ROOT), straightX, straightY, previous.toLowerCase(Locale.ROOT));
            boolean known = engine.contains(word.toLowerCase(Locale.ROOT));
            EnglishFixer fixer =
                language.equals("en") && !known && keys.length() == x.length && TelexKeys.letters(keys)
                    ? models.englishFixer()
                    : null;
            // "mondays" only lacks its capital, so it is not a "Monday's" without an apostrophe.
            boolean named = fixer != null && engine.contains(capitalized(word));
            List<CompositionSession.Candidate> converted = new ArrayList<>();
            for (String own : memory.complete(word, 1))
              converted.add(new CompositionSession.Candidate(own, 0, true));
            for (var c : candidates) {
              String text = lowerVariant(engine, c.text(), language);
              // The fixer also asks whether the word is simply new, which the engine does not
              // ("numpy" is no "bumpy"); of the engine's own fixes it leaves "dont" and "cafe".
              boolean spelling =
                  c.confidence() >= CompositionSession.WHITELIST
                      || CompositionSession.accentsOnly(word, text)
                      || (!named && CompositionSession.apostropheOnly(word, text));
              float confidence =
                  fixer == null || spelling ? c.confidence() : Math.min(c.confidence(), UNSURE);
              converted.add(new CompositionSession.Candidate(text, confidence, engine.contains(text)));
            }
            String fix =
                fixer == null ? null : spelled(fixer.fix(targets.read(keys, x, y), expected), targets);
            result = new CompositionSession.Result(known, List.copyOf(converted), fix, null);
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
                if (!closed && token == latest.get()) callback.accept(response);
              });
        });
  }

  private static String capitalized(String word) {
    int first = Character.charCount(word.codePointAt(0));
    return word.substring(0, first).toUpperCase(Locale.ROOT) + word.substring(first).toLowerCase(Locale.ROOT);
  }

  /** Gives the keys of one or two words their apostrophes and capitals; null without such a word. */
  private String spelled(String fix, KeyTargets targets) {
    if (fix == null) return null;
    StringBuilder result = new StringBuilder();
    for (String keys : fix.split(" ")) {
      int[][] middles = targets.middles(keys);
      String spelled = engine.contains(keys) ? keys : null;
      for (var c : engine.suggest(keys, middles[0], middles[1], "")) {
        boolean same = LetterModel.keys(c.text().replace("'", "")).equals(keys);
        if (same && (spelled == null || (c.confidence() >= CompositionSession.WHITELIST
            && CompositionSession.apostropheOnly(keys, c.text())))) spelled = c.text();
      }
      if (spelled == null) return null;
      result.append(result.length() == 0 ? "" : " ").append(spelled);
    }
    return result.toString();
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
