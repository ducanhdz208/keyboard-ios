// SPDX-License-Identifier: Apache-2.0
package hu.keyboard.proof.keyboard;

import java.text.Normalizer;
import java.util.*;
import java.util.function.Consumer;
import hu.keyboard.proof.emoji.EmojiWords;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.typing.EnglishFixer;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.Tally;
import hu.keyboard.proof.typing.TextReplacements;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * Editor-scoped, transient composition. Does not own a thread or retain finished messages, only the last words
 * that it changed, until another field opens.
 */
public final class CompositionSession {
  /** The text field that is typed into. */
  public interface Editor {
    /** Shows the open word, underlined. False where the app does not take it. */
    boolean compose(String value);

    /** The same without the underline, for a word that is done but may still be taken back. */
    default boolean composePlain(String value) {
      return compose(value);
    }

    /** Writes a text for good, in place of the open word if there is one. */
    void commit(String value);

    /**
     * The same with a thin line under some parts, until the next word is written.
     *
     * @param lined where each part starts and ends
     */
    default void commit(String value, int... lined) {
      commit(value);
    }

    /** Leaves the open word as it stands. */
    void finish();

    /** So much of the text before the cursor, or less where there is no more. */
    String before(int length);

    default String after(int length) {
      return "";
    }

    /** False where the app does not answer. */
    boolean deleteBefore(int length);

    default boolean deleteAround(int before, int after) {
      return after == 0 && deleteBefore(before);
    }

    /** Where the cursor stands, or -1 where the app does not tell. */
    default int cursor() {
      return -1;
    }

    default boolean hasSelection() {
      return false;
    }

    /** Whether the cursor stands right behind this text, with nothing selected. */
    default boolean follows(String text) {
      return !hasSelection() && same(before(text.length()), text);
    }

    default void beginBatch() {}

    default void endBatch() {}
  }

  /** Knows words: what a typed one was meant to be, and what comes after one. */
  public interface Engine {
    /** Answers on the main thread, at once or later. An empty word asks for the next one. */
    void request(String word, String previous, int[] x, int[] y, Consumer<Result> callback);

    /**
     * Vietnamese: {@code keys} are the letter keys behind the composed word, one for each tap.
     * The x of a tap whose place is not known is {@link #NO_TAP}.
     */
    default void request(
        String word, String keys, String previous, int[] x, int[] y, Consumer<Result> callback) {
      request(word, previous, x, y, callback);
    }

    /** The emoji that a word stands for, or null. It is asked for at every key, so it has to be there at once. */
    default EmojiWords.Found emoji(String before, String word) {
      return null;
    }
  }

  /** Whether two texts are the same, but for the kind of their spaces: web pages keep one at the end from breaking. */
  public static boolean same(String one, String other) {
    return one.replace('\u00a0', ' ').equals(other.replace('\u00a0', ' '));
  }

  public static final int NO_TAP = Integer.MIN_VALUE;

  /** Hears about finished words, to learn the user's own words and tap habit. */
  public interface Learner {
    /** Whether the user taught this word, so it is right as it is. */
    boolean knows(String word);

    /** A word was finished and stayed. */
    void typed(String word, boolean inDictionary);

    /** The user took back a correction and typed on. */
    void kept(String word);

    /** The user chose the typed word by hand over a correction. */
    void chosen(String word);

    /** The user chose the correction of a word that stayed as typed. */
    void mistaken(String word);

    /** The keys that were meant, one for each tap. */
    void taps(String keys, int[] x, int[] y);

    /**
     * The user chose this word by hand over the one that a swipe wrote.
     *
     * @param listed whether the word is in a list, rather than only what the swipe went over
     */
    default void preferred(String word, boolean listed) {}

    /** Something to count, without what was typed. */
    default void count(Tally.Event event) {}
  }

  /**
   * What a finished word teaches once the user has typed on.
   *
   * @param kept the words that stayed because the user took back what was made of them; nothing else counts then
   */
  private record Lesson(String word, boolean inDictionary, String keys, int[] x, int[] y, List<String> kept) {
    Lesson(String word, boolean inDictionary, String keys, int[] x, int[] y) {
      this(word, inDictionary, keys, x, y, List.of());
    }

    Lesson(List<String> kept) {
      this("", false, null, new int[0], new int[0], kept);
    }
  }

  /**
   * A word to offer.
   *
   * @param confidence how likely it was meant, from 0 on
   */
  public record Candidate(String text, float confidence, boolean known) {}

  /**
   * @param fix the word that replaces a typo at the next boundary; null leaves it to the candidates
   * @param fixKeys the keys that were meant, when each tap stands for one of them; else null
   * @param marked a word that was typed without marks as it is with them, or null
   * @param back what the word before becomes at that boundary, or null
   */
  public record Result(
      boolean originalKnown, List<Candidate> candidates, String fix, String fixKeys, String marked, Back back) {
    public Result(boolean originalKnown, List<Candidate> candidates, String fix, String fixKeys) {
      this(originalKnown, candidates, fix, fixKeys, null, null);
    }

    public Result(boolean originalKnown, List<Candidate> candidates) {
      this(originalKnown, candidates, null, null);
    }

    public Result with(String marked, Back back) {
      return new Result(originalKnown, candidates, fix, fixKeys, marked, back);
    }

    /** What a word becomes: its marks if it was only typed without them, or else what fixes it. */
    public String written(String word) {
      return marked != null ? marked : fix != null ? fix : word;
    }
  }

  /**
   * A word that was finished with a space and may still change once the next one is known.
   *
   * @param text the word as it stands, and {@code typed} as it was typed
   * @param keys its letter keys, one for each tap
   * @param before the text before it
   * @param spaceX where the space after it was tapped
   * @param choices for a swiped word, which has no keys, what else the swipe may stand for, the word itself first
   */
  public record Finished(
      String text,
      String typed,
      String keys,
      int[] x,
      int[] y,
      String before,
      int spaceX,
      int spaceY,
      List<SwipeWords.Word> choices) {
    public boolean swiped() {
      return !choices.isEmpty();
    }

    /** The same word, written in this way after this text. */
    Finished as(String written, String before) {
      return new Finished(written, typed, keys, x, y, before, spaceX, spaceY, choices);
    }
  }

  /**
   * What the finished word should have been, seen from the next one.
   *
   * @param next the next word that says so
   * @param joined whether {@code text} stands for both words, which were cut apart by mistake
   * @param marks whether only marks change that the user left to the keyboard
   */
  public record Back(String text, String next, boolean joined, boolean marks) {}

  /**
   * A word that the keyboard changed, as it stands and as it was typed.
   *
   * @param end where it ended then, or -1
   * @param before the hash of the word before it, which tells it from the same word elsewhere
   */
  private record Fixed(String text, String typed, int end, int before) {
    /** Whether only marks were added to it. */
    boolean marks() {
      return VietnameseModel.fold(text).equalsIgnoreCase(typed);
    }
  }

  /** A word that was finished before its answer came, and the one before it. */
  private record Late(long token, String typed, String raw, String separator, int cursor, Finished last) {}

  /**
   * A shortcut at the cursor.
   *
   * @param text what stands there for it, and {@code keys} what was typed for that
   * @param literal the one of the two that is the shortcut, which Backspace brings back
   */
  private record Shortcut(String text, String keys, String literal, String phrase) {}

  /** A part of what was typed, as it stands and as it was typed. */
  private record Piece(String text, String keys) {}

  /**
   * What the suggestion strip shows; {@code correction} is applied at the next word boundary.
   *
   * @param emoji what the word stands for, or null
   */
  public record Suggestions(String typed, String correction, List<String> others, String emoji) {
    public static final Suggestions NONE = new Suggestions("", null, List.of());

    Suggestions(String typed, String correction, List<String> others) {
      this(typed, correction, others, null);
    }

    /** While a finger swipes: the word it would write now, and what else it may be. */
    public static Suggestions swiping(List<String> words) {
      return words.isEmpty()
          ? NONE
          : new Suggestions("", words.get(0), List.copyOf(words.subList(1, Math.min(3, words.size()))));
    }

    /** Whether the correction is the word of an unfinished swipe. */
    boolean swiping() {
      return typed.isEmpty() && correction != null;
    }
  }

  public interface Listener {
    void suggestions(Suggestions value);
  }

  private final Editor editor;
  private final Engine engine;
  /** The open word as it stands in the text, or empty. */
  private final StringBuilder word = new StringBuilder();
  // Vietnamese Telex and VNI: the keys as typed for this word, offered as the literal choice in the strip.
  private final StringBuilder raw = new StringBuilder();
  private Telex telexKeys = new Telex();
  // The same as plain letter keys, one for each entry of xs and ys. In VNI the keys of the marks are made up.
  private final StringBuilder keys = new StringBuilder();
  private boolean telex;
  /** Where each letter was tapped, or {@link #NO_TAP}. */
  private final List<Integer> xs = new ArrayList<>(), ys = new ArrayList<>();
  /** The word before the open one. */
  private String previous = "";
  /** What Backspace brings back right after a change, and what it takes away for that. */
  private String undoOriginal = "", undoSuffix = "";
  // The text before the open word, and whether both belong together, as in "4th" and "@name".
  private String before = "";
  private boolean attached;
  // English: an apostrophe goes on with the word, "don't".
  private boolean apostrophes;
  // The finished word before the cursor: "" after punctuation, null where that is not known.
  private String follows;
  private int followsCursor = -1;
  private Learner learner;
  private Lesson lesson;
  /** The word before the open one, or before the cursor, where it may still change; else null. */
  private Finished last;
  /** Whether letters of the open word were deleted: whoever does that has looked at the word. */
  private boolean edited;
  /** What the engine has said about the open word, or null as long as it has not. */
  private Result ready;
  private Late late;
  /** The words that stay if the user takes the last change back. */
  private List<String> undoWords = List.of();
  /** How many of {@link #fixes} came with the last change. */
  private int undoFixes;
  private int undoCursor = -1, composeStart = -1;
  /** The words of this field that were changed, the last one at the end. */
  private final List<Fixed> fixes = new ArrayList<>();
  /** The changed word that the cursor stands in, for which the strip offers what was typed; else null. */
  private Fixed touched;
  /** Whether words are composed here, whether the one at the cursor is left alone, and whether typos are fixed. */
  private boolean enabled, blocked, autocorrect = true;
  /** How many letters the word has that is typed where words are not composed. Only the typing score asks. */
  private int plainLetters;
  /** While a word is written for good. Android 13 reports the cursor in the app's own fields before that is done. */
  private boolean writing;
  // Vietnamese: add tone marks at the boundary to a word typed without any (tieng → tiếng).
  private boolean autoTone;
  // Next-word predictions after a space; shown while the cursor stays where they were made.
  private boolean predictions = true, predicting;
  // Every word the English engine expects next, not only those shown.
  private List<String> expected = List.of();
  private int predictCursor = -1;
  /** Goes up with everything that happens. The answer to an older question comes too late. */
  private long generation;
  private Listener listener = value -> {};
  /** What the listener has heard last. */
  private Suggestions told = Suggestions.NONE;
  // The open word was swiped: it goes as a whole with one Backspace, takes no correction, and the next
  // word needs no space before it. The strip offers what else the swipe may have been.
  private boolean swiped;
  /** The words that the swipe may stand for, best first and before any capitals; the first was written. */
  private List<SwipeWords.Word> choices = List.of();
  private boolean capital, capitals;
  /** The emoji that the strip offers for the open word, or for the one that was just finished; else null. */
  private EmojiWords.Found emoji;
  /** The space that was put before the swiped word, or "". */
  private String gap = "";
  /** The swiped word before its tone was changed by a tapped key, and that key; null without one. */
  private String untoned, toneKey;
  /** The swiped word that was just taken back, and where the cursor stood then. */
  private String refused = "";
  private int refusedCursor;
  /** The user's shortcuts, and whether they may be used in this field. */
  private TextReplacements replacements = TextReplacements.empty();
  private boolean replacementsAllowed;
  /** Whether the key areas want to know the letters of a word that is not composed. */
  private boolean keyAreas;
  /** The same shortcuts in small letters, to tell whether something may still grow into one. */
  private final TreeSet<String> shortcuts = new TreeSet<>();
  /**
   * What was typed here since the last space, without the open word. Kept only while shortcuts are looked for, so
   * that text which stood there before is never taken for one, and where words are not composed for the key areas.
   */
  private final List<Piece> run = new ArrayList<>();
  /** Whether nothing or a space stands before the run, and where the cursor stood after it, or -1. */
  private boolean runStarts;
  private int runCursor = -1;
  /** Whether a mark was taken back in the run, so that only its keys may still be a shortcut, not its text. */
  private boolean runTakenBack;
  /** The shortcut that the strip offers although no word is open, or null. */
  private Shortcut pending;
  /** Whether the last change wrote out a shortcut, which teaches nothing when it is taken back. */
  private boolean undoExpansion;

  public CompositionSession(Editor editor, Engine engine) {
    this.editor = editor;
    this.engine = engine;
  }

  public void setAutocorrect(boolean value) {
    autocorrect = value;
  }

  /**
   * Vietnamese typing: letters compose through extended Telex, or digits through VNI as {@link #setVietnameseMode}
   * says; suggestions come from the syllable model.
   */
  public void setTelex(boolean value) {
    telex = value;
  }

  public boolean isTelex() {
    return telex;
  }

  /** How Vietnamese marks are typed. Not to be changed while a word is open. */
  public void setVietnameseMode(Telex.Mode mode) {
    if (telexKeys.mode() != mode) telexKeys = new Telex(mode);
  }

  public Telex.Mode vietnameseMode() {
    return telexKeys.mode();
  }

  private boolean vni() {
    return telex && telexKeys.mode() == Telex.Mode.VNI;
  }

  /** Whether an apostrophe inside a word is one of its letters, as in English, French, and Italian. */
  public void setApostrophes(boolean value) {
    apostrophes = value;
  }

  public boolean isApostrophes() {
    return apostrophes;
  }

  public boolean isEnabled() {
    return enabled;
  }

  /** Vietnamese: whether a word typed without marks takes the most likely marks at a space. */
  public void setAutoTone(boolean value) {
    autoTone = value;
  }

  /** Whether the strip predicts the next word after a space. */
  public void setPredictions(boolean value) {
    predictions = value;
  }

  /** Null in fields that must not be learned from. */
  public void setLearner(Learner value) {
    learner = value;
    if (value == null) lesson = null;
  }

  public void setListener(Listener value) {
    listener = value;
  }

  private void tell(Suggestions value) {
    pending = null;
    told = value;
    listener.suggestions(value);
  }

  /** Another field opens. */
  public void open(boolean allowed) {
    fixes.clear();
    reset(allowed);
  }

  public void reset(boolean allowed) {
    generation++;
    touched = null;
    enabled = allowed;
    forgetLetters();
    previous = "";
    before = "";
    attached = false;
    follows = null;
    expected = List.of();
    ready = null;
    last = null;
    edited = false;
    late = null;
    blocked = false;
    plainLetters = 0;
    composeStart = -1;
    predicting = false;
    predictCursor = -1;
    unswipe();
    refused = "";
    emoji = null;
    clearRun();
    clearUndo();
    tell(Suggestions.NONE);
  }

  /** Whether a word is open. */
  public boolean composing() {
    return word.length() > 0;
  }

  /**
   * The letter keys typed so far in this word, "" where a new word starts, or null when that is not
   * known or must not be, as in passwords. Reads only this session, never the editor, so a
   * touch can ask for it. Also null in VNI: what would be expected after these keys are Telex keys.
   *
   * <p>shortcut: where words are not composed the first letter of each gets plain areas; keep {@link #follows} there
   * too if that bothers anybody.
   */
  public String typedKeys() {
    if (vni()) return null;
    if (!enabled && !keyAreas) return null;
    if (swiped) return "";
    if (!enabled) return looseKeys();
    if (composing()) return telex ? keys.toString() : LetterModel.keys(word.toString().replaceAll("['\u2019]", ""));
    return blocked || follows == null ? null : "";
  }

  /** The same for a word that is written letter by letter, or null if its beginning was not typed here. */
  private String looseKeys() {
    String typed = runText().replaceAll("['\u2019]", "");
    int start = typed.length();
    while (start > 0 && Character.isLetter(typed.charAt(start - 1))) start--;
    return start == typed.length() || start == 0 && !runStarts ? null : LetterModel.keys(typed.substring(start));
  }

  /** The words likely to follow the previous one, best first; empty when nothing is known. */
  public List<String> expected() {
    return expected;
  }

  /** The word before the one being typed, or "". */
  String previousWord() {
    return swiped ? word.toString() : composing() ? previous : follows == null ? "" : follows;
  }

  /** The text before the word being typed, or before the next one, as far as it was read. */
  public String before() {
    return swiped ? before + word + " " : before;
  }

  /** The keys of the open word as typed, before Telex and with their capitals. */
  public String raw() {
    return telex ? raw.toString() : word.toString();
  }

  /** Whether the words typed without marks get them. */
  public boolean marks() {
    return telex && autoTone;
  }

  /** The word before the one being typed, where what follows may still change it; else null. */
  public Finished last() {
    return composing() && !swiped ? last : null;
  }

  /** Stops composing, for example because the cursor moved. The open word teaches nothing. */
  public void finish() {
    if (composing()) editor.finish();
    learn();
    reset(enabled);
  }

  /** The text is done as it stands, as when it is sent: the open word counts as finished. */
  public void done() {
    learn();
    teach(word.toString(), null);
    endPlainWord();
    finish();
  }

  /** Return or Send: the open word is corrected as a space would, then the text is done. */
  public void enter() {
    if (expand("")) {
      // Nothing is left to finish, and a field that keeps its text may still take the phrase back.
      follows = null;
      return;
    }
    if (composing() && (correction() != null || back(word.toString()) != null)) boundary("");
    done();
  }

  /** Notes what a finished word teaches; it counts once the user has typed on. */
  private void teach(String original, String correction) {
    lesson = null;
    if (learner == null || original.isEmpty()) return;
    learner.count(Tally.Event.WORD);
    if (correction != null) learner.count(Tally.Event.CORRECTED);
    if (loose(original)) return;
    if (swiped) {
      SwipeWords.Word written = choices.get(0);
      boolean same = original.equals(cased(written.text()));
      lesson = new Lesson(same ? written.text() : original, !same || written.listed(), null, new int[0], new int[0]);
      return;
    }
    // Without an answer in time nothing says that the word is new.
    boolean known = ready == null || ready.originalKnown();
    String meant = null;
    if (correction == null) {
      if ((ready != null && known) || learner.knows(original))
        meant = telex ? keys.toString() : LetterModel.keys(original);
    } else if (vni()) {
      // Where the correction has other letters, only a word without marks says which key was meant by which.
      if (VietnameseModel.fold(correction).equalsIgnoreCase(VietnameseModel.fold(original))) meant = keys.toString();
      else if (original.contentEquals(keys)) meant = ready.fixKeys();
    } else if (telex) {
      boolean same = correction.equalsIgnoreCase(raw.toString()) || VietnameseModel.fold(correction).contentEquals(keys);
      meant = same ? keys.toString() : ready.fixKeys();
    } else meant = LetterModel.keys(correction.replace("'", ""));
    if (meant != null && meant.length() != xs.size()) meant = null;
    int[] x = ints(xs), y = ints(ys);
    if (meant != null && vni()) {
      // Only the letters were tapped: the keys of the marks are made up and stay out.
      StringBuilder tapped = new StringBuilder();
      int n = 0;
      for (int i = 0; i < x.length; i++)
        if (x[i] != NO_TAP) {
          tapped.append(meant.charAt(i));
          x[n] = x[i];
          y[n++] = y[i];
        }
      meant = tapped.toString();
      x = Arrays.copyOf(x, n);
      y = Arrays.copyOf(y, n);
    }
    lesson = new Lesson(correction == null ? original : correction, known || correction != null, meant, x, y);
  }

  private void learn() {
    Lesson finished = lesson;
    lesson = null;
    if (finished == null || learner == null) return;
    if (!finished.kept().isEmpty()) {
      finished.kept().forEach(learner::kept);
      return;
    }
    learner.typed(finished.word(), finished.inDictionary());
    if (finished.keys() != null) learner.taps(finished.keys(), finished.x(), finished.y());
  }

  /** A word that was typed where words are not composed is over: it counts for the typing score like any other. */
  private void endPlainWord() {
    if (plainLetters > 0 && learner != null) learner.count(Tally.Event.WORD);
    plainLetters = 0;
  }

  /** Another letter: the word before is finished, unless a correction was taken back to go on with it. */
  private void learnBeforeLetter() {
    if (blocked && lesson != null && !lesson.kept().isEmpty()) lesson = null;
    learn();
  }

  private static int[] ints(List<Integer> values) {
    return values.stream().mapToInt(Integer::intValue).toArray();
  }

  /** Something was typed: a key tapped at this place, or a text that has none and gives {@link #NO_TAP}. */
  public void type(String value, int x, int y) {
    predicting = false;
    refused = "";
    leave();
    boolean apostrophe = apostrophes && composing() && !swiped && isApostrophe(value);
    boolean letters =
        apostrophe
            || value.codePoints().allMatch(Character::isLetter)
            || (telex && !vni() && Telex.composes(value));
    if (swiped && (letters || startsWord(value))) {
      if ((letters || vni()) && retone(value)) return;
      // A letter after a tone key may show that the key began a word. A digit is never a letter of one.
      String key = untoned == null || vni() ? null : toneKey;
      if (key != null) {
        // The tone key was no tone after all, but the first letter of this word.
        word.setLength(0);
        word.append(untoned);
        editor.composePlain(untoned);
      }
      boundary(" ");
      if (key != null) type(key, NO_TAP, NO_TAP);
    }
    if (!enabled) {
      if (swiped) {
        boundary(value);
        return;
      }
      clearUndo();
      if (!letters && expand(value)) return;
      if (letters || plainLetters > 0 && isApostrophe(value)) plainLetters++;
      else if (growing(value)) plainLetters = 0;
      else endPlainWord();
      commitNoted(value);
      offerShortcut();
      return;
    }
    if (!letters && !marksWord(value) && !staysLoose(value)) {
      boundary(value, x, y);
      return;
    }
    if (telex) {
      typeTelex(value, x, y);
      return;
    }
    clearUndo();
    learnBeforeLetter();
    late = null;
    if (!composing() && !blocked) {
      before = editor.before(128);
      // Inside a word nobody can tell what it was meant to be.
      blocked = !before.isEmpty() && Character.isLetter(before.codePointBefore(before.length()));
      attached = attached(before);
      previous = lastWord(before);
      keepLast();
    }
    if (blocked || word.length() + value.length() > LONGEST) {
      typeAsIs(value, word.toString());
      return;
    }
    if (!composing()) {
      int cur = editor.cursor();
      composeStart = cur >= 0 ? cur : -1;
      openRun("", composeStart);
    }
    word.append(value);
    value
        .codePoints()
        .forEach(
            cp -> {
              xs.add(apostrophe ? NO_TAP : x);
              ys.add(apostrophe ? NO_TAP : y);
            });
    if (editor.compose(word.toString())) request();
    else typeAsIs(value, word.substring(0, word.length() - value.length()));
  }

  /**
   * Writes a letter without composing. The word that it belongs to is left alone from here on.
   *
   * @param open what stands in the field for the open word, or ""
   */
  private void typeAsIs(String value, String open) {
    if (composing()) {
      if (replacing() && !open.isEmpty()) noteWord(open, open);
      editor.finish();
      clearWord();
    }
    blocked = true;
    commitNoted(value);
    offerShortcut();
  }

  // ---- Text replacement ----

  public void setReplacements(TextReplacements value) {
    if (value.isEmpty() && replacements.isEmpty()) return;
    replacements = value;
    shortcuts.clear();
    for (TextReplacements.Entry entry : value.entries()) shortcuts.add(shortcutKey(entry.shortcut()));
    lookAgain();
  }

  /** Not in passwords and number fields, over the lock screen or in the emoji search. */
  public void setReplacementsAllowed(boolean value) {
    if (value == replacementsAllowed) return;
    replacementsAllowed = value;
    lookAgain();
  }

  /** Not in passwords, addresses and the emoji search, nor over the lock screen. */
  public void setKeyAreas(boolean value) {
    keyAreas = value;
    if (!noting()) clearRun();
  }

  /** Whether what is typed outside of an open word is kept in {@link #run}. */
  private boolean noting() {
    return replacing() || keyAreas && !enabled;
  }

  /** The strip may have to offer something else now. */
  private void lookAgain() {
    if (!noting()) clearRun();
    if (composing()) publish();
    else offerShortcut();
  }

  /** Whether shortcuts are looked for. Where they are not, the field is asked nothing for them. */
  private boolean replacing() {
    return replacementsAllowed && !replacements.isEmpty();
  }

  private static String shortcutKey(String text) {
    return Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
  }

  private boolean mayGrow(String start) {
    String key = shortcutKey(start), next = shortcuts.ceiling(key);
    return next != null && next.startsWith(key);
  }

  /** Whether nothing that follows this belongs to what came before it: a space, a new line or Return. */
  private static boolean endsRun(String separator) {
    return separator.isEmpty()
        || separator.codePoints().anyMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
  }

  private static boolean startsToken(String before) {
    return before.isEmpty() || endsRun(before.substring(before.length() - 1));
  }

  private String runText() {
    return run.stream().map(Piece::text).collect(java.util.stream.Collectors.joining());
  }

  private String runKeys() {
    return run.stream().map(Piece::keys).collect(java.util.stream.Collectors.joining());
  }

  private void clearRun() {
    run.clear();
    runCursor = -1;
    runTakenBack = false;
    if (pending != null) tell(Suggestions.NONE);
  }

  /** Whether the cursor still stands right after the run. */
  private boolean atRun() {
    return runCursor >= 0 ? editor.cursor() == runCursor : editor.follows(runText());
  }

  /** Something that is no open word is about to be written. */
  private void startRun() {
    if (!run.isEmpty() && !atRun()) clearRun();
    if (run.isEmpty()) runStarts = startsToken(editor.before(1));
  }

  /** It has been written. */
  private void note(String value) {
    if (endsRun(value)) {
      clearRun();
      return;
    }
    run.add(new Piece(value, value));
    runCursor = editor.cursor();
  }

  private void commitNoted(String value) {
    boolean noted = noting() && !endsRun(value);
    if (noted) startRun();
    else clearRun();
    // The app may tell where the cursor is before this returns, and the run does not know of the value yet.
    boolean outer = writing;
    writing = true;
    try {
      editor.commit(value);
    } finally {
      writing = outer;
    }
    if (noted) note(value);
  }

  /** The open word, which starts after {@link #before}, stays in the field. */
  private void noteWord(String written, String typed) {
    if (run.isEmpty()) runStarts = startsToken(before);
    run.add(new Piece(written, typed));
    runCursor = editor.cursor();
  }

  /**
   * A word opens. The run goes on only if the word is right behind it.
   *
   * @param tail the end of what stood there that the word takes up again
   */
  private void openRun(String tail, int cursor) {
    if (run.isEmpty()) return;
    shorten(tail.length());
    if (!before.endsWith(runText()) || cursor >= 0 && runCursor >= 0 && cursor != runCursor) clearRun();
  }

  /** Takes so much off the end of the run. What is left of a part counts as typed as it stands. */
  private void shorten(int length) {
    while (length > 0 && !run.isEmpty()) {
      Piece end = run.remove(run.size() - 1);
      int taken = Math.min(length, end.text().length());
      String left = end.text().substring(0, end.text().length() - taken);
      if (!left.isEmpty()) run.add(new Piece(left, left));
      if (runCursor >= 0) runCursor -= taken;
      length -= taken;
    }
    if (run.isEmpty()) clearRun();
  }

  private void shortenRun() {
    if (run.isEmpty()) return;
    String text = runText();
    shorten(text.length() - text.offsetByCodePoints(text.length(), -1));
  }

  private Shortcut lookup(String text, String typed, boolean byText) {
    String phrase = byText ? replacements.expand(text) : null;
    if (phrase != null) return new Shortcut(text, typed, text, phrase);
    phrase = replacements.expand(typed);
    return phrase == null ? null : new Shortcut(text, typed, typed, phrase);
  }

  /**
   * The shortcut at the cursor: all that was typed since the last space, or else the open word alone, unless that is
   * only a part of something such as "@name" or "example.com". Null if there is none.
   */
  private Shortcut shortcut() {
    if (!replacing() || swiped) return null;
    String open = word.toString(), typed = raw();
    if (!run.isEmpty() && runStarts) {
      Shortcut whole = lookup(runText() + open, runKeys() + typed, !runTakenBack);
      if (whole != null) return whole;
    }
    if (open.isEmpty() || attached) return null;
    if (before.endsWith(".") && ENDINGS.contains(open.toLowerCase(Locale.ROOT))) return null;
    return lookup(open, typed, true);
  }

  /** Whether what was typed, with this after it, is a shortcut or the beginning of one. */
  private boolean growing(String separator) {
    if (!replacing() || swiped || endsRun(separator)) return false;
    String open = word.toString(), typed = raw();
    if (!run.isEmpty() && runStarts
        && (mayGrow(runText() + open + separator) || mayGrow(runKeys() + typed + separator))) return true;
    return !open.isEmpty() && !attached && (mayGrow(open + separator) || mayGrow(typed + separator));
  }

  /** What the strip shows for a shortcut: it as typed, the phrase, and the word that Telex made of it. */
  private static Suggestions offering(Shortcut found) {
    List<String> others = found.text().equals(found.keys()) ? List.of() : List.of(found.text());
    return new Suggestions(found.keys(), found.phrase(), others);
  }

  /** While no word is open, offers the phrase for what was typed since the last space. */
  private void offerShortcut() {
    if (composing()) return;
    Shortcut found = shortcut();
    if (found == null) {
      if (pending != null) tell(Suggestions.NONE);
      return;
    }
    emoji = null;
    tell(offering(found));
    pending = found;
  }

  /**
   * Writes out the shortcut at the cursor, if this separator ends it. It teaches and counts nothing, and Backspace
   * right after brings the shortcut back.
   *
   * @param separator what was typed after it, or "" for Return
   * @return whether that was done, together with the separator
   */
  private boolean expand(String separator) {
    if (!replacing() || !ends(separator) || growing(separator)) return false;
    Shortcut found = shortcut();
    boolean open = composing();
    if (found == null || !open && (!atRun() || editor.hasSelection())) return false;
    String written = found.phrase() + separator;
    // The open word alone is simply written over; anything before it has to be taken away.
    boolean over = open && found.text().equals(word.toString());
    if (!over && open && !editor.before(found.text().length()).equals(found.text())) return false;
    boolean done = true;
    writing = true;
    editor.beginBatch();
    try {
      if (over) {
        editor.commit(written);
        editor.finish();
      } else {
        if (open) editor.finish();
        done = exchange(found.text(), written);
      }
    } finally {
      editor.endBatch();
      writing = false;
    }
    if (!done) {
      if (open) clearWord();
      return false;
    }
    replaced(written);
    undoOriginal = found.literal();
    undoSuffix = written;
    undoCursor = editor.cursor();
    undoExpansion = true;
    boolean space = separator.equals(" ");
    follow(space ? lastWord(before) : "");
    if (space) predict(lastWord(before));
    return true;
  }

  /** The user chose in the strip between a shortcut, its phrase and the word. None of that teaches anything. */
  private void choose(Shortcut found, String value) {
    boolean open = composing();
    if (!open && (!atRun() || editor.hasSelection())) {
      clearRun();
      return;
    }
    String written = value + " ";
    writing = true;
    editor.beginBatch();
    try {
      if (open && found.text().equals(word.toString())) {
        editor.commit(written);
        editor.finish();
      } else {
        if (open) editor.finish();
        if (!exchange(found.text(), written)) editor.commit(" ");
      }
    } finally {
      editor.endBatch();
      writing = false;
    }
    replaced(written);
    follow(lastWord(value));
    predict(lastWord(value));
  }

  /** A shortcut is done with: nothing of it is left to finish, correct or take back. */
  private void replaced(String written) {
    clearWord();
    clearRun();
    clearUndo();
    lesson = null;
    late = null;
    last = null;
    blocked = false;
    plainLetters = 0;
    before = "";
    passed(editor.before(128));
  }

  // ---- Swipes ----

  /**
   * The word that one swiped now would follow, where that may still change; else null. An open word is taken as a
   * space would leave it, but it stays open: the swipe may still come to nothing.
   */
  public Finished beforeSwipeWord() {
    if (swiped) return finished(word.toString(), NO_TAP, NO_TAP);
    if (shortcut() != null) return null;
    if (!composing()) return last;
    String written = written();
    Finished done = finished(written, NO_TAP, NO_TAP);
    Back back = back(written);
    if (done == null || back == null) return done;
    return back.joined() ? null : done.as(written, without(before, last.text() + " ") + both(last, back, ""));
  }

  /** The text that a word swiped now would follow; an open word counts as in {@link #beforeSwipeWord}. */
  public String beforeSwipe() {
    if (swiped) return before();
    Shortcut found = shortcut();
    if (found != null) {
      String there = composing() ? before + word : editor.before(128);
      if (there.endsWith(found.text())) return without(there, found.text()) + found.phrase() + " ";
    }
    if (composing()) {
      String written = written();
      Back back = back(written);
      return back == null
          ? before + written + " "
          : without(before, last.text() + " ") + both(last, back, written) + " ";
    }
    before = editor.before(128);
    return needsSpace(before) ? before + " " : before;
  }

  /** The open word as a space would write it now. */
  private String written() {
    String correction = correction();
    return correction == null ? word.toString() : correction;
  }

  /**
   * Writes a swiped word. It stays open, so that Backspace takes it back as a whole and the strip can
   * exchange it, and the next word brings its own space.
   *
   * @param words what the swipe may stand for, best first
   * @param first whether the word starts with a capital, {@code all} whether it is all capitals
   * @param back what the best of them says about the word before, or null
   */
  public void swipe(List<SwipeWords.Word> words, boolean first, boolean all, Back back) {
    if (words.isEmpty()) return;
    words = withoutRefused(words);
    leave();
    boolean expanded = expand(" ");
    endPlainWord();
    if (!expanded && composing() && !swiped) boundary(" "); // The typed word before it is finished as by a space.
    learn();
    Finished earlier = beforeSwipeWord();
    boolean change =
        back != null
            && earlier != null
            && autocorrect
            && back.next().equals(words.get(0).text())
            // The answer about a typed word may have changed it since.
            && !matchCase(earlier.typed(), back.text()).equals(earlier.text());
    // Right after another swipe everything is known: asking the editor would keep the trail waiting.
    String known = swiped ? before + word : null;
    int stands = swiped && composeStart >= 0 ? composeStart + gap.length() + word.length() : -1;
    if (swiped) {
      teach(word.toString(), null);
      editor.finish();
      clearWord();
    }
    if (change) {
      String after = known == null ? " " : "", text = matchCase(earlier.typed(), back.text());
      editor.beginBatch();
      try {
        change = exchange(earlier.text() + after, text + after, lined(earlier.typed(), text, 0));
      } finally {
        editor.endBatch();
      }
      if (change) {
        if (learner != null) {
          learner.mistaken(earlier.text());
          learner.count(Tally.Event.CORRECTED);
        }
        lesson = null;
        if (stands >= 0) stands += text.length() - earlier.text().length();
        if (known != null) known = earlier.before() + text;
        remember(text, earlier.typed(), stands, earlier.before());
      }
    }
    clearPredictions();
    clearRun();
    clearUndo();
    late = null;
    last = null;
    blocked = attached = false;
    capital = first;
    capitals = all;
    String value = cased(words.get(0).text());
    if (known == null) before = editor.before(128);
    else {
      before = "";
      passed(known);
    }
    String space = needsSpace(before) ? " " : "";
    int cursor = stands >= 0 ? stands : editor.cursor();
    boolean open;
    editor.beginBatch();
    try {
      if (!space.isEmpty()) editor.commit(space);
      open = editor.composePlain(value);
      if (!open) editor.commit(value);
    } finally {
      editor.endBatch();
    }
    passed(space);
    if (!open) {
      passed(value);
      follow(lastWord(value));
      return;
    }
    generation++;
    previous = telex ? contextWord(before) : lastWord(before);
    forgetLetters();
    word.append(value);
    ready = null;
    composeStart = cursor;
    swiped = true;
    choices = List.copyOf(words);
    gap = space;
    refused = "";
    publish();
  }

  private String cased(String text) {
    return cased(text, capital, capitals);
  }

  private static String cased(String text, boolean first, boolean all) {
    if (all) return text.toUpperCase(Locale.ROOT);
    if (!first || IPHONE.matcher(text).lookingAt()) return text;
    return text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
  }

  /** The words of a swipe as they would be written. */
  public List<String> cased(List<SwipeWords.Word> words, boolean first, boolean all) {
    return words.stream().map(word -> cased(word.text(), first, all)).distinct().collect(java.util.stream.Collectors.toList());
  }

  /** Tells the strip again what it showed before the guesses of a swipe that came to nothing. */
  public void showAgain() {
    Shortcut kept = pending;
    tell(told);
    pending = kept;
  }

  /** Whether a word swiped now puts a space before itself. After an open word comes one that finishes it. */
  public boolean bringsSpace() {
    return swiped || shortcut() != null || !composing() && needsSpace(before);
  }

  /** How much better than the next word, as a log, one that was just taken back must be to come again. */
  private static final double SURELY = 5;

  /** Who takes a swiped word back and swipes about the same again means another one. */
  private List<SwipeWords.Word> withoutRefused(List<SwipeWords.Word> words) {
    boolean here = !refused.isEmpty() && editor.cursor() == refusedCursor;
    if (!here || words.size() < 2 || !words.get(0).text().equalsIgnoreCase(refused)) return words;
    if (words.get(0).score() - words.get(1).score() > SURELY) return words;
    List<SwipeWords.Word> others = new ArrayList<>(words);
    others.add(1, others.remove(0));
    return others;
  }

  /** Whether a swiped word needs a space between it and the text before. */
  static boolean needsSpace(String before) {
    if (before.isEmpty()) return false;
    int last = before.codePointBefore(before.length());
    if (Character.isWhitespace(last) || Character.isSpaceChar(last)) return false;
    if (last == '"' || last == '\'') {
      // A quotation mark after a space opens a quotation, which the word then starts.
      return before.length() > 1 && !Character.isWhitespace(before.charAt(before.length() - 2));
    }
    return "([{<\u201c\u2018\u00ab\u201e/\\@#_-~^=+*&$\u20ac\u00a3\u00a5\u20ab".indexOf(last) < 0;
  }

  /** Whether a digit or a sign starts something new after a swiped word, so that it needs a space. */
  private static boolean startsWord(String value) {
    int first = value.codePointAt(0);
    return Character.isDigit(first) || "([{\u201c\u00ab@#$\u20ab".indexOf(first) >= 0;
  }

  /**
   * A tone key right after a swiped syllable changes its tone, as Telex would: "chao" and F make
   * "chào". Should the next key show that a new word starts with it, {@link #type} takes that back.
   */
  private boolean retone(String value) {
    String tones = vni() ? "123450" : "sfrxjzw";
    if (!telex || value.length() != 1 || tones.indexOf(Character.toLowerCase(value.charAt(0))) < 0) return false;
    String from = word.toString(), to = new Telex(telexKeys.mode()).type(from, value);
    Telex.Word parts = Telex.parse(to.toLowerCase(Locale.ROOT));
    if (to.equals(from + value) || to.equals(from) || !Telex.sounds(parts.base(), parts.tone(), true)) return false;
    if (untoned == null) untoned = from;
    toneKey = value;
    word.setLength(0);
    word.append(to);
    editor.composePlain(to);
    publish();
    return true;
  }

  private void unswipe() {
    swiped = false;
    choices = List.of();
    gap = "";
    untoned = toneKey = null;
  }

  /**
   * Whether Telex may go on with a word that has this in it: a Latin letter, or a mark that is written on its own
   * after one. Other marks belong to other scripts, or to an emoji such as ❤️.
   */
  private static boolean isWordChar(int cp) {
    return Character.isLetter(cp)
        ? Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN
        : Character.UnicodeBlock.of(cp) == Character.UnicodeBlock.COMBINING_DIACRITICAL_MARKS;
  }

  private void typeTelex(String value, int x, int y) {
    clearUndo();
    learnBeforeLetter();
    late = null;
    boolean started = !composing();
    String tail = "";
    if (started) {
      forgetLetters();
      // Picks up the word left of the cursor, so marks can still be added after a backspace or
      // when an editor drops the previous composing span. Skip tail pickup over active selections.
      boolean selected = editor.hasSelection();
      before = editor.before(128);
      int start = wordStart(before);
      if (!selected) {
        tail = before.substring(start);
        before = before.substring(0, start);
      }
      attached = attached(before);
      previous = contextWord(before);
      keepLast();
      if (!tail.isEmpty()) {
        if (!takenUp(tail, start)) {
          commitNoted(value);
          offerShortcut();
          return;
        }
        word.append(tail);
        raw.append(tail);
        addKeys(tail, NO_TAP, NO_TAP);
        edited = true;
      }
    }
    String prevWord = word.toString();
    String next = telexKeys.type(prevWord, value);
    raw.append(value);
    boolean digit = vni() && Telex.isVniKey(value), marks = digit && telexKeys.canApply(prevWord, value);
    if (marks && next.endsWith(value)) {
      takeBack(next, value, tail);
      return;
    }
    // A digit is no letter: it has no key, whether it marked the word or stays in it.
    if (marks) keepKeys(next);
    else if (!digit) addKeys(value, x, y);
    if (next.codePointCount(0, next.length()) >= 48) {
      if (started && !tail.isEmpty()) clearWord();
      else finish();
      clearRun();
      editor.commit(value);
      return;
    }
    if (started) {
      int cur = editor.cursor();
      composeStart = cur >= 0 ? Math.max(0, cur - tail.length()) : -1;
      openRun(tail, composeStart);
    }
    word.setLength(0);
    word.append(next);
    if (started && !tail.isEmpty()) {
      editor.beginBatch();
      try {
        if (!editor.deleteBefore(tail.length())) {
          clearWord();
          clearRun();
          editor.commit(value);
          return;
        }
        if (!editor.compose(next)) {
          // Editor rejected composing spans after deleting the tail: commit the transformed word.
          editor.commit(next);
          if (replacing()) noteWord(next, raw.toString());
          clearWord();
          offerShortcut();
          return;
        }
      } finally {
        editor.endBatch();
      }
    } else if (!editor.compose(next)) {
      // Editor rejected setComposingText: fall back to replacing via commitText so Telex never
      // drops keystrokes or loses Vietnamese transformations.
      boolean written = true;
      editor.beginBatch();
      try {
        if (!started && !prevWord.isEmpty()) {
          editor.finish();
          written = editor.deleteBefore(prevWord.length());
          editor.commit(written ? next : value);
        } else {
          editor.commit(next);
        }
      } finally {
        editor.endBatch();
      }
      if (!written) clearRun();
      else if (replacing()) noteWord(next, raw.toString());
      clearWord();
      offerShortcut();
      return;
    }
    request();
  }

  /** Where the word starts that ends this text, or its length where none does. */
  private static int wordStart(String text) {
    int start = text.length();
    while (start > 0 && isWordChar(text.codePointBefore(start))) start = text.offsetByCodePoints(start, -1);
    return start;
  }

  /** Whether a word that stands before the cursor may be gone on with: all of it was read, and it is one syllable. */
  private static boolean takenUp(String tail, int start) {
    return (start > 0 || tail.length() < 128) && tail.length() <= 24 && Telex.continues(tail);
  }

  /** Whether a VNI digit marks the open word, or the one before the cursor, which it then takes up again. */
  private boolean marksWord(String value) {
    if (!vni() || !Telex.isVniKey(value)) return false;
    if (composing()) return telexKeys.canApply(word.toString(), value);
    if (editor.hasSelection()) return false;
    String there = editor.before(128);
    int start = wordStart(there);
    String tail = there.substring(start);
    return takenUp(tail, start) && telexKeys.canApply(tail, value);
  }

  /**
   * Whether a VNI digit that marks nothing stays in the open word: one of its letters is likely wrong, "quta1", and
   * what the digits want tells which word was meant. Only where typos are fixed.
   */
  private boolean staysLoose(String value) {
    return vni() && autocorrect && composing() && !swiped && !attached && Telex.isVniKey(value) && !value.equals("0")
        && word.codePoints().filter(Character::isLetter).limit(2).count() == 2;
  }

  /** Whether a word holds a VNI digit that marks nothing. It is not learned from. */
  private static boolean loose(String word) {
    return word.chars().anyMatch(Character::isDigit);
  }

  /**
   * A mark that was taken back leaves its digit behind the word, which is done then as with any number: "a44" is
   * "a4".
   *
   * @param tail what stood there of the word, if the digit took it up
   */
  private void takeBack(String next, String value, String tail) {
    String typed = raw.toString();
    if (replacing() && !tail.isEmpty()) {
      int cursor = editor.cursor();
      openRun(tail, cursor >= 0 ? cursor - tail.length() : -1);
    }
    boolean written = tail.isEmpty();
    writing = true;
    editor.beginBatch();
    try {
      written = written || editor.deleteBefore(tail.length());
      editor.commit(written ? next : value);
      editor.finish();
    } finally {
      editor.endBatch();
      writing = false;
    }
    if (learner != null && !(replacing() && mayGrow(typed))) learner.count(Tally.Event.WORD);
    if (!written) clearRun();
    else if (replacing()) {
      noteWord(next, typed);
      runTakenBack = true;
    }
    clearWord();
    last = null;
    follows = null;
    passed(written ? next : value);
    offerShortcut();
  }

  /** The keys behind letters that were just typed; an accent from a long press has no tap of its own. */
  private void addKeys(String value, int x, int y) {
    boolean tapped = value.length() == 1 && TelexKeys.letters(value.toLowerCase(Locale.ROOT));
    String added = Telex.keys(value);
    if (vni()) added = added.replaceAll("[0-9]", "");
    keys.append(added);
    for (int i = 0; i < added.length(); i++) {
      xs.add(tapped ? x : NO_TAP);
      ys.add(tapped ? y : NO_TAP);
    }
  }

  /** After a Backspace: the keys of what is left, with the taps that still belong to them. */
  private void keepKeys(String left) {
    String before = keys.toString();
    List<Integer> x = new ArrayList<>(xs), y = new ArrayList<>(ys);
    keys.setLength(0);
    xs.clear();
    ys.clear();
    addKeys(left, NO_TAP, NO_TAP);
    for (int i = 0, from = 0; i < keys.length() && from < before.length(); i++)
      if (keys.charAt(i) == before.charAt(from)) {
        xs.set(i, x.get(from));
        ys.set(i, y.get(from++));
      }
  }

  /** Asks the engine about the open word and shows what is known until it answers. */
  private void request() {
    ready = null;
    publish();
    long token = ++generation;
    String snapshot = word.toString();
    Consumer<Result> answer =
        result -> {
          if (token == generation && composing()) {
            ready = result;
            publish();
          } else if (late != null && late.token() == token) correctLate(result);
        };
    if (telex) engine.request(snapshot, keys.toString(), previous, ints(xs), ints(ys), answer);
    else engine.request(snapshot, previous, ints(xs), ints(ys), answer);
  }

  /** What the open word stands for as it was meant, or else as it was typed. */
  private EmojiWords.Found emojiFor(String typed) {
    if (attached) return null;
    String meant = ready == null || swiped ? typed : ready.written(typed);
    EmojiWords.Found found = engine.emoji(before, meant);
    // A word that becomes another one is only that: "I'll" is not ill, and "của" no crab, although "cua" is one.
    return found != null || meant.equals(typed) || correction() != null ? found : engine.emoji(before, typed);
  }

  /** What the word stands for that was just finished with a space. */
  private EmojiWords.Found emojiAfter() {
    if (!before.endsWith(" ")) return null;
    int end = before.length() - 1, start = end;
    while (start > 0 && Character.isLetter(before.codePointBefore(start))) start = before.offsetByCodePoints(start, -1);
    return start == end ? null : engine.emoji(before.substring(0, start), before.substring(start, end));
  }

  private String offered() {
    return emoji == null ? null : emoji.emoji();
  }

  /**
   * What the strip offers next to the typed word and its correction, which take two of its three places.
   *
   * @param first comes before what the engine has, unless there is a correction; or null
   */
  private List<String> others(String typed, String correction, String first) {
    List<String> others = new ArrayList<>();
    if (correction == null && first != null) others.add(first);
    Set<String> shown = new HashSet<>();
    for (String one : new String[] {typed, correction, first}) if (one != null) shown.add(one.toLowerCase(Locale.ROOT));
    int room = correction == null ? 2 : 1;
    for (Candidate c : ready == null ? List.<Candidate>of() : ready.candidates()) {
      String text = matchCase(typed, c.text());
      if (others.size() < room && shown.add(text.toLowerCase(Locale.ROOT))) others.add(text);
    }
    return List.copyOf(others);
  }

  /** Tells the strip what to show for the open word. */
  private void publish() {
    String typed = word.toString();
    if (typed.isEmpty()) {
      emoji = null;
      tell(Suggestions.NONE);
      return;
    }
    Shortcut found = shortcut();
    if (found != null) {
      emoji = null;
      tell(offering(found));
      return;
    }
    emoji = emojiFor(typed);
    if (swiped) {
      Set<String> others = new LinkedHashSet<>();
      if (untoned != null) others.add(untoned);
      for (SwipeWords.Word choice : choices) others.add(cased(choice.text()));
      others.remove(typed);
      tell(
          new Suggestions(
              "", null, others.stream().limit(3).collect(java.util.stream.Collectors.toList()), offered()));
      return;
    }
    if (telex) {
      // The keys as typed go on the left, in quotes, so Telex can be undone for a foreign word.
      // The middle shows what space commits: a correction (highlighted), else the composed word
      // when Telex changed the keys, else the model's best syllable.
      String literalKeys = raw.toString(), correction = correction();
      // When the keys themselves are the correction ("test" for "tét"), the left keeps the word.
      boolean literal =
          !literalKeys.isEmpty() && !literalKeys.equals(typed) && !literalKeys.equals(correction);
      List<String> others = others(typed, correction, literal ? typed : null);
      tell(new Suggestions(literal ? literalKeys : typed, correction, others, offered()));
      return;
    }
    String best = bestCorrection(), correction = best == null ? null : correction();
    // Where words are not corrected, the best guess is still the first to choose from.
    tell(new Suggestions(typed, correction, others(typed, correction, best), offered()));
  }

  /** The user has chosen a word in the strip, which takes the place of the open one. False if none is open. */
  public boolean pick(String value) {
    if (touched != null && !value.isEmpty()) {
      giveBack(value);
      return true;
    }
    if (value.isEmpty()) return false;
    Shortcut found = composing() ? shortcut() : pending;
    if (found != null) {
      choose(found, value);
      return true;
    }
    if (!composing()) return false;
    if (learner != null && swiped) {
      for (SwipeWords.Word choice : choices)
        if (cased(choice.text()).equals(value)) {
          learner.preferred(choice.text(), choice.listed());
          break;
        }
    } else if (learner != null && !loose(word.toString())) {
      boolean typed = value.equalsIgnoreCase(word.toString()) || value.equalsIgnoreCase(raw.toString());
      // Choosing the typed word over a correction, or the plain keys over Telex, teaches it.
      if (typed && (correction() != null || !value.equalsIgnoreCase(word.toString()))) learner.chosen(value);
      else {
        if (!typed && value.equals(bestCorrection())) learner.mistaken(bare(word.toString()));
        learner.typed(value, !typed || ready == null || ready.originalKnown());
      }
    }
    if (learner != null) learner.count(Tally.Event.WORD);
    writing = true;
    editor.beginBatch();
    try {
      editor.commit(value + " ");
      editor.finish();
    } finally {
      editor.endBatch();
      writing = false;
    }
    clearWord();
    clearRun();
    last = null; // A word chosen by hand stays.
    passed(value + " ");
    blocked = false;
    clearUndo();
    follow(lastWord(value));
    predict(lastWord(value));
    return true;
  }

  /** Inserts a predicted next word with a space, then predicts the one after it. */
  public boolean pickPrediction(String value) {
    if (composing() || !predicting || value.isEmpty()) return false;
    if (left(editor.cursor(), predictCursor)) {
      clearPredictions();
      return false;
    }
    predicting = false;
    last = null;
    if (learner != null) learner.count(Tally.Event.WORD);
    clearRun();
    editor.commit(value + " ");
    passed(value + " ");
    blocked = false;
    clearUndo();
    generation++;
    follow(lastWord(value));
    predict(lastWord(value));
    return true;
  }

  /**
   * Writes the emoji that the strip offers: in place of the open word and of what belongs to it before that, as on
   * iOS, or after a word that is done and a phrase that stays.
   *
   * @return the emoji, or null where none is offered any more
   */
  public String pickEmoji() {
    boolean open = composing();
    if (emoji == null || touched != null || !open && !predicting) return null;
    if (!open && left(editor.cursor(), predictCursor)) {
      clearPredictions();
      return null;
    }
    if (open && editor.hasSelection()) {
      finish(); // The emoji would take the place of what is selected.
      return null;
    }
    EmojiWords.Found found = emoji;
    String text = found.emoji() + " ", phrase = "";
    if (open && found.stays()) boundary(" ");
    else if (open) phrase = before.substring(before.length() - found.before());
    learn();
    writing = true;
    editor.beginBatch();
    try {
      editor.commit(text);
      editor.finish();
      if (!phrase.isEmpty() && exchange(phrase + text, text)) cut(phrase);
    } finally {
      editor.endBatch();
      writing = false;
    }
    clearWord();
    clearRun();
    last = null;
    late = null;
    passed(text);
    blocked = false;
    clearUndo();
    follow("");
    return found.emoji();
  }

  /** Remembers the word that the next one follows, while the cursor stays here. */
  private void follow(String finished) {
    follows = finished;
    expected = List.of();
    followsCursor = editor.cursor();
  }

  private void predict(String previousWord) {
    if (!enabled || !predictions || previousWord.isEmpty()) return;
    long token = ++generation;
    engine.request(
        "",
        previousWord,
        new int[0],
        new int[0],
        result -> {
          if (token != generation || !enabled || composing()) return;
          // By now the space may be deleted, the word be selected, or the cursor be elsewhere.
          int cursor = editor.cursor();
          if (left(cursor, followsCursor)) return;
          if (!telex)
            expected =
                result.candidates().stream()
                    .map(Candidate::text)
                    .collect(java.util.stream.Collectors.toList());
          List<String> words = new ArrayList<>();
          Set<String> seen = new HashSet<>();
          for (Candidate c : result.candidates()) {
            String text = c.text();
            if (text.isEmpty()
                || !text.codePoints()
                    .allMatch(cp -> Character.isLetter(cp) || cp == '\'' || cp == '\u2019')) continue;
            if (seen.add(text.toLowerCase(Locale.ROOT))) words.add(text);
            if (words.size() == 3) break;
          }
          emoji = emojiAfter();
          if (words.isEmpty() && emoji == null) return;
          predicting = true;
          predictCursor = cursor;
          tell(new Suggestions("", null, List.copyOf(words), offered()));
        });
  }

  private void clearPredictions() {
    if (!predicting) return;
    predicting = false;
    predictCursor = -1;
    generation++;
    emoji = null;
    tell(Suggestions.NONE);
  }

  /** What the open word becomes at the next boundary, or null if it stays as it is. */
  private String correction() {
    if (attached || swiped || !composing()) return null;
    if (before.endsWith(".") && ENDINGS.contains(word.toString().toLowerCase(Locale.ROOT))) return null;
    if (learner != null && learner.knows(bare(word.toString()))) return null;
    String typed = word.toString(), correction;
    if (telex) {
      String fix = autocorrect && ready != null ? ready.fix() : null, marked = autoTone && ready != null ? ready.marked() : null;
      // Without auto-correct a word gets its marks, but no other letters.
      boolean only = marked != null && VietnameseModel.fold(marked).equals(typed.toLowerCase(Locale.ROOT));
      if (only || (marked != null && fix != null)) correction = matchCase(typed, marked);
      else if (fix == null) correction = null;
      // The keys as typed have the right capitals, but "iphone" gets one inside.
      else if (fix.equals(raw.toString().toLowerCase(Locale.ROOT))) correction = raw.toString();
      else correction = matchCase(typed, fix);
    } else correction = autocorrect ? bestCorrection() : null;
    return typed.equals(correction) ? null : correction;
  }

  /** The word without the apostrophes at its end, which may be a closing quote. */
  private String bare(String typed) {
    int end = typed.length();
    while (apostrophes && end > 0 && isApostrophe(typed.substring(end - 1, end))) end--;
    return typed.substring(0, end);
  }

  private static boolean isApostrophe(String value) {
    return value.equals("'") || value.equals("\u2019");
  }

  /**
   * Whether a word that starts right after this text is only a part of something that no
   * dictionary has: "4th", "@name", "some/path", "example.com".
   */
  private static boolean attached(String before) {
    if (before.isEmpty()) return false;
    int end = before.length() - 1, start = end;
    char last = before.charAt(end);
    if (Character.isDigit(last) || JOINTS.indexOf(last) >= 0) return true;
    while (start > 0 && !Character.isWhitespace(before.charAt(start - 1))) start--;
    String joined = before.substring(start, end);
    if (last == '.')
      return joined.equalsIgnoreCase("www")
          || joined.codePoints().anyMatch(c -> c == '.' || JOINTS.indexOf(c) >= 0);
    return isApostrophe(before.substring(end))
        && !joined.isEmpty()
        && Character.isLetterOrDigit(before.charAt(end - 1));
  }

  /** What joins letters into names, addresses and paths rather than ends a word. */
  private static final String JOINTS = "@#_/\\=&~^$%+<|";
  /** Ends of addresses and files, right after a dot. */
  private static final Set<String> ENDINGS =
      Set.of(
          ("com net org edu gov info biz vn io co uk us eu de fr jp kr cn sg au ca in me tv ai app dev gg xyz"
                  + " js ts py java cpp cs go rs rb php html htm css json xml yml md txt csv sql sh log pdf doc docx"
                  + " xls xlsx ppt pptx png jpg jpeg gif svg webp mp mov avi mkv wav zip rar exe apk ipa iso")
              .split(" "));

  /** Whether what was typed after a word ends it, so that the word stands on its own. */
  private static boolean ends(String separator) {
    return separator.isEmpty()
        || !(Character.isDigit(separator.charAt(0))
            || isApostrophe(separator)
            || JOINTS.indexOf(separator.charAt(0)) >= 0);
  }

  /** The longest word that is composed. */
  private static final int LONGEST = 48;
  /** How likely a candidate must be to count as what was meant, and by how much more than any other. */
  private static final float LIKELY = 0.185f, CLEARLY = 0.02f;
  /** By how much more than a typed word that is right as it is. */
  private static final float RATHER = 0.1f;

  /**
   * What the typed word was meant to be, with its capitals, or null. If the engine has no fix for it, one of its
   * candidates may still tell.
   */
  private String bestCorrection() {
    String typed = word.toString(), bare = bare(typed);
    if (ready == null || ready.fix() == null) return bare.equals(typed) ? engineCorrection() : null;
    String fix = matchCase(bare, ready.fix());
    // "don'" is on its way to "don't"; other apostrophes at the end are quotes.
    if (!fix.replace('\'', '\u2019').startsWith(typed.replace('\'', '\u2019')))
      fix += typed.substring(bare.length());
    return fix.equals(typed) ? null : fix;
  }

  private String engineCorrection() {
    if (ready == null) return null;
    String typed = word.toString();
    // A word that exists can only have the wrong marks, and only if it is known to be likelier with others.
    boolean exists = ready.originalKnown();
    float least = LIKELY, own = -1;
    for (Candidate c : ready.candidates()) if (c.text().equalsIgnoreCase(typed)) own = Math.max(own, c.confidence());
    if (exists && own < 0) return null;
    if (exists) least = Math.max(LIKELY, own + RATHER);
    List<Candidate> likely = new ArrayList<>();
    for (Candidate c : ready.candidates()) {
      boolean marks = accentsOnly(typed, c.text());
      if (c.confidence() >= least && (marks ? typed.length() > 1 : !exists && slip(typed, c.text()))) likely.add(c);
    }
    if (likely.isEmpty()) return null;
    likely.sort((one, other) -> Float.compare(other.confidence(), one.confidence()));
    String best = likely.get(0).text();
    for (Candidate next : likely) {
      if (next.text().equalsIgnoreCase(best)) continue;
      // Which marks a word has, the engine knows. Between two different words it has to be sure.
      boolean marks = accentsOnly(typed, best) && accentsOnly(typed, next.text());
      if (!marks && likely.get(0).confidence() - next.confidence() < CLEARLY) return null;
      break;
    }
    return matchCase(typed, best);
  }

  /** Whether one key went wrong. Of two letters nearly every other word is only one key away. */
  private static boolean slip(String typed, String meant) {
    return typed.length() > 2 && oneEdit(typed, meant);
  }

  private void boundary(String separator) {
    boundary(separator, NO_TAP, NO_TAP);
  }

  /**
   * Finishes the open word, and the one before it where this one tells what was meant.
   *
   * @param x where the separator was tapped
   */
  private void boundary(String separator, int x, int y) {
    if (expand(separator)) return;
    // While a longer shortcut may still come, the word is only a part of it: it stays as it is and teaches nothing.
    boolean growing = growing(separator);
    boolean ends = ends(separator), space = separator.equals(" ");
    String original = word.toString(), typedKeys = raw.toString(), correction = ends && !growing ? correction() : null;
    String replacement = correction == null ? original : correction;
    Finished earlier = last, finished = space ? finished(replacement, x, y) : null;
    Back back = ends && !growing ? back(replacement) : null;
    boolean unanswered =
        composing() && !swiped && ready == null && ends && !growing && !attached && !separator.isEmpty();
    long token = generation;
    learn();
    if (growing) lesson = null;
    else teach(original, original.equals(replacement) ? null : replacement);
    boolean noted = replacing() && !endsRun(separator), open = composing();
    if (!noted || swiped) clearRun(); // A swiped word was not typed.
    else if (!open) startRun();
    String followed = follows;
    // A text that is sent or ends here needs no line.
    boolean line = !original.equals(replacement) && !separator.isEmpty();
    writing = true;
    editor.beginBatch();
    try {
      if (line && back == null) editor.commit(replacement + separator, lined(original, replacement, 0));
      else {
        editor.commit(replacement + separator);
        editor.finish();
      }
      if (back != null
          && !exchange(
              earlier.text() + " " + replacement + separator,
              both(earlier, back, replacement) + separator,
              separator.isEmpty() ? new int[0] : lined(earlier, back, original, replacement))) back = null;
    } finally {
      editor.endBatch();
      writing = false;
    }
    if (noted && !swiped) {
      if (back != null) clearRun(); // The word before changed with this one.
      else {
        if (open) noteWord(replacement, telex ? typedKeys : original);
        note(separator);
      }
    }
    clearWord();
    blocked = false;
    clearUndo();
    settle(original, replacement, separator, finished, earlier, back);
    late = unanswered ? new Late(token, original, typedKeys, separator, editor.cursor(), earlier) : null;
    // A digit or an apostrophe may be the middle of a word; after a space or a comma a new one starts.
    if (!replacement.isEmpty()) follow(space ? lastWord(before) : "");
    else if (!space || followed != null) follow(space ? followed : "");
    if (!separator.isEmpty() && (Character.isDigit(separator.codePointBefore(separator.length()))
        || separator.endsWith("'") || separator.endsWith("\u2019"))) follows = null;
    if (space && !replacement.isEmpty()) predict(lastWord(before));
    offerShortcut();
  }

  /**
   * The open word as it may still change once the next one is known, or null for one that has to stay: the
   * user's own words, a name, and whatever they corrected by hand.
   */
  private Finished finished(String written, int x, int y) {
    if (!composing() || attached || edited || !(autocorrect || autoTone)) return null;
    // Looking at a typed word again reads its keys as Telex.
    if (vni() && !swiped) return null;
    if (learner != null && learner.knows(bare(written))) return null;
    if (swiped)
      return untoned != null || capital && !EnglishFixer.starts(before) || capitals
          ? null
          : new Finished(written, written, "", new int[0], new int[0], before, x, y, choices);
    String typed = word.toString(), letters = telex ? keys.toString() : typed.replaceAll("['\u2019]", "");
    long capitals = typed.codePoints().filter(Character::isUpperCase).count();
    boolean starts = Character.isUpperCase(typed.codePointAt(0)) && EnglishFixer.starts(before);
    if (capitals > (starts ? 1 : 0) || !KeyTree.isKeySequence(letters.toLowerCase(Locale.ROOT))) return null;
    int[] tapX = new int[letters.length()], tapY = new int[letters.length()];
    // An apostrophe has no key among the letters.
    for (int i = 0, n = 0; i < xs.size(); i++) {
      if (!telex && isApostrophe(typed.substring(i, i + 1))) continue;
      if (n == tapX.length) return null;
      tapX[n] = xs.get(i);
      tapY[n++] = ys.get(i);
    }
    return new Finished(written, typed, letters.toLowerCase(Locale.ROOT), tapX, tapY, before, x, y, List.of());
  }

  /** What the word before becomes when this one is written after it, or null to leave it. */
  private Back back(String written) {
    Back back = ready == null || last == null || swiped || attached ? null : ready.back();
    boolean wanted = back != null && (back.marks() ? autoTone : autocorrect);
    return wanted && back.next().equalsIgnoreCase(written) ? back : null;
  }

  /** The word before as it should have been, with the next one, which may be a part of it. */
  private static String both(Finished earlier, Back back, String next) {
    String text = matchCase(earlier.typed(), back.text());
    return back.joined() ? text : text + " " + next;
  }

  /** Puts another text in place of the one before the cursor, if that is still what it should be. */
  private boolean exchange(String from, String to, int... lined) {
    if (!editor.before(from.length()).equals(from) || !editor.deleteBefore(from.length())) return false;
    editor.commit(to, lined);
    return true;
  }

  /** The part of a text to underline: a changed word, unless it only got its marks, capitals or apostrophe. */
  private int[] lined(String typed, String written, int at) {
    String letters = VietnameseModel.fold(written).replaceAll("['\u2019]", "");
    boolean same = letters.equalsIgnoreCase(typed.replaceAll("['\u2019]", ""));
    return same ? new int[0] : new int[] {at, at + written.length()};
  }

  private int[] lined(Finished earlier, Back back, String typed, String written) {
    String text = both(earlier, back, written);
    int first = back.joined() ? text.length() : text.length() - written.length() - 1;
    int[] one = lined(earlier.typed(), text.substring(0, first), 0);
    int[] two = back.joined() || typed.equals(written) ? new int[0] : lined(typed, written, first + 1);
    int[] all = Arrays.copyOf(one, one.length + two.length);
    System.arraycopy(two, 0, all, one.length, two.length);
    return all;
  }

  /** Keeps what a changed word was typed as, and after which word it stands. */
  private void remember(String text, String typed, int end, String before) {
    fixes.removeIf(old -> end >= 0 && old.end() == end);
    fixes.add(new Fixed(text, typed, end, wordBefore(before)));
    if (fixes.size() > FIXES) fixes.remove(0);
    undoFixes++;
  }

  /** The hash of the last word of a text: enough to compare, and nothing more of the text is kept. */
  private static int wordBefore(String text) {
    return contextWord(text).toLowerCase(Locale.ROOT).hashCode();
  }

  private static final int FIXES = 40;
  /** How far a changed word may have moved since, and how much of the text around the cursor is read. */
  private static final int MOVED = 400, AROUND = 60;

  private static boolean wholeWord(String text, int start, int end) {
    return (start == 0 || !Character.isLetterOrDigit(text.codePointBefore(start)))
        && (end == text.length() || !Character.isLetterOrDigit(text.codePointAt(end)));
  }

  /** Where a changed word stands around the cursor, as the letters before and after it; null if it does not. */
  private static int[] around(Fixed fixed, String before, String after) {
    String text = before + after, word = fixed.text();
    for (int i = text.indexOf(word); i >= 0 && i <= before.length(); i = text.indexOf(word, i + 1)) {
      int end = i + word.length();
      if (end >= before.length() && wholeWord(text, i, end))
        return new int[] {before.length() - i, end - before.length()};
    }
    return null;
  }

  /**
   * Whether the word at the cursor is the changed one although it stands elsewhere now, or nobody knows where that
   * stood: text may have come before it since. Not if the same word is there a second time and may be meant as
   * well. In "the cat teh" only the last word was changed, and touching the first must not offer "teh".
   *
   * @param place where the word stands around the cursor
   */
  private boolean moved(Fixed fixed, int[] place, int cursor) {
    int reach = MOVED + AROUND;
    String before = editor.before(reach), text = before + editor.after(reach), word = fixed.text();
    int here = before.length() - place[0];
    if (here < 0 || !text.startsWith(word, here)) return false; // The app no longer answers, or something else.
    int then = cursor < 0 || fixed.end() < 0 ? -1 : before.length() - cursor + fixed.end() - word.length();
    boolean fits = wordBefore(text.substring(0, here)) == fixed.before();
    for (int i = text.indexOf(word); i >= 0; i = text.indexOf(word, i + 1)) {
      if (i == here || !wholeWord(text, i, i + word.length())) continue;
      if (!fits || i == then || wordBefore(text.substring(0, i)) == fixed.before()) return false;
    }
    return true;
  }

  /** The cursor was put somewhere. In a word that the keyboard changed, the strip offers what was typed. */
  private void touch(int cursor) {
    Fixed found = null;
    int least = MOVED;
    if (!fixes.isEmpty()) {
      String before = editor.before(AROUND), after = editor.after(AROUND);
      for (Fixed fixed : fixes) {
        int[] place = around(fixed, before, after);
        if (place == null) continue;
        boolean known = fixed.end() >= 0 && cursor >= 0;
        int away = known ? Math.abs(cursor + place[1] - fixed.end()) : 0;
        // Text that came before it since may have brought the same word from elsewhere to its place.
        boolean there =
            known && away == 0 && wordBefore(before.substring(0, before.length() - place[0])) == fixed.before();
        if (away > least || !there && !moved(fixed, place, cursor)) continue;
        least = away;
        found = fixed;
      }
    }
    if (found == null) {
      leave();
      return;
    }
    touched = found;
    tell(new Suggestions(found.typed(), found.text(), List.of()));
  }

  /** The strip no longer offers what a word was typed as. */
  private void leave() {
    if (touched == null) return;
    touched = null;
    tell(Suggestions.NONE);
  }

  /** The user chose what they had typed for the changed word under the cursor, or that it stays. */
  private void giveBack(String value) {
    Fixed fixed = touched;
    leave();
    int[] place = value.equals(fixed.typed()) ? around(fixed, editor.before(AROUND), editor.after(AROUND)) : null;
    if (place == null) return;
    editor.beginBatch();
    try {
      if (!editor.deleteAround(place[0], place[1])) return;
      editor.commit(value);
    } finally {
      editor.endBatch();
    }
    fixes.remove(fixed);
    clearRun();
    follows = null;
    last = null;
    lesson = null;
    clearUndo();
    if (learner == null) return;
    learner.count(Tally.Event.UNDONE);
    if (!fixed.marks() && value.indexOf(' ') < 0 && !loose(value)) learner.chosen(bare(value));
  }

  /** Notes what became of a finished word and of the one before it, for Backspace and for the next word. */
  private void settle(
      String typed, String written, String separator, Finished finished, Finished earlier, Back back) {
    String text = back == null ? written : both(earlier, back, written);
    boolean corrected = !typed.equals(written);
    if ((corrected || back != null) && !separator.isEmpty()) {
      undoFixes = 0;
      undoOriginal = back == null ? typed : earlier.text() + " " + typed;
      undoSuffix = text + separator;
      undoWords = new ArrayList<>();
      // Which marks are right depends on the sentence, so taking them back teaches nothing.
      if (back != null && !back.marks()) undoWords.add(earlier.text());
      if (back != null && back.joined() || corrected && !(telex && VietnameseModel.fold(written).equalsIgnoreCase(typed)))
        if (!loose(typed)) undoWords.add(typed);
      undoCursor = editor.cursor();
      int end = undoCursor < 0 ? -1 : undoCursor - separator.length();
      String now = before;
      if (back != null) {
        String typedBefore = earlier.typed();
        int first = back.joined() || end < 0 ? end : end - written.length() - 1;
        now = back.joined() ? text : text.substring(0, text.length() - written.length() - 1);
        if (back.joined()) remember(now, typedBefore + " " + typed, first, earlier.before());
        else if (!now.equals(typedBefore)) remember(now, typedBefore, first, earlier.before());
        else fixes.removeIf(old -> old.typed().equals(typedBefore) && Math.abs(old.end() - first) < 5);
      }
      if (corrected && (back == null || !back.joined())) remember(written, typed, end, now);
    }
    if (back != null) {
      if (learner != null && !back.marks()) {
        learner.mistaken(bare(earlier.text()));
        learner.count(Tally.Event.CORRECTED);
      }
      cut(earlier.text() + " ");
    }
    int own = back == null ? 0 : back.joined() ? -1 : text.length() - written.length();
    if (own > 0) passed(text.substring(0, own));
    last = finished == null || own < 0 ? null : finished.as(written, before);
    passed(own < 0 ? text + separator : written + separator);
  }

  /** Moves the text before the next word on. */
  private void passed(String text) {
    before += text;
    if (before.length() > 128) before = before.substring(before.length() - 128);
  }

  /** Takes the end off the text before the next word. */
  private void cut(String end) {
    before = without(before, end);
  }

  private static String without(String text, String end) {
    return text.endsWith(end) ? text.substring(0, text.length() - end.length()) : "";
  }

  /** Forgets the word before the open one if something else stands there now. */
  private void keepLast() {
    if (last != null && !before.endsWith(last.text() + " ")) last = null;
  }

  /**
   * On a slow phone the space may come before the answer. The word is still corrected as long as
   * nothing else happened.
   */
  private void correctLate(Result result) {
    Late finished = late;
    late = null;
    if (!enabled || composing() || !stands(finished.cursor())) return;
    Finished own = last, earlier = finished.last();
    String typed = finished.typed(), separator = finished.separator(), savedBefore = before;
    cut(typed + separator);
    word.append(typed);
    raw.append(finished.raw());
    ready = result;
    last = earlier;
    String correction = correction(), written = correction == null ? typed : correction;
    Back back = back(written);
    word.setLength(0);
    raw.setLength(0);
    ready = null;
    last = own;
    if (correction == null && back == null) {
      before = savedBefore;
      return;
    }
    boolean changed;
    editor.beginBatch();
    try {
      changed =
          back == null
              ? exchange(typed + separator, written + separator, lined(typed, written, 0))
              : exchange(
                  earlier.text() + " " + typed + separator,
                  both(earlier, back, written) + separator,
                  lined(earlier, back, typed, written));
    } finally {
      editor.endBatch();
    }
    if (!changed) {
      before = savedBefore;
      return;
    }
    clearRun();
    if (learner != null && correction != null) {
      lesson = new Lesson(correction, true, null, new int[0], new int[0]);
      learner.count(Tally.Event.CORRECTED);
    }
    settle(typed, written, separator, own, earlier, back);
    boolean space = separator.equals(" ");
    follow(space ? lastWord(before) : "");
    if (space) predict(lastWord(before));
  }

  /** Backspace was pressed; {@link #delete} may follow more than once while it is held. */
  public void backspace() {
    if (learner != null) learner.count(Tally.Event.BACKSPACE);
  }

  /** Takes back the last letter, a swiped word or the change just made. False leaves it to the app to delete. */
  public boolean delete() {
    clearPredictions();
    if (plainLetters > 0) plainLetters--;
    lesson = null;
    late = null;
    edited = composing();
    if (!composing()) {
      follows = null;
      last = null;
    }
    leave();
    if (swiped) {
      String taken = untoned == null ? word.toString() : untoned;
      editor.beginBatch();
      try {
        editor.compose("");
        editor.finish();
        if (!gap.isEmpty()) editor.deleteBefore(gap.length());
      } finally {
        editor.endBatch();
      }
      if (before.endsWith(gap)) before = before.substring(0, before.length() - gap.length());
      clearWord();
      clearRun();
      follows = null;
      refused = taken;
      refusedCursor = editor.cursor();
      return true;
    }
    if (composing()) {
      String typed = word.toString(), next = typed.substring(0, typed.offsetByCodePoints(typed.length(), -1));
      if (telex) next = Telex.shortened(next);
      word.setLength(0);
      word.append(next);
      if (telex) {
        raw.setLength(0);
        raw.append(next);
        keepKeys(next);
        telexKeys.reset();
      } else for (List<Integer> taps : List.of(xs, ys)) taps.remove(taps.size() - 1);
      editor.compose(next);
      if (composing()) request();
      else {
        editor.finish();
        clearWord();
        offerShortcut();
      }
      return true;
    }
    if (!undoSuffix.isEmpty()) {
      String original = undoOriginal, suffix = undoSuffix;
      List<String> words = undoWords;
      int expectedCursor = undoCursor, added = undoFixes;
      boolean expansion = undoExpansion;
      clearUndo();
      if (stands(expectedCursor) && exchange(suffix, original)) {
        clearRun();
        blocked = true;
        // The last entries came with this change; removing by cursor alone would drop earlier fixes further down the text.
        fixes.subList(Math.max(0, fixes.size() - added), fixes.size()).clear();
        // Who goes on deleting takes back the word too, not only its correction.
        if (learner != null && !expansion) {
          lesson = words.isEmpty() ? null : new Lesson(words);
          learner.count(Tally.Event.UNDONE);
        }
        return true;
      }
    }
    shortenRun(); // The app deletes.
    offerShortcut();
    return false;
  }

  /** So many letters before the cursor tell whether it still stands where it did. */
  private static final int TELLING = 24;

  /**
   * Whether the cursor has left the place where a word was finished. Some editors do not tell where that is,
   * only what stands before the cursor.
   */
  private boolean gone(int cursor, int place) {
    return place >= 0 ? cursor != place : !same(editor.before(tail().length()), tail());
  }

  /**
   * The same for something that is about to be offered or written there. The end of a selection may stand where the
   * cursor did, and so may the cursor after the text before it has changed.
   */
  private boolean left(int cursor, int place) {
    return place >= 0 && cursor != place || !editor.follows(tail());
  }

  /**
   * Whether the cursor still stands behind the word that was finished there, so that this can be changed. Where the app
   * does not tell the place, the same word may stand before the cursor elsewhere, but hardly after the same text.
   */
  private boolean stands(int place) {
    return place < 0 ? editor.follows(tail()) : editor.cursor() == place;
  }

  /** The end of the text before the next word. */
  private String tail() {
    return before.substring(Math.max(0, before.length() - TELLING));
  }

  /** The app tells where the cursor or a selection is, and where the open word ends for it, or -1. */
  public void selectionChanged(int start, int end, int candidatesEnd) {
    if (writing) return; // Nobody has moved the cursor.
    // As for predictions, a report may be late: only both together tell that the cursor has left.
    if (!composing()
        && !run.isEmpty()
        && (start != end || runCursor >= 0 && end != runCursor && editor.cursor() != runCursor)) clearRun();
    if (start != end && !composing()) {
      // What is still asked for would take the place of the selected text.
      generation++;
      late = null;
    }
    // One step back may be a late report from before the last space.
    if (!composing()
        && (follows != null || last != null)
        && (start != end || (gone(end, followsCursor) && (followsCursor < 0 || end != followsCursor - 1)))) {
      follows = null;
      last = null;
    }
    // A report that the cursor is elsewhere may be late, from before the last space: the editor itself knows.
    if (predicting
        && !composing()
        && (start != end || gone(end, predictCursor) && gone(editor.cursor(), predictCursor))) clearPredictions();
    if (!composing()) {
      if (start != end) leave();
      else if (follows == null) touch(end);
    }
    if (composing()) {
      if (start != end) {
        finish();
      } else if (candidatesEnd >= 0) {
        if (end != candidatesEnd) finish();
      } else {
        // Ignore stale pre-compose callbacks (e.g. from the preceding space/commit arriving right
        // after the user typed the first letter of a new word) while the editor already shows our
        // composed text at the cursor.
        boolean stalePreCompose =
            composeStart >= 0
                && (end == composeStart || end == composeStart + gap.length())
                && editor.cursor() == composeStart + gap.length() + word.length()
                && editor.before(word.length()).equals(word.toString());
        if (!stalePreCompose) finish();
      }
    } else if (candidatesEnd < 0
        && (start != end || !undoSuffix.isEmpty() && gone(end, undoCursor))) clearUndo();
  }

  /** The letters of the open word, the keys behind them and where those were tapped. */
  private void forgetLetters() {
    for (StringBuilder letters : List.of(word, raw, keys)) letters.setLength(0);
    for (List<Integer> taps : List.of(xs, ys)) taps.clear();
    telexKeys.reset();
  }

  /** No word is open any more. */
  private void clearWord() {
    generation++;
    forgetLetters();
    previous = "";
    ready = null;
    edited = false;
    composeStart = -1;
    predicting = false;
    emoji = null;
    unswipe();
    tell(Suggestions.NONE);
  }

  /** Backspace only deletes again. */
  private void clearUndo() {
    undoOriginal = undoSuffix = "";
    undoWords = List.of();
    undoFixes = 0;
    undoCursor = -1;
    undoExpansion = false;
  }

  /** The word right before the cursor, separated by spaces only; none after punctuation. */
  static String contextWord(String before) {
    int end = before.length();
    while (end > 0 && before.charAt(end - 1) == ' ') end--;
    int start = end;
    while (start > 0 && Character.isLetter(before.codePointBefore(start)))
      start = before.offsetByCodePoints(start, -1);
    return before.substring(start, end);
  }

  /** The last word of a text, whatever stands behind it. */
  private static String lastWord(String text) {
    int end = text.length();
    while (end > 0 && !Character.isLetter(text.codePointBefore(end))) end = text.offsetByCodePoints(end, -1);
    int start = end;
    while (start > 0 && Character.isLetter(text.codePointBefore(start))) start = text.offsetByCodePoints(start, -1);
    return text.substring(start, end);
  }

  /** A word with the capitals that another one was typed with. */
  private static String matchCase(String original, String replacement) {
    boolean all =
        original.codePoints().filter(Character::isLetter).count() > 1
            && original.equals(original.toUpperCase(Locale.ROOT));
    return cased(replacement, Character.isUpperCase(original.codePointAt(0)), all);
  }

  /** A name that starts with a small letter wherever it stands. */
  private static final java.util.regex.Pattern IPHONE = java.util.regex.Pattern.compile("[a-z]+[A-Z]");

  /** Whether two words are the same but for their marks. */
  static boolean accentsOnly(String one, String other) {
    return !one.equalsIgnoreCase(other) && plain(one).equals(plain(other));
  }

  /** Small letters without marks. The đ is a letter of its own here. */
  private static String plain(String text) {
    return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }

  /** Whether one slip lies between two words: a key too many, too few or wrong, or two the wrong way round. */
  public static boolean oneEdit(String one, String other) {
    int[] a = one.toLowerCase(Locale.ROOT).codePoints().toArray(), b = other.toLowerCase(Locale.ROOT).codePoints().toArray();
    // What is left once the same beginning and the same end are taken off.
    int from = 0, off = 0, shorter = Math.min(a.length, b.length);
    while (from < shorter && a[from] == b[from]) from++;
    while (off < shorter - from && a[a.length - 1 - off] == b[b.length - 1 - off]) off++;
    int left = a.length - from - off, right = b.length - from - off;
    boolean swapped = left == 2 && right == 2 && a[from] == b[from + 1] && a[from + 1] == b[from];
    return swapped || Math.max(left, right) == 1;
  }
}
