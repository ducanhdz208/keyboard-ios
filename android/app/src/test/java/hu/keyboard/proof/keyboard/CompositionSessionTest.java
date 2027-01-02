// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.*;

import java.util.*;
import java.util.function.Consumer;
import org.junit.Test;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.typing.CorrectionManager;
import hu.keyboard.proof.typing.Tally;
import hu.keyboard.proof.typing.TextReplacements;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.Typist;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.VietnameseSuggestions;

/** What becomes of a word on its way through the typing core. */
public class CompositionSessionTest {
  /** A text field with the cursor at its end. */
  public static class Editor implements CompositionSession.Editor {
    public String text = "";
    /** Where the open word begins, or -1 without one. */
    public int start = -1;
    /** Whether some text before the cursor is selected, up to where the cursor stood. */
    public boolean selected;

    public boolean hasSelection() {
      return selected;
    }

    private void write(String value, boolean stays) {
      int at = start < 0 ? text.length() : Math.min(start, text.length());
      text = text.substring(0, at) + value;
      start = stays ? -1 : at;
    }

    public boolean compose(String value) {
      write(value, false);
      return true;
    }

    public void commit(String value) {
      write(value, true);
    }

    public void finish() {
      start = -1;
    }

    public String before(int length) {
      return text.substring(Math.max(0, text.length() - length));
    }

    public int cursor() {
      return text.length();
    }

    public boolean deleteBefore(int length) {
      text = text.substring(0, Math.max(0, text.length() - length));
      return true;
    }
  }

  /** An engine that answers when the test tells it to. */
  static class Pending implements CompositionSession.Engine {
    final List<Consumer<CompositionSession.Result>> callbacks = new ArrayList<>();

    public void request(
        String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> callback) {
      callbacks.add(callback);
    }

    /** Answers one of the requests with a word that no list has, but that is most likely this one. */
    void answer(int request, String meant) {
      answer(request, false, candidate(meant, 0.9));
    }

    void answer(int request, boolean known, CompositionSession.Candidate... candidates) {
      callbacks.get(request).accept(new CompositionSession.Result(known, List.of(candidates)));
    }
  }

  static CompositionSession.Candidate candidate(String text, double confidence) {
    return new CompositionSession.Candidate(text, (float) confidence, true);
  }

  @Test
  public void keyAreasKnowAWordThatIsNotComposed() {
    Editor e = new Editor();
    var s = new CompositionSession(e, new Pending());
    s.setKeyAreas(true);
    s.reset(false);
    for (String key : List.of("C", "a", "f", "é")) s.type(key, 0, 0);
    assertEquals("cafe", s.typedKeys());
    assertEquals("Nothing is composed for that", -1, e.start);
    assertFalse(s.delete()); // The app deletes.
    e.text = "Caf";
    assertEquals("caf", s.typedKeys());
    s.type(" ", 0, 0);
    assertNull(s.typedKeys());
    for (String key : List.of("d", "o", "n", "'", "t")) s.type(key, 0, 0);
    assertEquals("dont", s.typedKeys());
    s.type("-", 0, 0);
    s.type("x", 0, 0);
    assertEquals("x", s.typedKeys());
    e.text = "hel";
    s.selectionChanged(3, 3, -1);
    assertNull("The cursor has moved", s.typedKeys());
    s.type("l", 0, 0);
    assertNull("Nobody knows how this word began", s.typedKeys());
    s.setKeyAreas(false); // A password.
    s.type("a", 0, 0);
    assertNull(s.typedKeys());
  }

  @Test
  public void typedKeysFollowTheWordForTheDynamicKeyAreas() {
    Editor e = new Editor();
    var s = new CompositionSession(e, new Pending());
    s.reset(false);
    s.type("a", 0, 0);
    assertNull(s.typedKeys()); // Passwords and other fields that do not compose.
    e = new Editor();
    s = new CompositionSession(e, new Pending());
    s.reset(true);
    assertNull("The cursor may be inside a word", s.typedKeys());
    for (String key : List.of("C", "a", "f", "é")) s.type(key, 0, 0);
    assertEquals("cafe", s.typedKeys());
    s.delete();
    assertEquals("caf", s.typedKeys());
    s.type(" ", 0, 0);
    assertEquals("", s.typedKeys());
    assertEquals("Caf", s.previousWord());
    s.type(",", 0, 0);
    assertEquals("", s.typedKeys());
    assertEquals("", s.previousWord());
    s.type("3", 0, 0);
    assertNull("3g is one word", s.typedKeys());
    s.type(" ", 0, 0);
    s.setTelex(true);
    for (String key : List.of("t", "i", "e", "e")) s.type(key, 0, 0);
    assertTrue(e.text.endsWith("tiê"));
    assertEquals("tiee", s.typedKeys());
    s.type("n", 0, 0);
    s.delete(); // Deleting leaves the composed letters, which stand for the same keys.
    assertEquals("tiee", s.typedKeys());
    s.selectionChanged(0, 0, -1);
    assertNull("The cursor moved", s.typedKeys());
  }

  /** Answers like the app does, at once. */
  public static final class Fixing implements CompositionSession.Engine {
    final WordMemory memory = new WordMemory();
    public CompositionSession session;
    /** Whether the marks are typed as digits, as the app tells the engine then. */
    public boolean vni;

    public void request(
        String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> callback) {
      assertEquals("Only predictions come without keys", "", word);
    }

    @Override
    public void request(
        String word,
        String keys,
        String previous,
        int[] x,
        int[] y,
        Consumer<CompositionSession.Result> callback) {
      if (word.isEmpty()) return;
      assertEquals(keys, keys.length(), x.length);
      String before = session == null ? previous : session.before();
      callback.accept(
          VietnameseSuggestions.again(
              TypingData.vietnamese(), session == null ? null : session.last(), session != null && session.marks(),
              word, keys, before, x, y, TypingData.TARGETS,
              VietnameseSuggestions.suggest(
                  TypingData.vietnamese(), word, keys, session == null ? word : session.raw(), before, x, y,
                  TypingData.TARGETS, memory, true, vni),
              vni));
    }
  }

  /** Notes what the session teaches. */
  private static final class Notes implements CompositionSession.Learner {
    final WordMemory memory;
    final List<String> words = new ArrayList<>(), taps = new ArrayList<>();

    Notes(WordMemory memory) {
      this.memory = memory;
    }

    public boolean knows(String word) {
      return memory.knows(word);
    }

    public void typed(String word, boolean inDictionary) {
      memory.typed(word, inDictionary);
      words.add(inDictionary ? word : word + "?");
    }

    public void kept(String word) {
      memory.keep(word);
      words.add(word + "!");
    }

    public void chosen(String word) {
      memory.choose(word);
      words.add(word + "!!");
    }

    public void mistaken(String word) {
      memory.forget(word);
      words.add("-" + word);
    }

    public void taps(String keys, int[] x, int[] y) {
      assertEquals(keys.length(), x.length);
      taps.add(keys);
    }
  }

  public static void tap(CompositionSession s, String keys) {
    for (char key : keys.toCharArray()) {
      int i = TypingData.LETTERS.indexOf(Character.toLowerCase(key));
      if (i < 0) s.type(String.valueOf(key), 600, 630);
      else s.type(String.valueOf(key), Math.round(TypingData.X[i]), Math.round(TypingData.Y[i]));
    }
  }

  @Test
  public void vietnameseTyposAreFixedAndUndone() {
    Editor e = new Editor();
    Fixing engine = new Fixing();
    var s = new CompositionSession(e, engine);
    s.setTelex(true);
    s.reset(true);
    tap(s, "Tooi khpng bieets ");
    assertEquals("Tôi không biết ", e.text);
    tap(s, "khoomg ");
    assertEquals("Tôi không biết không ", e.text);
    assertTrue("Backspace takes the fix back", s.delete());
    assertEquals("Tôi không biết khômg", e.text);
    s.setAutocorrect(false);
    tap(s, " khpng ");
    assertTrue(e.text.endsWith(" khpng "));
  }

  /** Types on the Vietnamese keyboard right after a text, without a space. */
  private static String typedAfter(String there, String keys) {
    Editor e = new Editor();
    e.text = there;
    Fixing engine = new Fixing();
    var s = engine.session = new CompositionSession(e, engine);
    s.setTelex(true);
    s.reset(true);
    tap(s, keys);
    return e.text;
  }

  /** Telex goes on with a word before the cursor, but the end of an emoji or of another script's word is none. */
  @Test
  public void aWordMayStartRightAfterAnEmojiOrAnotherScript() {
    for (String there :
        List.of(
            "❤️", "Hi ❤️", "☺️", "✌️", "1️⃣", "👍🏽", "🤷‍♀️", "🇻🇳", "สวัสดี", "مَرحَبًا", "नमस्ते", "שָׁלוֹם", "日本", "привет"))
      assertEquals(there + "không đi ", typedAfter(there, "khoong ddi "));
    assertEquals("A mark that no Vietnamese letter has", "x\u0302khoong ", typedAfter("x\u0302", "khoong "));
    for (var form : java.text.Normalizer.Form.values())
      assertEquals("tiếng ", typedAfter(java.text.Normalizer.normalize("tiến", form), "g "));
  }

  /** One of each kind of character that ends an emoji. */
  @Test
  public void everyKindOfEmojiMayStandBeforeAWord() throws Exception {
    String file =
        new String(TypingData.open("emoji/catalog.json").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    var entries = java.util.regex.Pattern.compile("\\{\"emoji\":\"([^\"]+)\"").matcher(file);
    Map<String, String> ends = new TreeMap<>();
    while (entries.find()) {
      String emoji = entries.group(1);
      int last = emoji.codePointBefore(emoji.length());
      ends.putIfAbsent(Character.getType(last) + " " + Character.UnicodeBlock.of(last), emoji);
    }
    assertTrue(ends.toString(), ends.size() > 5);
    for (String emoji : ends.values()) assertEquals(emoji + "k", typedAfter(emoji, "k"));
  }

  @Test
  public void englishWordsComeBackWithTheirCapitals() {
    Editor e = new Editor();
    var s = new CompositionSession(e, new Fixing());
    List<CompositionSession.Suggestions> strip = new ArrayList<>();
    s.setListener(strip::add);
    s.setTelex(true);
    s.reset(true);
    tap(s, "Test");
    assertEquals("Tét", e.text);
    var shown = strip.get(strip.size() - 1);
    assertEquals("The left keeps the composed word", "Tét", shown.typed());
    assertEquals("Test", shown.correction());
    tap(s, " wifi ");
    assertEquals("Test wifi ", e.text);
  }

  @Test
  public void finishedWordsTeachOnceTheUserTypesOn() {
    Editor e = new Editor();
    Fixing engine = new Fixing();
    Notes notes = new Notes(engine.memory);
    var s = new CompositionSession(e, engine);
    s.setTelex(true);
    s.setLearner(notes);
    s.reset(true);
    tap(s, "tooi ");
    assertTrue("Not before the next word", notes.words.isEmpty());
    tap(s, "khpng ");
    assertEquals(List.of("tôi"), notes.words);
    assertEquals(List.of("tooi"), notes.taps);
    assertTrue(s.delete());
    assertEquals("The user may still delete it", List.of("tôi"), notes.words);
    tap(s, " ");
    assertEquals("Undoing keeps the typed word", List.of("tôi", "khpng!"), notes.words);
    assertTrue(engine.memory.knows("khpng"));
    tap(s, "khpng ");
    assertTrue("It is never fixed again", e.text.endsWith(" khpng "));
    tap(s, "vinuni ");
    s.finish();
    assertEquals("vinuni?", notes.words.get(notes.words.size() - 1));
    s.setLearner(null);
    s.reset(true);
    int before = notes.words.size();
    tap(s, "ddi hocj ");
    s.finish();
    assertEquals("Private fields teach nothing", before, notes.words.size());
  }

  @Test
  public void theTapOfAFixedLetterTeachesTheKeyThatWasMeant() {
    Editor e = new Editor();
    Fixing engine = new Fixing();
    Notes notes = new Notes(engine.memory);
    var s = new CompositionSession(e, engine);
    s.setTelex(true);
    s.setLearner(notes);
    s.reset(true);
    tap(s, "khoomg ddi ");
    assertEquals("không đi ", e.text);
    assertEquals(List.of("khoong"), notes.taps);
  }

  @Test
  public void deletingKeepsTheTapsOfWhatIsLeft() {
    Editor e = new Editor();
    int[][] last = {null};
    var s =
        new CompositionSession(
            e,
            new CompositionSession.Engine() {
              public void request(
                  String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> c) {}

              @Override
              public void request(
                  String word, String keys, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> c) {
                last[0] = x;
              }
            });
    s.setTelex(true);
    s.reset(true);
    int x = 1;
    for (String key : List.of("t", "i", "e", "e", "n", "g", "s")) s.type(key, x++, 0);
    s.delete();
    assertEquals("tiến", e.text);
    assertEquals("tieesn", s.typedKeys());
    assertArrayEquals(new int[] {1, 2, 3, 4, CompositionSession.NO_TAP, 5}, last[0]);
    s.type("g", 9, 0);
    assertEquals("tiếng", e.text);
    assertArrayEquals(new int[] {1, 2, 3, 4, CompositionSession.NO_TAP, 5, 9}, last[0]);
  }

  @Test
  public void aWordWithoutItsMarksGetsThem() {
    assertEquals("café ", corrected("cafe", false, candidate("café", 0.5)));
    assertEquals("Too unlikely", "cafe ", corrected("cafe", false, candidate("café", 0.1)));
  }

  /** What stands there after a word and a space, where the engine has answered this to the word. */
  private static String corrected(String typed, boolean known, CompositionSession.Candidate... answer) {
    Editor field = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    s.reset(true);
    letters(s, typed);
    engine.answer(engine.callbacks.size() - 1, known, answer);
    s.type(" ", 1, 1);
    return field.text;
  }

  private static void letters(CompositionSession s, String word) {
    for (int i = 0; i < word.length(); i++) s.type(word.substring(i, i + 1), 1, 1);
  }

  @Test
  public void aWordThatExistsStays() {
    assertEquals("hello ", corrected("hello", true, candidate("help", 0.9)));
    assertEquals("helo ", corrected("helo", true, candidate("hello", 0.9), candidate("helo", 0)));
  }

  @Test
  public void aWordThatExistsTakesOtherMarksOnlyIfTheyAreMuchLikelier() {
    assertEquals("résumé ", corrected("resume", true, candidate("résumé", 0.6), candidate("resume", 0.4)));
    assertEquals("resume ", corrected("resume", true, candidate("résumé", 0.6), candidate("resume", 0.55)));
    assertEquals("Nobody knows how likely it is itself", "resume ", corrected("resume", true, candidate("résumé", 0.9)));
  }

  @Test
  public void ofTwoWaysToMarkAWordTheLikelierIsTaken() {
    assertEquals("tiếng ", corrected("tieng", false, candidate("tiêng", 0.49), candidate("tiếng", 0.5)));
  }

  @Test
  public void aSlipIsCorrectedOnlyWhereOneWordStandsOut() {
    assertEquals("hello ", corrected("helo", false, candidate("hello", 0.5), candidate("help", 0.3)));
    assertEquals("Either", "helo ", corrected("helo", false, candidate("hello", 0.5), candidate("help", 0.49)));
    assertEquals("No slip leads to a zebra", "hello ", corrected("helo", false, candidate("zebra", 0.9), candidate("hello", 0.5)));
    assertEquals("Everything is near a short word", "te ", corrected("te", false, candidate("to", 0.9)));
  }

  @Test
  public void aSlipIsOneKeyAndNoMore() {
    for (String slip : List.of("helo", "helllo", "hwllo", "ehllo", "HELO"))
      assertTrue(slip, CompositionSession.oneEdit(slip, "hello"));
    for (String other : List.of("hello", "Hello", "hlo", "hwllp", "ehlol", ""))
      assertFalse(other, CompositionSession.oneEdit(other, "hello"));
  }

  @Test
  public void aCorrectionKeepsTheCapitals() {
    assertEquals("Hello ", corrected("Helo", false, candidate("hello", 0.5)));
    assertEquals("HELLO ", corrected("HELO", false, candidate("hello", 0.5)));
  }

  /** Keeps what the strip shows, for the tests that follow. */
  private static final class Strip implements CompositionSession.Listener {
    CompositionSession.Suggestions now;

    public void suggestions(CompositionSession.Suggestions value) {
      now = value;
    }
  }

  @Test
  public void theStripHasThreePlaces() {
    Pending engine = new Pending();
    Strip strip = new Strip();
    var s = new CompositionSession(new Editor(), engine);
    s.setListener(strip);
    s.reset(true);
    letters(s, "helo");
    assertEquals("Before the answer", new CompositionSession.Suggestions("helo", null, List.of()), strip.now);
    CompositionSession.Candidate[] words = {candidate("hello", 0.5), candidate("help", 0.3), candidate("held", 0.2)};
    engine.answer(3, false, words);
    assertEquals(new CompositionSession.Suggestions("helo", "hello", List.of("help")), strip.now);
    letters(s, "s");
    engine.answer(4, true, words);
    assertEquals(new CompositionSession.Suggestions("helos", null, List.of("hello", "help")), strip.now);
  }

  @Test
  public void withoutAutoCorrectionTheBestGuessIsOnlyOffered() {
    Editor field = new Editor();
    Pending engine = new Pending();
    Strip strip = new Strip();
    var s = new CompositionSession(field, engine);
    s.setListener(strip);
    s.setAutocorrect(false);
    s.reset(true);
    letters(s, "helo");
    engine.answer(3, false, candidate("held", 0.2), candidate("hello", 0.5));
    assertEquals(new CompositionSession.Suggestions("helo", null, List.of("hello", "held")), strip.now);
    s.type(" ", 1, 1);
    assertEquals("helo ", field.text);
  }

  @Test
  public void oneCapitalLetterIsNoReasonToShout() {
    Pending engine = new Pending();
    Strip strip = new Strip();
    var s = new CompositionSession(new Editor(), engine);
    s.setListener(strip);
    s.reset(true);
    letters(s, "H");
    engine.answer(0, true, candidate("hello", 0.5));
    assertEquals(List.of("Hello"), strip.now.others());
    letters(s, "E");
    engine.answer(1, true, candidate("hello", 0.5));
    assertEquals(List.of("HELLO"), strip.now.others());
  }

  @Test
  public void nobodyIsAskedInAPrivateField() {
    Editor field = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    s.reset(false);
    letters(s, "secret 1");
    assertEquals("secret 1", field.text);
    assertFalse(s.composing());
    assertTrue(engine.callbacks.isEmpty());
  }

  @Test
  public void aWordStaysWhereTheAnswerIsMissingOrCameTooLate() {
    Editor field = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    s.reset(true);
    letters(s, "helo w");
    engine.answer(3, "hello");
    assertEquals("The next word has begun", "helo w", field.text);
    s.type(" ", 1, 1);
    assertEquals("helo w ", field.text);
  }

  @Test
  public void insideAWordNothingIsCorrected() {
    Editor field = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    field.text = "hel";
    s.reset(true);
    letters(s, "o");
    assertEquals("helo", field.text);
    assertFalse(s.composing());
    assertTrue("It would only see the end of the word", engine.callbacks.isEmpty());
  }

  /** A session in which "helo" has just become "hello". */
  private static CompositionSession afterACorrection(Editor field) {
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    s.reset(true);
    letters(s, "helo");
    engine.answer(3, "hello");
    s.type(" ", 1, 1);
    assertEquals("hello ", field.text);
    return s;
  }

  @Test
  public void backspaceRightAfterACorrectionTakesItBack() {
    Editor field = new Editor();
    var s = afterACorrection(field);
    assertTrue(s.delete());
    assertEquals("helo", field.text);
    s.type(" ", 1, 1);
    assertEquals("For good", "helo ", field.text);
  }

  @Test
  public void onceTheCursorHasMovedThereIsNothingToTakeBack() {
    Editor field = new Editor();
    var s = afterACorrection(field);
    s.selectionChanged(2, 2, -1);
    assertFalse("The app deletes", s.delete());
    assertEquals("hello ", field.text);
  }

  @Test
  public void aLateReportOfTheOpenWordIsNoMoveOfTheCursor() {
    Editor field = new Editor();
    var s = afterACorrection(field);
    s.selectionChanged(4, 4, 4);
    assertTrue(s.delete());
    assertEquals("helo", field.text);
  }

  @Test
  public void aWordChosenByHandStays() {
    Editor field = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    s.reset(true);
    letters(s, "helo");
    engine.answer(3, "hello");
    assertTrue(s.pick("help"));
    assertEquals("help ", field.text);
    assertFalse("Backspace only deletes", s.delete());
    assertFalse("No word is open", s.pick("held"));
  }

  @Test
  public void backspaceInAnOpenWordAsksAboutWhatIsLeft() {
    Editor field = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(field, engine);
    s.reset(true);
    letters(s, "né");
    assertTrue(s.delete());
    assertEquals("n", field.text);
    assertEquals(3, engine.callbacks.size());
    assertTrue(s.delete());
    assertEquals("", field.text);
    assertFalse(s.composing());
    assertEquals("Nothing is left to ask about", 3, engine.callbacks.size());
  }

  /** Answers every request at once: predictions for an empty word, else the given candidates. */
  private static final class Instant implements CompositionSession.Engine {
    final List<String> words = new ArrayList<>(), previous = new ArrayList<>();
    final Map<String, CompositionSession.Result> answers = new HashMap<>();

    public void request(
        String word,
        String before,
        int[] x,
        int[] y,
        Consumer<CompositionSession.Result> callback) {
      words.add(word);
      previous.add(before);
      CompositionSession.Result r = answers.get(word.isEmpty() ? "→" + before : word);
      if (r != null) callback.accept(r);
    }
  }

  private static CompositionSession.Result result(boolean known, String... words) {
    List<CompositionSession.Candidate> list = new ArrayList<>();
    float confidence = 0.9f;
    for (String w : words) list.add(new CompositionSession.Candidate(w, confidence /= 2, true));
    return new CompositionSession.Result(known, list);
  }

  @Test
  public void spaceAfterAWordPredictsTheNextOnes() {
    Editor e = new Editor();
    Instant engine = new Instant();
    engine.answers.put("→thank", result(false, "you", "god", "goodness", "u"));
    engine.answers.put("→you", result(false, "for", "so", "very"));
    var s = new CompositionSession(e, engine);
    List<CompositionSession.Suggestions> shown = new ArrayList<>();
    s.setListener(shown::add);
    s.reset(true);
    for (char ch : "thank ".toCharArray()) s.type(String.valueOf(ch), 1, 1);
    CompositionSession.Suggestions last = shown.get(shown.size() - 1);
    assertEquals("", last.typed());
    assertEquals(List.of("you", "god", "goodness"), last.others());
    assertTrue(s.pickPrediction("you"));
    assertEquals("thank you ", e.text);
    assertEquals(List.of("for", "so", "very"), shown.get(shown.size() - 1).others());
    // Backspace clears the predictions before it deletes anything.
    assertFalse(s.delete());
    assertEquals(CompositionSession.Suggestions.NONE, shown.get(shown.size() - 1));
    assertFalse(s.pickPrediction("for"));
  }

  @Test
  public void noPredictionsWhenTheStripIsOffOrAfterPunctuation() {
    Editor e = new Editor();
    Instant engine = new Instant();
    engine.answers.put("→hi", result(false, "there"));
    var s = new CompositionSession(e, engine);
    s.reset(true);
    for (char ch : "hi. ".toCharArray()) s.type(String.valueOf(ch), 1, 1);
    assertFalse(engine.words.contains(""));
    s.setPredictions(false);
    for (char ch : "hi ".toCharArray()) s.type(String.valueOf(ch), 1, 1);
    assertFalse(engine.words.contains(""));
  }

  private static CompositionSession telex(Editor e, Instant engine, boolean autoTone) {
    var s = new CompositionSession(e, engine);
    s.setTelex(true);
    s.setAutoTone(autoTone);
    s.reset(true);
    return s;
  }

  @Test
  public void vietnameseWithoutMarksIsSuggested() {
    Instant engine = new Instant();
    engine.answers.put("tieng", result(false, "tiếng", "tiêng"));
    Editor keep = new Editor();
    var s = telex(keep, engine, false);
    List<CompositionSession.Suggestions> shown = new ArrayList<>();
    s.setListener(shown::add);
    for (char ch : "tieng".toCharArray()) s.type(String.valueOf(ch), 1, 1);
    CompositionSession.Suggestions last = shown.get(shown.size() - 1);
    assertNull(last.correction());
    assertEquals(List.of("tiếng", "tiêng"), last.others());
    s.type(" ", 1, 1);
    assertEquals("tieng ", keep.text);
  }

  @Test
  public void telexPassesThePreviousSyllable() {
    Instant engine = new Instant();
    Editor e = new Editor();
    e.text = "Tiếng ";
    var s = telex(e, engine, false);
    s.type("v", 1, 1);
    assertEquals("Tiếng", engine.previous.get(engine.previous.size() - 1));
    assertEquals("", CompositionSession.contextWord("Xin chào. "));
    assertEquals("chào", CompositionSession.contextWord("Xin chào "));
  }

  /** Answers like the English keyboard does, at once or later. */
  public static final class EnglishEngine implements CompositionSession.Engine {
    public final WordMemory memory = new WordMemory();
    public final List<Runnable> waiting = new ArrayList<>();
    public CompositionSession session;
    public boolean late;

    public void request(
        String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> callback) {
      if (word.isEmpty()) return;
      String before = session.before();
      CompositionSession.Finished last = session.last();
      Runnable answer =
          () ->
              callback.accept(
                  CorrectionManager.again(
                      TypingData.ENGLISH_FIXER, last, word, x, y, TypingData.TARGETS,
                      CorrectionManager.english(
                          TypingData.ENGLISH_FIXER, word, before, x, y, TypingData.TARGETS, memory)));
      if (late) waiting.add(answer);
      else answer.run();
    }
  }

  private static CompositionSession english(Editor e, EnglishEngine engine) {
    var s = engine.session = new CompositionSession(e, engine);
    s.setApostrophes(true);
    s.reset(true);
    return s;
  }

  /** What the English keyboard makes of these keys, where {@code <} is Backspace and {@code |} Return. */
  public static String english(String keys) {
    Editor e = new Editor();
    var s = english(e, new EnglishEngine());
    for (String part : keys.split("(?=[<|])|(?<=[<|])"))
      if (part.equals("<")) s.delete();
      else if (part.equals("|")) s.enter();
      else tap(s, part);
    return e.text;
  }

  @Test
  public void theEnglishKeyboardNeverWritesVietnamese() {
    // Telex keys stay letters, and words learned on the Vietnamese keyboard stay there.
    WordMemory learned = new WordMemory();
    for (String word : new String[] {"khùm", "hihí", "bủh", "đăngg"}) learned.keep(word);
    for (WordMemory memory : new WordMemory[] {new WordMemory(), learned})
      for (String keys :
          new String[] {"ddi", "did", "tooi", "tieengs", "vieetj", "nam", "aas", "khum", "khumm", "hih", "hihi",
            "buh", "dangg", "ddangg"}) {
        int[] x = new int[keys.length()], y = new int[keys.length()];
        for (int i = 0; i < x.length; i++) {
          float[] tap = TypingData.middle(keys.charAt(i));
          x[i] = Math.round(tap[0]);
          y[i] = Math.round(tap[1]);
        }
        CompositionSession.Result result =
            CorrectionManager.english(TypingData.ENGLISH_FIXER, keys, "", x, y, TypingData.TARGETS, memory);
        String shown = keys + " " + result.fix() + " " + result.candidates();
        assertTrue(shown, shown.chars().allMatch(c -> c < 128));
      }
    // On the Vietnamese keyboard they are still the user's own.
    assertEquals(List.of("hihí"), learned.complete("hih", 1));
  }

  @Test
  public void englishIsFixedAsItIsTyped() {
    assertEquals("I'm at the faculty of science ", english("im at the falculty of scinece "));
    assertEquals("the, the. the", english("teh, teh. teh|"));
    assertEquals("doesn't couldn't it's ", english("dosen't could'nt it's "));
    assertEquals("'the' ", english("'teh' "));
    assertEquals("a lot ", english("alot "));
  }

  @Test
  public void aCorrectionTakenBackStaysAway() {
    assertEquals("falculty", english("falculty <"));
    assertEquals("falculty ", english("falculty < "));
  }

  @Test
  public void aWordDeletedAfterItsUndoTeachesNothing() {
    Editor e = new Editor();
    EnglishEngine engine = new EnglishEngine();
    Notes notes = new Notes(engine.memory);
    var s = english(e, engine);
    s.setLearner(notes);
    tap(s, "rizzler teh ");
    assertTrue(s.delete());
    assertTrue(e.text.endsWith("teh"));
    s.delete();
    tap(s, "x ");
    s.finish();
    assertFalse(String.valueOf(notes.words), notes.words.contains("teh!"));
    tap(s, "teh ");
    assertTrue(s.delete());
    tap(s, "xt ");
    s.finish();
    assertFalse("Only a part of a longer word", notes.words.contains("teh!"));
  }

  @Test
  public void aMisspellingIsNeverLearnedByTyping() {
    Editor e = new Editor();
    EnglishEngine engine = new EnglishEngine();
    Notes notes = new Notes(engine.memory);
    var s = english(e, engine);
    s.setLearner(notes);
    s.setAutocorrect(false);
    for (int i = 0; i < 6; i++) tap(s, "falculty ");
    s.setAutocorrect(true);
    tap(s, "falculty ");
    assertTrue("Typed often: " + e.text, e.text.endsWith(" faculty "));
    for (int i = 0; i < 4; i++) {
      assertTrue(s.delete());
      assertTrue(e.text.endsWith(" falculty"));
      tap(s, " falculty ");
      assertTrue("Taken back: " + e.text, e.text.endsWith(" falculty faculty "));
    }
    tap(s, "falculty");
    s.pick("falculty");
    tap(s, "falculty ");
    assertTrue("Chosen by hand: " + e.text, e.text.endsWith(" falculty falculty "));
    tap(s, "falculty");
    s.pick("faculty");
    tap(s, "falculty ");
    assertTrue("Chosen the other way: " + e.text, e.text.endsWith(" faculty faculty "));
  }

  @Test
  public void aNameTakenBackOnceStays() {
    Editor e = new Editor();
    EnglishEngine engine = new EnglishEngine();
    var s = english(e, engine);
    s.setLearner(new Notes(engine.memory));
    engine.memory.keep("ducanh");
    engine.memory.keep("falculty");
    tap(s, "ducanh falculty ");
    assertTrue("Learned by an older version: " + e.text, e.text.toLowerCase().endsWith("ducanh faculty "));
    assertTrue(engine.memory.knows("ducanh"));
    assertFalse(engine.memory.knows("falculty"));
  }

  @Test
  public void whatIsNoWordStays() {
    for (String text :
        List.of("4th ", "5pm ", "mp3 ", "jhon@gmial.com ", "goggle.com ", "@teh ", "#teh ", "main.py "))
      assertEquals(text, english(text));
  }

  @Test
  public void aLateAnswerStillFixesTheWordJustFinished() {
    Editor e = new Editor();
    EnglishEngine engine = new EnglishEngine();
    var s = engine.session = new CompositionSession(e, engine);
    s.reset(true);
    engine.late = true;
    tap(s, "teh ");
    assertEquals("teh ", e.text);
    engine.waiting.forEach(Runnable::run);
    assertEquals("the ", e.text);
    engine.waiting.clear();
    tap(s, "teh c");
    engine.waiting.forEach(Runnable::run);
    assertEquals("Typed on already", "the teh c", e.text);
  }

  @Test
  public void englishOnTheVietnameseKeyboardStaysEnglish() {
    for (String[] pair :
        new String[][] {
          {"she teaches at the falculty ", "she teaches at the faculty "},
          {"this is the best house of the year ", "this is the best house of the year "},
          {"tooi cos meeting luscs saus giowf ", "tôi có meeting lúc sáu giờ "},
          {"noopj asignment ", "nộp assignment "}
        }) {
      Editor e = new Editor();
      Fixing engine = new Fixing();
      var s = engine.session = new CompositionSession(e, engine);
      s.setTelex(true);
      s.reset(true);
      tap(s, pair[0]);
      assertEquals(pair[1], e.text);
    }
  }

  // ---- Swipes ----

  private static List<SwipeWords.Word> words(String... texts) {
    List<SwipeWords.Word> words = new ArrayList<>();
    for (String text : texts) words.add(new SwipeWords.Word(text, true, -words.size()));
    return words;
  }

  private static CompositionSession session(Editor e, boolean telex) {
    var s = new CompositionSession(e, new Pending());
    s.setTelex(telex);
    s.setApostrophes(!telex);
    s.reset(true);
    return s;
  }

  @Test
  public void swipedWordsBringTheirOwnSpaces() {
    Editor e = new Editor();
    var s = session(e, false);
    s.swipe(words("how"), true, false, null);
    assertEquals("How", e.text);
    s.swipe(words("are"), false, false, null);
    s.swipe(words("you"), false, false, null);
    assertEquals("How are you", e.text);
    s.type("?", 0, 0);
    assertEquals("A mark needs no space", "How are you?", e.text);
    s.swipe(words("fine"), true, false, null);
    assertEquals("How are you? Fine", e.text);
    s.type(" ", 0, 0);
    s.swipe(words("thanks"), false, false, null);
    assertEquals("How are you? Fine thanks", e.text);
  }

  @Test
  public void swipesInARowNeedNoAnswerFromTheEditor() {
    int[] asked = {0};
    Editor e =
        new Editor() {
          @Override
          public String before(int n) {
            asked[0]++;
            return super.before(n);
          }

          @Override
          public int cursor() {
            asked[0]++;
            return super.cursor();
          }
        };
    var s = session(e, true);
    s.swipe(words("chào"), true, false, null);
    int first = asked[0];
    for (String word : List.of("bạn", "nhé")) {
      s.beforeSwipe();
      s.beforeSwipeWord();
      s.swipe(words(word), false, false, null);
    }
    assertEquals("Chào bạn nhé", e.text);
    assertEquals(first, asked[0]);
    s.selectionChanged(12, 12, 12);
    assertTrue(s.composing());
    assertTrue(s.delete());
    assertEquals("Chào bạn", e.text);
  }

  @Test
  public void tappedWordsAndSwipedOnesMix() {
    Editor e = new Editor();
    var s = session(e, false);
    s.type("i", 0, 0);
    assertEquals("i ", s.beforeSwipe());
    assertEquals("Nothing is written before there is a word", "i", e.text);
    s.swipe(words("have"), false, false, null);
    s.type("a", 0, 0);
    assertEquals("i have a", e.text);
    s.swipe(words("cat"), false, false, null);
    s.type("5", 0, 0);
    assertEquals("i have a cat 5", e.text);
  }

  @Test
  public void backspaceTakesASwipedWordAndItsSpaceBack() {
    Editor e = new Editor();
    var s = session(e, false);
    s.swipe(words("good"), false, false, null);
    s.swipe(words("moaning", "morning"), false, false, null);
    assertEquals("good moaning", e.text);
    assertTrue(s.delete());
    assertEquals("good", e.text);
    // The same swipe again means another word.
    s.swipe(words("moaning", "morning"), false, false, null);
    assertEquals("good morning", e.text);
  }

  @Test
  public void aClearSwipeMayRepeatTheWordThatWasTakenBack() {
    Editor e = new Editor();
    var s = session(e, false);
    var clear = List.of(new SwipeWords.Word("yes", true, 0), new SwipeWords.Word("yea", true, -20));
    s.swipe(clear, false, false, null);
    s.delete();
    s.swipe(clear, false, false, null);
    assertEquals("yes", e.text);
  }

  @Test
  public void theStripExchangesASwipedWord() {
    Editor e = new Editor();
    var s = session(e, true);
    List<CompositionSession.Suggestions> shown = new ArrayList<>();
    s.setListener(shown::add);
    s.swipe(words("đm", "dm", "đmm", "dmm"), true, false, null);
    assertEquals("Đm", e.text);
    assertEquals(new CompositionSession.Suggestions("", null, List.of("Dm", "Đmm", "Dmm")), shown.get(shown.size() - 1));
    assertTrue(s.pick("Dm"));
    assertEquals("Dm ", e.text);
  }

  @Test
  public void capitalsFollowShift() {
    Editor e = new Editor();
    var s = session(e, false);
    s.swipe(words("iPhone"), true, false, null);
    s.swipe(words("cool"), false, true, null);
    assertEquals("iPhone COOL", e.text);
  }

  @Test
  public void aToneKeyAfterASwipeChangesTheTone() {
    Editor e = new Editor();
    var s = session(e, true);
    s.swipe(words("chao"), false, false, null);
    s.type("f", 0, 0);
    assertEquals("chào", e.text);
    s.type("s", 0, 0);
    assertEquals("cháo", e.text);
    s.type(" ", 0, 0);
    assertEquals("cháo ", e.text);
  }

  @Test
  public void aToneKeyThatStartsTheNextWordIsNoTone() {
    Editor e = new Editor();
    var s = session(e, true);
    s.swipe(words("anh"), false, false, null);
    s.type("s", 0, 0);
    s.type("a", 0, 0);
    s.type("o", 0, 0);
    assertEquals("anh sao", e.text);
    // A chat word has no tone to change.
    s.swipe(words("vcl"), false, false, null);
    s.type("s", 0, 0);
    assertEquals("anh sao vcl s", e.text);
  }

  @Test
  public void wordsSwipedAreNotCorrected() {
    Editor e = new Editor();
    Pending p = new Pending();
    var s = new CompositionSession(e, p);
    s.setTelex(true);
    s.reset(true);
    s.swipe(words("vcl"), false, false, null);
    s.type(" ", 0, 0);
    for (int i = 0; i < p.callbacks.size(); i++) p.answer(i, "vô");
    assertEquals("vcl ", e.text);
  }

  @Test
  public void spacesOnlyWhereWordsNeedThem() {
    for (String before : List.of("a", "a.", "a,", "a)", "5", "ơ", "a\"", "a”", "😀"))
      assertTrue(before, CompositionSession.needsSpace(before));
    for (String before : List.of("", "a ", "a\n", "(", "“", "a \"", "@", "a/", "#", "a-"))
      assertFalse(before, CompositionSession.needsSpace(before));
  }

  @Test
  public void fieldsThatDoNotComposeStillTakeSwipes() {
    Editor e = new Editor();
    var s = new CompositionSession(e, new Pending());
    s.reset(false);
    s.swipe(words("one"), false, false, null);
    s.swipe(words("two"), false, false, null);
    assertEquals("one two", e.text);
    assertTrue(s.delete());
    assertEquals("one", e.text);
    s.swipe(words("three"), false, false, null);
    s.type(",", 0, 0);
    s.type("a", 0, 0);
    s.type("b", 0, 0);
    assertEquals("one three,ab", e.text);
    s.swipe(words("four"), false, false, null);
    s.type("c", 0, 0);
    assertEquals("one three,ab four c", e.text);
  }

  @Test
  public void rejectingASwipeOnlyAffectsTheCurrentField() {
    Editor e = new Editor();
    var s = session(e, false);
    var choices =
        List.of(new SwipeWords.Word("good", true, 0), new SwipeWords.Word("food", true, -1));
    s.open(true);
    s.swipe(choices, false, false, null);
    assertEquals("good", e.text);
    assertTrue(s.delete());
    assertEquals("", e.text);
    // Same field at same cursor still tries the second candidate.
    s.swipe(choices, false, false, null);
    assertEquals("food", e.text);
    assertTrue(s.delete());
    s.done();
    // Opening a new field clears the rejection.
    s.open(true);
    s.swipe(choices, false, false, null);
    assertEquals("good", e.text);
  }

  /** The system takes the finger away, or the way over the keys is no word. */
  @Test
  public void aSwipeThatComesToNothingLeavesTheOpenWordAlone() {
    Editor e = new Editor();
    Pending p = new Pending();
    var s = new CompositionSession(e, p);
    List<CompositionSession.Suggestions> strip = new ArrayList<>();
    s.setListener(strip::add);
    s.reset(true);
    for (char letter : "hogz".toCharArray()) s.type(String.valueOf(letter), 10, 20);
    p.answer(p.callbacks.size() - 1, "hogy");
    var offered = strip.get(strip.size() - 1);
    assertEquals("What the space would write", "hogy ", s.beforeSwipe());
    assertNull("Without auto-correction's taps nothing is looked at again", new CompositionSession(e, p).beforeSwipeWord());
    s.beforeSwipeWord();
    s.showAgain();
    assertEquals("hogz", e.text);
    assertTrue(s.composing());
    assertEquals(offered, strip.get(strip.size() - 1));
    s.type("a", 10, 20);
    assertEquals("The word goes on", "hogza", e.text);
  }

  @Test
  public void aSwipeFinishesTheOpenWordAsASpaceDoes() {
    Editor e = new Editor();
    Pending p = new Pending();
    var s = new CompositionSession(e, p);
    s.reset(true);
    for (char letter : "hogz".toCharArray()) s.type(String.valueOf(letter), 10, 20);
    p.answer(p.callbacks.size() - 1, "hogy");
    s.beforeSwipe();
    s.swipe(words("van"), false, false, null);
    assertEquals("hogy van", e.text);
    // Next words take the place of nothing: they come back once the swipe is cancelled.
    List<CompositionSession.Suggestions> strip = new ArrayList<>();
    s.setListener(strip::add);
    s.type(" ", 0, 0);
    p.answer(p.callbacks.size() - 1, "jobban");
    s.showAgain();
    assertEquals(List.of("jobban"), strip.get(strip.size() - 1).others());
  }

  /** What a swipe is read by, while the word before it is still open, is what stands there afterwards. */
  @Test
  public void whatASwipeFollowsIsKnownBeforeItIsWritten() {
    for (String keys : List.of("their is", "teh", "i like teh", "i", "wh at", "maybe their is")) {
      Typist open = new Typist(false, 1).tap(keys), done = new Typist(false, 1).tap(keys);
      open.think();
      String typed = open.editor.text, before = open.session.beforeSwipe();
      CompositionSession.Finished last = open.session.beforeSwipeWord();
      assertEquals(typed, open.editor.text);
      done.think();
      done.session.type(" ", CompositionSession.NO_TAP, CompositionSession.NO_TAP);
      assertEquals(keys, done.editor.text, before);
      CompositionSession.Finished finished = done.session.beforeSwipeWord();
      assertEquals(keys, finished == null, last == null);
      if (last == null) continue;
      assertEquals(keys, finished.text(), last.text());
      assertEquals(keys, finished.typed(), last.typed());
      assertEquals(keys, finished.before(), last.before());
    }
  }

  /** With suggestions and auto-correct both off no word is composed, but the score still needs them. */
  @Test
  public void wordsCountWhereNoneAreComposed() {
    Map<Tally.Event, Integer> counts = new EnumMap<>(Tally.Event.class);
    Editor e = new Editor();
    var s = new CompositionSession(e, new Pending());
    s.setApostrophes(true);
    s.reset(false);
    s.setLearner(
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
    tap(s, "i don't know,  why. 42 ");
    assertEquals("i don't know,  why. 42 ", e.text);
    assertEquals(4, (int) counts.get(Tally.Event.WORD));
    tap(s, "a");
    s.backspace();
    assertFalse("The app deletes it", s.delete());
    tap(s, " ");
    assertEquals("Nothing is left of that word", 4, (int) counts.get(Tally.Event.WORD));
    tap(s, "send");
    s.enter();
    assertEquals("Sent is finished too", 5, (int) counts.get(Tally.Event.WORD));
    s.swipe(words("one"), false, false, null);
    tap(s, " two");
    s.swipe(words("three"), false, false, null);
    s.done();
    assertEquals(8, (int) counts.get(Tally.Event.WORD));
    assertEquals(1, (int) counts.get(Tally.Event.BACKSPACE));
  }

  /** The last word is selected: the end of the selection is where the cursor stood. */
  @Test
  public void nothingIsOfferedOrWrittenOverASelection() {
    for (boolean told : new boolean[] {true, false}) {
      Editor e = new Editor();
      Pending p = new Pending();
      var s = new CompositionSession(e, p);
      List<CompositionSession.Suggestions> strip = new ArrayList<>();
      s.setListener(strip::add);
      s.setTelex(true);
      s.reset(true);
      tap(s, "em ");
      e.selected = true;
      if (told) s.selectionChanged(0, 3, -1);
      p.answer(p.callbacks.size() - 1, "yêu");
      assertEquals("Too late", CompositionSession.Suggestions.NONE, strip.get(strip.size() - 1));

      e.selected = false;
      s.reset(true);
      tap(s, "em ");
      p.answer(p.callbacks.size() - 1, "yêu");
      assertEquals(List.of("yêu"), strip.get(strip.size() - 1).others());
      e.selected = true;
      if (told) s.selectionChanged(3, 6, -1);
      assertFalse(s.pickPrediction("yêu"));
      assertEquals("em em ", e.text);
    }
  }

  /** The same number of letters, but not the same text. */
  @Test
  public void aSuggestionDoesNotFitAfterAnotherText() {
    Editor e = new Editor();
    Pending p = new Pending();
    var s = new CompositionSession(e, p);
    s.setTelex(true);
    s.reset(true);
    tap(s, "em ");
    p.answer(p.callbacks.size() - 1, "yêu");
    e.text = "ba ";
    assertFalse(s.pickPrediction("yêu"));
    assertEquals("ba ", e.text);
    // Web pages keep the last space from breaking, which is no other text.
    s.reset(true);
    tap(s, "em ");
    p.answer(p.callbacks.size() - 1, "yêu");
    e.text = "ba em\u00a0";
    assertTrue(s.pickPrediction("yêu"));
    assertEquals("ba em\u00a0yêu ", e.text);
  }

  // ---- Text replacement ----

  private static final String OMW = "On my way!";

  /** Every shortcut of these tests with its phrase. */
  private static TextReplacements shortcuts() {
    TextReplacements list = TextReplacements.empty();
    for (String[] pair :
        new String[][] {
          {"omw", OMW}, {"@@", "me@example.com"}, {"/sig", "Best regards, Ann"}, {"@me", "Ann Example"},
          {";addr", "1 Long Road"}, {":brb", "be right back"}, {"sdt1", "0900 000 000"}, {"dd1", "Đường số 1"}
        }) list = list.put(pair[0], pair[1]);
    return list;
  }

  /** Notes everything that the session tells its learner. */
  private static final class Heard implements CompositionSession.Learner {
    final List<String> all = new ArrayList<>();

    public boolean knows(String word) {
      return false;
    }

    public void typed(String word, boolean inDictionary) {
      all.add("typed " + word);
    }

    public void kept(String word) {
      all.add("kept " + word);
    }

    public void chosen(String word) {
      all.add("chosen " + word);
    }

    public void mistaken(String word) {
      all.add("mistaken " + word);
    }

    public void taps(String keys, int[] x, int[] y) {
      all.add("taps " + keys);
    }

    @Override
    public void count(Tally.Event event) {
      all.add("count " + event);
    }
  }

  /** A field with shortcuts, and what its strip and its learner hear. */
  private static final class Shorthand {
    final Editor field = new Editor();
    final Pending engine = new Pending();
    final Strip strip = new Strip();
    final Heard heard = new Heard();
    final CompositionSession s = new CompositionSession(field, engine);

    Shorthand(boolean telex, boolean composes, boolean allowed, TextReplacements list) {
      s.setListener(strip);
      s.setTelex(telex);
      s.setApostrophes(!telex);
      s.setLearner(heard);
      s.setReplacements(list);
      s.setReplacementsAllowed(allowed);
      s.reset(composes);
    }

    Shorthand(boolean telex) {
      this(telex, true, true, shortcuts());
    }

    Shorthand type(String keys) {
      tap(s, keys);
      return this;
    }

    /** Answers everything that was asked so far with a word that would be taken as a correction. */
    void answerAll() {
      for (int i = 0; i < engine.callbacks.size(); i++) engine.answer(i, "wrong");
    }

    void assertOffers(String typed, String phrase) {
      assertEquals(typed, strip.now.typed());
      assertEquals(phrase, strip.now.correction());
    }
  }

  private static final boolean[] BOTH = {false, true};

  /** In the app's own fields Android 13 tells where the cursor is while the text is still being written. */
  @Test
  public void aShortcutIsWrittenOutWhereTheCursorIsToldAtOnce() {
    for (boolean composes : BOTH)
      for (String shortcut : List.of("omw", "@@")) {
        CompositionSession[] session = {null};
        var field = new Editor() {
          @Override
          public void commit(String value) {
            super.commit(value);
            session[0].selectionChanged(cursor(), cursor(), -1);
          }
        };
        var s = session[0] = new CompositionSession(field, new Pending());
        s.setReplacements(shortcuts());
        s.setReplacementsAllowed(true);
        s.reset(composes);
        tap(s, shortcut + " ");
        assertEquals(shortcuts().expand(shortcut) + " ", field.text);
      }
  }

  @Test
  public void aShortcutIsWrittenOutBySpace() {
    for (boolean telex : BOTH) {
      var f = new Shorthand(telex).type("omw");
      f.assertOffers("omw", OMW);
      f.type(" ");
      assertEquals(OMW + " ", f.field.text);
      assertFalse(f.s.composing());
    }
  }

  @Test
  public void aCommaWritesAShortcutOutToo() {
    for (boolean telex : BOTH) assertEquals(OMW + ",", new Shorthand(telex).type("omw,").field.text);
    for (boolean telex : BOTH) assertEquals("me@example.com,", new Shorthand(telex).type("@@,").field.text);
  }

  @Test
  public void returnWritesAShortcutOutAndBackspaceTakesThatBack() {
    for (boolean telex : BOTH)
      for (String shortcut : List.of("omw", "@@")) {
        var f = new Shorthand(telex).type(shortcut);
        f.s.enter();
        assertEquals(shortcuts().expand(shortcut), f.field.text);
        assertTrue(f.s.delete());
        assertEquals(shortcut, f.field.text);
        f.s.enter();
        assertEquals("It stays", shortcut, f.field.text);
      }
  }

  @Test
  public void backspaceBringsAShortcutBackAndItStaysUntilTypedAfresh() {
    for (boolean telex : BOTH) {
      var f = new Shorthand(telex).type("omw ");
      assertTrue(f.s.delete());
      assertEquals("omw", f.field.text);
      f.type(" ");
      assertEquals("omw ", f.field.text);
      f.type("omw ");
      assertEquals("omw " + OMW + " ", f.field.text);
    }
  }

  @Test
  public void theShortcutItselfCanBeChosenInTheStrip() {
    for (boolean telex : BOTH) {
      var f = new Shorthand(telex).type("omw");
      assertTrue(f.s.pick("omw"));
      assertEquals("omw ", f.field.text);
      assertFalse(f.s.composing());
      var g = new Shorthand(telex).type("@@");
      assertTrue(g.s.pick("@@"));
      assertEquals("@@ ", g.field.text);
      g.type(" ");
      assertEquals("It stays", "@@  ", g.field.text);
    }
  }

  @Test
  public void aChosenPhraseIsWrittenOnceWithASpace() {
    for (boolean telex : BOTH)
      for (String[] typed : new String[][] {{"omw", ""}, {"@@", ""}, {"/sig", ""}, {"@me", ""}, {"hi @@", "hi "}}) {
        var f = new Shorthand(telex).type(typed[0]);
        String phrase = shortcuts().expand(typed[0].substring(typed[1].length()));
        assertTrue(f.s.pick(phrase));
        assertEquals(typed[1] + phrase + " ", f.field.text);
        f.type(" ");
        assertEquals("Once", typed[1] + phrase + "  ", f.field.text);
      }
  }

  @Test
  public void telexShortcutsMatchTheKeysAndTheWordStaysWithinReach() {
    var f = new Shorthand(true).type("omw");
    assertEquals("ơm", f.field.text);
    assertEquals(new CompositionSession.Suggestions("omw", OMW, List.of("ơm")), f.strip.now);
    assertTrue(f.s.pick("ơm"));
    assertEquals("ơm ", f.field.text);
  }

  @Test
  public void shortcutsWithSignsAndDigitsAreOfferedWrittenOutAndTakenBack() {
    for (boolean telex : BOTH)
      for (String shortcut : List.of("@@", "/sig", "@me", ";addr", ":brb", "sdt1", "dd1")) {
        String phrase = shortcuts().expand(shortcut);
        var f = new Shorthand(telex).type("hi ").type(shortcut);
        f.assertOffers(shortcut, phrase);
        f.type(" ");
        assertEquals("hi " + phrase + " ", f.field.text);
        assertTrue(shortcut, f.s.delete());
        assertEquals("hi " + shortcut, f.field.text);
        f.type(" ");
        assertEquals("hi " + shortcut + " ", f.field.text);
      }
  }

  /** "dd1" is "đ1" in the text. */
  @Test
  public void aShortcutWithADigitIsKnownByItsKeys() {
    var f = new Shorthand(true).type("dd1");
    assertEquals("đ1", f.field.text);
    assertEquals(new CompositionSession.Suggestions("dd1", "Đường số 1", List.of("đ1")), f.strip.now);
    assertTrue(f.s.pick("đ1"));
    assertEquals("đ1 ", f.field.text);
  }

  @Test
  public void backspaceShortensWhatWasTypedSinceTheSpace() {
    for (boolean telex : BOTH) {
      var f = new Shorthand(telex).type("@@,");
      assertEquals("me@example.com,", f.field.text);
      f = new Shorthand(telex).type("@@4");
      f.s.delete();
      f.field.deleteBefore(1); // The app deletes.
      f.assertOffers("@@", "me@example.com");
      f.type(" ");
      assertEquals("me@example.com ", f.field.text);
      var g = new Shorthand(telex).type("dd1");
      g.s.delete();
      g.field.deleteBefore(1);
      g.type("1 ");
      assertEquals("Đường số 1 ", g.field.text);
    }
  }

  @Test
  public void aShortcutInsideSomethingElseStays() {
    for (boolean telex : BOTH) {
      for (String text : List.of("foo@@ ", "xomw ", "a.@@ ", "@omw ", "example.com "))
        assertEquals(
            "As without any shortcuts",
            new Shorthand(telex, true, true, TextReplacements.empty()).type(text).field.text,
            new Shorthand(telex, true, true, shortcuts().put("com", "company")).type(text).field.text);
      var f = new Shorthand(telex).type("(omw");
      f.assertOffers("omw", OMW);
      f.type(" ");
      assertEquals("(" + OMW + " ", f.field.text);
    }
  }

  /** A shortcut that begins another one is not written out while that one may still come. */
  @Test
  public void aLongerShortcutMayGoOnAfterASign() {
    for (boolean telex : BOTH) {
      var list = shortcuts().put("e", "east").put("e.g", "for example");
      assertEquals("for example ", new Shorthand(telex, true, true, list).type("e.g ").field.text);
      assertEquals("east ", new Shorthand(telex, true, true, list).type("e ").field.text);
    }
  }

  @Test
  public void whereWordsAreNotComposedShortcutsStillWork() {
    for (boolean telex : BOTH)
      for (String shortcut : List.of("omw", "@@")) {
        String phrase = shortcuts().expand(shortcut);
        var f = new Shorthand(telex, false, true, shortcuts()).type(shortcut);
        f.assertOffers(shortcut, phrase);
        f.type(" ");
        assertEquals(phrase + " ", f.field.text);
        assertTrue(f.s.delete());
        assertEquals(shortcut, f.field.text);
        f.type(" ");
        assertEquals("It stays", shortcut + " ", f.field.text);
        f.type(shortcut + " ");
        assertEquals(shortcut + " " + phrase + " ", f.field.text);
        f.type("x");
        assertFalse("Typed on: the app deletes", f.s.delete());
        assertEquals(shortcut + " " + phrase + " x", f.field.text);
      }
    var f = new Shorthand(false, false, true, shortcuts()).type("foo@@ xomw ");
    assertEquals("foo@@ xomw ", f.field.text);
  }

  @Test
  public void whereShortcutsAreNotAllowedNothingIsWrittenOutOrShown() {
    for (boolean telex : BOTH)
      for (boolean composes : BOTH) {
        var f = new Shorthand(telex, composes, false, shortcuts());
        List<CompositionSession.Suggestions> shown = new ArrayList<>();
        f.s.setListener(shown::add);
        f.type("@@ dd1 omw");
        f.s.enter();
        assertFalse(f.field.text, f.field.text.contains("example") || f.field.text.contains(OMW));
        for (var one : shown) assertFalse(one.toString(), one.toString().contains("example") || one.toString().contains(OMW));
      }
  }

  @Test
  public void textThatStoodThereBeforeIsNotWrittenOut() {
    for (boolean telex : BOTH)
      for (boolean composes : BOTH)
        for (String there : List.of("omw", "@@", "/sig", "dd1")) {
          var f = new Shorthand(telex, composes, true, shortcuts());
          f.field.text = there;
          f.s.reset(composes);
          f.type(" ");
          assertEquals(there + " ", f.field.text);
        }
  }

  @Test
  public void aCursorPutElsewhereForgetsWhatWasTyped() {
    for (boolean telex : BOTH) {
      var f = new Shorthand(telex).type("@@");
      f.field.text = "other @@";
      f.s.selectionChanged(8, 8, -1);
      f.type(" ");
      assertEquals("other @@ ", f.field.text);
      // Without a report, the place of the cursor still tells.
      var g = new Shorthand(telex).type("@@");
      g.field.text = "other @@";
      g.type(" ");
      assertEquals("other @@ ", g.field.text);
    }
  }

  @Test
  public void aLongPhraseOfSeveralLinesIsWrittenOutAndTakenBack() {
    String phrase = "1 Long Road\nOld Town\n".repeat(30).substring(0, 500);
    for (boolean telex : BOTH)
      for (boolean composes : BOTH)
        for (String shortcut : List.of("adr", ";;")) {
          var f = new Shorthand(telex, composes, true, TextReplacements.empty().put(shortcut, phrase));
          f.type("hi " + shortcut + " ");
          assertEquals("hi " + phrase + " ", f.field.text);
          assertTrue(f.s.delete());
          assertEquals("hi " + shortcut, f.field.text);
        }
  }

  @Test
  public void shortcutsTeachAndCountNothing() {
    for (boolean telex : BOTH)
      for (boolean composes : BOTH)
        for (String shortcut : List.of("omw", "@@", "/sig", "@me", ";addr", ":brb", "sdt1", "dd1")) {
          String phrase = shortcuts().expand(shortcut);
          for (String path : List.of("space", "comma", "return", "literal", "phrase")) {
            if (path.equals("comma") && !composes) continue;
            var f = new Shorthand(telex, composes, true, shortcuts()).type(shortcut);
            switch (path) {
              case "space" -> f.type(" ");
              case "comma" -> f.type(",");
              case "return" -> f.s.enter();
              case "literal" -> assertTrue(f.s.pick(shortcut));
              default -> assertTrue(f.s.pick(phrase));
            }
            String at = telex + " " + composes + " " + shortcut + " " + path;
            f.type(" ");
            f.s.done();
            assertEquals(at, List.of(), f.heard.all);
          }
          var f = new Shorthand(telex, composes, true, shortcuts()).type(shortcut + " ");
          assertTrue(f.s.delete());
          f.type(" ");
          f.s.done();
          assertEquals(telex + " " + composes + " " + shortcut + " undone", List.of(), f.heard.all);
        }
    var f = new Shorthand(true).type("omw");
    assertTrue(f.s.pick("ơm"));
    f.s.done();
    assertEquals(List.of(), f.heard.all);
  }

  @Test
  public void theWordAfterAPhraseIsLearnedAsUsual() {
    for (boolean telex : BOTH) {
      var f = new Shorthand(telex).type("omw home ");
      f.s.done();
      assertEquals(OMW + " home ", f.field.text);
      assertEquals(List.of("count WORD", "typed home"), f.heard.all);
    }
  }

  @Test
  public void anAnswerThatComesAfterAShortcutChangesNothing() {
    for (boolean telex : BOTH) {
      var list = TextReplacements.empty().put("vn", "Viet vn");
      var f = new Shorthand(telex, true, true, list).type("vn ");
      f.answerAll();
      assertEquals("Viet vn ", f.field.text);
    }
  }

  @Test
  public void aSwipeAfterAShortcutWritesItOut() {
    for (boolean telex : BOTH)
      for (String shortcut : List.of("omw", "@@", "/sig", "dd1")) {
        String phrase = shortcuts().expand(shortcut);
        var f = new Shorthand(telex).type("hi ").type(shortcut);
        assertNull("The phrase does not change", f.s.beforeSwipeWord());
        assertTrue("The phrase may end a sentence", f.s.bringsSpace());
        assertEquals("hi " + phrase + " ", f.s.beforeSwipe());
        assertTrue("Nothing is written yet", f.field.text.startsWith("hi ") && !f.field.text.contains(phrase));
        f.s.swipe(words("van"), false, false, null);
        assertEquals("hi " + phrase + " van", f.field.text);
      }
  }

  @Test
  public void aListThatComesLateStillServesTheOpenWord() {
    var f = new Shorthand(false, true, true, TextReplacements.empty()).type("omw");
    f.s.setReplacements(shortcuts());
    f.assertOffers("omw", OMW);
    f.s.setReplacements(TextReplacements.empty());
    assertNull(f.strip.now.correction());
    f.type(" ");
    assertEquals("omw ", f.field.text);
  }

  @Test
  public void shortcutsWorkInFieldsThatTakeNoComposingTextOrTellNoCursor() {
    for (boolean telex : BOTH)
      for (boolean composing : BOTH)
        for (String shortcut : List.of("omw", "@@", "dd1")) {
          Editor field =
              new Editor() {
                @Override
                public boolean compose(String value) {
                  return composing && super.compose(value);
                }

                @Override
                public int cursor() {
                  return composing ? -1 : super.cursor();
                }
              };
          var s = new CompositionSession(field, new Pending());
          s.setTelex(telex);
          s.setReplacements(shortcuts());
          s.setReplacementsAllowed(true);
          s.reset(true);
          tap(s, "hi " + shortcut + " ");
          assertEquals("hi " + shortcuts().expand(shortcut) + " ", field.text);
          assertTrue(s.delete());
          assertEquals("hi " + shortcut, field.text);
        }
  }

  /** Counts every question to the field and every change of it. */
  private static final class Counting extends Editor {
    final Map<String, Integer> calls = new TreeMap<>();

    private void note(String call) {
      calls.merge(call, 1, Integer::sum);
    }

    @Override
    public boolean compose(String value) {
      note("compose");
      return super.compose(value);
    }

    @Override
    public void commit(String value) {
      note("commit");
      super.commit(value);
    }

    @Override
    public void finish() {
      note("finish");
      super.finish();
    }

    @Override
    public String before(int length) {
      note("before");
      return super.before(length);
    }

    @Override
    public String after(int length) {
      note("after");
      return super.after(length);
    }

    @Override
    public int cursor() {
      note("cursor");
      return super.cursor();
    }

    @Override
    public boolean hasSelection() {
      note("selection");
      return super.hasSelection();
    }

    @Override
    public boolean deleteBefore(int length) {
      note("delete");
      return super.deleteBefore(length);
    }

    @Override
    public void beginBatch() {
      note("batch");
    }
  }

  /** The numbers are those of the session before it knew of shortcuts. */
  @Test
  public void withoutShortcutsTheFieldIsAskedNoMoreThanBefore() {
    String[] expected = {
      "{batch=17, before=7, commit=16, compose=14, cursor=22, finish=17}",
      "{batch=17, before=7, commit=16, compose=14, cursor=22, finish=17, selection=5}",
      "{batch=2, before=2, commit=28, compose=1, cursor=2, finish=1}"
    };
    for (boolean listed : BOTH)
      for (int kind = 0; kind < 3; kind++) {
        Counting field = new Counting();
        var s = new CompositionSession(field, new Pending());
        s.setTelex(kind == 1);
        // Either an empty list, or one that may not be used here.
        s.setReplacements(listed ? shortcuts() : TextReplacements.empty());
        s.setReplacementsAllowed(!listed);
        s.reset(kind != 2);
        tap(s, "omw teh @@ foo@@, (dd1 x");
        for (int i = 0; i < 3; i++) s.delete();
        s.selectionChanged(field.text.length(), field.text.length(), -1);
        tap(s, " @@");
        s.enter();
        s.beforeSwipe();
        s.swipe(words("one"), false, false, null);
        tap(s, ",");
        s.delete();
        assertEquals(listed + " " + kind, expected[kind], field.calls.toString());
      }
  }

  // ---- VNI ----

  /** A field on the VNI keyboard, which answers as the app does. */
  private static final class Vni {
    final Editor field = new Editor();
    final Fixing engine = new Fixing();
    final Strip strip = new Strip();
    final Notes notes = new Notes(engine.memory);
    final CompositionSession s = engine.session = new CompositionSession(field, engine);

    Vni() {
      this("");
    }

    /** With this text already in the field, the cursor behind it. */
    Vni(String there) {
      field.text = there;
      engine.vni = true;
      s.setListener(strip);
      s.setLearner(notes);
      s.setTelex(true);
      s.setVietnameseMode(Telex.Mode.VNI);
      s.reset(true);
    }

    Vni type(String keys) {
      tap(s, keys);
      return this;
    }
  }

  private static String vni(String keys) {
    return new Vni().type(keys).field.text;
  }

  @Test
  public void telexIsTheModeUntilAnotherIsChosen() {
    var s = new CompositionSession(new Editor(), new Pending());
    assertEquals(Telex.Mode.TELEX, s.vietnameseMode());
    s.setVietnameseMode(Telex.Mode.VNI);
    assertEquals(Telex.Mode.VNI, s.vietnameseMode());
    var f = new Vni().type("a1 ");
    f.s.setVietnameseMode(Telex.Mode.TELEX);
    f.engine.vni = false;
    f.type("as a1");
    assertEquals("á á a1", f.field.text);
  }

  @Test
  public void vniDigitsMarkTheWord() {
    for (String[] pair :
        new String[][] {
          {"tie6ng1", "tiếng"}, {"tieng61", "tiếng"}, {"d9uo7c5", "được"}, {"nguo7i2", "người"}, {"ru7o7u5", "rượu"}
        }) assertEquals(pair[0], pair[1] + " ", vni(pair[0] + " "));
    assertEquals("Tôi nói tiếng Việt được ", vni("To6i no1i tie6ng1 Vie6t5 d9uo7c5 "));
  }

  @Test
  public void plainLettersStayOnTheVniKeyboard() {
    for (String word : List.of("teen", "cos", "coos", "laf", "test", "class", "of", "is")) {
      assertEquals(word + " ", vni(word + " "));
      assertEquals("To6i " + word, "Tôi " + word + " ", vni("To6i " + word + " "));
    }
    assertEquals("Brackets are only brackets", "a[] ", vni("a[] "));
  }

  @Test
  public void aWordMarkedByDigitsNeverBecomesItsKeys() {
    assertEquals("tét ", vni("te1t "));
    assertEquals("đc ", vni("d9c "));
  }

  /** Their made-up keys are no usual way to type them in Telex, which must not count against them. */
  @Test
  public void aWordTypedCleanlyInVniStaysThatWord() {
    for (String[] pair :
        new String[][] {
          {"nu7a4", "nữa"}, {"gio7i1", "giới"}, {"da6y5", "dậy"}, {"lu7a3", "lửa"}, {"bao4", "bão"}, {"noi63", "nổi"}
        }) assertEquals(pair[1] + " ", vni(pair[0] + " "));
  }

  @Test
  public void digitsThatMarkNothingStayDigits() {
    for (String[] pair :
        new String[][] {
          {"2026", "2026"}, {"covid19", "covid19"}, {"a44", "a4"}, {"d99", "d9"}, {"mp3", "mp3"}, {"25", "25"},
          {"a0", "a0"}, {"a10", "a"}
        }) {
      var f = new Vni().type(pair[0]);
      f.type(" ");
      assertEquals(pair[0], pair[1] + " ", f.field.text);
    }
    var f = new Vni().type("a44");
    assertFalse("The word is done", f.s.composing());
    assertEquals("a4", f.field.text);
    f.type("n ");
    assertEquals("a4n ", f.field.text);
    f.s.done();
    for (String word : f.notes.words) assertFalse(word, word.startsWith("a4"));
  }

  @Test
  public void theDigitsAsTypedCanBeChosenInTheStrip() {
    var f = new Vni().type("a4");
    assertEquals("ã", f.field.text);
    assertEquals("a4", f.strip.now.typed());
    assertTrue(f.s.pick("a4"));
    assertEquals("a4 ", f.field.text);
    assertFalse(f.engine.memory.knows("a4"));
  }

  @Test
  public void aVniWordGoesOnAfterBackspace() {
    var f = new Vni().type("tie6ng");
    f.s.delete();
    f.type("g1 ");
    assertEquals("tiếng ", f.field.text);
    var g = new Vni().type("tie6ng");
    g.s.delete();
    g.s.delete();
    g.type("ng1 ");
    assertEquals("tiếng ", g.field.text);
    // One letter too many is no syllable, so the digit is only a digit.
    var h = new Vni().type("tie6ng");
    h.s.delete();
    h.type("ng1");
    assertEquals("tiênng1", h.field.text);
  }

  @Test
  public void aDigitPicksUpTheWordBeforeTheCursor() {
    var f = new Vni("Xin tien").type("6");
    assertEquals("Xin tiên", f.field.text);
    assertTrue(f.s.composing());
    f.type("1 ");
    assertEquals("Xin tiến ", f.field.text);
    assertEquals("chào", new Vni("chao").type("2").field.text);
    assertEquals("a4", new Vni("ã").type("4").field.text);
    assertEquals("covid1", new Vni("covid").type("1").field.text);
    assertEquals("HàNội1", new Vni("HàNội").type("1").field.text);
    assertEquals("tien 6", new Vni("tien ").type("6").field.text);
    var selected = new Vni("tien");
    selected.field.selected = true;
    assertEquals("tien6", selected.type("6").field.text);
  }

  @Test
  public void aDigitAfterASwipeChangesTheToneAndTheWordKeepsIt() {
    var f = new Vni();
    f.s.swipe(words("chao"), false, false, null);
    f.type("2");
    assertEquals("chào", f.field.text);
    f.type("a");
    assertEquals("chào a", f.field.text);
    var g = new Vni();
    g.s.swipe(words("chao"), false, false, null);
    g.type("25");
    assertEquals("The last tone counts, as in a typed word", "chạo", g.field.text);
    g.type("0");
    assertEquals("chao", g.field.text);
    g.type("6");
    assertEquals("No tone, so a number", "chao 6", g.field.text);
    var h = new Vni();
    h.s.swipe(words("vcl"), false, false, null);
    h.type("25");
    assertEquals("vcl 25", h.field.text);
  }

  @Test
  public void vniHandsNoWordToBeReadAsTelexAgain() {
    var f = new Vni().type("to6i ");
    assertNull(f.s.beforeSwipeWord());
    assertNull(f.s.last());
    assertNull("No tone keys to make room for", f.s.typedKeys());
    f.type("khong");
    assertNull(f.s.typedKeys());
    assertNull(f.s.last());
  }

  @Test
  public void onlyTappedLettersTeachTheTapHabit() {
    var f = new Vni().type("tie6ng1 kho6ng ");
    f.s.done();
    assertEquals(List.of("tiếng", "không"), f.notes.words);
    assertEquals(List.of("tieng", "khong"), f.notes.taps);
    var g = new Vni().type("khpng ");
    g.s.done();
    assertEquals("khong ", g.field.text.replace('ô', 'o'));
    assertEquals(List.of("khong"), g.notes.taps);
  }

  @Test
  public void shortcutsWorkInVni() {
    TextReplacements list = shortcuts().put("a4", "size A4");
    for (String shortcut : List.of("omw", "a4", "@@", "dd1")) {
      String phrase = list.expand(shortcut);
      var f = new Vni();
      f.s.setReplacements(list);
      f.s.setReplacementsAllowed(true);
      f.type("hi " + shortcut);
      assertEquals(shortcut, f.strip.now.typed());
      assertEquals(phrase, f.strip.now.correction());
      f.type(" ");
      assertEquals("hi " + phrase + " ", f.field.text);
      assertTrue(f.s.delete());
      assertEquals("hi " + shortcut, f.field.text);
      f.type(" ");
      assertEquals("hi " + shortcut + " ", f.field.text);
    }
    // The mark was taken back to write just that.
    for (String keys : List.of("a44 ", "hi a44 ")) {
      var f = new Vni();
      f.s.setReplacements(list);
      f.s.setReplacementsAllowed(true);
      f.type(keys);
      assertEquals(keys.replace("a44", "a4"), f.field.text);
    }
  }

  // ---- Slips in VNI ----

  private static final String[][] SLIPS = {{"quta1", "quá"}, {"php73", "phở"}, {"tie6gn1", "tiếng"}};

  @Test
  public void aSlipBeforeADigitIsCorrected() {
    for (String[] slip : SLIPS) {
      assertEquals(slip[0], slip[1] + " ", vni(slip[0] + " "));
      // After a word that the slip's word is likely to follow.
      String before = slip[1].equals("phở") ? "a8n " : "to6i ";
      assertEquals(slip[0], vni(before) + slip[1] + " ", vni(before + slip[0] + " "));
      assertEquals(slip[0], slip[1] + ",", vni(slip[0] + ","));
    }
    var f = new Vni().type("quta1");
    f.s.enter();
    assertEquals("quá", f.field.text);
    assertEquals("Quá ", vni("Quta1 "));
  }

  @Test
  public void aDigitThatMarksNothingStaysInTheOpenWord() {
    var f = new Vni().type("tie6gn1");
    assertTrue(f.s.composing());
    assertEquals("tiêgn1", f.field.text);
    assertEquals("The keys on the left", "tie6gn1", f.strip.now.typed());
    assertEquals("The correction in the middle", "tiếng", f.strip.now.correction());
    f.s.delete();
    assertEquals("tiêgn", f.field.text);
    f.s.delete();
    f.s.delete();
    f.type("ng1 ");
    assertEquals("tiếng ", f.field.text);
    var g = new Vni().type("quta");
    g.type("1");
    assertEquals("quta1", g.field.text);
    assertTrue(g.s.composing());
    g.s.delete();
    assertEquals("quta", g.field.text);
    g.s.delete();
    g.s.delete();
    g.type("a1 ");
    assertEquals("quá ", g.field.text);
  }

  /** A space that was missed: the two words share the marks out between them. */
  @Test
  public void twoWordsWithDigitsRunTogetherAreSplit() {
    assertEquals("mỏi không ", vni("moi3kho6ng "));
    assertEquals("bữa đi ", vni("bu7a4d9i "));
  }

  @Test
  public void chosenInTheStripASlippedWordTeachesNothing() {
    var f = new Vni().type("quta1");
    assertTrue(f.s.pick("quta1"));
    assertEquals("quta1 ", f.field.text);
    f.s.done();
    var g = new Vni().type("quta1");
    assertTrue(g.s.pick("quá"));
    assertEquals("quá ", g.field.text);
    g.s.done();
    for (Vni one : List.of(f, g)) {
      assertEquals(List.of(), one.notes.words);
      assertEquals(List.of(), one.notes.taps);
    }
  }

  @Test
  public void aCorrectedSlipTeachesNothingAndBackspaceBringsItBack() {
    for (String[] slip : SLIPS) {
      var f = new Vni().type(slip[0] + " ");
      assertNull(f.s.last());
      assertTrue(f.s.delete());
      String composed = slip[0].equals("tie6gn1") ? "tiêgn1" : slip[0];
      assertEquals(composed, f.field.text);
      f.type(" ");
      assertEquals("It stays", composed + " ", f.field.text);
      f.s.done();
      assertEquals(List.of(), f.notes.words);
      assertEquals(List.of(), f.notes.taps);
      assertFalse(f.engine.memory.knows(composed));
      var g = new Vni().type(slip[0] + " ");
      g.s.done();
      assertEquals(List.of(), g.notes.words);
      assertEquals(List.of(), g.notes.taps);
    }
  }

  /** Codes, names and foreign words with numbers. */
  private static final List<String> CODES =
      List.of(
          "covid19", "mp3", "mp4", "php8", "win10", "win11", "iphone15", "ps5", "ip15", "k9", "h2o", "b2b", "4k",
          "a100", "vitamin b12", "test1", "class2", "room101", "Covid19", "iPhone15", "MP3", "QUTA1", "quTa1",
          "utf8", "sha256", "gpt4", "ipv6", "xyz123", "abc123", "html5", "css3", "gta5", "h264");

  /** Types a text with the taps a little off the middle of their keys, as far as they still hit them. */
  private static void scattered(CompositionSession s, String keys, Random random) {
    for (char key : keys.toCharArray()) {
      int i = TypingData.LETTERS.indexOf(Character.toLowerCase(key));
      if (i < 0) s.type(String.valueOf(key), 600, 630);
      else
        s.type(
            String.valueOf(key),
            Math.round(TypingData.X[i] + (float) Math.max(-50, Math.min(50, random.nextGaussian() * 29))),
            Math.round(TypingData.Y[i] + (float) Math.max(-70, Math.min(70, random.nextGaussian() * 36))));
    }
  }

  @Test
  public void codesStayAsTypedAtASpace() {
    Random random = new Random(1);
    for (String before : List.of("", "tôi ", "Tôi muốn mua "))
      for (String code : CODES)
        for (int round = 0; round < 20; round++) {
          var f = new Vni(before);
          if (round == 0) f.type(code);
          else scattered(f.s, code, random);
          // VNI itself makes "a0" of "a100" and marks "ip15"; a space must change nothing more.
          String there = f.field.text;
          f.type(" ");
          assertEquals(before + code, there + " ", f.field.text);
        }
  }

  @Test
  public void chatWordsLearnedWordsAndNamesStayAsTyped() {
    var f = new Vni();
    f.engine.memory.keep("quta");
    f.type("quta1 ");
    assertEquals("quta1 ", f.field.text);
    for (String word : List.of("vcl1", "ship2", "@quta1", "a.b.quta1", "3quta1", "quta11"))
      assertEquals(word + " ", vni(word + " "));
  }

  @Test
  public void withoutAutoCorrectionNothingChangesLetterByLetter() {
    for (String text : List.of("abc123", "quta1", "php73")) {
      var f = new Vni();
      f.s.setAutocorrect(false);
      for (int i = 0; i < text.length(); i++) {
        f.type(text.substring(i, i + 1));
        assertEquals(text.substring(0, i + 1), f.field.text);
      }
      f.type(" ");
      assertEquals(text + " ", f.field.text);
    }
  }

  @Test
  public void anAnswerThatComesLateStillCorrectsASlip() {
    Editor e = new Editor();
    Pending engine = new Pending();
    var s = new CompositionSession(e, engine);
    s.setTelex(true);
    s.setVietnameseMode(Telex.Mode.VNI);
    s.reset(true);
    tap(s, "quta1 ");
    assertEquals("quta1 ", e.text);
    // The last question is about the next word, the one before it about "quta1", and the one before that about "quta".
    engine.callbacks
        .get(engine.callbacks.size() - 3)
        .accept(new CompositionSession.Result(false, List.of(), "quá", null));
    assertEquals("quta1 ", e.text);
    engine.callbacks
        .get(engine.callbacks.size() - 2)
        .accept(new CompositionSession.Result(false, List.of(), "quá", null));
    assertEquals("quá ", e.text);
  }

  @Test
  public void aShortcutWithADigitThatMarksNothingStillExpands() {
    TextReplacements list = shortcuts().put("quta1", "a phrase");
    for (String shortcut : List.of("sdt1", "quta1")) {
      var f = new Vni();
      f.s.setReplacements(list);
      f.s.setReplacementsAllowed(true);
      f.type(shortcut);
      assertTrue(f.s.composing());
      assertEquals(list.expand(shortcut), f.strip.now.correction());
      f.type(" ");
      assertEquals(list.expand(shortcut) + " ", f.field.text);
      assertTrue(f.s.delete());
      assertEquals(shortcut, f.field.text);
    }
  }
}
