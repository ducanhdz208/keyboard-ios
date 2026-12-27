// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** What was learned is in three files that are read on a thread of its own, and may have to go at any time. */
@RunWith(AndroidJUnit4.class)
public final class TypingMemoryTest {
  private static final String WORDS = "learned_words.txt", TAPS = "learned_taps.txt", SCORE = "typing_score.txt";

  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final File folder =
      new File(instrumentation.getTargetContext().getCacheDir(), "memory-" + System.nanoTime());
  private final Context context =
      new ContextWrapper(instrumentation.getTargetContext()) {
        @Override
        public File getNoBackupFilesDir() {
          return folder;
        }
      };
  private TypingMemory memory;

  @Before
  public void learnedBefore() throws IOException {
    assertTrue(folder.mkdirs());
    learned();
    instrumentation.runOnMainSync(() -> memory = new TypingMemory(context));
  }

  @After
  public void close() {
    instrumentation.runOnMainSync(memory::close);
    for (File file : folder.listFiles()) file.delete();
    folder.delete();
  }

  private void write(String name, String text) throws IOException {
    Files.write(new File(folder, name).toPath(), text.getBytes(StandardCharsets.UTF_8));
  }

  private String read(String name) throws IOException {
    File file = new File(folder, name);
    return file.exists() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8) : "";
  }

  /** Types a word with one tap, saves, and waits until that is written. */
  private void type(String word) {
    instrumentation.runOnMainSync(
        () -> {
          KeyboardProofView view = new KeyboardProofView(context);
          memory.attach(view, false);
          memory.count(Tally.Event.WORD);
          for (int i = 0; i < 3; i++) memory.typed(word, false);
          int[] codes = view.correctionLayout()[0], at = view.correctionLayout()[1];
          for (int i = 0; i < codes.length; i++)
            if (codes[i] == 'e')
              memory.taps("e", new int[] {at[4 * i] + at[4 * i + 2] / 2}, new int[] {at[4 * i + 1] + at[4 * i + 3] / 2});
          memory.save();
        });
    settle();
  }

  /** Waits until its thread is done, and then the main thread with what came from there. */
  private void settle() {
    try {
      var worker = TypingMemory.class.getDeclaredField("worker");
      worker.setAccessible(true);
      ((ExecutorService) worker.get(memory)).submit(() -> {}).get(10, TimeUnit.SECONDS);
    } catch (Exception stuck) {
      throw new AssertionError(stuck);
    }
    instrumentation.runOnMainSync(() -> {});
  }

  /** How many taps on all keys the first habit in the file has. */
  private double taps() throws IOException {
    String[] lines = read(TAPS).split("\n\n")[0].split("\n");
    return Double.parseDouble(lines[lines.length - 1].split(" ")[0]);
  }

  @Test
  public void whatWasLearnedComesBack() throws IOException {
    instrumentation.runOnMainSync(memory::load);
    settle();
    assertTrue(memory.words.knows("skibidi"));
    type("rizz");
    assertTrue(read(WORDS).contains("skibidi") && read(WORDS).contains("rizz"));
    assertEquals(51, taps(), 1e-6);
    assertTrue(read(SCORE), read(SCORE).contains("0.0.1 400 40 10 100"));
  }

  /** The user turns learning off while the files are still being read. */
  @Test
  public void whatIsForgottenDoesNotComeBackFromTheFiles() throws IOException {
    for (int again = 0; again < 5; again++) {
      learned();
      instrumentation.runOnMainSync(
          () -> {
            memory.load();
            memory.clear();
          });
      settle();
      assertTrue("The words came back", memory.words.isEmpty());
      for (String name : new String[] {WORDS, TAPS, SCORE}) assertEquals(name, "", read(name));
      type("rizz");
      assertFalse(read(WORDS).contains("skibidi"));
      assertEquals("The taps came back", 1, taps(), 1e-6);
      assertFalse("The score came back: " + read(SCORE), read(SCORE).contains("0.0.1"));
      instrumentation.runOnMainSync(memory::clear);
      settle();
    }
  }

  private void learned() throws IOException {
    write(WORDS, "900\n7\tskibidi\n");
    TapHabit habit = new TapHabit();
    for (int i = 0; i < 50; i++) habit.learn('e', 0.1f, 0.1f);
    write(TAPS, habit.save() + "\n" + new TapHabit().save());
    write(SCORE, "0.0.1 400 40 10 100\n");
  }
}
