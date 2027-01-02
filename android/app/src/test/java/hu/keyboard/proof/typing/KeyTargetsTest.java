// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static hu.keyboard.proof.typing.TypingData.*;
import static org.junit.Assert.*;

import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;
import hu.keyboard.proof.Languages;
import hu.keyboard.proof.chinese.PinyinWords;
import hu.keyboard.proof.swipe.PinyinSwipes;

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

  /** The swipe model takes the way over an AZERTY for one over a QWERTY if it is told so: "machine" came out as "mqchine". */
  @Test
  public void onlyAQwertyIsOne() {
    assertTrue(TARGETS.qwerty());
    for (String letters : new String[] {"azertyuiopqsdfghjklmwxcvbn", "qwertzuiopasdfghjklyxcvbnm"}) {
      float[] x = new float[26], y = new float[26];
      for (int i = 0; i < 26; i++) {
        int row = i < 10 ? 0 : i < (letters.startsWith("a") ? 20 : 19) ? 1 : 2;
        x[i] = 67.95f + STEP * (row == 0 ? i : row == 1 ? i - 10 : i - 18);
        y[i] = 144 + row * ROW;
      }
      assertFalse(
          letters, new KeyTargets(letters.toCharArray(), x, y, STEP, ROW, 300, 879, TapHabit.Shift.NONE).qwerty());
    }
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

  /** A tap this far below the lower edge of the letters, in key steps, straight under a letter. */
  private static int below(char letter, float depth, NextKeys.Odds odds) {
    return TARGETS.above(X[LETTERS.indexOf(letter)], 144 + (2.5f + depth) * ROW, odds);
  }

  @Test
  public void aWordGoesOnWhereItsLetterSlippedOntoTheSpaceBar() {
    int b = LETTERS.indexOf('b'), n = LETTERS.indexOf('n');
    assertEquals("pro-b-lem", b, below('b', 0.04f, after(ENGLISH, "pro", "no")));
    assertEquals("khô-n-g", n, below('n', 0.04f, after(VIETNAMESE, "khoo", "")));
    assertEquals("cảm ơn b-ạn", b, below('b', 0.04f, after(VIETNAMESE, "", "cảm ơn ")));
    // Where the word may just as well be over, the space bar keeps its tap, and so it does a bit further down.
    assertEquals(-1, below('n', 0.04f, after(ENGLISH, "the", "")));
    assertEquals(-1, below('n', 0.04f, after(VIETNAMESE, "ddi", "")));
    assertEquals(-1, below('b', 0.12f, after(VIETNAMESE, "", "cảm ơn ")));
    assertEquals("Without a word only the place counts", -1, below('b', 0.01f, null));
  }

  @Test
  public void theSpaceBarKeepsItsMiddle() {
    for (String typed : new String[] {"", "pro", "khoo", "nguye", "xqz", "equ"})
      for (NextKeys next : new NextKeys[] {ENGLISH, VIETNAMESE})
        for (char letter : "zxcvbnm".toCharArray())
          for (float depth = 0.23f; depth < 1; depth += 0.05f) assertEquals(-1, below(letter, depth, after(next, typed, "")));
  }

  @Test
  public void pinyinGoesOnWithoutSpaces() throws Exception {
    NextKeys chinese = new NextKeys(new PinyinSwipes(PinyinWords.load(open("chinese/words.bin"))).keys);
    String[][] goesOn = {{"zho", "n"}, {"zhongg", "u"}, {"wobuzhid", "a"}, {"nihaom", "a"}, {"woxihua", "n"}};
    for (String[] typed : goesOn)
      for (char other : LETTERS.toCharArray())
        if (other != typed[1].charAt(0))
          assertTrue(
              typed[0] + " " + other,
              after(chinese, typed[0], "").log(typed[1].charAt(0)) > after(chinese, typed[0], "").log(other));
    assertEquals('n', hit(between('m', 'n', 0.48f), after(chinese, "zho", "")));
    assertTrue(after(chinese, "zho", "").over < Math.log(0.05));
    assertTrue(after(chinese, "nihao", "").over > after(chinese, "zhon", "").over);
    assertTrue("Only the first letters: nh", after(chinese, "n", "").log('h') > after(chinese, "n", "").log('k'));
    NextKeys.Odds unknown = after(chinese, "Xqk", "");
    assertEquals("What is no pinyin favors no key", unknown.log('a'), unknown.log('p'), 0);
  }

  @Test
  public void theOddsKnowWhereWordsEnd() {
    assertTrue(after(ENGLISH, "the", "").over > Math.log(0.4));
    assertTrue(after(ENGLISH, "becaus", "").over < Math.log(0.05));
    assertTrue(after(VIETNAMESE, "khoong", "").over > Math.log(0.8));
    assertTrue(after(VIETNAMESE, "khoo", "").over < Math.log(0.2));
    WordMemory memory = new WordMemory();
    memory.keep("Khoi");
    NextKeys.Expected nothing = NextKeys.Expected.NOTHING;
    assertTrue(ENGLISH.after("khoi", nothing, memory.own()).over > ENGLISH.after("khoi", nothing, List.of()).over);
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
      if (language.code().equals(Languages.CHINESE)) continue; // Its keys keep their plain areas.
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
    assertEquals("strasse", LetterModel.keys("straße"));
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

  /** The keys of the user's own words are worked out on the main thread, with the first letter after a new one. */
  @Test(timeout = 20000)
  public void aDrawnOutWordOfTheUserHoldsUpNoKey() {
    var own = List.of(new WordMemory.Own("ư".repeat(24), 0.2), new WordMemory.Own("ươ".repeat(12), 0.1));
    NextKeys.Odds odds = VIETNAMESE.after("uwuwuw", NextKeys.Expected.NOTHING, own);
    for (int i = 0; i < 26; i++) if (i != 'u' - 'a') assertTrue(odds.log('u') > odds.log((char) ('a' + i)));
  }
}
