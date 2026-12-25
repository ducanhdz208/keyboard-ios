// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the keyboard learned from the user: their own words and where their taps land, and how often it was
 * wrong. It stays in private files that Android does not back up, and turning learning off deletes it.
 */
final class TypingMemory implements CompositionSession.Learner, AutoCloseable {
  private static final String TALLY = "typing_score.txt", WORDS = "learned_words.txt", TAPS = "learned_taps.txt";

  private final File wordsFile, tapsFile, tallyFile;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  final WordMemory words = new WordMemory();
  /** Phones are held differently on their side, so each way has a habit of its own. */
  private final TapHabit upright = new TapHabit(), sideways = new TapHabit();
  private KeyboardProofView keyboard;
  private boolean onSide, tapsChanged;
  private final Tally tally;

  TypingMemory(Context context) {
    tally = new Tally(Updates.installed(context));
    tallyFile = new File(context.getNoBackupFilesDir(), TALLY);
    wordsFile = new File(context.getNoBackupFilesDir(), WORDS);
    tapsFile = new File(context.getNoBackupFilesDir(), TAPS);
  }

  /** The score so far, for the settings. Reads a small file. */
  static Tally score(Context context) {
    Tally tally = new Tally(Updates.installed(context));
    String saved = read(new File(context.getNoBackupFilesDir(), TALLY));
    if (saved != null) tally.load(saved);
    return tally;
  }

  /** Reads what earlier sessions learned. */
  void load() {
    worker.execute(
        () -> {
          String savedWords = read(wordsFile), savedTaps = read(tapsFile), savedTally = read(tallyFile);
          if (savedTally != null) main.post(() -> tally.load(savedTally));
          try {
            if (savedWords != null) words.load(new StringReader(savedWords));
          } catch (IOException damaged) {
            words.clear();
          }
          if (savedTaps == null) return;
          String[] habits = savedTaps.split("\n\n");
          main.post(
              () -> {
                upright.load(habits[0]);
                if (habits.length > 1) sideways.load(habits[1]);
                move();
              });
        });
  }

  /** The keyboard whose taps are learned, and whether the phone lies on its side. */
  void attach(KeyboardProofView view, boolean landscape) {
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

  /** Writes what changed; called when the keyboard closes. */
  void save() {
    String changedWords = words.save();
    String changedTaps = tapsChanged ? upright.save() + "\n" + sideways.save() : null;
    String changedTally = tally.save();
    tapsChanged = false;
    if (changedWords == null && changedTaps == null && changedTally == null) return;
    worker.execute(
        () -> {
          if (changedTally != null) write(tallyFile, changedTally);
          if (changedWords != null) write(wordsFile, changedWords);
          if (changedTaps != null) write(tapsFile, changedTaps);
        });
  }

  /** Deletes the files, also while no keyboard is running that would do so with {@link #clear}. */
  static void delete(Context context) {
    for (String name : new String[] {WORDS, TAPS, TALLY})
      new AtomicFile(new File(context.getNoBackupFilesDir(), name)).delete();
  }

  /** Forgets everything, also on disk. */
  void clear() {
    words.clear();
    words.save();
    upright.clear();
    sideways.clear();
    tapsChanged = false;
    tally.clear();
    tally.save();
    move();
    worker.execute(
        () -> {
          new AtomicFile(tallyFile).delete();
          new AtomicFile(wordsFile).delete();
          new AtomicFile(tapsFile).delete();
        });
  }

  private static String read(File file) {
    try {
      return new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8);
    } catch (IOException missingOrUnreadable) {
      return null;
    }
  }

  private static void write(File file, String text) {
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
    worker.shutdown();
  }
}
