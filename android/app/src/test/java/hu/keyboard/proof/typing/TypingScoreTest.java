// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.Test;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * How many words come out wrong when people type the sentences of bench/text, with the mistakes that real
 * people make. The limits are a little above what the keyboard does now, so that a change for the worse shows.
 */
public final class TypingScoreTest {
  /** A sentence, and the letter keys that type its words. */
  private record Line(String[] words, String[] keys) {}

  private static List<Line> lines(String text) throws Exception {
    List<Line> lines = new ArrayList<>();
    byte[] file = Files.readAllBytes(Path.of("../../bench/text/" + text + ".keys"));
    for (String line : Normalizer.normalize(new String(file, StandardCharsets.UTF_8), Normalizer.Form.NFC).split("\n")) {
      String[] parts = line.split("\t");
      String[] words = parts[0].trim().split(" "), keys = parts[parts.length - 1].trim().split(" ");
      if (words.length == keys.length && String.join("", keys).matches("[a-zA-Z]+")) lines.add(new Line(words, keys));
    }
    return lines;
  }

  /** The same words as they are typed with VNI: each shape after its letter, the tone at the end of the word. */
  private static List<Line> vni(List<Line> lines) {
    List<Line> typed = new ArrayList<>();
    for (Line line : lines) {
      String[] keys = line.keys().clone();
      for (int i = 0; i < keys.length; i++) {
        String word = line.words()[i].toLowerCase(Locale.ROOT);
        // A word without marks is typed the same way in both.
        if (!VietnameseModel.fold(word).equals(word)) keys[i] = digits(word);
      }
      typed.add(new Line(line.words(), keys));
    }
    return typed;
  }

  private static String digits(String word) {
    StringBuilder keys = new StringBuilder();
    char tone = 0;
    for (char c : Normalizer.normalize(word, Normalizer.Form.NFD).toCharArray()) {
      // Sắc, huyền, hỏi, ngã, nặng.
      int t = "\u0301\u0300\u0309\u0303\u0323".indexOf(c);
      if (t >= 0) tone = (char) ('1' + t);
      else if (c == '\u0302') keys.append('6');
      else if (c == '\u031b') keys.append('7');
      else if (c == '\u0306') keys.append('8');
      else if (c == '\u0111') keys.append("d9");
      else keys.append(c);
    }
    if (tone != 0) keys.append(tone);
    // One 7 makes both horns of ươ.
    return keys.toString().replace("u7o7", "uo7");
  }

  private static Typist.Score score(boolean vietnamese, String text, double haste, int rounds) throws Exception {
    return score(vietnamese, false, text, haste, rounds);
  }

  private static Typist.Score score(boolean vietnamese, boolean vni, String text, double haste, int rounds)
      throws Exception {
    rounds *= Integer.getInteger("score.rounds", 1);
    Typist typist = new Typist(vietnamese, haste);
    if (vni) typist.vni();
    Typist.Score score = new Typist.Score();
    List<Line> lines = vni ? vni(lines(text)) : lines(text);
    String name = vni ? text + " vni" : text;
    for (int round = 1; round <= rounds; round++)
      for (int l = 0; l < lines.size(); l++) {
        Line line = lines.get(l);
        String typed = typist.type(line.keys(), 1000L * round + l);
        int wrong = Typist.differences(typed.split(" +"), line.words());
        score.words += line.words().length;
        score.wrong += wrong;
        if (wrong > 0) score.examples.add(String.join(" ", line.words()) + "  →  " + typed);
      }
    System.out.printf(
        "SCORE %s%s: %d of %d words wrong, %.2f%%%n",
        name, haste > 1 ? " in haste" : "", score.wrong, score.words, score.percent());
    String folder = System.getProperty("score.examples");
    if (folder != null)
      Files.write(Path.of(folder, name + "-" + haste + ".txt"), score.examples, StandardCharsets.UTF_8);
    return score;
  }

  private static void most(double limit, Typist.Score score) {
    assertTrue(score.percent() + "% wrong, for example " + score.examples.subList(0, Math.min(5, score.examples.size())), score.percent() <= limit);
  }

  @Test
  public void vietnamese() throws Exception {
    most(4.8, score(true, "vi", 1, 2));
    most(10.2, score(true, "vi", 1.2, 1));
  }

  /**
   * Far behind Telex, mostly for the digits themselves: a thumb that hits the one beside, misses it or hits it twice
   * changes the marks, and those are taken as typed.
   */
  @Test
  public void vietnameseVni() throws Exception {
    most(16.5, score(true, true, "vi", 1, 2));
    most(31, score(true, true, "vi", 1.2, 1));
  }

  @Test
  public void english() throws Exception {
    most(2.4, score(false, "en", 1, 3));
    most(6, score(false, "en", 1.2, 2));
  }
}
