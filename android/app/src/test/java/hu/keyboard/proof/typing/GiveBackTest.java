// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.CompositionSessionTest;

/** Words that the keyboard changed are underlined, and touching one offers what was typed. */
public final class GiveBackTest {
  /** A text with a cursor that can stand anywhere. */
  private static final class Field implements CompositionSession.Editor {
    final StringBuilder text = new StringBuilder();
    int cursor, composed = -1;
    /** Some editors do not tell where the cursor stands. */
    boolean secret;
    /** Android 13 tells the keyboard at once where the cursor went, in fields of the keyboard's own app. */
    CompositionSession prompt;
    /** What is answered to a question about more letters than these. */
    int enough = Integer.MAX_VALUE;
    String beyond = "";
    /** The underlined parts of the last text that was written. */
    List<String> lined = List.of();

    @Override
    public boolean compose(String value) {
      if (composed < 0) composed = cursor;
      write(value);
      return true;
    }

    private void write(String value) {
      int from = composed < 0 ? cursor : composed;
      text.replace(from, cursor, value);
      cursor = from + value.length();
    }

    @Override
    public void commit(String value) {
      write(value);
      composed = -1;
      lined = List.of();
    }

    public void commit(String value, int... parts) {
      commit(value);
      lined = new ArrayList<>();
      for (int i = 0; i < parts.length; i += 2) lined.add(value.substring(parts[i], parts[i + 1]));
    }

    @Override
    public void finish() {
      composed = -1;
      lined = List.of();
    }

    public void endBatch() {
      if (prompt != null) prompt.selectionChanged(cursor, cursor, composed < 0 ? -1 : cursor);
    }

    @Override
    public String before(int length) {
      return length > enough ? beyond : text.substring(Math.max(0, cursor - length), cursor);
    }

    public String after(int length) {
      return length > enough ? "" : text.substring(cursor, Math.min(text.length(), cursor + length));
    }

    @Override
    public int cursor() {
      return secret ? -1 : cursor;
    }

    @Override
    public boolean deleteBefore(int length) {
      return deleteAround(length, 0);
    }

    public boolean deleteAround(int before, int after) {
      text.delete(cursor - before, cursor + after);
      cursor -= before;
      return true;
    }
  }

  private final Field field = new Field();
  private final CompositionSessionTest.EnglishEngine engine = new CompositionSessionTest.EnglishEngine();
  private final CompositionSession session = engine.session = new CompositionSession(field, engine);
  private CompositionSession.Suggestions strip = CompositionSession.Suggestions.NONE;

  @Before
  public void open() {
    session.setApostrophes(true);
    session.setListener(value -> strip = value);
    session.open(true);
  }

  private void type(String keys) {
    CompositionSessionTest.tap(session, keys);
  }

  /** The user taps into the text. */
  private void put(int cursor) {
    field.cursor = cursor;
    session.selectionChanged(cursor, cursor, -1);
  }

  @Test
  public void changedWordsAreUnderlined() {
    type("teh ");
    assertEquals("the ", field.text.toString());
    assertEquals(List.of("the"), field.lined);
    type("cat ");
    assertEquals("Only the last change has a line", List.of(), field.lined);
    type("their is ");
    assertEquals("the cat there is ", field.text.toString());
    assertEquals(List.of("there"), field.lined);
  }

  @Test
  public void capitalsAndApostrophesNeedNoLine() {
    for (String word : new String[] {"i ", "dont ", "london "}) {
      type(word);
      assertEquals(word, List.of(), field.lined);
    }
    assertEquals("I don't London ", field.text.toString());
  }

  @Test
  public void touchingAChangedWordOffersWhatWasTyped() {
    type("teh cat sat ");
    assertEquals("the cat sat ", field.text.toString());
    put(2);
    assertEquals("teh", strip.typed());
    assertEquals("the", strip.correction());
    assertTrue(session.pick("teh"));
    assertEquals("teh cat sat ", field.text.toString());
    assertEquals(3, field.cursor);
    assertEquals(CompositionSession.Suggestions.NONE, strip);
    put(1);
    assertEquals("It is offered once", CompositionSession.Suggestions.NONE, strip);
  }

  @Test
  public void theChangedWordMayStay() {
    type("teh cat ");
    put(3);
    assertTrue(session.pick("the"));
    assertEquals("the cat ", field.text.toString());
    assertEquals(CompositionSession.Suggestions.NONE, strip);
  }

  @Test
  public void otherWordsOfferNothing() {
    type("teh cat ");
    put(6);
    assertEquals(CompositionSession.Suggestions.NONE, strip);
    put(2);
    assertEquals("teh", strip.typed());
    put(5);
    assertEquals("Until the cursor leaves", CompositionSession.Suggestions.NONE, strip);
  }

  @Test
  public void wordsThatWereJoinedOrLookedAtAgainComeBackToo() {
    type("their is ");
    put(1);
    assertEquals("their", strip.typed());
    session.pick("their");
    assertEquals("their is ", field.text.toString());

    session.open(true);
    field.text.setLength(0);
    field.cursor = 0;
    type("wh at ");
    assertEquals("what ", field.text.toString());
    put(2);
    assertEquals("wh at", strip.typed());
    session.pick("wh at");
    assertEquals("wh at ", field.text.toString());
  }

  @Test
  public void aMovedWordIsStillFoundButNotInAnotherField() {
    type("teh cat ");
    field.text.insert(0, "so ");
    put(5);
    assertEquals("teh", strip.typed());
    session.open(true);
    put(5);
    assertEquals(CompositionSession.Suggestions.NONE, strip);
  }

  @Test
  public void whatWasTakenBackIsNotOffered() {
    type("teh ");
    session.delete();
    assertEquals("teh", field.text.toString());
    type(" the ");
    put(6);
    assertEquals("teh the ", field.text.toString());
    assertEquals(CompositionSession.Suggestions.NONE, strip);
  }

  @Test
  public void theTextTellsWhereTheCursorStandsIfNothingElseDoes() {
    field.secret = true;
    type("teh cat wh at ");
    session.selectionChanged(field.cursor, field.cursor, -1);
    assertEquals("the cat what ", field.text.toString());
    put(2);
    assertEquals("teh", strip.typed());
    session.pick("teh");
    assertEquals("teh cat what ", field.text.toString());
    put(6);
    assertEquals(CompositionSession.Suggestions.NONE, strip);
  }

  private static CompositionSession predicting(Field field, java.util.function.Consumer<Runnable> deliver) {
    var next = new CompositionSession.Candidate("you", 0.5f, true);
    return new CompositionSession(field, (word, previous, x, y, reply) -> {
      if (word.isEmpty()) deliver.accept(() -> reply.accept(new CompositionSession.Result(false, List.of(next))));
    });
  }

  @Test
  public void theNextWordsAreOfferedOnlyWhereTheyFit() {
    for (boolean secret : new boolean[] {false, true}) {
      Field field = new Field();
      field.secret = secret;
      List<String> next = new ArrayList<>();
      CompositionSession session = predicting(field, Runnable::run);
      session.setListener(
          value -> {
            next.clear();
            next.addAll(value.others());
          });
      session.open(true);
      CompositionSessionTest.tap(session, "we thank ");
      session.selectionChanged(field.cursor, field.cursor, -1);
      assertEquals("Nothing moved", List.of("you"), next);
      field.cursor = 2;
      session.selectionChanged(2, 2, -1);
      assertEquals("After another word", List.of(), next);
    }
  }

  @Test
  public void typingOnClosesTheOffer() {
    type("teh cat ");
    put(3);
    assertEquals("teh", strip.typed());
    type("n");
    assertNotEquals("teh", strip.typed());
    assertEquals("then cat ", field.text.toString());
  }

  /** Another text in another field. */
  private void again(String keys) {
    session.open(true);
    field.text.setLength(0);
    field.cursor = 0;
    type(keys);
  }

  @Test
  public void theSameWordElsewhereOffersNothing() {
    for (boolean secret : new boolean[] {false, true}) {
      field.secret = secret;
      again("the cat teh ");
      assertEquals("the cat the ", field.text.toString());
      put(2);
      assertEquals("This one was typed so", CompositionSession.Suggestions.NONE, strip);
      put(10);
      assertEquals("teh", strip.typed());
      session.pick("teh");
      assertEquals("the cat teh ", field.text.toString());

      again("teh cat the ");
      put(10);
      assertEquals(CompositionSession.Suggestions.NONE, strip);
      put(2);
      assertEquals("teh", strip.typed());
    }
  }

  @Test
  public void theSameWordFarAwayOffersNothingEither() {
    String much = "cat dog bird fish ".repeat(14);
    type("the ");
    field.text.append(much);
    put(field.text.length());
    type("teh ");
    put(2);
    assertEquals(CompositionSession.Suggestions.NONE, strip);
    put(field.text.length() - 2);
    assertEquals("teh", strip.typed());
  }

  @Test
  public void movedWordsAreToldApartByTheWordBefore() {
    String much = "sat on a very big red chair in one of my old rooms with that ";
    for (String between : List.of("cat ", much)) {
      again("the " + between + "teh dog ");
      String text = field.text.toString();
      assertEquals("the " + between + "the dog ", text);
      field.text.insert(0, "so ");
      put(5);
      assertEquals(CompositionSession.Suggestions.NONE, strip);
      put(field.text.lastIndexOf("the ") + 1);
      assertEquals("teh", strip.typed());
    }
    // The word before it is gone, so either could be the one.
    again("see the cat and teh dog ");
    field.text.delete(0, 4);
    int and = field.text.indexOf("and ");
    field.text.delete(and, and + 4);
    assertEquals("the cat the dog ", field.text.toString());
    for (int place : new int[] {1, 9}) {
      put(place);
      assertEquals(CompositionSession.Suggestions.NONE, strip);
    }
  }

  @Test
  public void anAppThatNoLongerAnswersIsNoHarm() {
    for (String answer : List.of("", "so")) {
      type("teh cat ");
      field.text.insert(0, "so ");
      // Slow apps may answer the first question about their text and not the next one.
      field.enough = 60;
      field.beyond = answer;
      put(5);
      assertEquals(CompositionSession.Suggestions.NONE, strip);
      field.enough = Integer.MAX_VALUE;
      put(5);
      assertEquals("teh", strip.typed());
      again("");
    }
  }

  /** A session whose predictions wait for the test. */
  private static final class Waiting {
    final Field field = new Field();
    final List<Runnable> answers = new ArrayList<>();
    CompositionSession.Suggestions strip = CompositionSession.Suggestions.NONE;
    final CompositionSession session = predicting(field, answers::add);

    Waiting(boolean secret) {
      field.secret = secret;
      session.setListener(value -> strip = value);
      session.open(true);
    }

    void answer() {
      answers.forEach(Runnable::run);
      answers.clear();
    }
  }

  @Test
  public void anAnswerForAnotherPlaceComesToNothing() {
    for (boolean secret : new boolean[] {false, true}) {
      Waiting user = new Waiting(secret);
      CompositionSessionTest.tap(user.session, "thank ");
      if (!user.session.delete()) user.field.deleteBefore(1);
      user.answer();
      assertEquals("The space is gone", List.of(), user.strip.others());
      assertFalse(user.session.pickPrediction("you"));
      user.session.selectionChanged(5, 5, -1);
      assertEquals("thank", user.field.text.toString());

      user = new Waiting(secret);
      CompositionSessionTest.tap(user.session, "we thank ");
      user.field.cursor = 2;
      user.answer();
      assertEquals("The cursor is elsewhere", List.of(), user.strip.others());

      user = new Waiting(secret);
      CompositionSessionTest.tap(user.session, "we thank ");
      user.answer();
      assertEquals(List.of("you"), user.strip.others());
      // The cursor moves, and the word is chosen before anybody has told the keyboard.
      user.field.cursor = 2;
      assertFalse(user.session.pickPrediction("you"));
      assertEquals("we thank ", user.field.text.toString());
      assertEquals(List.of(), user.strip.others());
    }
  }

  @Test
  public void aLateReportOfTheCursorTakesNoPredictionAway() {
    Waiting user = new Waiting(false);
    CompositionSessionTest.tap(user.session, "thank ");
    // Slow apps tell where the k was written once the space is there already.
    user.session.selectionChanged(5, 5, 5);
    user.answer();
    assertEquals(List.of("you"), user.strip.others());
    assertEquals("The key areas expect it too", List.of("you"), user.session.expected());
    user.session.selectionChanged(5, 5, 5);
    user.session.selectionChanged(6, 6, -1);
    assertEquals(List.of("you"), user.strip.others());
    assertTrue(user.session.pickPrediction("you"));
    assertEquals("thank you ", user.field.text.toString());
  }

  @Test
  public void aReportWhileAWordIsWrittenChangesNothing() {
    field.prompt = session;
    type("teh ");
    assertEquals("the ", field.text.toString());
    assertEquals(List.of("the"), field.lined);
    assertEquals("the ", session.before());
    type("cat ");
    put(2);
    assertEquals("teh", strip.typed());

    again("see their");
    assertTrue(session.pick("there"));
    assertEquals("see there ", field.text.toString());
    assertEquals("What comes next still follows both words", "see there ", session.before());
  }

  @Test
  public void lateFixesHaveTheSameLines() {
    engine.late = true;
    type("teh ");
    assertEquals("teh ", field.text.toString());
    answer();
    assertEquals("the ", field.text.toString());
    assertEquals(List.of("the"), field.lined);

    engine.late = false;
    again("their ");
    engine.late = true;
    type("is ");
    answer();
    assertEquals("there is ", field.text.toString());
    assertEquals(List.of("there"), field.lined);

    again("dont ");
    answer();
    assertEquals("don't ", field.text.toString());
    assertEquals("An apostrophe needs none", List.of(), field.lined);
  }

  private void answer() {
    engine.waiting.forEach(Runnable::run);
    engine.waiting.clear();
  }

  /** "teh" was the third word. Text that comes before it since brings the first "the" to where that one stood. */
  @Test
  public void theSameWordInThePlaceOfTheChangedOneOffersNothing() {
    type("the cat teh ");
    assertEquals("the cat the ", field.text.toString());
    field.text.insert(0, "so then ");
    put(10);
    assertEquals("It ends where the changed one did", CompositionSession.Suggestions.NONE, strip);
    assertFalse(session.pick("teh"));
    assertEquals("so then the cat the ", field.text.toString());
  }

  @Test
  public void theChangedWordIsStillKnownAfterTheWordBeforeItHasChanged() {
    type("one cat teh ");
    field.text.replace(4, 7, "dog");
    put(10);
    assertEquals("There is no other one", "teh", strip.typed());
    session.pick("teh");
    assertEquals("one dog teh ", field.text.toString());
  }

  /** Taking the last change back says nothing about those before it. */
  @Test
  public void theWordsBeforeStayKnownWhenTheLastOneIsTakenBack() {
    for (boolean secret : new boolean[] {false, true}) {
      field.secret = secret;
      again("teh cat falculty ");
      assertEquals("the cat faculty ", field.text.toString());
      assertTrue(session.delete());
      assertEquals("the cat falculty", field.text.toString());
      put(12);
      assertEquals("It is as it was typed", CompositionSession.Suggestions.NONE, strip);
      put(2);
      assertEquals("teh", strip.typed());

      // Here the last change was that of two words.
      again("teh cat their is ");
      assertEquals("the cat there is ", field.text.toString());
      assertTrue(session.delete());
      assertEquals("the cat their is", field.text.toString());
      put(2);
      assertEquals("teh", strip.typed());
    }
  }

  /** Where the app does not tell the place of the cursor, the same word may stand before it there as well. */
  @Test
  public void anotherWordThatLooksTheSameIsLeftAlone() {
    for (boolean secret : new boolean[] {false, true}) {
      field.secret = secret;
      again("the cat teh ");
      assertEquals("the cat the ", field.text.toString());
      put(4);
      assertFalse("The app deletes here", session.delete());
      assertEquals("the cat the ", field.text.toString());

      again("");
      field.text.append("teh cat ");
      put(field.text.length());
      engine.late = true;
      type("teh ");
      put(4);
      answer();
      engine.late = false;
      assertEquals("The answer is about the other one", "teh cat teh ", field.text.toString());
    }
  }

  @Test
  public void aLateFixStillComesWhereTheCursorIsNotTold() {
    field.secret = true;
    engine.late = true;
    type("teh ");
    session.selectionChanged(field.cursor, field.cursor, -1);
    answer();
    assertEquals("the ", field.text.toString());
    session.selectionChanged(field.cursor, field.cursor, -1);
    assertTrue(session.delete());
    assertEquals("teh", field.text.toString());
  }

  /** A late correction sees the dot before the typed word, so file extensions are left alone. */
  @Test
  public void aLateFixLeavesAttachedWordsAlone() {
    Field localField = new Field();
    @SuppressWarnings("unchecked")
    java.util.function.Consumer<CompositionSession.Result>[] pending = new java.util.function.Consumer[1];
    CompositionSession.Engine delayed = (word, previous, x, y, callback) -> {
      if ("py".equals(word)) pending[0] = callback;
    };
    CompositionSession localSession = new CompositionSession(localField, delayed);
    localSession.open(true);
    CompositionSessionTest.tap(localSession, "py ");
    assertNotNull(pending[0]);
    pending[0].accept(new CompositionSession.Result(false, List.of(), "by", null));
    assertEquals("Standalone py gets the late fix", "by ", localField.text.toString());

    pending[0] = null;
    localSession.open(true);
    localField.text.setLength(0);
    localField.cursor = 0;
    CompositionSessionTest.tap(localSession, "example.");
    CompositionSessionTest.tap(localSession, "py ");
    assertNotNull(pending[0]);
    pending[0].accept(new CompositionSession.Result(false, List.of(), "by", null));
    assertEquals("example.py ", localField.text.toString());
  }

  /** Undoing a fix typed earlier in the document keeps fixes recorded after it. */
  @Test
  public void undoingAnEarlierFixKeepsLaterFixes() {
    type("cat falculty ");
    assertEquals("cat faculty ", field.text.toString());
    put(0);
    type("teh ");
    assertEquals("the cat faculty ", field.text.toString());
    assertTrue(session.delete());
    assertEquals("tehcat faculty ", field.text.toString());
    put(9);
    assertEquals("falculty", strip.typed());
  }
}
