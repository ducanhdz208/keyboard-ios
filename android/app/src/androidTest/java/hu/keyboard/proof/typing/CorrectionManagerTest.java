// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import android.os.Looper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.keyboard.CompositionSession;

/** Corrections the way the keyboard asks for them: worked out in the background, answered on the main thread. */
@RunWith(AndroidJUnit4.class)
public class CorrectionManagerTest {
  private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
  private static final int STEP = 116, ROW = 162;

  private record Answer(CompositionSession.Result result, boolean onMain) {}

  private final BlockingQueue<Answer> answers = new LinkedBlockingQueue<>();
  private TypingModels models;
  private CorrectionManager manager;

  @Before
  public void open() {
    models = new TypingModels(InstrumentationRegistry.getInstrumentation().getTargetContext());
    manager = new CorrectionManager(new WordMemory(), models);
  }

  @After
  public void close() {
    onMain(manager::close);
    onMain(models::close);
  }

  @Test
  public void aListedWordStaysAsItIs() throws Exception {
    CompositionSession.Result answer = ask("hello", "");
    assertTrue(answer.originalKnown());
    assertEquals("hello", answer.written("hello"));
  }

  @Test
  public void aSlipToTheNextKeyIsFixed() throws Exception {
    assertEquals("keyboard", ask("keybpard", "").written("keybpard"));
  }

  @Test
  public void noWordAsksForTheNextOne() throws Exception {
    assertFalse(ask("", "how are ").candidates().isEmpty());
  }

  @Test
  public void nothingIsHeardAfterClosing() throws Exception {
    onMain(
        () -> {
          request("hello", "");
          manager.close();
          request("hello", "");
        });
    assertNull(answers.poll(3, TimeUnit.SECONDS));
  }

  private CompositionSession.Result ask(String word, String before) throws InterruptedException {
    onMain(() -> request(word, before));
    // The first answer waits until the word lists are read.
    Answer answer = answers.poll(30, TimeUnit.SECONDS);
    assertNotNull("No answer for \"" + word + "\"", answer);
    assertTrue("Answered on the main thread", answer.onMain());
    return answer.result();
  }

  private void request(String word, String before) {
    int[] x = new int[word.length()], y = new int[word.length()];
    for (int i = 0; i < word.length(); i++) {
      int[] middle = middle(word.charAt(i));
      x[i] = middle[0];
      y[i] = middle[1];
    }
    manager.request(
        word, before, null, true, x, y, board(), result -> answers.add(new Answer(result, Looper.getMainLooper().isCurrentThread())));
  }

  private static void onMain(Runnable task) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(task);
  }

  /** The middle of a letter key, on a board where each row is moved in a little further. */
  private static int[] middle(char letter) {
    for (int row = 0; row < ROWS.length; row++) {
      int column = ROWS[row].indexOf(letter);
      if (column >= 0) return new int[] {68 + column * STEP + new int[] {0, 58, 174}[row], 142 + row * ROW};
    }
    throw new IllegalArgumentException("No key for " + letter);
  }

  private static KeyTargets board() {
    char[] letters = String.join("", ROWS).toCharArray();
    float[] x = new float[letters.length], y = new float[letters.length];
    for (int i = 0; i < letters.length; i++) {
      int[] middle = middle(letters[i]);
      x[i] = middle[0];
      y[i] = middle[1];
    }
    return new KeyTargets(letters, x, y, STEP, ROW, 300, 879, TapHabit.Shift.NONE);
  }
}
