// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Runs {@link VietnameseModel} on one background thread, loading it from the app's assets on first
 * use. Only the newest request is answered; nothing typed is stored.
 */
final class VietnameseSuggestions implements AutoCloseable {
  private final Context context;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  private final AtomicLong latest = new AtomicLong();
  private VietnameseModel model;
  private boolean failed;
  private volatile boolean closed;

  VietnameseSuggestions(Context context) {
    this.context = context.getApplicationContext();
  }

  /** An empty {@code word} asks for the syllables likely to follow {@code previous}. */
  void request(String word, String previous, Consumer<CompositionSession.Result> callback) {
    long token = latest.incrementAndGet();
    if (closed) return;
    worker.execute(
        () -> {
          if (closed || token != latest.get()) return;
          CompositionSession.Result result = new CompositionSession.Result(false, List.of());
          VietnameseModel loaded = model();
          if (loaded != null) {
            List<CompositionSession.Candidate> candidates = new ArrayList<>();
            if (word.isEmpty()) {
              for (String next : loaded.predict(previous, 3))
                candidates.add(new CompositionSession.Candidate(next, 1, true));
            } else {
              for (VietnameseModel.Suggestion s : loaded.suggest(word, previous, 6))
                candidates.add(
                    new CompositionSession.Candidate(s.text(), (float) s.probability(), true));
            }
            result = new CompositionSession.Result(loaded.known(word), List.copyOf(candidates));
          }
          final var response = result;
          main.post(
              () -> {
                if (!closed && token == latest.get()) callback.accept(response);
              });
        });
  }

  private VietnameseModel model() {
    if (model == null && !failed) {
      try (var syllables = context.getAssets().open("vietnamese/syllables.tsv");
          var pairs = context.getAssets().open("vietnamese/pairs.tsv")) {
        model = VietnameseModel.load(syllables, pairs);
      } catch (Exception failure) {
        // Telex keeps working without suggestions.
        failed = true;
        android.util.Log.w("VietnameseSuggestions", "Model unavailable: " + failure.getClass().getSimpleName());
      }
    }
    return model;
  }

  @Override
  public void close() {
    closed = true;
    latest.incrementAndGet();
    worker.shutdown();
  }
}
