// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.CompositionSessionTest;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.typing.CorrectionManager;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.vietnamese.VietnameseSuggestions;

/** The emoji on the right of the strip, from the first letter to the tap on it. */
public final class EmojiSuggestionsTest {
  /** A keyboard as the app puts it together, which answers at once. */
  private static final class Keyboard implements CompositionSession.Engine {
    final CompositionSessionTest.Editor field = new CompositionSessionTest.Editor();
    final CompositionSessionTest.Fixing vietnamese = new CompositionSessionTest.Fixing();
    final CompositionSessionTest.EnglishEngine english = new CompositionSessionTest.EnglishEngine();
    final CompositionSession session = new CompositionSession(field, this);
    final EmojiWords words;
    CompositionSession.Suggestions strip = CompositionSession.Suggestions.NONE;
    /** Whether the suggestions are still on their way. */
    boolean busy;

    Keyboard(String language) {
      try {
        words = EmojiWords.load(TypingData.open("emoji/words.tsv")).get(language);
      } catch (IOException missing) {
        throw new AssertionError(missing);
      }
      vietnamese.session = english.session = session;
      session.setListener(shown -> strip = shown);
      session.setTelex(language.equals("vi"));
      session.setApostrophes(language.equals("en"));
      session.reset(true);
    }

    @Override
    public void request(
        String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> answer) {
      if (busy) return;
      if (!word.isEmpty()) english.request(word, previous, x, y, answer);
      else if (session.isTelex())
        answer.accept(VietnameseSuggestions.predict(TypingData.FOLLOWING, session.before()));
      else
        answer.accept(
            CorrectionManager.english(
                TypingData.ENGLISH_FIXER, "", session.before(), x, y, TypingData.TARGETS, english.memory));
    }

    @Override
    public void request(
        String word, String keys, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> answer) {
      if (!busy) vietnamese.request(word, keys, previous, x, y, answer);
    }

    @Override
    public EmojiWords.Found emoji(String before, String word) {
      return words.find(before, word, "");
    }

    Keyboard type(String keys) {
      CompositionSessionTest.tap(session, keys);
      return this;
    }
  }

  private static Keyboard vietnamese(String keys) {
    return new Keyboard("vi").type(keys);
  }

  private static Keyboard english(String keys) {
    return new Keyboard("en").type(keys);
  }

  @Test
  public void typingAWordOffersItsEmoji() {
    Keyboard k = vietnamese("ti");
    assertNull(k.strip.emoji());
    k.type("m");
    assertEquals("❤️", k.strip.emoji());
    assertEquals("tim", k.strip.typed());
    assertFalse("The words are still there", k.strip.others().isEmpty());
    k.type("f"); // tìm
    assertEquals("🔍", k.strip.emoji());
    assertEquals("❤️", english("love").strip.emoji());
    assertNull(english("the").strip.emoji());
  }

  @Test
  public void itDoesNotWaitForTheWords() {
    Keyboard k = new Keyboard("vi");
    k.busy = true;
    assertEquals("❤️", k.type("tim").strip.emoji());
  }

  @Test
  public void theEmojiTakesThePlaceOfTheWord() {
    Keyboard k = vietnamese("anh tim");
    assertEquals("❤️", k.session.pickEmoji());
    assertEquals("anh ❤️ ", k.field.text);
    assertEquals(CompositionSession.Suggestions.NONE, k.strip);
    assertNull("Only once", k.session.pickEmoji());
    k.type("nhes ");
    assertEquals("anh ❤️ nhé ", k.field.text);
  }

  @Test
  public void aNameOfMoreThanOneWordGoesAsAWhole() {
    Keyboard k = vietnamese("mai uoongs traf suwxa");
    assertEquals("mai uống trà sữa", k.field.text);
    assertEquals("🧋", k.session.pickEmoji());
    assertEquals("mai uống 🧋 ", k.field.text);
    k.type("ddi ");
    assertEquals("mai uống 🧋 đi ", k.field.text);
    assertEquals("I want 🍦 ", picked(english("I want ice cream")));
  }

  @Test
  public void whatIsSaidStaysBeforeTheEmoji() {
    assertEquals("mệt quá 😫 ", picked(vietnamese("meetj quas")));
    assertEquals("chúc mừng sinh nhật 🎂 ", picked(vietnamese("chucs mungwf sinh nhaatj")));
    assertEquals("good morning ☀️ ", picked(english("good morning")));
  }

  private static String picked(Keyboard keyboard) {
    assertNotNull(keyboard.session.pickEmoji());
    return keyboard.field.text;
  }

  @Test
  public void afterASpaceTheEmojiIsAdded() {
    Keyboard k = vietnamese("tim ");
    assertEquals("❤️", k.strip.emoji());
    assertEquals("", k.strip.typed());
    assertEquals("tim ❤️ ", picked(k));
    assertNull("The emoji is no word", k.strip.emoji());
    k = vietnamese("sinh nhaatj ");
    assertEquals("sinh nhật 🎂 ", picked(k));
    k = vietnamese("tim, ");
    assertNull("Something else has begun", k.strip.emoji());
    assertNull(k.session.pickEmoji());
    assertEquals("tim, ", k.field.text);
  }

  @Test
  public void aWordFromTheStripHasItsEmojiToo() {
    Keyboard k = english("lov");
    assertTrue(k.session.pick("love"));
    assertEquals("❤️", k.strip.emoji());
    assertEquals("love ❤️ ", picked(k));
  }

  @Test
  public void theWordThatIsMeantCounts() {
    Keyboard k = english("piza");
    assertEquals("pizza", k.strip.correction());
    assertEquals("🍕", k.strip.emoji());
    assertEquals("🍕 ", picked(k));
    // Telex makes "heảt" of the keys, and the strip offers what was typed.
    k = vietnamese("heart");
    assertEquals("❤️", k.strip.emoji());
    assertEquals("❤️ ", picked(k));
  }

  /** With "Add marks", "cua" becomes "của", which is no crab. */
  @Test
  public void aWordThatBecomesAnotherOneIsOnlyThat() {
    Keyboard k = new Keyboard("vi");
    k.session.setAutoTone(true);
    k.type("cua");
    assertEquals("của", k.strip.correction());
    assertNull(k.strip.emoji());
    k.type(" ");
    assertNull(k.strip.emoji());
    k = english("maybe ill");
    assertEquals("I'll", k.strip.correction());
    assertNull(k.strip.emoji());
    // Nothing changes without auto-correct, so the word is what was typed.
    k = new Keyboard("en");
    k.session.setAutocorrect(false);
    assertEquals("🤒", k.type("maybe ill").strip.emoji());
  }

  @Test
  public void aSwipedWordHasItsEmoji() {
    Keyboard k = vietnamese("anh ");
    k.session.swipe(List.of(new SwipeWords.Word("tim", true, 0), new SwipeWords.Word("tìm", true, -1)), false, false, null);
    assertEquals("❤️", k.strip.emoji());
    assertEquals("anh ❤️ ", picked(k));
    k.session.swipe(List.of(new SwipeWords.Word("con", true, 0)), false, false, null);
    k.session.swipe(List.of(new SwipeWords.Word("chó", true, 0)), false, false, null);
    assertEquals("anh ❤️ con chó", k.field.text);
    assertEquals("anh ❤️ 🐶 ", picked(k));
  }

  @Test
  public void backspaceAndTheCursorTakeTheOfferBack() {
    Keyboard k = vietnamese("anh tim");
    k.session.delete();
    assertNull(k.strip.emoji());
    k.type("m");
    assertEquals("❤️", k.strip.emoji());
    k.session.selectionChanged(1, 1, -1);
    assertNull(k.strip.emoji());
    assertNull(k.session.pickEmoji());
    k = vietnamese("tim ");
    k.field.text = "tim"; // The app has taken the space away.
    assertNull(k.session.pickEmoji());
    assertEquals("tim", k.field.text);
  }

  @Test
  public void partsOfAddressesAndNamesOfferNothing() {
    assertNull(vietnamese("@tim").strip.emoji());
    assertNull(english("www.love").strip.emoji());
  }

  /** Whoever chooses an emoji has not typed a word for the keyboard to learn. */
  @Test
  public void theWordThatGoesIsNotLearned() {
    Keyboard k = new Keyboard("en");
    StringBuilder learned = new StringBuilder();
    k.session.setLearner(
        new CompositionSession.Learner() {
          public boolean knows(String word) {
            return false;
          }

          public void typed(String word, boolean inDictionary) {
            learned.append(word).append(' ');
          }

          public void kept(String word) {}

          public void chosen(String word) {}

          public void mistaken(String word) {}

          public void taps(String keys, int[] x, int[] y) {}
        });
    k.type("big heart");
    k.session.pickEmoji();
    k.type("yes heart ");
    k.session.pickEmoji();
    k.session.finish();
    assertEquals("big yes heart ", learned.toString());
  }

  /** The emoji would take the place of what is selected. */
  @Test
  public void aSelectionIsNotReplacedByAnEmoji() {
    for (String keys : new String[] {"anh tim ", "anh tim", "meetj quas"}) {
      for (boolean told : new boolean[] {true, false}) {
        Keyboard k = vietnamese(keys);
        assertNotNull(k.strip.emoji());
        String text = k.field.text;
        k.field.selected = true;
        if (told) k.session.selectionChanged(0, text.length(), -1);
        assertNull(keys, k.session.pickEmoji());
        assertEquals(text, k.field.text);
      }
    }
  }
}
