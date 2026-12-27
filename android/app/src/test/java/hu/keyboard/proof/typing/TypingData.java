// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import hu.keyboard.proof.vietnamese.LoanWords;
import hu.keyboard.proof.vietnamese.NextSyllables;
import hu.keyboard.proof.vietnamese.TelexFixer;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/** The bundled language data and a standard QWERTY board for the typing tests. */
public final class TypingData {
  static final float STEP = 115.9f, ROW = 162;
  private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
  private static final float[] LEFT = {67.95f, 125.9f, 241.8f};
  public static final String LETTERS = String.join("", ROWS);
  public static final float[] X = new float[26], Y = new float[26];

  public static final VietnameseModel SYLLABLES;
  public static final NextSyllables FOLLOWING;
  public static final NextKeys ENGLISH, VIETNAMESE;
  public static final TelexFixer FIXER;
  public static final EnglishFixer ENGLISH_FIXER;
  public static final EnglishWords ENGLISH_WORDS;
  public static final KeyTargets TARGETS;

  static {
    int n = 0;
    for (int r = 0; r < ROWS.length; r++)
      for (int i = 0; i < ROWS[r].length(); i++) {
        X[n] = LEFT[r] + i * STEP;
        Y[n++] = 144 + r * ROW;
      }
    TARGETS = new KeyTargets(LETTERS.toCharArray(), X, Y, STEP, ROW, 300, 879, TapHabit.Shift.NONE);
    try {
      SYLLABLES = VietnameseModel.load(open("vietnamese/syllables.tsv"));
      Phrases syllables = Phrases.load(open("phrases/vi.bin"));
      FOLLOWING = new NextSyllables(SYLLABLES, syllables);
      Phrases phrases = Phrases.load(open("phrases/en.bin"));
      EnglishWords words = new EnglishWords(open("letters/en_words.tsv"), phrases);
      ENGLISH_WORDS = words;
      LoanWords foreign = new LoanWords(words, phrases, KeyTree.load(open("vietnamese/loans.tsv")));
      LetterModel english = letters("en"), vietnamese = letters("vi");
      TelexKeys telex = new TelexKeys(SYLLABLES);
      Mistakes mistakes = Mistakes.load(open("letters/en_mistakes.tsv"));
      ENGLISH_FIXER = new EnglishFixer(words, phrases, letters("new_words"), mistakes);
      ENGLISH = new NextKeys(english, words.words.tree);
      VIETNAMESE = new NextKeys(vietnamese, foreign, SYLLABLES, FOLLOWING, telex);
      FIXER = new TelexFixer(SYLLABLES, telex, foreign, VIETNAMESE, vietnamese, english, syllables);
    } catch (IOException missing) {
      throw new UncheckedIOException(missing);
    }
  }

  private TypingData() {}

  /** What the Vietnamese keyboard works with. */
  public static TypingModels.Vietnamese vietnamese() {
    return new TypingModels.Vietnamese(SYLLABLES, FOLLOWING, VIETNAMESE, FIXER, ENGLISH_FIXER);
  }

  public static LetterModel letters(String language) throws IOException {
    return LetterModel.load(open("letters/" + language + ".txt"));
  }

  public static FileInputStream open(String asset) throws IOException {
    return new FileInputStream("src/main/assets/" + asset);
  }

  /** Taps that all land part of the way from the typed keys to those in {@code toward}. */
  public static Taps taps(String keys, String toward, float part) {
    int[] x = new int[keys.length()], y = new int[keys.length()];
    for (int i = 0; i < x.length; i++) {
      float[] tap = between(keys.charAt(i), toward.charAt(i), part);
      x[i] = Math.round(tap[0]);
      y[i] = Math.round(tap[1]);
    }
    return TARGETS.read(keys, x, y);
  }

  /** The tap in the middle of a letter key or of the space bar. */
  public static float[] middle(char letter) {
    if (letter == ' ') return new float[] {589, 144 + 3 * ROW};
    int i = LETTERS.indexOf(letter);
    return new float[] {X[i], Y[i]};
  }

  /** A tap part of the way from the middle of one key to the middle of another. */
  static float[] between(char from, char to, float part) {
    float[] a = middle(from), b = middle(to);
    return new float[] {a[0] + (b[0] - a[0]) * part, a[1] + (b[1] - a[1]) * part};
  }
}
