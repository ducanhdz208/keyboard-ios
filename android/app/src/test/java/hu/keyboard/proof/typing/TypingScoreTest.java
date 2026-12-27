// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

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

  private static Typist.Score score(boolean vietnamese, String text, double haste, int rounds) throws Exception {
    rounds *= Integer.getInteger("score.rounds", 1);
    Typist typist = new Typist(vietnamese, haste);
    Typist.Score score = new Typist.Score();
    List<Line> lines = lines(text);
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
        text, haste > 1 ? " in haste" : "", score.wrong, score.words, score.percent());
    String folder = System.getProperty("score.examples");
    if (folder != null)
      Files.write(Path.of(folder, text + "-" + haste + ".txt"), score.examples, StandardCharsets.UTF_8);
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

  @Test
  public void english() throws Exception {
    most(2.4, score(false, "en", 1, 3));
    most(6, score(false, "en", 1.2, 2));
  }
}
