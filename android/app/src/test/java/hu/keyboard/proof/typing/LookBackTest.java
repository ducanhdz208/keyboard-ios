// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.swipe.SwipeWords;

/** A finished word that only the next one explains. All taps hit the middle of their keys. */
public final class LookBackTest {
  private static final class Learner implements CompositionSession.Learner {
    final WordMemory memory;
    final List<Tally.Event> events = new ArrayList<>();

    Learner(WordMemory memory) {
      this.memory = memory;
    }

    public boolean knows(String word) {
      return memory.knows(word);
    }

    public void typed(String word, boolean inDictionary) {
      memory.typed(word, inDictionary);
    }

    public void kept(String word) {
      memory.keep(word);
    }

    public void chosen(String word) {
      memory.choose(word);
    }

    public void mistaken(String word) {
      memory.forget(word);
    }

    public void taps(String keys, int[] x, int[] y) {}

    public void count(Tally.Event event) {
      events.add(event);
    }
  }

  private static Typist typist(boolean vietnamese) {
    return new Typist(vietnamese, 1);
  }

  private static void types(boolean vietnamese, String keys, String text) {
    Typist typist = typist(vietnamese).tap(keys);
    assertEquals(text, typist.editor.text);
  }

  @Test
  public void englishWordsThatSoundTheSame() {
    types(false, "their is ", "there is ");
    types(false, "you are better then me ", "you are better than me ");
    types(false, "this is to expensive ", "this is too expensive ");
    types(false, "do you no why ", "do you know why ");
    types(false, "their house is their own ", "their house is their own ");
    types(false, "please power off your phone ", "please power off your phone ");
    types(false, "it's better than yours ", "it's better than yours ");
    types(false, "to confirm you're an adult ", "to confirm you're an adult ");
  }

  @Test
  public void vietnameseSyllablesThatSoundTheSame() {
    types(true, "trieeuf nay ddi hocj ", "chiều nay đi học ");
    types(true, "tuaanf saau kieemr tra ", "tuần sau kiểm tra ");
    types(true, "chieeuf nay ddi hocj ", "chiều nay đi học ");
  }

  @Test
  public void namesInSmallLettersStay() {
    types(true, "nhawns cho an baor lan ddi ", "nhắn cho an bảo lan đi ");
    types(true, "phan tuaans ", "phan tuấn ");
    Typist typist = typist(false).tap("Tell Their is ");
    assertEquals("A capital inside a sentence makes a name", "Tell Their is ", typist.editor.text);
  }

  @Test
  public void theCapitalOfASentenceStays() {
    types(false, "Their is ", "There is ");
    types(false, "ok. Their is ", "ok. There is ");
  }

  @Test
  public void aStraySpaceJoinsItsWord() {
    types(false, "wh at do you want ", "what do you want ");
    types(true, "anh kho ng bieets ", "anh không biết ");
    types(true, "hoom nay 30 ddooj c ", "hôm nay 30 độ c ");
    types(false, "any one can do it ", "any one can do it ");
  }

  @Test
  public void aSpaceHitInsteadOfALetterJoinsItsWord() {
    // "nothing", where the thumb that aimed at the N came down on the space bar.
    Typist typist = typist(false).tap("there is nothi");
    typist.think();
    typist.session.type(" ", Math.round(TypingData.X[TypingData.LETTERS.indexOf('n')]), 600);
    typist.think();
    assertEquals("there is nothing ", typist.tap("g ").editor.text);
  }

  @Test
  public void backspaceTakesTheChangeBackForGood() {
    Typist typist = typist(false);
    Learner learner = new Learner(typist.memory);
    typist.session.setLearner(learner);
    typist.tap("their is ");
    assertEquals("there is ", typist.editor.text);
    assertEquals(1, learner.events.stream().filter(e -> e == Tally.Event.CORRECTED).count());
    assertTrue(typist.session.delete());
    assertEquals("their is", typist.editor.text);
    assertEquals(1, learner.events.stream().filter(e -> e == Tally.Event.UNDONE).count());
    typist.tap(" a ");
    assertEquals("their is a ", typist.editor.text);
    typist.tap("and their is ");
    assertEquals("It is not changed again", "their is a and their is ", typist.editor.text);
  }

  @Test
  public void backspaceTakesBothChangesBack() {
    Typist typist = typist(false).tap("their isnt ");
    assertEquals("there isn't ", typist.editor.text);
    typist.session.delete();
    assertEquals("their isnt", typist.editor.text);
  }

  @Test
  public void aJoinedWordComesApartAgain() {
    Typist typist = typist(false).tap("wh at ");
    assertEquals("what ", typist.editor.text);
    typist.session.delete();
    assertEquals("wh at", typist.editor.text);
  }

  @Test
  public void anyEndOfTheNextWordWillDo() {
    Typist typist = typist(false).tap("their is");
    typist.think();
    typist.session.type(".", 0, 0);
    assertEquals("there is.", typist.editor.text);
    typist = typist(false).tap("their is");
    typist.think();
    typist.session.enter();
    assertEquals("there is", typist.editor.text);
  }

  @Test
  public void onlyAWordThatStillStandsThereChanges() {
    Typist typist = typist(false).tap("their ");
    typist.session.selectionChanged(0, 0, -1); // The cursor went elsewhere, where the same word happens to stand.
    typist.tap("is ");
    assertEquals("their is ", typist.editor.text);

    typist = typist(false).tap("their is");
    typist.think();
    typist.editor.text = "Their is";
    typist.editor.start = 6;
    typist.session.type(" ", 630, 630);
    assertEquals("The app changed the word", "Their is ", typist.editor.text);

    types(false, "their, is ", "their, is ");
    types(false, "their  is ", "their  is ");
  }

  @Test
  public void whatTheUserChoseOrCorrectedStays() {
    Typist typist = typist(false).tap("their");
    typist.think();
    assertTrue(typist.session.pick("their"));
    assertEquals("their is ", typist.tap("is ").editor.text);

    typist = typist(false).tap("theie");
    typist.session.delete();
    assertEquals("their is ", typist.tap("r is ").editor.text);
  }

  @Test
  public void nothingChangesWithoutAutoCorrect() {
    Typist typist = typist(false);
    typist.session.setAutocorrect(false);
    assertEquals("their is wh at ", typist.tap("their is wh at ").editor.text);
  }

  @Test
  public void aLateAnswerStillChangesTheWordBefore() {
    Typist typist = typist(false).tap("their is");
    typist.session.type(" ", 630, 630); // Faster than the answer.
    assertEquals("their is ", typist.editor.text);
  }

  private static List<SwipeWords.Word> guesses(Object... words) {
    List<SwipeWords.Word> result = new ArrayList<>();
    for (int i = 0; i < words.length; i += 2)
      result.add(new SwipeWords.Word((String) words[i], true, (Double) words[i + 1]));
    return result;
  }

  private static void swipe(Typist typist, LookBack look, List<SwipeWords.Word> words) {
    typist.session.beforeSwipe();
    CompositionSession.Finished last = typist.session.beforeSwipeWord();
    CompositionSession.Back back =
        last == null ? null : look.look(last, words.get(0).text(), null, TypingData.TARGETS);
    typist.session.swipe(words, false, false, back);
  }

  @Test
  public void swipedWordsAreLookedAtAgainToo() {
    List<SwipeWords.Word> their = guesses("their", -10.0, "there", -10.4), is = guesses("is", -6.0);
    LookBack english = TypingData.ENGLISH_FIXER.again;
    Typist typist = typist(false);
    swipe(typist, english, their);
    assertEquals("their", typist.editor.text);
    assertEquals("Then a tapped word", "there is ", typist.tap("is ").editor.text);

    typist = typist(false);
    swipe(typist, english, their);
    swipe(typist, english, is);
    assertEquals("Then another swipe", "there is", typist.editor.text);
    typist.session.delete();
    assertEquals("Which one Backspace takes back", "there", typist.editor.text);

    typist = typist(false).tap("their ");
    swipe(typist, english, is);
    assertEquals("A tapped word before a swipe", "there is", typist.editor.text);

    typist = typist(false);
    swipe(typist, english, their);
    assertTrue(typist.session.pick("their"));
    swipe(typist, english, is);
    assertEquals("Chosen by hand", "their is", typist.editor.text);
  }

  @Test
  public void englishSentencesOnTheVietnameseKeyboard() {
    types(true, "i think that their is a problem ", "i think that there is a problem ");
  }

  /** N held down gives Ñ, which is a letter of no word here, whatever comes before it. */
  @Test
  public void aWordWithALetterFromALongPressStays() {
    for (String[] word : new String[][] {{"pi", "ñ", "ata"}, {"ni", "ñ", "o"}, {"", "ñ", "a"}, {"caf", "é", ""}}) {
      Typist typist = typist(false).tap("the ").tap(word[0]);
      typist.think();
      typist.session.type(word[1], 600, 400);
      typist.think();
      typist.tap(word[2]).think();
      typist.tap(" is ");
      assertEquals("the " + String.join("", word) + " is ", typist.editor.text);
    }
  }
}
