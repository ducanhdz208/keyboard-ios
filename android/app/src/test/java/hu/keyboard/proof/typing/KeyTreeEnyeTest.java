// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import org.junit.Test;

public final class KeyTreeEnyeTest {
  @Test
  public void keyTreeAndWordTreeSupportEnye() throws Exception {
    KeyTree.Builder b = new KeyTree.Builder();
    int n1 = b.add("nino", 10);
    int n2 = b.add("niño", 20);
    KeyTree tree = b.build();
    assertEquals(27, KeyTree.LETTERS);
    assertEquals(0, KeyTree.slot('a'));
    assertEquals(25, KeyTree.slot('z'));
    assertEquals(26, KeyTree.slot('ñ'));
    assertEquals(-1, KeyTree.slot('á'));
    assertEquals('a', KeyTree.letterChar(0));
    assertEquals('z', KeyTree.letterChar(25));
    assertEquals('ñ', KeyTree.letterChar(26));
    assertTrue(KeyTree.isKeySequence("niño"));
    assertFalse(KeyTree.isKeySequence(""));
    assertFalse(KeyTree.isKeySequence("niña?"));
    assertEquals(n1, tree.find("nino"));
    assertEquals(n2, tree.find("niño"));

    WordTree words =
        new WordTree(
            new String[] {"nino", "niño"},
            new int[] {0, 1},
            new float[] {0f, 0f},
            new float[] {1f, 1f},
            new BitSet(),
            2);
    assertEquals("nino", words.keys(words.node(0)));
    assertEquals("niño", words.keys(words.node(1)));

    KeyTree loaded =
        KeyTree.load(new ByteArrayInputStream("nino\t10\nniño\t20\n".getBytes(StandardCharsets.UTF_8)));
    assertTrue(loaded.find("nino") > 0);
    assertTrue(loaded.find("niño") > 0);
  }

  @Test
  public void keyTargetsAndDecoderResolveEnye() {
    float step = TypingData.STEP, row = TypingData.ROW;
    String letters26 = TypingData.LETTERS;
    char[] letters = new char[27];
    float[] x = new float[27], y = new float[27];
    for (int i = 0; i < 26; i++) {
      letters[i] = letters26.charAt(i);
      x[i] = TypingData.X[i];
      y[i] = TypingData.Y[i];
    }
    float enyeX = TypingData.X[0] + 9 * step;
    float enyeY = TypingData.Y[0] + 2 * row;
    letters[26] = 'ñ';
    x[26] = enyeX;
    y[26] = enyeY;
    KeyTargets targets = new KeyTargets(letters, x, y, step, row, 300, 879, TapHabit.Shift.NONE);

    assertArrayEquals(new float[] {enyeX, enyeY}, targets.middle('ñ'), 1e-4f);
    float[] board = targets.board();
    assertEquals(54, board.length);
    assertTrue(board[52] < 1f && board[53] < 1f);
    float[] board26 = TypingData.TARGETS.board();
    assertEquals(54, board26.length);
    assertEquals(1f, board26[52], 1e-6f);
    assertEquals(1f, board26[53], 1e-6f);

    String word = "niño";
    int[] tapX = new int[word.length()], tapY = new int[word.length()];
    for (int i = 0; i < word.length(); i++) {
      float[] m = targets.middle(word.charAt(i));
      tapX[i] = Math.round(m[0]);
      tapY[i] = Math.round(m[1]);
    }
    Taps exact = targets.read(word, tapX, tapY);
    assertEquals(0f, exact.asTyped(), 1e-3f);

    KeyTree.Builder builder = new KeyTree.Builder();
    builder.add("nino", 10);
    builder.add("niño", 20);
    KeyTree tree = builder.build();

    List<String> fromEnyeTaps = new ArrayList<>();
    KeyDecoder enyeDecoder = new KeyDecoder(exact);
    enyeDecoder.search(
        tree,
        0f,
        20f,
        (node, length, cost) -> {
          fromEnyeTaps.add(enyeDecoder.path(length));
          return 20f;
        });
    assertTrue(fromEnyeTaps.contains("niño"));

    String nimo = "nimo";
    int[] nimoX = new int[nimo.length()], nimoY = new int[nimo.length()];
    for (int i = 0; i < nimo.length(); i++) {
      float[] m = targets.middle(nimo.charAt(i));
      nimoX[i] = Math.round(m[0]);
      nimoY[i] = Math.round(m[1]);
    }
    Taps nimoTaps = targets.read(nimo, nimoX, nimoY);
    List<String> fromNimoTaps = new ArrayList<>();
    KeyDecoder nimoDecoder = new KeyDecoder(nimoTaps);
    nimoDecoder.search(
        tree,
        0f,
        20f,
        (node, length, cost) -> {
          fromNimoTaps.add(nimoDecoder.path(length));
          return 20f;
        });
    assertTrue(fromNimoTaps.contains("niño"));
  }

  @Test
  public void letterModelFoldsEszettToDoubleSAndKeepsEnye() {
    assertEquals("strasse", LetterModel.keys("Straße"));
    assertEquals("strasse", LetterModel.keys("straße"));
    assertEquals("niño", LetterModel.keys("Niño"));
  }

  @Test
  public void tapHabitMigratesLegacy28LineFormat() {
    StringBuilder legacy = new StringBuilder("10.0 8.0\n");
    legacy.append("100.0 15.0 0.0\n"); // 'a' has positive x offset
    for (int i = 1; i < 26; i++) legacy.append("0.0 0.0 0.0\n");
    legacy.append("200.0 2.0 0.0\n"); // ALL line (28th line)

    TapHabit habit = new TapHabit();
    habit.load(legacy.toString());
    assertTrue(habit.shift().x('a') > 0.05f);
    assertEquals(0f, habit.shift().x('ñ'), 0.02f);
    assertEquals(habit.shift().x('b'), habit.shift().x('ñ'), 1e-6f);

    String saved29 = habit.save();
    assertEquals(29, saved29.split("\n").length);
    TapHabit reloaded = new TapHabit();
    reloaded.load(saved29);
    assertEquals(saved29, reloaded.save());
    assertEquals(habit.shift().x('a'), reloaded.shift().x('a'), 1e-6f);
    assertEquals(habit.shift().x('ñ'), reloaded.shift().x('ñ'), 1e-6f);
    assertEquals(habit.shift().spreadX, reloaded.shift().spreadX, 1e-6f);
    assertEquals(habit.shift().spreadY, reloaded.shift().spreadY, 1e-6f);
  }
}
