// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.CompositionSessionTest;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.VietnameseModel;
import hu.keyboard.proof.vietnamese.VietnameseSuggestions;

/**
 * Types texts the way people do, through the same classes as the keyboard: taps scatter around their keys,
 * letters are missed, brushed or swapped, and a thumb that aims at the lowest letters may hit the space bar.
 */
public final class Typist {
  /**
   * How often a letter is missed, one too many comes in, and two change places: 5,140 people on Gboard
   * without its help, from the data of Palin et al. 2019 as given by Shi et al. 2025, arXiv 2502.03560.
   */
  private static final double MISSED = 0.0094, EXTRA = 0.0097, SWAPPED = 0.0008;
  /** Where the letters end and the keys below begin. */
  private static final float FLOOR = 144 + 2.5f * TypingData.ROW;
  private static final KeyTargets TARGETS = TypingData.TARGETS;

  public final CompositionSessionTest.Editor editor = new CompositionSessionTest.Editor();
  final WordMemory memory = new WordMemory();
  public final CompositionSession session;
  private final boolean vietnamese;
  /** Whether the Vietnamese marks are typed as digits. */
  private boolean vni;
  /** The digits of the row above the letters, ten keys as wide as those of the first row of letters. */
  private static final String DIGITS = "1234567890";
  private final NextKeys next;
  /** How widely the taps scatter, in key steps. */
  private final double wide, high;
  private Runnable question;
  private NextKeys.Expected expected;
  private String expectedAfter;

  /** @param haste 1 for the usual scatter of taps, more for a hurry */
  public Typist(boolean vietnamese, double haste) {
    this.vietnamese = vietnamese;
    next = vietnamese ? TypingData.VIETNAMESE : TypingData.ENGLISH;
    wide = 0.25 * haste;
    high = 0.22 * haste;
    session = new CompositionSession(editor, new Questions());
    session.setTelex(vietnamese);
    session.setApostrophes(!vietnamese);
    session.reset(true);
  }

  /** The same typist on the VNI keyboard. */
  Typist vni() {
    vni = true;
    session.setVietnameseMode(Telex.Mode.VNI);
    return this;
  }

  private final class Questions implements CompositionSession.Engine {
    @Override
    public void request(String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> reply) {
      request(word, "", previous, x, y, reply);
    }

    @Override
    public void request(String word, String keys, String previous, int[] x, int[] y,
        Consumer<CompositionSession.Result> reply) {
      String context = session.before(), raw = session.raw();
      var last = session.last();
      // Only the final request before the space gets a reply.
      question = () -> reply.accept(answer(word, keys, raw, context, last, x, y));
    }
  }

  private CompositionSession.Result answer(
      String word, String keys, String raw, String before, CompositionSession.Finished last, int[] x, int[] y) {
    if (word.isEmpty() && vietnamese) return VietnameseSuggestions.predict(TypingData.FOLLOWING, before);
    if (!vietnamese)
      return CorrectionManager.again(
          TypingData.ENGLISH_FIXER, last, word, x, y, TARGETS,
          CorrectionManager.english(TypingData.ENGLISH_FIXER, word, before, x, y, TARGETS, memory));
    return VietnameseSuggestions.again(
        TypingData.vietnamese(), last, session.marks(), word, keys, before, x, y, TARGETS,
        VietnameseSuggestions.suggest(
            TypingData.vietnamese(), word, keys, raw, before, x, y, TARGETS, memory, true, vni),
        vni);
  }

  /** Lets the engine answer what it was asked last. */
  public void think() {
    Runnable asked = question;
    question = null;
    if (asked != null) asked.run();
  }

  /** Taps the middle of these keys, where a space waits for the answers. */
  public Typist tap(String keys) {
    for (char key : keys.toCharArray()) {
      if (key == ' ') think();
      boolean board = key == ' ' || Character.isLetter(key);
      float[] middle = board ? TypingData.middle(Character.toLowerCase(key)) : new float[2];
      session.type(String.valueOf(key), Math.round(middle[0]), Math.round(middle[1]));
      if (key == ' ') think();
    }
    return this;
  }

  void clear() {
    editor.text = "";
    editor.start = -1;
    session.reset(true);
  }

  /** The text that comes out when these words, given as letter keys, are typed with the fingers of a seed. */
  String type(String[] keys, long seed) {
    clear();
    for (int i = 0; i < keys.length; i++) {
      Random random = new Random(1000003 * seed + i);
      for (int k = 0; k < 5; k++) random.nextDouble();
      for (char key : slip(keys[i].toLowerCase(Locale.ROOT), random).toCharArray()) tap(key, random);
      tap(' ', random);
    }
    return editor.text.trim();
  }

  /** The keys that the fingers go for, which are not always those of the word. */
  private static String slip(String word, Random random) {
    StringBuilder keys = new StringBuilder(word);
    for (int i = word.length() - 1; i >= 0 && word.length() > 2; i--) {
      double luck = random.nextDouble();
      if (luck < MISSED) keys.deleteCharAt(i);
      else if (luck < MISSED + EXTRA) keys.insert(i + 1, random.nextBoolean() ? word.charAt(i) : neighbour(word.charAt(i), random));
      else if (luck < MISSED + EXTRA + SWAPPED && i > 0) {
        keys.setCharAt(i, word.charAt(i - 1));
        keys.setCharAt(i - 1, word.charAt(i));
        i--;
      }
    }
    return keys.toString();
  }

  private static char neighbour(char letter, Random random) {
    int digit = DIGITS.indexOf(letter);
    if (digit >= 0) return DIGITS.charAt(Math.max(0, Math.min(9, digit + (random.nextBoolean() ? 1 : -1))));
    float[] key = TypingData.middle(letter);
    return TypingData.LETTERS.charAt(nearest(key[0] + (random.nextBoolean() ? 1 : -1) * TypingData.STEP, key[1]));
  }

  private void tap(char key, Random random) {
    int digit = DIGITS.indexOf(key);
    if (digit >= 0) {
      // Its row has a key above each of q to p, and a thumb scatters sideways there as among the letters.
      float x = (float) (TypingData.X[digit] + random.nextGaussian() * wide * TypingData.STEP);
      session.type(String.valueOf(DIGITS.charAt(nearest(x, TypingData.Y[0]))), Math.round(x), 0);
      return;
    }
    float[] middle = TypingData.middle(key);
    boolean bar = key == ' ';
    // A thumb uses the whole right half of the space bar.
    float x = (float) (middle[0] + (bar ? 40 + random.nextGaussian() * TypingData.STEP : random.nextGaussian() * wide * TypingData.STEP));
    float y = (float) (middle[1] + random.nextGaussian() * high * TypingData.ROW);
    if (bar) x = Math.max(310, Math.min(870, x));
    int letter = letter(x, y);
    if (letter >= 0) session.type(String.valueOf(TypingData.LETTERS.charAt(letter)), Math.round(x), Math.round(y));
    else {
      think();
      session.type(" ", Math.round(x), Math.round(y));
      think();
    }
  }

  /** The letter that the keyboard takes a tap for, or -1 for the space bar. The other keys below take none here. */
  private int letter(float x, float y) {
    String typed = session.typedKeys(), before = session.before();
    if (expected == null || !before.equals(expectedAfter)) {
      expected = next.expect(before, session.expected());
      expectedAfter = before;
    }
    NextKeys.Odds odds = typed == null ? null : next.after(typed, expected, memory.own());
    if (y > FLOOR && x > 292 && x < 887) return TARGETS.above(x, y, odds);
    float inside = Math.min(y, FLOOR - 1);
    return TARGETS.resolve(x, inside, nearest(x, inside), odds);
  }

  /** The letter key whose own area holds a point, or the nearest one outside of all. */
  private static int nearest(float x, float y) {
    int row = Math.max(0, Math.min(2, Math.round((y - 144) / TypingData.ROW)));
    int from = row == 0 ? 0 : row == 1 ? 10 : 19, to = row == 0 ? 10 : row == 1 ? 19 : 26, best = from;
    for (int i = from; i < to; i++) if (Math.abs(x - TypingData.X[i]) < Math.abs(x - TypingData.X[best])) best = i;
    return best;
  }

  // ---- Counting ----

  /** What came of a text. */
  static final class Score {
    int words, wrong;
    final List<String> examples = new ArrayList<>();

    double percent() {
      return 100.0 * wrong / words;
    }
  }

  /** Words that differ, with as many put in, left out and exchanged as it takes. */
  static int differences(String[] a, String[] b) {
    int[][] least = new int[a.length + 1][b.length + 1];
    for (int i = 0; i <= a.length; i++)
      for (int j = 0; j <= b.length; j++)
        least[i][j] =
            i == 0 || j == 0
                ? i + j
                : Math.min(
                    least[i - 1][j - 1] + (same(a[i - 1], b[j - 1]) ? 0 : 1),
                    1 + Math.min(least[i - 1][j], least[i][j - 1]));
    return least[a.length][b.length];
  }

  /** Capitals, apostrophes and where a tone mark stands are no difference. */
  static boolean same(String a, String b) {
    return plain(a).equals(plain(b));
  }

  private static String plain(String word) {
    return VietnameseModel.normalize(word.replace("'", "").replace("\u2019", ""));
  }
}
