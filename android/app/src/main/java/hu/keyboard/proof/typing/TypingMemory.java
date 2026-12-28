// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import android.content.Context;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import hu.keyboard.proof.update.Updates;
import hu.keyboard.proof.vietnamese.Teencode;

/**
 * What the keyboard learned from the user: their own words and where their taps land, and how often it was
 * wrong. It stays in private files that Android does not back up, and turning learning off deletes it.
 */
public final class TypingMemory implements CompositionSession.Learner, AutoCloseable {
  private static final String TALLY = "typing_score.txt", WORDS = "learned_words.txt", TAPS = "learned_taps.txt";

  /**
   * Reads and writes the files. It is one for all keyboards that Android starts, so that the next one reads what the
   * last one has still to write, and it goes on for a keyboard that is closed already.
   */
  private static final ExecutorService WORK =
      Executors.newSingleThreadExecutor(task -> new Thread(task, "typing memory"));
  /**
   * How often the files were deleted. What was read before that is not learned again, and what was still to be written
   * is not. Changes under the lock of the class, under which the files are written too.
   */
  private static volatile int deletions;

  private final Context context;
  private final File wordsFile, tapsFile, tallyFile;
  private final Executor main;
  public final WordMemory words = new WordMemory();
  /** Phones are held differently on their side, so each way has a habit of its own. */
  private final TapHabit upright = new TapHabit(), sideways = new TapHabit();
  private KeyboardProofView keyboard;
  private boolean onSide, tapsChanged;
  /** Whether the files are still being read. Main thread only, like the next one. */
  private boolean loading;
  /** The count of {@link #deletions} when something was last to be saved meanwhile, or -1. */
  private int unsaved = -1;
  private final Tally tally;

  public TypingMemory(Context context) {
    this.context = context;
    main = context.getMainExecutor();
    tally = new Tally(Updates.installed(context));
    tallyFile = new File(context.getNoBackupFilesDir(), TALLY);
    wordsFile = new File(context.getNoBackupFilesDir(), WORDS);
    tapsFile = new File(context.getNoBackupFilesDir(), TAPS);
  }

  /** The score so far, for the settings. Reads a small file. */
  public static Tally score(Context context) {
    Tally tally = new Tally(Updates.installed(context));
    String saved = read(new File(context.getNoBackupFilesDir(), TALLY));
    if (saved != null) tally.load(saved);
    return tally;
  }

  /** Reads what earlier sessions learned, and adds it to what was learned since. */
  public void load() {
    int before = deletions;
    loading = true;
    WORK.execute(
        () -> {
          String savedWords = read(wordsFile), savedTaps = read(tapsFile), savedTally = read(tallyFile);
          if (savedWords != null) loadWords(savedWords, before);
          main.execute(
              () -> {
                loading = false;
                if (deletions == before) add(savedTaps, savedTally);
                if (deletions == unsaved) save(); // Else it was deleted before it was written.
              });
        });
  }

  /** @param savedTaps what the files hold, or null; {@code savedTally} the same */
  private void add(String savedTaps, String savedTally) {
    if (savedTally != null) tally.load(savedTally);
    if (savedTaps == null) return;
    String[] habits = savedTaps.split("\n\n");
    upright.load(habits[0]);
    if (habits.length > 1) sideways.load(habits[1]);
    move();
  }

  private void loadWords(String saved, int before) {
    // The lock of the words themselves: nobody can forget them between the question and the answer.
    synchronized (words) {
      if (deletions != before) return;
      try {
        words.load(new StringReader(saved));
      } catch (IOException damaged) {
        words.clear();
      }
    }
  }

  /** The keyboard whose taps are learned, and whether the phone lies on its side. */
  public void attach(KeyboardProofView view, boolean landscape) {
    keyboard = view;
    onSide = landscape;
    move();
  }

  private TapHabit habit() {
    return onSide ? sideways : upright;
  }

  private void move() {
    if (keyboard != null) keyboard.setTapShift(habit().shift());
  }

  @Override
  public boolean knows(String word) {
    return words.knows(word);
  }

  @Override
  public void typed(String word, boolean inDictionary) {
    words.typed(word, inDictionary);
  }

  @Override
  public void kept(String word) {
    words.keep(word);
  }

  @Override
  public void chosen(String word) {
    words.choose(word);
  }

  @Override
  public void mistaken(String word) {
    words.forget(word);
  }

  /** Which of two ordinary words was meant, the text tells; a chat spelling or a name is a habit. */
  @Override
  public void preferred(String word, boolean listed) {
    if (!listed || Teencode.has(word)) words.choose(word);
  }

  @Override
  public void count(Tally.Event event) {
    tally.count(event);
  }

  @Override
  public void taps(String keys, int[] x, int[] y) {
    if (keyboard == null) return;
    KeyTargets targets = keyboard.targets();
    for (int i = 0; i < x.length; i++) {
      float[] offset =
          x[i] == CompositionSession.NO_TAP ? null : targets.offset(x[i], y[i], keys.charAt(i));
      if (offset != null) habit().learn(keys.charAt(i), offset[0], offset[1]);
    }
    tapsChanged = true;
    move();
  }

  /**
   * Writes what changed; called when the keyboard closes. While the files are still being read it waits, as what was
   * learned since then alone would take the place of all that they hold.
   */
  public void save() {
    if (loading) {
      unsaved = deletions;
      return;
    }
    String changedWords = words.save();
    String changedTaps = tapsChanged ? upright.save() + "\n" + sideways.save() : null;
    String changedTally = tally.save();
    tapsChanged = false;
    if (changedWords == null && changedTaps == null && changedTally == null) return;
    int before = deletions;
    WORK.execute(
        () -> {
          if (changedTally != null) write(tallyFile, changedTally, before);
          if (changedWords != null) write(wordsFile, changedWords, before);
          if (changedTaps != null) write(tapsFile, changedTaps, before);
        });
  }

  /**
   * Deletes the files at once, with what is still to be written, also while no keyboard is running that would do so
   * with {@link #clear}.
   */
  public static synchronized void delete(Context context) {
    deletions++;
    for (String name : new String[] {WORDS, TAPS, TALLY})
      new AtomicFile(new File(context.getNoBackupFilesDir(), name)).delete();
  }

  /** Forgets everything, also on disk. */
  public void clear() {
    synchronized (words) {
      delete(context);
      words.clear();
      words.save();
    }
    upright.clear();
    sideways.clear();
    tapsChanged = false;
    tally.clear();
    tally.save();
    move();
  }

  private static String read(File file) {
    try {
      return new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8);
    } catch (IOException missingOrUnreadable) {
      return null;
    }
  }

  private static synchronized void write(File file, String text, int before) {
    if (deletions != before) return;
    AtomicFile target = new AtomicFile(file);
    FileOutputStream out = null;
    try {
      out = target.startWrite();
      out.write(text.getBytes(StandardCharsets.UTF_8));
      target.finishWrite(out);
    } catch (IOException failed) {
      if (out != null) target.failWrite(out);
    }
  }

  @Override
  public void close() {
    keyboard = null;
  }
}
