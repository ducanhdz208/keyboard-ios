// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public class SuggestionQueueTest {
  private static final CompositionSession.Result UNCHANGED = new CompositionSession.Result(true, List.of());
  private final BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();

  private Runnable next() throws InterruptedException {
    Runnable callback = ui.poll(5, TimeUnit.SECONDS);
    assertNotNull("A lookup did not finish", callback);
    return callback;
  }

  @Test
  public void nextWordPredictionKeepsTheLastCorrectionButDropsOlderWork() throws Exception {
    var started = new CompletableFuture<Void>();
    var proceed = new CompletableFuture<Void>();
    List<String> delivered = new ArrayList<>();
    try (var queue = new SuggestionQueue("test", ui::add)) {
      queue.submit(false, () -> {
        started.complete(null);
        proceed.join();
        return UNCHANGED;
      }, result -> delivered.add("already running"));
      started.get(5, TimeUnit.SECONDS);
      queue.submit(false, () -> UNCHANGED, result -> delivered.add("old correction"));
      queue.submit(true, () -> UNCHANGED, result -> delivered.add("old prediction"));
      queue.submit(false, () -> UNCHANGED, result -> delivered.add("last correction"));
      queue.submit(true, () -> UNCHANGED, result -> delivered.add("next word"));
      proceed.complete(null);
      for (int i = 0; i < 3; i++) next().run();
      assertEquals(List.of("already running", "last correction", "next word"), delivered);
    } finally {
      proceed.complete(null);
    }
  }

  @Test
  public void closingSuppressesRepliesAlreadyWaitingForTheUi() throws Exception {
    SuggestionQueue queue = new SuggestionQueue("test", ui::add);
    Runnable pending;
    try (queue) {
      queue.submit(true, () -> UNCHANGED, result -> fail("The field is closed"));
      pending = next();
    }
    pending.run();
    queue.submit(false, () -> UNCHANGED, result -> fail("No new work after closing"));
  }
}
