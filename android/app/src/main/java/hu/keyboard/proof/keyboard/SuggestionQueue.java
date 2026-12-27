// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One serial worker per language. The main thread can ask for a prediction as soon as a word ends.
 * That prediction must leave the final correction for the word in the queue.
 */
public final class SuggestionQueue implements AutoCloseable {
  private final ExecutorService worker;
  private final Executor main;
  private volatile long latest, latestCorrection;

  public SuggestionQueue(String name, Executor main) {
    this.main = main;
    worker = Executors.newSingleThreadExecutor(task -> new Thread(task, name));
  }

  /** Submit and close on the main thread. CompositionSession checks results already in flight. */
  public void submit(boolean prediction, Supplier<CompositionSession.Result> lookup,
      Consumer<CompositionSession.Result> deliver) {
    if (worker.isShutdown()) return;
    long id = ++latest;
    if (!prediction) latestCorrection = id;
    worker.execute(() -> {
      if (worker.isShutdown() || id != (prediction ? latest : latestCorrection)) return;
      var result = lookup.get();
      main.execute(() -> {
        if (!worker.isShutdown()) deliver.accept(result);
      });
    });
  }

  @Override
  public void close() {
    worker.shutdown();
  }
}
