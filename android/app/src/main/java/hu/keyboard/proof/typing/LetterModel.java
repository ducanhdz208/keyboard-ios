// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Which letter keys tend to follow the last few keys of a word, from the tables that
 * tools/build_letter_model.py makes out of the bundled dictionaries. It knows the sound of a
 * language rather than its words, so it also covers names, slang and mistyped beginnings.
 */
public final class LetterModel {
  /** Keys a to z and the Spanish Ñ. */
  static final int KEYS = 27;
  /** Previous keys looked at, the word start included; CONTEXT in tools/build_letter_model.py. */
  private static final int CONTEXT = 5;
  /** Share spread evenly over all letters, so no key is ever ruled out. */
  private static final double UNKNOWN = 0.05;
  private static final int ABSENT = 41;
  /** Share for each stored cost, a quarter of a bit apart. */
  private static final double[] SHARE = new double[ABSENT + 1];

  static {
    for (int cost = 0; cost <= ABSENT; cost++)
      SHARE[cost] = (cost == ABSENT ? 0 : (1 - UNKNOWN) * Math.pow(2, -cost / 4.0)) + UNKNOWN / 26;
  }

  private final Map<String, byte[]> table = new HashMap<>();

  private LetterModel() {}

  public static LetterModel load(InputStream in) throws IOException {
    LetterModel model = new LetterModel();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        int tab = line.indexOf('\t');
        if (tab < 0) continue;
        byte[] costs = new byte[KEYS];
        Arrays.fill(costs, (byte) ABSENT);
        for (int i = tab + 1; i + 1 < line.length(); i += 2) {
          int letter = slot(line.charAt(i)), cost = line.charAt(i + 1) - 33;
          if (letter < 0 || cost < 0 || cost >= ABSENT) throw new IOException("Invalid letter table");
          costs[letter] = (byte) cost;
        }
        model.table.put(line.substring(0, tab), costs);
      }
    }
    if (!model.table.containsKey("")) throw new IOException("Incomplete letter table");
    return model;
  }

  static int slot(char letter) {
    return letter >= 'a' && letter <= 'z' ? letter - 'a' : letter == 'ñ' ? 26 : -1;
  }

  private byte[] row(String started) {
    for (int from = Math.max(0, started.length() - CONTEXT); ; from++) {
      byte[] costs = table.get(started.substring(from));
      if (costs != null) return costs;
    }
  }

  /** Share of each letter key after these keys of a word. */
  double[] after(String keys) {
    byte[] costs = row("^" + keys);
    double[] shares = new double[KEYS];
    for (int i = 0; i < KEYS; i++) shares[i] = SHARE[costs[i]];
    return shares;
  }

  /** How likely a word is to start with these keys. */
  public double start(String keys) {
    String started = "^" + keys;
    double share = 1;
    for (int i = 1; i < started.length(); i++) {
      int letter = slot(started.charAt(i));
      share *= letter < 0 ? SHARE[ABSENT] : SHARE[row(started.substring(0, i))[letter]];
    }
    return share;
  }

  /** The letter keys behind a word typed with long-press accents; Spanish Ñ is a key itself. */
  public static String keys(String typed) {
    String word = typed.toLowerCase(Locale.ROOT);
    int plain = 0;
    while (plain < word.length() && word.charAt(plain) < 128) plain++;
    if (plain == word.length()) return word;
    StringBuilder result = new StringBuilder();
    for (char c : Normalizer.normalize(word, Normalizer.Form.NFC).toCharArray()) {
      if (c == 'ñ') result.append(c);
      else if (c == 'ł') result.append('l');
      else if (c == 'ß') result.append('s');
      else if (c == 'ø') result.append('o');
      else if (c == 'œ') result.append("oe");
      else if (c == 'æ') result.append("ae");
      else
        for (char part : Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).toCharArray())
          if (Character.getType(part) != Character.NON_SPACING_MARK) result.append(part);
    }
    return result.toString();
  }
}
