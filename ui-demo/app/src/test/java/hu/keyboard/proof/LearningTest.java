// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.io.StringReader;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public final class LearningTest {
  @Test
  public void aWordBecomesTheUsersOwnAfterSomeUses() {
    WordMemory memory = new WordMemory();
    memory.typed("rizz", false);
    memory.typed("rizz", false);
    assertFalse(memory.knows("rizz"));
    memory.typed("Rizz", false);
    assertTrue(memory.knows("rizz"));
    assertTrue(memory.knows("RIZZ"));
    memory.typed("house", true);
    assertEquals("Words in the dictionary are not kept", List.of("rizz"), texts(memory));
  }

  @Test
  public void aWordKeptAgainstACorrectionCountsAtOnce() {
    WordMemory memory = new WordMemory();
    memory.keep("Khoi");
    assertTrue(memory.knows("khoi"));
    assertEquals(List.of("Khoi"), memory.complete("kh", 3));
    assertEquals(List.of(), memory.complete("k", 3));
    assertEquals("Nothing left to complete", List.of(), memory.complete("khoi", 3));
  }

  @Test
  public void misspellingsAreSiftedOutUnlessChosen() throws Exception {
    WordMemory memory = new WordMemory();
    for (String word : List.of("falculty", "khoi", "wierd", "rizz", "goverment", "hcmut")) memory.keep(word);
    memory.choose("wierd");
    WordMemory again = new WordMemory();
    again.load(new StringReader(memory.save()));
    List<String> asked = new java.util.ArrayList<>();
    for (int i = 0; i < 3; i++)
      again.sift(
          "goverment",
          word -> {
            asked.add(word);
            return List.of("falculty", "wierd", "goverment").contains(word);
          });
    assertEquals("The typed word comes first", "goverment", asked.get(0));
    assertEquals("Each is looked at once: " + asked, 5, asked.size());
    assertEquals(java.util.Set.of("khoi", "wierd", "rizz", "hcmut"), java.util.Set.copyOf(texts(again)));
  }

  @Test
  public void theModelTellsMisspellingsFromNamesAndSlang() {
    for (String word : List.of("falculty", "Falculty", "goverment", "tommorow", "experiance", "beautifull"))
      assertTrue(word, TypingData.ENGLISH_FIXER.misspelled(word, TypingData.TARGETS));
    for (String word : List.of("faculty", "ducanh", "Khoi", "hcmut", "vinuni", "rizz", "shopee", "khôi",
        "Thuy", "canh", "Thien", "nguyen", "truong", "quynh"))
      assertFalse(word, TypingData.ENGLISH_FIXER.misspelled(word, TypingData.TARGETS));
  }

  @Test
  public void aCapitalStaysOnlyWhileEveryUseHasIt() {
    WordMemory memory = new WordMemory();
    memory.keep("Haha");
    memory.keep("Trang");
    memory.typed("haha", false);
    memory.typed("Trang", false);
    assertTrue(texts(memory).containsAll(List.of("haha", "Trang")));
  }

  @Test
  public void numbersAndSingleLettersAreNotWords() {
    WordMemory memory = new WordMemory();
    for (String odd : new String[] {"a", "x2", "khong_co", "a b", ""}) memory.keep(odd);
    assertTrue(texts(memory).isEmpty());
  }

  @Test
  public void wordsSurviveSavingAndDamage() throws Exception {
    WordMemory memory = new WordMemory();
    assertNull("Nothing to save yet", memory.save());
    memory.keep("Khôi");
    memory.typed("skibidi", false);
    String saved = memory.save();
    assertNull("Saved already", memory.save());
    WordMemory again = new WordMemory();
    again.keep("new");
    again.load(new StringReader(saved));
    assertTrue(again.knows("khôi"));
    assertTrue(again.knows("new"));
    again.typed("skibidi", false);
    again.typed("skibidi", false);
    assertTrue("The first use was saved too", again.knows("skibidi"));
    assertThrows(
        java.io.IOException.class, () -> new WordMemory().load(new StringReader("12\nnonsense")));
  }

  @Test
  public void oldWordsMakeRoomForNewOnes() {
    WordMemory memory = new WordMemory();
    memory.keep("khoi");
    for (int i = 0; i < 5000; i++) memory.typed(name(i), false);
    assertTrue("The user's own words go last", memory.knows("khoi"));
    for (int i = 0; i < 2; i++) memory.typed(name(4999), false);
    assertTrue(memory.knows(name(4999)));
    assertTrue(memory.save().split("\n").length <= 1501);
  }

  private static String name(int i) {
    return "w" + (char) ('a' + i / 676 % 26) + (char) ('a' + i / 26 % 26) + (char) ('a' + i % 26);
  }

  private static List<String> texts(WordMemory memory) {
    return memory.own().stream().map(WordMemory.Own::text).toList();
  }

  /** Taps that land low and to the right, like a right thumb's. */
  private static TapHabit habit(int taps, float dx, float dy) {
    TapHabit habit = new TapHabit();
    Random random = new Random(3);
    for (int i = 0; i < taps; i++)
      habit.learn(
          (char) ('a' + random.nextInt(26)),
          dx + 0.2f * (float) random.nextGaussian(),
          dy + 0.15f * (float) random.nextGaussian());
    return habit;
  }

  @Test
  public void theHabitIsLearnedSlowlyAndWithinReach() {
    assertSame(TapHabit.Shift.NONE, new TapHabit().shift());
    assertTrue("A few taps say little", Math.abs(habit(10, 0.1f, 0.1f).shift().x('e')) < 0.03);
    TapHabit.Shift learned = habit(3000, 0.1f, 0.12f).shift();
    assertEquals(0.1, learned.x('e'), 0.03);
    assertEquals(0.12, learned.y('e'), 0.03);
    assertTrue(learned.spreadX < TapHabit.Shift.NONE.spreadX);
    assertTrue(habit(3000, 0.6f, 0.6f).shift().x('e') < 0.2);
  }

  @Test
  public void theHabitMovesTheKeyAreas() {
    KeyTargets moved = TypingData.TARGETS.with(habit(3000, 0.12f, 0).shift());
    // A little right of the line between W and E, where this thumb lands when it aims at W.
    float[] tap = TypingData.between('w', 'e', 0.55f);
    assertEquals('e', TypingData.LETTERS.charAt(TypingData.TARGETS.at(tap[0], tap[1], null)));
    assertEquals('w', TypingData.LETTERS.charAt(moved.at(tap[0], tap[1], null)));
    int[] x = {Math.round(tap[0])}, y = {Math.round(tap[1])};
    moved.straighten("w", x, y);
    assertTrue(x[0] < tap[0] - 8);
  }

  @Test
  public void theHabitSurvivesSavingAndDamage() {
    TapHabit habit = habit(500, 0.1f, -0.05f), again = new TapHabit();
    again.load(habit.save());
    assertEquals(habit.shift().x('k'), again.shift().x('k'), 1e-6);
    assertEquals(habit.shift().spreadY, again.shift().spreadY, 1e-6);
    for (String damaged : new String[] {"", "1 2", "NaN 1\n1 1 1", habit.save().substring(0, 90)}) {
      again.load(damaged);
      assertSame(TapHabit.Shift.NONE, again.shift());
    }
  }
}
