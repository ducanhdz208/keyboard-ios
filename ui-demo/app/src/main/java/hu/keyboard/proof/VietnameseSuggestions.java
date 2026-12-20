// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Suggests Vietnamese words and finds typos on one background thread. Only the newest request is
 * answered; nothing typed is stored.
 */
final class VietnameseSuggestions implements AutoCloseable {
  private final TypingModels models;
  private final WordMemory memory;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final AtomicLong latest = new AtomicLong();
  private volatile boolean closed;

  VietnameseSuggestions(TypingModels models, WordMemory memory) {
    this.models = models;
    this.memory = memory;
  }

  /**
   * An empty {@code word} asks for the syllables likely to follow {@code previous}.
   *
   * @param keys the letter keys behind the word, one for each tap in {@code x} and {@code y}
   * @param targets where the taps for each key land
   */
  void request(
      String word,
      String keys,
      String previous,
      int[] x,
      int[] y,
      KeyTargets targets,
      Consumer<CompositionSession.Result> callback) {
    long token = latest.incrementAndGet();
    if (closed) return;
    worker.execute(
        () -> {
          if (closed || token != latest.get()) return;
          TypingModels.Vietnamese loaded = models.vietnamese();
          CompositionSession.Result result =
              loaded == null
                  ? new CompositionSession.Result(true, List.of())
                  : word.isEmpty()
                      ? predict(loaded.syllables(), previous)
                      : suggest(loaded, word, keys, previous, x, y, targets, memory);
          main.post(
              () -> {
                if (!closed && token == latest.get()) callback.accept(result);
              });
        });
  }

  private static CompositionSession.Result predict(VietnameseModel model, String previous) {
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    for (String next : model.predict(previous, 3))
      candidates.add(new CompositionSession.Candidate(next, 1, true));
    return new CompositionSession.Result(false, List.copyOf(candidates));
  }

  static CompositionSession.Result suggest(
      TypingModels.Vietnamese loaded,
      String word,
      String keys,
      String previous,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory) {
    TelexFixer.Fix fix = loaded.fixer().fix(word, targets.read(keys, x, y), previous, memory);
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    for (String own : memory.complete(word, 1))
      candidates.add(new CompositionSession.Candidate(own, 0, true));
    // Words that go on from the typed one come first, unless it is a typo.
    if (fix.word != null) near(candidates, fix);
    for (VietnameseModel.Suggestion s : loaded.syllables().suggest(word, previous, 6))
      candidates.add(new CompositionSession.Candidate(s.text(), (float) s.probability(), true));
    if (fix.word == null) near(candidates, fix);
    return new CompositionSession.Result(fix.known, List.copyOf(candidates), fix.word, fix.keys);
  }

  private static void near(List<CompositionSession.Candidate> candidates, TelexFixer.Fix fix) {
    for (String other : fix.others)
      candidates.add(new CompositionSession.Candidate(other, 0, true));
  }

  @Override
  public void close() {
    closed = true;
    latest.incrementAndGet();
    worker.shutdown();
  }
}
