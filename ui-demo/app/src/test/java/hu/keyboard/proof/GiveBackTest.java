// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;

/** Words that the keyboard changed are underlined, and touching one offers what was typed. */
public final class GiveBackTest {
  /** A text with a cursor that can stand anywhere. */
  private static final class Field implements CompositionSession.Editor {
    final StringBuilder text = new StringBuilder();
    int cursor, composed = -1;
    /** Some editors do not tell where the cursor stands. */
    boolean secret;
    /** The underlined parts of the last text that was written. */
    List<String> lined = List.of();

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

    public void finish() {
      composed = -1;
      lined = List.of();
    }

    public String before(int length) {
      return text.substring(Math.max(0, cursor - length), cursor);
    }

    public String after(int length) {
      return text.substring(cursor, Math.min(text.length(), cursor + length));
    }

    public int cursor() {
      return secret ? -1 : cursor;
    }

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

  @Test
  public void theNextWordsAreOfferedOnlyWhereTheyFit() {
    for (boolean secret : new boolean[] {false, true}) {
      Field field = new Field();
      field.secret = secret;
      List<String> next = new ArrayList<>();
      CompositionSession session =
          new CompositionSession(
              field,
              (word, previous, x, y, callback) -> {
                if (word.isEmpty())
                  callback.accept(
                      new CompositionSession.Result(
                          false, List.of(new CompositionSession.Candidate("you", 0.5f, true))));
              });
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
}
