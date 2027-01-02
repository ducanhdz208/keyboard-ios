// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import android.os.Process;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import hu.keyboard.proof.Languages;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.typing.CorrectionManager;
import hu.keyboard.proof.typing.EnglishFixer;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.LanguageProfile;
import hu.keyboard.proof.typing.TypingModels;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.vietnamese.VietnameseSuggestions;

/**
 * Reads swipes on one background thread: a guess now and then while the finger moves, and the answer
 * when it lifts. Main thread only; nothing swiped is stored.
 */
public final class SwipeTyping implements AutoCloseable {
  /** What a swipe is read by. The last word is null where it cannot change any more. */
  public record Board(
      KeyTargets keys, float stretch, String language, String before, CompositionSession.Finished last) {}

  /** The words that a swipe may stand for, and what the best one says about the word before, or null. */
  public record Found(List<SwipeWords.Word> words, CompositionSession.Back back) {
    static final Found NOTHING = new Found(List.of(), null);
  }

  private static final int CHOICES = 5;
  /** The least time between two guesses. */
  private static final long PAUSE_MS = 45;
  /** The longest that another key waits for a word, and for one whose word lists are still loading. */
  private static final long PATIENCE_MS = 1000, PATIENCE_LOADING_MS = 250;

  private final TypingModels models;
  private final WordMemory memory;
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          task ->
              new Thread(
                  () -> {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
                    task.run();
                  },
                  "swipes"));
  private final AtomicBoolean guessing = new AtomicBoolean();
  private long lastGuess, swipe;
  /** The languages whose word lists were asked for, those that are there, and those that cannot be read. */
  private final Set<String> asked = new HashSet<>(), ready = new HashSet<>(), failed = new HashSet<>();

  /** A finished swipe, and the words for it once it is its turn. */
  private static final class Answer {
    final SwipePath path;
    final Supplier<Board> board;
    final Consumer<Found> taker;
    Future<Found> found;
    long patience;

    Answer(SwipePath path, Supplier<Board> board, Consumer<Found> taker) {
      this.path = path;
      this.board = board;
      this.taker = taker;
    }
  }

  /**
   * The answers on their way, in order: more than one only while the word lists still load. Only the first is being
   * worked on, as each word depends on those before it.
   */
  private final ArrayDeque<Answer> open = new ArrayDeque<>();

  public SwipeTyping(TypingModels models, WordMemory memory) {
    this.models = models;
    this.memory = memory;
  }

  /** Loads what swipes in these languages need, at most two (active first) to avoid thrashing the LRU cache. */
  public void prepare(List<String> languages) {
    for (String language : languages.subList(0, Math.min(2, languages.size()))) {
      boolean active = language.equals(languages.get(0));
      if (!active && !models.together(languages.get(0), language)) break;
      // Other languages may have taken the place of the active one in memory since.
      if (active && ready.contains(language) && models.absent(language)) {
        ready.remove(language);
        asked.remove(language);
      }
      if (!worker.isShutdown() && asked.add(language))
        worker.execute(
            () -> {
              boolean loaded = models.swipes(language) != null;
              models.main.execute(
                  () -> {
                    if (loaded) ready.add(language);
                    else failed.add(language);
                  });
            });
    }
  }

  /** Whether swipes in a language can be read, or will be once its word lists are there. */
  public boolean available(String language) {
    return !worker.isShutdown() && !failed.contains(language);
  }

  /** Whether the word of an earlier swipe is still on its way. */
  public boolean busy() {
    return !open.isEmpty();
  }

  /** What an unfinished swipe looks like so far, unless the last guess is still in the works. */
  public void guess(SwipePath path, Board board, Consumer<List<SwipeWords.Word>> taker) {
    long now = android.os.SystemClock.uptimeMillis();
    if (worker.isShutdown() || !ready.contains(board.language()) || now - lastGuess < PAUSE_MS) return;
    if (!guessing.compareAndSet(false, true)) return;
    lastGuess = now;
    long from = swipe;
    SwipePath points = path.copy();
    worker.execute(
        () -> {
          List<SwipeWords.Word> words = List.of();
          try {
            words = find(points, board);
          } catch (RuntimeException | OutOfMemoryError failure) {
            // No guess, then. Here an exception would end the whole keyboard.
            android.util.Log.w("SwipeTyping", "No guess: " + failure.getClass().getSimpleName());
          } finally {
            guessing.set(false);
          }
          List<SwipeWords.Word> found = words;
          models.main.execute(
              () -> {
                if (!worker.isShutdown() && from == swipe && !found.isEmpty()) taker.accept(found);
              });
        });
  }

  /**
   * The words that a finished swipe may stand for, best first; none when it is no word.
   *
   * @param board is asked once the words of all swipes before this one are written
   */
  public void read(SwipePath path, Supplier<Board> board, Consumer<Found> taker) {
    cancel();
    if (worker.isShutdown()) return;
    Answer answer = new Answer(path, board, taker);
    open.add(answer);
    if (open.size() == 1) begin(answer);
  }

  private void begin(Answer answer) {
    Board board = answer.board.get();
    answer.patience = ready.contains(board.language()) ? PATIENCE_MS : PATIENCE_LOADING_MS;
    answer.found =
        worker.submit(
            () -> {
              try {
                List<SwipeWords.Word> words = find(answer.path, board);
                return new Found(words, words.isEmpty() ? null : back(words.get(0).text(), board));
              } finally {
                models.main.execute(() -> deliver(answer));
              }
            });
  }

  private CompositionSession.Back back(String next, Board board) {
    if (board.last() == null) return null;
    if (!board.language().equals("vi")) {
      EnglishFixer fixer = models.fixer(board.language());
      return fixer == null ? null : fixer.again.look(board.last(), next, null, board.keys());
    }
    TypingModels.Vietnamese loaded = models.vietnamese();
    return loaded == null
        ? null
        : VietnameseSuggestions.lookBack(loaded, board.before()).look(board.last(), next, null, board.keys());
  }

  /** The text field is another one now: nothing on its way belongs there. */
  public void forget() {
    cancel();
    for (Answer answer : open) if (answer.found != null) answer.found.cancel(false);
    open.clear();
  }

  /** Guesses about the current swipe are no longer wanted. */
  public void cancel() {
    swipe++;
    lastGuess = 0;
  }

  /**
   * Waits for the answer to the last swipe if it is still on its way, usually some milliseconds. Whatever
   * the user does next has to come after that word.
   */
  public void settle() {
    while (!open.isEmpty()) deliver(open.peek());
  }

  /** The same before another swipe, which can wait in line while the word lists load. */
  public void settleBeforeSwipe() {
    if (!open.isEmpty() && open.peek().patience == PATIENCE_MS) settle();
  }

  private void deliver(Answer answer) {
    if (open.peek() != answer) return;
    open.remove();
    Found found = Found.NOTHING;
    try {
      found = answer.found.get(answer.patience, TimeUnit.MILLISECONDS);
    } catch (TimeoutException late) {
      answer.found.cancel(false);
    } catch (ExecutionException failure) {
      android.util.Log.w("SwipeTyping", "Unreadable: " + failure.getCause().getClass().getSimpleName());
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
    }
    if (worker.isShutdown()) return;
    answer.taker.accept(found);
    Answer next = open.peek();
    if (next != null && next.found == null) begin(next);
  }

  private List<SwipeWords.Word> find(SwipePath path, Board board) {
    float[] points = path.points(board.keys(), board.stretch());
    TypingModels.Swipes loaded = points == null ? null : models.swipes(board.language());
    if (loaded == null) return List.of();
    float plain = board.keys().qwerty() ? loaded.words().plain() : 0;
    // Words with marks were learned in Vietnamese, and English must never turn into it. What was learned of Chinese is
    // no single word to swipe.
    List<WordMemory.Own> own =
        switch (board.language()) {
          case "vi" -> memory.own();
          case Languages.CHINESE -> List.of();
          default -> CorrectionManager.ownWords(memory, LanguageProfile.of(board.language()));
        };
    // The keyboard before this one may still be at its last swipe.
    synchronized (loaded.encoder()) {
      SwipeSearch read = new SwipeSearch(loaded.encoder().run(points, board.keys().board(), plain));
      return loaded.words().find(read, board.before(), own, CHOICES);
    }
  }

  @Override
  public void close() {
    worker.shutdown();
    forget();
  }
}
