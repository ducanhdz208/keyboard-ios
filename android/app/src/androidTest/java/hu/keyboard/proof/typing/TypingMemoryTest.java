// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.keyboard.KeyboardProofView;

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
    typeAndLeave(word);
    settle();
  }

  private void typeAndLeave(String word) {
    instrumentation.runOnMainSync(
        () -> {
          KeyboardProofView view = new KeyboardProofView(context);
          memory.attach(view, false);
          memory.count(Tally.Event.WORD);
          for (int i = 0; i < 3; i++) memory.typed(word, false);
          float[] e = view.targets().middle('e');
          memory.taps("e", new int[] {(int) e[0]}, new int[] {(int) e[1]});
          memory.save();
        });
  }

  /** The thread that reads and writes the files. */
  private ExecutorService worker() {
    try {
      var worker = TypingMemory.class.getDeclaredField("WORK");
      worker.setAccessible(true);
      return (ExecutorService) worker.get(null);
    } catch (ReflectiveOperationException changed) {
      throw new AssertionError(changed);
    }
  }

  /** Waits until its thread is done, and then the main thread with what came from there, which may be more to write. */
  private void settle() {
    for (int round = 0; round < 2; round++) {
      try {
        worker().submit(() -> {}).get(10, TimeUnit.SECONDS);
      } catch (Exception stuck) {
        throw new AssertionError(stuck);
      }
      instrumentation.runOnMainSync(() -> {});
    }
  }

  /** Keeps the thread of the files from its work, as a busy phone does, until the latch is counted down. */
  private CountDownLatch holdUp() {
    CountDownLatch go = new CountDownLatch(1);
    worker()
        .execute(
            () -> {
              try {
                go.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
              }
            });
    return go;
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

  /** Somebody types a word and leaves again before the files are read. Their words of before must not be lost by that. */
  @Test
  public void whatIsSavedBeforeTheFilesAreReadIsAddedToThem() throws IOException {
    CountDownLatch go = holdUp();
    instrumentation.runOnMainSync(memory::load);
    typeAndLeave("rizz");
    go.countDown();
    settle();
    assertTrue(read(WORDS), read(WORDS).contains("skibidi") && read(WORDS).contains("rizz"));
    assertEquals(51, taps(), 1e-6);
    assertTrue(read(SCORE), read(SCORE).contains("0.0.1 400 40 10 100"));
  }

  @Test
  public void aKeyboardThatClosesBeforeTheFilesAreReadStillSaves() throws IOException {
    CountDownLatch go = holdUp();
    instrumentation.runOnMainSync(memory::load);
    typeAndLeave("rizz");
    instrumentation.runOnMainSync(memory::close);
    go.countDown();
    settle();
    assertTrue(read(WORDS), read(WORDS).contains("skibidi") && read(WORDS).contains("rizz"));
  }

  /** It is closed, still has something to save, and hears nothing any more when the user turns learning off. */
  @Test
  public void aClosedKeyboardBringsNothingBackThatWasDeleted() throws IOException {
    CountDownLatch go = holdUp();
    instrumentation.runOnMainSync(memory::load);
    typeAndLeave("rizz");
    instrumentation.runOnMainSync(
        () -> {
          memory.close();
          TypingMemory.delete(context);
        });
    go.countDown();
    settle();
    for (String name : new String[] {WORDS, TAPS, SCORE}) assertEquals(name, "", read(name));
  }

  /** Learning is turned off and on again, and a word is learned by the new rules, all before the files are read. */
  @Test
  public void whatIsLearnedAfterForgettingIsSavedToo() throws IOException {
    CountDownLatch go = holdUp();
    instrumentation.runOnMainSync(
        () -> {
          memory.load();
          memory.clear();
        });
    typeAndLeave("rizz");
    go.countDown();
    settle();
    assertTrue(read(WORDS), read(WORDS).contains("rizz") && !read(WORDS).contains("skibidi"));
    assertEquals(1, taps(), 1e-6);
  }

  /** The settings delete the files also where no keyboard runs that would. One may still be about to write them. */
  @Test
  public void whatWasToBeWrittenComesTooLateOnceTheFilesAreDeleted() throws IOException {
    CountDownLatch go = holdUp();
    typeAndLeave("rizz");
    TypingMemory.delete(context);
    for (String name : new String[] {WORDS, TAPS, SCORE}) assertEquals("At once: " + name, "", read(name));
    go.countDown();
    settle();
    for (String name : new String[] {WORDS, TAPS, SCORE}) assertEquals("And for good: " + name, "", read(name));
    type("yeet");
    assertTrue("What is learned from then on is kept", read(WORDS).contains("yeet"));
  }

  /** A change of the settings may still be on its way to a keyboard that has closed. */
  @Test
  public void aClosedKeyboardStillForgets() throws IOException {
    instrumentation.runOnMainSync(
        () -> {
          memory.close();
          memory.clear();
          memory.save();
        });
    settle();
    for (String name : new String[] {WORDS, TAPS, SCORE}) assertEquals(name, "", read(name));
  }

  private void learned() throws IOException {
    write(WORDS, "900\n7\tskibidi\n");
    TapHabit habit = new TapHabit();
    for (int i = 0; i < 50; i++) habit.learn('e', 0.1f, 0.1f);
    write(TAPS, habit.save() + "\n" + new TapHabit().save());
    write(SCORE, "0.0.1 400 40 10 100\n");
  }
}
