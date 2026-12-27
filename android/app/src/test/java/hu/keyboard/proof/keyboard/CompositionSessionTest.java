// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.*;

import java.util.*;
import java.util.function.Consumer;
import org.junit.Test;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.typing.CorrectionManager;
import hu.keyboard.proof.typing.Tally;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.Typist;
import hu.keyboard.proof.typing.WordMemory;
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
                  TypingData.TARGETS, memory)));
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
}
