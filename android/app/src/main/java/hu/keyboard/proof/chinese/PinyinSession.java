// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import hu.keyboard.proof.chinese.PinyinDecoder.Candidate;
import hu.keyboard.proof.keyboard.CompositionSession.Editor;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Typing Chinese: the open pinyin stands underlined in the text until something is chosen for it. It is to Chinese what
 * {@link hu.keyboard.proof.keyboard.CompositionSession} is to the other languages. For the main thread.
 */
public final class PinyinSession {
  /** What the keys may stand for after this text, or without any keys what may come next. */
  public record Answer(String before, String keys, List<Candidate> candidates) {}

  /** Looks the keys up on another thread. */
  public interface Engine {
    /** The reply comes on the main thread. Null once it is closed. */
    Future<Answer> ask(String before, String keys, Consumer<Answer> reply);

    /** The pinyin with spaces between the syllables. */
    String split(String keys);
  }

  /** So much of the text before is looked at, and so many keys can be open. */
  private static final int BEFORE = 16, LONGEST = 60;
  /** Who chooses waits so long for the answer at most, which only takes time while the words still load. */
  private static final int PATIENCE_MS = 1000;

  private final Editor editor;
  private final Engine engine;
  private final Consumer<List<Candidate>> listener;
  private PinyinMemory memory;
  private boolean enabled, suggests;

  private String keys = "", before = "";
  private Future<Answer> pending;
  /** What the strip shows. */
  private Answer shown = new Answer("", "", List.of());
  /** What was chosen so far for the first of the keys that were typed together, and those keys. */
  private String part = "", partKeys = "";

  /** How many of the last keys were swiped as one word, which one Backspace takes back. */
  private int swiped;

  /** What Backspace brings back right after a choice. */
  private record Undo(String text, String keys, String before, String part, String partKeys) {}

  private Undo undo;
  /** What was chosen by hand, and is learned once the user has typed on. */
  private String lessonKeys = "", lesson = "";
  /** While the text is written. An app may report the cursor in the middle of that. */
  private boolean writing;

  public PinyinSession(Editor editor, Engine engine, Consumer<List<Candidate>> listener) {
    this.editor = editor;
    this.engine = engine;
    this.listener = listener;
  }

  /** Starts with a field, or anew in the same one, whose text stays as it is. */
  public void open(boolean enabled) {
    this.enabled = enabled;
    forget();
    show(List.of());
  }

  public boolean enabled() {
    return enabled;
  }

  /** @param memory what learns, or null */
  public void setMemory(PinyinMemory memory) {
    this.memory = memory;
  }

  /** Whether the strip offers what may come next. */
  public void setPredictions(boolean suggests) {
    this.suggests = suggests;
  }

  public boolean composing() {
    return !keys.isEmpty();
  }

  /** The open keys, for the key areas. */
  public String keys() {
    return keys;
  }

  private void forget() {
    swiped = 0;
    keys = before = part = partKeys = lesson = lessonKeys = "";
    undo = null;
    pending = null;
  }

  private void show(List<Candidate> candidates) {
    shown = new Answer(before, keys, candidates);
    listener.accept(candidates);
  }

  private void ask() {
    pending = engine.ask(before, keys, answer -> {
      if (answer.before.equals(before) && answer.keys.equals(keys) && pending != null) show(answer.candidates);
    });
  }

  private void learn() {
    if (memory != null && !lesson.isEmpty()) memory.choose(lessonKeys, lesson);
    lesson = lessonKeys = "";
  }

  private static boolean letter(String value) {
    return value.length() == 1 && (value.charAt(0) >= 'a' && value.charAt(0) <= 'z' || value.equals("ü"));
  }

  /** Goes on with the pinyin of a swiped word. */
  public void swipe(String letters) {
    if (keys.length() + letters.length() > LONGEST) type(" ");
    learn();
    undo = null;
    add(letters);
    swiped = letters.length();
  }

  private void add(String letters) {
    if (!composing()) {
      before = editor.before(BEFORE);
      part = partKeys = "";
    }
    keys += letters;
    compose();
    ask();
  }

  public void type(String value) {
    learn();
    undo = null;
    swiped = 0;
    boolean latin = value.length() == 1 && value.charAt(0) >= 'A' && value.charAt(0) <= 'Z';
    if (keys.length() < LONGEST && (letter(value) || latin && composing())) {
      add(value.equals("ü") ? "v" : value);
      return;
    }
    write(() -> {
      if (composing()) chooseFirst();
      // A space only ends the pinyin. Everything else is written after it.
      else if (value.equals(" ")) editor.commit(value);
      if (!value.equals(" ")) editor.commit(value);
    });
    if (value.equals(" ") && undo != null) return;
    undo = null;
    close();
  }

  private void write(Runnable change) {
    writing = true;
    editor.beginBatch();
    try {
      change.run();
    } finally {
      editor.endBatch();
      writing = false;
    }
  }

  private String composed() {
    return engine.split(keys);
  }

  private void compose() {
    write(() -> editor.compose(composed()));
  }

  /** Nothing is open and nothing is offered any more. */
  private void close() {
    keys = part = partKeys = "";
    pending = null;
    if (!shown.candidates.isEmpty()) show(List.of());
  }

  /** What the strip offers first takes the place of the keys, or they stay if nothing does. */
  private void chooseFirst() {
    Answer answer = null;
    try {
      if (pending != null) answer = pending.get(PATIENCE_MS, TimeUnit.MILLISECONDS);
    } catch (ExecutionException | TimeoutException tooLate) {
      // The keys are better than nothing.
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
    boolean found = answer != null && !answer.candidates.isEmpty();
    take(found ? answer.candidates.get(0) : new Candidate(keys, keys.length(), 0), false);
  }

  /** The user has tapped on something in the strip. */
  public void pick(Candidate choice) {
    // The strip may still show an answer about fewer or more keys than there are now.
    if (choice.keys() > keys.length()
        || choice.keys() > 0 && !shown.keys.startsWith(keys.substring(0, choice.keys()))
        || choice.keys() == 0 && composing()) return;
    learn();
    write(() -> take(choice, true));
  }

  private void take(Candidate choice, boolean byHand) {
    swiped = 0;
    if (!composing()) before = editor.before(BEFORE);
    String typed = keys.substring(0, choice.keys());
    undo = choice.keys() == 0 ? null : new Undo(choice.text(), keys, before, part, partKeys);
    boolean pieces = !part.isEmpty();
    part += choice.text();
    partKeys += typed;
    keys = keys.substring(choice.keys());
    editor.commit(choice.text());
    before = (before + choice.text());
    before = before.substring(Math.max(0, before.length() - BEFORE));
    if (composing()) {
      editor.compose(composed());
      ask();
      return;
    }
    if ((byHand || pieces) && !partKeys.isEmpty()) {
      lesson = part;
      lessonKeys = partKeys;
    }
    part = partKeys = "";
    if (suggests) ask();
    else {
      pending = null;
      show(List.of());
    }
  }

  /** Backspace. False where nothing is open, and the app should delete. */
  public boolean delete() {
    if (undo != null) {
      Undo back = undo;
      undo = null;
      lesson = lessonKeys = "";
      if (editor.follows(back.text + (composing() ? composed() : ""))) {
        write(() -> {
          if (composing()) editor.commit("");
          editor.deleteBefore(back.text.length());
          keys = back.keys;
          before = back.before;
          part = back.part;
          partKeys = back.partKeys;
          editor.compose(composed());
        });
        ask();
        return true;
      }
    }
    learn();
    if (!composing()) {
      close();
      return false;
    }
    keys = keys.substring(0, keys.length() - Math.max(1, swiped));
    swiped = 0;
    if (composing()) {
      compose();
      ask();
    } else {
      write(() -> editor.commit(""));
      close();
    }
    return true;
  }

  /** Return writes the letters as they were typed. False where nothing is open, and the app should act. */
  public boolean enter() {
    boolean open = composing();
    finish();
    return open;
  }

  /** Leaves the letters as they were typed, and nothing is open any more. */
  public void finish() {
    learn();
    undo = null;
    if (composing()) write(() -> editor.commit(keys));
    close();
  }

  /** @param composedEnd where the underlined text ends, or -1 */
  public void selectionChanged(int start, int end, int composedEnd) {
    if (writing) return;
    if (composing()) {
      // A report without underlined text may be a late one, from before the first key.
      if (start == end && (composedEnd < 0 ? editor.follows(composed()) : end == composedEnd)) return;
      editor.finish();
    } else if (shown.candidates.isEmpty() && undo == null || start == end && editor.follows(before)) return;
    learn();
    undo = null;
    close();
  }
}
