// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.io.StringReader;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.CompositionSessionTest;
import hu.keyboard.proof.vietnamese.VietnameseSuggestions;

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
  public void wordsStayWithTheLanguageTheyWereTypedIn() throws Exception {
    WordMemory memory = new WordMemory();
    for (String language : new String[] {"vi", "fr"}) {
      memory.setLanguage(language);
      memory.keep(language.equals("vi") ? "trui" : "Beaulieu");
    }
    WordMemory again = new WordMemory();
    again.load(new StringReader(memory.save()));
    for (WordMemory each : new WordMemory[] {memory, again}) {
      assertEquals("English and Vietnamese share theirs", List.of("trui"), texts(each));
      assertEquals(List.of(new WordMemory.Own("trui", 3 / 500.0)), each.own("vi"));
      assertEquals(List.of(new WordMemory.Own("Beaulieu", 3 / 500.0)), each.own("fr"));
      assertEquals(List.of(), each.own("de"));
      each.sift("fr", "trui", word -> true);
      assertTrue("French cannot tell what is wrong in a Vietnamese chat", each.knows("trui"));
      assertFalse(each.knows("Beaulieu"));
    }
    WordMemory old = new WordMemory();
    old.load(new StringReader("9\n5\ttrui\n4\tkhùm\t!\n"));
    assertEquals("A file from before", List.of("trui", "khùm"), texts(old));
    assertTrue(old.chose("khùm") && !old.chose("trui"));
    assertEquals(List.of(), old.own("fr"));
  }

  /** A file that something else has written to may hold what no keyboard would learn. */
  @Test
  public void onlyWordsAreReadBack() throws Exception {
    WordMemory memory = new WordMemory();
    memory.load(new StringReader("40\n5\tl\u0304a\n5\tx2\n5\ta b\n5\ta\n5\t" + "a".repeat(25) + "\n5\t\n4\tkhôi\n3\trizz\t!\n"));
    assertEquals(List.of("khôi", "rizz"), texts(memory));
    assertTrue(memory.chose("rizz"));
  }

  /** The words are saved in the order in which they were last typed. Looking one up is not typing it. */
  @Test
  public void lookingWordsUpLeavesNoTrace() {
    WordMemory memory = new WordMemory();
    for (String word : List.of("khoi", "rizz", "hcmut")) memory.keep(word);
    String saved = memory.save();
    assertTrue(memory.knows("khoi") && !memory.chose("khoi"));
    memory.complete("rizz", 3);
    memory.own();
    assertNull("Nothing has changed", memory.save());
    memory.keep("hcmut");
    assertEquals(saved.replace("3\thcmut", "6\thcmut"), memory.save());
    memory.keep("khoi");
    assertTrue("Typed again", memory.save().endsWith("6\tkhoi\n"));
  }

  /** Private windows read the learned words, and leave them as they are whatever is typed there. */
  @Test
  public void aFieldThatTeachesNothingChangesNoLearnedWord() {
    for (boolean learns : new boolean[] {false, true}) {
      WordMemory memory = new WordMemory();
      memory.keep("falculty"); // A misspelling is dropped at the next look at the words, whichever is typed.
      memory.keep("offc"); // And this goes once somebody means "ofc" by it.
      memory.keep("rizz");
      memory.save();
      int[] x = {0, 0, 0, 0}, y = new int[4];
      java.util.Arrays.fill(x, CompositionSession.NO_TAP);
      CompositionSession.Result shown =
          VietnameseSuggestions.suggest(
              TypingData.vietnamese(), "ofc", "offc", "offc", "", x, y, TypingData.TARGETS, memory, learns);
      assertNull("It stays as typed", shown.fix());
      CorrectionManager.english(TypingData.ENGLISH_FIXER, "rizz", "", x, y, TypingData.TARGETS, memory, learns);
      assertEquals("Nothing to save unless it learns", learns, memory.save() != null);
      assertEquals(!learns, memory.knows("falculty"));
      assertEquals(!learns, memory.knows("offc"));
      assertTrue("They are used all the same", memory.knows("rizz"));
    }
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
      TapHabit empty = new TapHabit();
      empty.load(damaged);
      assertSame(TapHabit.Shift.NONE, empty.shift());
      String before = again.save();
      again.load(damaged);
      assertEquals("What was learned since stays", before, again.save());
    }
  }

  /** The file is read a moment after the keyboard has started, and somebody may type by then. */
  @Test
  public void tapsBeforeTheFileIsReadStay() {
    TapHabit saved = habit(500, 0.1f, 0), now = habit(300, 0.1f, 0.1f);
    float fresh = now.shift().y('k');
    now.load(saved.save());
    String[] lines = now.save().split("\n");
    assertEquals("Taps on all keys together", 800, Double.parseDouble(lines[lines.length - 1].split(" ")[0]), 15);
    assertTrue(now.shift().y('k') > 0.01 && now.shift().y('k') < fresh);
    now.clear();
    assertSame(TapHabit.Shift.NONE, now.shift());
  }

  @Test
  public void theScoreIsKeptForEachVersion() {
    Tally tally = new Tally("1.6.3");
    tally.load("1.6.3 100 8 1 20\n1.6.2 400 40 10 100\n1.6.1 10 0 0 0\n1.6.0 5 0 0 0\nbroken\n1.5.0 x 0 0 0\n");
    assertNull("Nothing new", tally.save());
    for (int i = 0; i < 100; i++) tally.count(Tally.Event.WORD);
    tally.count(Tally.Event.BACKSPACE);
    List<Tally.Counts> versions = tally.versions();
    assertEquals(List.of("1.6.3", "1.6.2", "1.6.1"), versions.stream().map(Tally.Counts::version).collect(java.util.stream.Collectors.toList()));
    assertEquals(200, versions.get(0).words());
    assertEquals(10.5, versions.get(0).backspacesPerHundred(), 1e-9);
    assertEquals(25, versions.get(1).undonePercent(), 1e-9);
    Tally next = new Tally("1.7.0");
    next.load(tally.save());
    assertEquals("Nothing typed yet with the new one", "1.6.3", next.versions().get(0).version());
    next.clear();
    assertEquals("", next.save());
  }

  @Test
  public void theSessionCountsWordsAndWhatBecameOfThem() {
    java.util.Map<Tally.Event, Integer> counts = new java.util.EnumMap<>(Tally.Event.class);
    CompositionSessionTest.Editor editor = new CompositionSessionTest.Editor();
    CompositionSessionTest.Fixing engine = new CompositionSessionTest.Fixing();
    CompositionSession session = new CompositionSession(editor, engine);
    engine.session = session;
    session.setTelex(true);
    session.setLearner(
        new CompositionSession.Learner() {
          public boolean knows(String word) {
            return false;
          }

          public void typed(String word, boolean inDictionary) {}

          public void kept(String word) {}

          public void chosen(String word) {}

          public void mistaken(String word) {}

          public void taps(String keys, int[] x, int[] y) {}

          public void count(Tally.Event event) {
            counts.merge(event, 1, Integer::sum);
          }
        });
    session.reset(true);
    CompositionSessionTest.tap(session, "tooi khpng bieets ");
    assertEquals("tôi không biết ", editor.text);
    session.backspace();
    session.delete();
    CompositionSessionTest.tap(session, "khpng ");
    session.backspace();
    assertTrue("Takes the correction back", session.delete());
    session.setLearner(null);
    CompositionSessionTest.tap(session, "tooi ");
    session.backspace();
    assertEquals(java.util.Map.of(Tally.Event.WORD, 4, Tally.Event.CORRECTED, 2, Tally.Event.BACKSPACE, 2, Tally.Event.UNDONE, 1), counts);
  }

  /** Loading a full saved list keeps the newest saved words, puts fresh in-memory words last, and keeps lower-case spelling. */
  @Test
  public void loadingAFullListKeepsNewestAndFreshWords() throws Exception {
    StringBuilder saved = new StringBuilder("0\n");
    String newest = null;
    for (int i = 0; i < 1500; i++) {
      StringBuilder name = new StringBuilder("w");
      int n = i;
      for (int d = 0; d < 4; d++) {
        name.append((char) ('a' + (n % 26)));
        n /= 26;
      }
      if (i == 1499) {
        newest = name.toString();
        name.setCharAt(0, 'W');
      }
      saved.append("3\t").append(name).append('\n');
    }
    WordMemory memory = new WordMemory();
    memory.keep("freshword");
    memory.keep(newest);
    memory.load(new StringReader(saved.toString()));
    String[] lines = memory.save().split("\n");
    assertEquals(1501, lines.length);
    assertFalse("Oldest saved word evicted", memory.knows("waaaa"));
    assertTrue("Second-oldest saved word still present", memory.knows("wbaaa"));
    assertTrue("Newest saved word kept", memory.knows(newest));
    assertTrue("Fresh in-memory word kept", memory.knows("freshword"));
    assertEquals("Fresh word is near newest end", "freshword", lines[lines.length - 2].split("\t")[1]);
    assertEquals("Lowercase spelling preserved on merge at newest end", newest, lines[lines.length - 1].split("\t")[1]);
    memory.keep("afterload");
    assertFalse("Next eviction drops second-oldest saved word", memory.knows("wbaaa"));
    assertTrue(memory.knows("freshword"));
    assertTrue(memory.knows(newest));
  }
}
