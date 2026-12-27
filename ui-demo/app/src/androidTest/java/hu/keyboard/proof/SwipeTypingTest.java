// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Swipes one after the other while their word lists are still loading, as right after the start of the phone. */
@RunWith(AndroidJUnit4.class)
public final class SwipeTypingTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();
  private TypingModels models;
  private SwipeTyping swiping;
  private KeyTargets targets;
  private int[][] keys;

  @Before
  public void open() {
    instrumentation.runOnMainSync(
        () -> {
          models = new TypingModels(context);
          swiping = new SwipeTyping(models, new WordMemory());
          KeyboardProofView view = new KeyboardProofView(context);
          targets = view.targets();
          keys = view.correctionLayout();
        });
  }

  @After
  public void close() {
    instrumentation.runOnMainSync(
        () -> {
          swiping.close();
          models.close();
        });
  }

  private float[] middle(char letter) {
    for (int i = 0; i < keys[0].length; i++)
      if (keys[0][i] == letter)
        return new float[] {keys[1][4 * i] + keys[1][4 * i + 2] / 2f, keys[1][4 * i + 1] + keys[1][4 * i + 3] / 2f};
    throw new AssertionError("No key " + letter);
  }

  private SwipePath path(String word) {
    SwipePath path = new SwipePath();
    for (int i = 0; i <= 14 * (word.length() - 1); i++) {
      int from = Math.min(i / 14, word.length() - 2);
      float part = (1 - (float) Math.cos(Math.PI * (i / 14f - from))) / 2;
      float[] a = middle(word.charAt(from)), b = middle(word.charAt(from + 1));
      path.add(a[0] + (b[0] - a[0]) * part, a[1] + (b[1] - a[1]) * part, 1000 + 10L * i, false);
    }
    return path;
  }

  /** Each word is read by what stands before it, and that is only there once the one before is written. */
  @Test
  public void aSwipeKnowsTheWordsOfThoseBeforeIt() {
    StringBuilder text = new StringBuilder();
    List<String> before = new ArrayList<>();
    instrumentation.runOnMainSync(
        () -> {
          assertFalse(swiping.busy());
          swiping.prepare(List.of("en"));
          for (String word : List.of("hello", "world", "keyboard"))
            swiping.read(
                path(word),
                () -> {
                  before.add(text.toString());
                  return new SwipeTyping.Board(targets, 1, "en", text.toString(), null);
                },
                found -> text.append(found.words().get(0).text()).append(' '));
          assertTrue(swiping.busy());
          assertEquals("Only the first is at work", List.of(""), before);
        });
    long deadline = SystemClock.uptimeMillis() + 30_000;
    while (before.size() < 3 || !text.toString().endsWith("keyboard ")) {
      assertTrue(text.toString(), SystemClock.uptimeMillis() < deadline);
      SystemClock.sleep(50);
      instrumentation.waitForIdleSync();
    }
    assertEquals("hello world keyboard ", text.toString());
    assertEquals(List.of("", "hello ", "hello world "), before);
    instrumentation.runOnMainSync(() -> assertFalse(swiping.busy()));
  }

  /** Another key comes after the words, however many there are. */
  @Test
  public void anotherKeyWaitsForAllOfThem() {
    StringBuilder text = new StringBuilder();
    instrumentation.runOnMainSync(() -> swiping.prepare(List.of("en")));
    long deadline = SystemClock.uptimeMillis() + 30_000;
    String[] now = {""};
    while (!now[0].equals("hello world ") && SystemClock.uptimeMillis() < deadline) {
      instrumentation.runOnMainSync(
          () -> {
            text.setLength(0);
            for (String word : List.of("hello", "world"))
              swiping.read(
                  path(word),
                  () -> new SwipeTyping.Board(targets, 1, "en", text.toString(), null),
                  found -> {
                    if (!found.words().isEmpty()) text.append(found.words().get(0).text()).append(' ');
                  });
            swiping.settle();
            assertFalse(swiping.busy());
            now[0] = text.toString();
          });
      SystemClock.sleep(200);
    }
    assertEquals("hello world ", now[0]);
  }

  @Test
  public void anotherFieldDropsWhatIsOnItsWay() {
    int[] written = {0}, asked = {0};
    instrumentation.runOnMainSync(
        () -> {
          swiping.prepare(List.of("en"));
          for (int i = 0; i < 3; i++)
            swiping.read(
                path("hello"),
                () -> {
                  asked[0]++;
                  return new SwipeTyping.Board(targets, 1, "en", "", null);
                },
                found -> written[0]++);
          swiping.forget();
          assertFalse(swiping.busy());
        });
    SystemClock.sleep(3000);
    instrumentation.waitForIdleSync();
    assertEquals(0, written[0]);
    assertEquals(1, asked[0]);
  }

  /** One language whose words cannot be read must not switch swipes off in the other. */
  @Test
  public void eachLanguageFailsOnItsOwn() {
    instrumentation.runOnMainSync(() -> swiping.prepare(List.of("en")));
    long deadline = SystemClock.uptimeMillis() + 30_000;
    boolean[] read = {false};
    while (!read[0] && SystemClock.uptimeMillis() < deadline) {
      instrumentation.runOnMainSync(
          () -> {
            swiping.read(
                path("hello"),
                () -> new SwipeTyping.Board(targets, 1, "en", "", null),
                found -> read[0] |= !found.words().isEmpty());
            swiping.settle();
          });
      SystemClock.sleep(100);
    }
    assertTrue(read[0]);
    instrumentation.runOnMainSync(
        () -> {
          models.close(); // From now on nothing more can be loaded.
          swiping.prepare(List.of("en", "vi"));
        });
    boolean[] failed = {false};
    while (!failed[0] && SystemClock.uptimeMillis() < deadline) {
      SystemClock.sleep(50);
      instrumentation.runOnMainSync(() -> failed[0] = !swiping.available("vi"));
    }
    assertTrue(failed[0]);
    instrumentation.runOnMainSync(() -> assertTrue(swiping.available("en")));
  }
}
