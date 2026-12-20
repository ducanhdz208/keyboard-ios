// SPDX-License-Identifier: Apache-2.0
package hu.keyboard.proof;

import java.util.*;
import java.util.function.Consumer;

/** Editor-scoped, transient composition. Does not own a thread or retain finished messages. */
final class CompositionSession {
  interface Editor {
    boolean compose(String value);

    void commit(String value);

    void finish();

    String before(int length);

    boolean deleteBefore(int length);

    default int cursor() {
      return -1;
    }

    default boolean hasSelection() {
      return false;
    }

    default void beginBatch() {}

    default void endBatch() {}
  }

  interface Engine {
    void request(String word, String previous, int[] x, int[] y, Consumer<Result> callback);

    /**
     * Vietnamese: {@code keys} are the letter keys behind the composed word, one for each tap.
     * The x of a tap whose place is not known is {@link #NO_TAP}.
     */
    default void request(
        String word, String keys, String previous, int[] x, int[] y, Consumer<Result> callback) {
      request(word, previous, x, y, callback);
    }
  }

  static final int NO_TAP = Integer.MIN_VALUE;

  /** Hears about finished words, to learn the user's own words and tap habit. */
  interface Learner {
    /** Whether the user taught this word, so it is right as it is. */
    boolean knows(String word);

    /** A word was finished and stayed. */
    void typed(String word, boolean inDictionary);

    /** The user took back a correction, or chose the typed word over it. */
    void kept(String word);

    /** The keys that were meant, one for each tap. */
    void taps(String keys, int[] x, int[] y);
  }

  /** What a finished word teaches once the user has typed on. */
  private record Lesson(String word, boolean inDictionary, String keys, int[] x, int[] y) {}

  record Candidate(String text, float confidence, boolean known) {}

  /**
   * @param fix the word that replaces a typo at the next boundary; null leaves it to the candidates
   * @param fixKeys the keys that were meant, when each tap stands for one of them; else null
   */
  record Result(boolean originalKnown, List<Candidate> candidates, String fix, String fixKeys) {
    Result(boolean originalKnown, List<Candidate> candidates) {
      this(originalKnown, candidates, null, null);
    }
  }

  /** What the suggestion strip shows; {@code correction} is applied at the next word boundary. */
  record Suggestions(String typed, String correction, List<String> others) {
    static final Suggestions NONE = new Suggestions("", null, List.of());
  }

  interface Listener {
    void suggestions(Suggestions value);
  }

  private final Editor editor;
  private final Engine engine;
  private final StringBuilder word = new StringBuilder();
  // Vietnamese Telex: the keys as typed for this word, offered as the literal choice in the strip.
  private final StringBuilder raw = new StringBuilder();
  private final Telex telexKeys = new Telex();
  // The same as plain letter keys, one for each entry of xs and ys.
  private final StringBuilder keys = new StringBuilder();
  private boolean telex;
  private final List<Integer> xs = new ArrayList<>(), ys = new ArrayList<>();
  private String previous = "", undoOriginal = "", undoSuffix = "";
  // The finished word before the cursor: "" after punctuation, null where that is not known.
  private String follows;
  private int followsCursor = -1;
  private Learner learner;
  private Lesson lesson;
  private Result ready;
  private int undoCursor = -1, composeStart = -1;
  private boolean enabled, blocked, autocorrect = true;
  // Vietnamese: add tone marks at the boundary to a word typed without any (tieng → tiếng).
  private boolean autoTone;
  // Next-word predictions after a space; shown while the cursor stays where they were made.
  private boolean predictions = true, predicting;
  // Every word the English engine expects next, not only those shown.
  private List<String> expected = List.of();
  private int predictCursor = -1;
  private long generation;
  private Listener listener = value -> {};

  CompositionSession(Editor editor, Engine engine) {
    this.editor = editor;
    this.engine = engine;
  }

  /** With autocorrection off, candidates are still offered but the typed word is kept. */
  void setAutocorrect(boolean value) {
    autocorrect = value;
  }

  /** Vietnamese typing: letters compose through extended Telex; suggestions come from the syllable model. */
  void setTelex(boolean value) {
    telex = value;
  }

  boolean isTelex() {
    return telex;
  }

  boolean isEnabled() {
    return enabled;
  }

  /** Vietnamese: whether a word typed without marks takes the most likely marks at a space. */
  void setAutoTone(boolean value) {
    autoTone = value;
  }

  /** Whether the strip predicts the next word after a space. */
  void setPredictions(boolean value) {
    predictions = value;
  }

  /** Null in fields that must not be learned from. */
  void setLearner(Learner value) {
    learner = value;
    if (value == null) lesson = null;
  }

  void setListener(Listener value) {
    listener = value == null ? v -> {} : value;
  }

  void reset(boolean allowed) {
    generation++;
    enabled = allowed;
    word.setLength(0);
    raw.setLength(0);
    telexKeys.reset();
    keys.setLength(0);
    xs.clear();
    ys.clear();
    previous = "";
    follows = null;
    expected = List.of();
    ready = null;
    blocked = false;
    composeStart = -1;
    predicting = false;
    predictCursor = -1;
    clearUndo();
    listener.suggestions(Suggestions.NONE);
  }

  boolean composing() {
    return word.length() > 0;
  }

  /**
   * The letter keys typed so far in this word, "" where a new word starts, or null when that is not
   * known or the field does not compose words. Reads only this session, never the editor, so a
   * touch can ask for it.
   */
  String typedKeys() {
    if (!enabled) return null;
    if (composing()) return telex ? keys.toString() : LetterModel.keys(word.toString());
    return blocked || follows == null ? null : "";
  }

  /** The words likely to follow the previous one, best first; empty when nothing is known. */
  List<String> expected() {
    return expected;
  }

  /** The word before the one being typed, or "". */
  String previousWord() {
    return composing() ? previous : follows == null ? "" : follows;
  }

  /** Stops composing, for example because the cursor moved. The open word teaches nothing. */
  void finish() {
    if (composing()) editor.finish();
    learn();
    reset(enabled);
  }

  /** The text is done as it stands, as when it is sent: the open word counts as finished. */
  void done() {
    learn();
    teach(word.toString(), null);
    finish();
  }

  /** Notes what a finished word teaches; it counts once the user has typed on. */
  private void teach(String original, String correction) {
    lesson = null;
    if (learner == null || original.isEmpty()) return;
    // Without an answer in time nothing says that the word is new.
    boolean known = ready == null || ready.originalKnown();
    String meant = null;
    if (correction == null) {
      if ((ready != null && known) || learner.knows(original)) meant = telex ? keys.toString() : LetterModel.keys(original);
    } else if (telex) {
      meant = correction.equalsIgnoreCase(raw.toString()) ? keys.toString() : ready.fixKeys();
    } else meant = LetterModel.keys(correction);
    if (meant != null && meant.length() != xs.size()) meant = null;
    lesson =
        new Lesson(
            correction == null ? original : correction, known || correction != null, meant, ints(xs), ints(ys));
  }

  private void learn() {
    Lesson finished = lesson;
    lesson = null;
    if (finished == null || learner == null) return;
    learner.typed(finished.word(), finished.inDictionary());
    if (finished.keys() != null) learner.taps(finished.keys(), finished.x(), finished.y());
  }

  private static int[] ints(List<Integer> values) {
    return values.stream().mapToInt(Integer::intValue).toArray();
  }

  void type(String value, int x, int y) {
    if (value.isEmpty()) return;
    predicting = false;
    boolean letters =
        value.codePoints().allMatch(Character::isLetter) || (telex && Telex.composes(value));
    if (!enabled) {
      editor.commit(value);
      return;
    }
    if (!letters) {
      boundary(value);
      return;
    }
    if (telex) {
      typeTelex(value, x, y);
      return;
    }
    clearUndo();
    learn();
    if (!composing() && !blocked) {
      String before = editor.before(128);
      if (!before.isEmpty() && Character.isLetter(before.codePointBefore(before.length())))
        blocked = true;
      previous = lastWord(before);
    }
    if (blocked
        || word.codePointCount(0, word.length()) + value.codePointCount(0, value.length()) >= 48) {
      if (composing()) {
        editor.finish();
        clearWord();
      }
      blocked = true;
      editor.commit(value);
      return;
    }
    if (!composing()) {
      int cur = editor.cursor();
      composeStart = cur >= 0 ? cur : -1;
    }
    word.append(value);
    value
        .codePoints()
        .forEach(
            cp -> {
              xs.add(x);
              ys.add(y);
            });
    if (!editor.compose(word.toString())) {
      editor.finish();
      clearWord();
      blocked = true;
      editor.commit(value);
      return;
    }
    request();
  }

  private static boolean isWordChar(int cp) {
    return Character.isLetter(cp) || Character.getType(cp) == Character.NON_SPACING_MARK;
  }

  private void typeTelex(String value, int x, int y) {
    clearUndo();
    learn();
    boolean started = !composing();
    String tail = "";
    if (started) {
      telexKeys.reset();
      raw.setLength(0);
      keys.setLength(0);
      xs.clear();
      ys.clear();
      // Picks up the word left of the cursor, so marks can still be added after a backspace or
      // when an editor drops the previous composing span. Skip tail pickup over active selections.
      boolean selected = editor.hasSelection();
      String before = editor.before(48);
      int start = before.length();
      while (start > 0 && isWordChar(before.codePointBefore(start)))
        start = before.offsetByCodePoints(start, -1);
      if (!selected) {
        tail = before.substring(start);
        previous = contextWord(before.substring(0, start));
      } else {
        previous = contextWord(before);
      }
      if (!tail.isEmpty()) {
        boolean whole = start > 0 || before.length() < 48;
        if (!whole || tail.length() > 24) {
          editor.commit(value);
          return;
        }
        word.append(tail);
        raw.append(tail);
        addKeys(tail, NO_TAP, NO_TAP);
      }
    }
    String prevWord = word.toString();
    String next = telexKeys.type(prevWord, value);
    raw.append(value);
    addKeys(value, x, y);
    if (next.codePointCount(0, next.length()) >= 48) {
      if (started && !tail.isEmpty()) clearWord();
      else finish();
      editor.commit(value);
      return;
    }
    if (started) {
      int cur = editor.cursor();
      composeStart = cur >= 0 ? Math.max(0, cur - tail.length()) : -1;
    }
    word.setLength(0);
    word.append(next);
    if (started && !tail.isEmpty()) {
      editor.beginBatch();
      try {
        if (!editor.deleteBefore(tail.length())) {
          clearWord();
          editor.commit(value);
          return;
        }
        if (!editor.compose(next)) {
          // Editor rejected composing spans after deleting the tail: commit the transformed word.
          editor.commit(next);
          clearWord();
          return;
        }
      } finally {
        editor.endBatch();
      }
    } else if (!editor.compose(next)) {
      // Editor rejected setComposingText: fall back to replacing via commitText so Telex never
      // drops keystrokes or loses Vietnamese transformations.
      editor.beginBatch();
      try {
        if (!started && !prevWord.isEmpty()) {
          editor.finish();
          if (editor.deleteBefore(prevWord.length())) editor.commit(next);
          else editor.commit(value);
        } else {
          editor.commit(next);
        }
      } finally {
        editor.endBatch();
      }
      clearWord();
      return;
    }
    request();
  }

  /** The keys behind letters that were just typed; an accent from a long press has no tap of its own. */
  private void addKeys(String value, int x, int y) {
    boolean tapped = value.length() == 1 && TelexKeys.letters(value.toLowerCase(Locale.ROOT));
    String added = Telex.keys(value);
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

  private void request() {
    ready = null;
    publish();
    long token = ++generation;
    String snapshot = word.toString();
    Consumer<Result> answer =
        result -> {
          if (token == generation && enabled && word.toString().equals(snapshot)) {
            ready = result;
            publish();
          }
        };
    if (telex) engine.request(snapshot, keys.toString(), previous, ints(xs), ints(ys), answer);
    else engine.request(snapshot, previous, ints(xs), ints(ys), answer);
  }

  private void publish() {
    String typed = word.toString();
    if (typed.isEmpty()) {
      listener.suggestions(Suggestions.NONE);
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
      List<String> others = new ArrayList<>();
      Set<String> seen = new HashSet<>();
      seen.add(typed.toLowerCase(Locale.ROOT));
      if (correction != null) seen.add(correction.toLowerCase(Locale.ROOT));
      if (literal && correction == null) others.add(typed);
      if (ready != null)
        for (Candidate c : ready.candidates()) {
          if (others.size() >= (correction == null ? 2 : 1)) break;
          String text = matchCase(typed, c.text());
          if (seen.add(text.toLowerCase(Locale.ROOT))) others.add(text);
        }
      listener.suggestions(
          new Suggestions(literal ? literalKeys : typed, correction, List.copyOf(others)));
      return;
    }
    String best = bestCorrection(), correction = best == null ? null : correction();
    List<String> others = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    seen.add(typed.toLowerCase(Locale.ROOT));
    if (best != null) seen.add(best.toLowerCase(Locale.ROOT));
    if (best != null && correction == null) others.add(best);
    if (ready != null)
      for (Candidate c : ready.candidates()) {
        if (others.size() >= (correction == null ? 2 : 1)) break;
        if (!c.known() || !Float.isFinite(c.confidence())) continue;
        if (seen.add(c.text().toLowerCase(Locale.ROOT))) others.add(matchCase(typed, c.text()));
      }
    listener.suggestions(new Suggestions(typed, correction, List.copyOf(others)));
  }

  /** Replaces the word being composed with a strip candidate and a trailing space. */
  boolean pick(String value) {
    if (!composing() || value.isEmpty()) return false;
    if (learner != null) {
      boolean typed = value.equalsIgnoreCase(word.toString()) || value.equalsIgnoreCase(raw.toString());
      // Choosing the typed word over a correction, or the plain keys over Telex, teaches it.
      if (typed && (correction() != null || !value.equalsIgnoreCase(word.toString()))) learner.kept(value);
      else learner.typed(value, !typed || ready == null || ready.originalKnown());
    }
    editor.beginBatch();
    try {
      editor.commit(value + " ");
      editor.finish();
    } finally {
      editor.endBatch();
    }
    clearWord();
    blocked = false;
    clearUndo();
    follow(lastWord(value));
    predict(lastWord(value));
    return true;
  }

  /** Inserts a predicted next word with a space, then predicts the one after it. */
  boolean pickPrediction(String value) {
    if (composing() || !predicting || value.isEmpty()) return false;
    predicting = false;
    editor.commit(value + " ");
    blocked = false;
    clearUndo();
    generation++;
    follow(lastWord(value));
    predict(lastWord(value));
    return true;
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
          if (words.isEmpty()) return;
          predicting = true;
          predictCursor = editor.cursor();
          listener.suggestions(new Suggestions("", null, List.copyOf(words)));
        });
  }

  private void clearPredictions() {
    if (!predicting) return;
    predicting = false;
    predictCursor = -1;
    generation++;
    listener.suggestions(Suggestions.NONE);
  }

  /** The replacement that the next boundary would apply, or null to keep the typed word. */
  private String correction() {
    if (learner != null && composing() && learner.knows(word.toString())) return null;
    if (telex) {
      String fix = autocorrect && ready != null ? ready.fix() : null;
      if (fix != null) return fix.equalsIgnoreCase(raw.toString()) ? raw.toString() : matchCase(word.toString(), fix);
      return autoTone ? toneCorrection() : null;
    }
    return autocorrect ? bestCorrection() : null;
  }

  /**
   * Vietnamese typed without any marks: the most likely syllable with the same letters
   * ("tieng" → tiếng). A word that is itself a syllable is changed only when the marked one is
   * clearly more common ("ban" → bạn).
   */
  private String toneCorrection() {
    String typed = word.toString(), letters = typed.toLowerCase(Locale.ROOT);
    if (ready == null || typed.isEmpty() || !VietnameseModel.fold(typed).equals(letters)) return null;
    float own = 0;
    Candidate best = null;
    for (Candidate c : ready.candidates()) {
      if (c.text().equalsIgnoreCase(typed)) own = Math.max(own, c.confidence());
      else if (best == null && VietnameseModel.fold(c.text()).equals(letters)) best = c;
    }
    if (best == null || (ready.originalKnown() && best.confidence() < 3 * own)) return null;
    return matchCase(typed, best.text());
  }

  /** Engine scores this high come from the dictionary's own whitelist of corrections. */
  static final float WHITELIST = 100f;

  /**
   * A confident replacement, regardless of the autocorrect setting. Unknown words take a nearby
   * word (one edit) or the same word with its accents. A known word is changed only when the
   * dictionary clearly prefers its accented form ("szivesen", "perche") or when the whitelist
   * only adds an apostrophe ("cant", "im"); its other whitelist entries ("hid" to "his") would
   * rewrite real words, so they are left as suggestions.
   */
  private String bestCorrection() {
    return ready != null && ready.fix() != null ? matchCase(word.toString(), ready.fix()) : engineCorrection();
  }

  private String engineCorrection() {
    String original = word.toString();
    if (original.isEmpty() || ready == null || ready.candidates().isEmpty()) return null;
    boolean known = ready.originalKnown();
    int length = original.codePointCount(0, original.length());
    float own = -1;
    for (Candidate c : ready.candidates())
      if (c.text().equalsIgnoreCase(original) && Float.isFinite(c.confidence()))
        own = Math.max(own, c.confidence());
    Map<String, Candidate> distinct = new HashMap<>();
    for (Candidate c : ready.candidates()) {
      if (!c.known() || !Float.isFinite(c.confidence()) || c.confidence() < 0.185f) continue;
      boolean whitelist = c.confidence() >= WHITELIST, accents = accentsOnly(original, c.text());
      boolean eligible;
      if (whitelist) eligible = !known || apostropheOnly(original, c.text());
      else if (known) eligible = accents && own >= 0 && c.confidence() - own >= 0.1f;
      else eligible = oneEdit(original, c.text()) || accents;
      if (!eligible || length < (whitelist || accents ? 2 : 3)) continue;
      String key = c.text().toLowerCase(Locale.ROOT);
      Candidate existing = distinct.get(key);
      if (existing == null || c.confidence() > existing.confidence()) distinct.put(key, c);
    }
    List<Candidate> eligible = new ArrayList<>(distinct.values());
    if (eligible.isEmpty()) return null;
    eligible.sort(Comparator.comparingDouble(Candidate::confidence).reversed());
    Candidate top = eligible.get(0);
    // Two accented forms of one word ("dziękuje", "dziękuję") both beat the bare one.
    boolean clear =
        eligible.size() == 1
            || top.confidence() >= WHITELIST
            || top.confidence() - eligible.get(1).confidence() >= 0.02f
            || (accentsOnly(original, top.text()) && accentsOnly(original, eligible.get(1).text()));
    return clear ? matchCase(original, top.text()) : null;
  }

  /** "cant" and "can't", "im" and "I'm": the same letters, only an apostrophe added. */
  static boolean apostropheOnly(String typed, String candidate) {
    String bare = candidate.replace("'", "").replace("\u2019", "");
    return !bare.equals(candidate) && bare.equalsIgnoreCase(typed);
  }

  private void boundary(String separator) {
    String original = word.toString(), correction = correction();
    String replacement = correction == null ? original : correction;
    learn();
    teach(original, original.equals(replacement) ? null : replacement);
    String before = follows;
    editor.beginBatch();
    try {
      editor.commit(replacement + separator);
      editor.finish();
    } finally {
      editor.endBatch();
    }
    clearWord();
    blocked = false;
    clearUndo();
    if (!original.equals(replacement) && !separator.isEmpty()) {
      undoOriginal = original;
      undoSuffix = replacement + separator;
      undoCursor = editor.cursor();
    }
    boolean space = separator.equals(" ");
    // A digit or an apostrophe may be the middle of a word; after a space or a comma a new one starts.
    if (!replacement.isEmpty()) follow(space ? lastWord(replacement) : "");
    else if (!space || before != null) follow(space ? before : "");
    if (!separator.isEmpty() && (Character.isDigit(separator.codePointBefore(separator.length()))
        || separator.endsWith("'") || separator.endsWith("\u2019"))) follows = null;
    if (space && !replacement.isEmpty()) predict(lastWord(replacement));
  }

  boolean delete() {
    clearPredictions();
    lesson = null;
    if (!composing()) follows = null;
    if (composing() && telex) {
      String typed = word.toString();
      Telex.Word rest = Telex.parse(typed.substring(0, typed.offsetByCodePoints(typed.length(), -1)));
      String next = Telex.render(rest.base(), rest.tone());
      word.setLength(0);
      word.append(next);
      raw.setLength(0);
      raw.append(next);
      keepKeys(next);
      telexKeys.reset();
      editor.compose(next);
      if (composing()) request();
      else {
        editor.finish();
        clearWord();
      }
      return true;
    }
    if (composing()) {
      int start = word.offsetByCodePoints(word.length(), -1);
      word.delete(start, word.length());
      xs.remove(xs.size() - 1);
      ys.remove(ys.size() - 1);
      editor.compose(word.toString());
      if (composing()) request();
      else {
        editor.finish();
        clearWord();
      }
      return true;
    }
    if (!undoSuffix.isEmpty()) {
      String suffix = undoSuffix, original = undoOriginal;
      int expectedCursor = undoCursor;
      clearUndo();
      if ((expectedCursor < 0 || editor.cursor() == expectedCursor)
          && editor.before(suffix.length()).equals(suffix)
          && editor.deleteBefore(suffix.length())) {
        editor.commit(original);
        blocked = true;
        if (learner != null) learner.kept(original);
        return true;
      }
    }
    return false;
  }

  void selectionChanged(int start, int end, int candidatesEnd) {
    // One step back may be a late report from before the last space.
    if (!composing() && (start != end || (followsCursor >= 0 && end != followsCursor && end != followsCursor - 1)))
      follows = null;
    if (predicting && !composing() && (start != end || (predictCursor >= 0 && end != predictCursor)))
      clearPredictions();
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
                && end == composeStart
                && editor.cursor() == composeStart + word.length()
                && editor.before(word.length()).equals(word.toString());
        if (!stalePreCompose) finish();
      }
    } else if (candidatesEnd < 0
        && !undoSuffix.isEmpty()
        && (start != end || (undoCursor >= 0 && end != undoCursor))) clearUndo();
  }

  private void clearWord() {
    generation++;
    word.setLength(0);
    raw.setLength(0);
    telexKeys.reset();
    keys.setLength(0);
    xs.clear();
    ys.clear();
    previous = "";
    ready = null;
    composeStart = -1;
    predicting = false;
    listener.suggestions(Suggestions.NONE);
  }

  private void clearUndo() {
    undoOriginal = "";
    undoSuffix = "";
    undoCursor = -1;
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

  private static String lastWord(String value) {
    int end = value.length();
    while (end > 0 && !Character.isLetter(value.codePointBefore(end)))
      end = value.offsetByCodePoints(end, -1);
    int start = end;
    while (start > 0 && Character.isLetter(value.codePointBefore(start)))
      start = value.offsetByCodePoints(start, -1);
    return value.substring(start, end);
  }

  private static String matchCase(String original, String replacement) {
    if (original.codePointCount(0, original.length()) > 1
        && original.equals(original.toUpperCase(Locale.ROOT)))
      return replacement.toUpperCase(Locale.ROOT);
    if (Character.isUpperCase(original.codePointAt(0)))
      return replacement.substring(0, 1).toUpperCase(Locale.ROOT) + replacement.substring(1);
    return replacement;
  }

  /** True when two different words match once accents are removed ("koszonom" and "köszönöm"). */
  static boolean accentsOnly(String a, String b) {
    return !a.equalsIgnoreCase(b) && fold(a).equals(fold(b));
  }

  private static String fold(String s) {
    return java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}+", "");
  }

  /** Bounded Unicode edit distance, also accepting an adjacent transposition. */
  static boolean oneEdit(String a, String b) {
    int[] x = a.toLowerCase(Locale.ROOT).codePoints().toArray(),
        y = b.toLowerCase(Locale.ROOT).codePoints().toArray();
    if (Arrays.equals(x, y) || Math.abs(x.length - y.length) > 1) return false;
    if (x.length == y.length) {
      int first = -1, last = -1, count = 0;
      for (int i = 0; i < x.length; i++)
        if (x[i] != y[i]) {
          if (first < 0) first = i;
          last = i;
          count++;
        }
      return count == 1
          || (count == 2 && last == first + 1 && x[first] == y[last] && x[last] == y[first]);
    }
    int[] longer = x.length > y.length ? x : y, shorter = x.length > y.length ? y : x;
    int i = 0, k = 0, skips = 0;
    while (i < longer.length && k < shorter.length) {
      if (longer[i] == shorter[k]) {
        i++;
        k++;
      } else {
        if (++skips > 1) return false;
        i++;
      }
    }
    return true;
  }
}
