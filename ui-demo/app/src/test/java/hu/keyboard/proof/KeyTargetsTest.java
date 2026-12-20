// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static hu.keyboard.proof.TypingData.*;
import static org.junit.Assert.*;

import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

public final class KeyTargetsTest {
  private static NextKeys.Odds after(NextKeys next, String typed, String previous) {
    return next.after(typed, next.expect(previous, List.of()), List.of());
  }

  private static char hit(float[] tap, NextKeys.Odds odds) {
    return LETTERS.charAt(TARGETS.at(tap[0], tap[1], odds));
  }

  @Test
  public void aLikelyLetterTakesTheGapFromItsNeighbour() {
    float[] gap = between('w', 'e', 0.42f);
    assertEquals('w', hit(gap, null));
    assertEquals('e', hit(gap, after(ENGLISH, "ther", "")));
    assertEquals('w', hit(gap, after(ENGLISH, "ans", "")));
    // Down a row as well: "equ" goes on with a, not with the z below it.
    assertEquals('a', hit(between('z', 'a', 0.42f), after(ENGLISH, "equ", "")));
  }

  @Test
  public void theWordBeforeHelpsWithTheFirstLetter() {
    float[] gap = between('m', 'n', 0.48f);
    assertEquals('m', hit(gap, null));
    assertEquals('n', hit(gap, after(VIETNAMESE, "", "hà"))); // Hà Nội
    assertEquals('m', hit(gap, after(VIETNAMESE, "", "chúc"))); // chúc mừng
    NextKeys.Expected expected = ENGLISH.expect("good", List.of("night", "morning", "luck"));
    NextKeys.Odds odds = ENGLISH.after("", expected, List.of());
    assertTrue(odds.log('n') > after(ENGLISH, "", "").log('n'));
  }

  @Test
  public void theMiddleOfAKeyAlwaysTypesIt() {
    for (String typed : new String[] {"", "ther", "q", "xqz", "equ", "nguye"})
      for (NextKeys next : new NextKeys[] {ENGLISH, VIETNAMESE})
        for (int i = 0; i < LETTERS.length(); i++)
          for (float dx = -0.29f; dx <= 0.3f; dx += 0.145f)
            for (float dy = -0.29f; dy <= 0.3f; dy += 0.145f)
              assertEquals(
                  i, TARGETS.at(X[i] + dx * STEP, Y[i] + dy * ROW, after(next, typed, "")));
  }

  @Test
  public void withoutAWordOrAHabitTheAreasStayPlain() {
    for (float x = 0; x < 1179; x += 7)
      for (float y = 63; y < 549; y += 7) assertEquals(TARGETS.plain(x, y), TARGETS.at(x, y, null));
  }

  @Test
  public void telexMarksCountAsKeys() {
    NextKeys.Odds odds = after(VIETNAMESE, "tieeng", "");
    for (char letter : "abcdeghiklmnopqtuvwyz".toCharArray())
      assertTrue("s over " + letter, odds.log('s') > odds.log(letter));
    assertTrue(after(VIETNAMESE, "nguw", "").log('o') > after(VIETNAMESE, "nguw", "").log('p'));
  }

  @Test
  public void ownWordsAreExpected() {
    WordMemory memory = new WordMemory();
    memory.keep("Khoi");
    NextKeys.Expected nothing = NextKeys.Expected.NOTHING;
    assertTrue(
        ENGLISH.after("kho", nothing, memory.own()).log('i')
            > ENGLISH.after("kho", nothing, List.of()).log('i') + 1);
  }

  @Test
  public void everyTypingLanguageHasATable() throws Exception {
    for (Languages.Language language : Languages.ALL) {
      double[] shares = letters(language.code()).after("a");
      double total = 0;
      for (double share : shares) total += share;
      assertEquals(language.code(), 1, total, 0.1);
    }
  }

  @Test
  public void accentsFoldToTheirKey() {
    assertEquals("cafe", LetterModel.keys("Café"));
    assertEquals("español", LetterModel.keys("Español"));
    assertEquals("strase", LetterModel.keys("straße"));
  }

  @Test
  public void sloppyTapsMissLessOften() {
    Map<NextKeys, String> texts =
        Map.of(
            ENGLISH, "please remember that another question about where everything should happen",
            VIETNAMESE, "tieengs vieetj khoong nhuwng nguowif dduowcj truowngf thuowngf");
    texts.forEach(
        (next, text) -> {
          Random random = new Random(1);
          int plainMisses = 0, misses = 0;
          for (int round = 0; round < 100; round++)
            for (String word : text.split(" "))
              for (int i = 0; i < word.length(); i++) {
                int key = LETTERS.indexOf(word.charAt(i));
                float x = X[key] + (float) random.nextGaussian() * 28;
                float y = Y[key] + (float) random.nextGaussian() * 28;
                if (TARGETS.plain(x, y) != key) plainMisses++;
                if (TARGETS.at(x, y, after(next, word.substring(0, i), "")) != key) misses++;
              }
          assertTrue(misses + " of " + plainMisses, misses < 0.55 * plainMisses);
        });
  }
}
