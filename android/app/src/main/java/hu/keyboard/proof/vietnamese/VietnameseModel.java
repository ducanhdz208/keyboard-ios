// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import hu.keyboard.proof.typing.Phrases;

/**
 * The Vietnamese syllables and how often each is used (subtitles for conversation, Wikipedia for written
 * text). Typing completes and adds tone marks to the current syllable ("tieng" offers tiếng, "vie" offers
 * việt); what tends to follow is up to {@link NextSyllables}. Read-only: it never learns what is typed.
 */
public final class VietnameseModel {
  /** Share of the conversational (subtitle) counts in a syllable's probability. */
  private static final double SPOKEN = 0.75;
  /** Log-probability cost of each letter a completion adds beyond what was typed. */
  private static final double COMPLETION_COST = 1.1;

  private final String[] text, base, skeleton;
  private final int[] tone;
  /** Spelled the way Vietnamese is; the counts also hold foreign names and misspellings. */
  private final boolean[] real;
  private final double[] probability;
  private final Map<String, Integer> index = new HashMap<>();

  record Suggestion(String text, double probability) {}

  private VietnameseModel(List<String[]> syllables) {
    int n = syllables.size();
    text = new String[n];
    base = new String[n];
    skeleton = new String[n];
    tone = new int[n];
    real = new boolean[n];
    probability = new double[n];
    double spokenTotal = 0, writtenTotal = 0;
    long[] spoken = new long[n], written = new long[n];
    for (int i = 0; i < n; i++) {
      spoken[i] = Long.parseLong(syllables.get(i)[1]);
      written[i] = Long.parseLong(syllables.get(i)[2]);
      spokenTotal += spoken[i];
      writtenTotal += written[i];
    }
    for (int i = 0; i < n; i++) {
      String s = syllables.get(i)[0];
      Telex.Word parsed = Telex.parse(s);
      text[i] = s;
      base[i] = parsed.base();
      tone[i] = parsed.tone();
      real[i] = Telex.sounds(base[i], tone[i], true);
      skeleton[i] = fold(parsed.base());
      probability[i] =
          SPOKEN * (spoken[i] + 0.5) / spokenTotal + (1 - SPOKEN) * (written[i] + 0.5) / writtenTotal;
      index.put(s, i);
    }
  }

  /** Reads the app's assets/vietnamese/syllables.tsv (from data/vietnamese/). */
  public static VietnameseModel load(InputStream syllables) throws IOException {
    return new VietnameseModel(rows(syllables));
  }

  private static List<String[]> rows(InputStream in) throws IOException {
    List<String[]> result = new ArrayList<>();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        if (line.isEmpty() || line.startsWith("#")) continue;
        String[] parts = line.split("\t");
        if (parts.length == 3) result.add(parts);
      }
    }
    return result;
  }

  public int size() {
    return text.length;
  }

  public String text(int i) {
    return text[i];
  }

  /** The syllable's letters with their shape marks but without the tone. */
  public String base(int i) {
    return base[i];
  }

  public int tone(int i) {
    return tone[i];
  }

  /** The syllable's letters without any marks. */
  public String skeleton(int i) {
    return skeleton[i];
  }

  public double probability(int i) {
    return probability[i];
  }

  /** What a syllable costs without any context. */
  public float alone(int i) {
    return (float) -Math.log(probability[i]);
  }

  /** The syllable's number in {@link Phrases}. */
  public static int number(int i) {
    return i + 3;
  }

  /** The numbers in {@link Phrases} of the last two words of a text, the older one first. */
  public int[] context(String before) {
    int[] context = {Phrases.BREAK, Phrases.BREAK};
    Matcher parts = PART.matcher(before);
    while (parts.find()) {
      char first = parts.group().charAt(0);
      int syllable = Character.isLetter(first) ? find(parts.group()) : -1;
      boolean word = Character.isLetterOrDigit(first);
      context[0] = word ? context[1] : Phrases.BREAK;
      if (!word) context[1] = Phrases.BREAK;
      else if (Character.isDigit(first)) context[1] = Phrases.NUMBER;
      else context[1] = syllable < 0 ? Phrases.UNKNOWN : number(syllable);
    }
    return context;
  }

  /** A word, a number, or a punctuation mark. */
  private static final Pattern PART = Pattern.compile("[\\p{L}\\p{M}]+|\\d[\\d.,:/]*|\\S");

  /** Whether the entry is a Vietnamese syllable, rather than a foreign word or a misspelling. */
  public boolean real(int i) {
    return real[i];
  }

  /** The syllable's number, or -1 for anything else. */
  public int find(String word) {
    return index.getOrDefault(normalize(word), -1);
  }

  boolean known(String word) {
    return index.containsKey(normalize(word));
  }

  double probability(String word) {
    Integer i = index.get(normalize(word));
    return i == null ? 0 : probability[i];
  }

  /**
   * Syllables that complete or add marks to {@code word}, most likely first. Marks the user typed
   * are kept: "tiê" offers tiếng and tiền but not tìm. The word itself is included when it is a
   * syllable, so callers can compare it with the alternatives.
   *
   * @param after what the words before make likely
   */
  List<Suggestion> suggest(String word, Phrases.After after, int limit) {
    Telex.Word typed = Telex.parse(word.toLowerCase(Locale.ROOT));
    String typedBase = typed.base(), typedSkeleton = fold(typedBase);
    if (typedSkeleton.isEmpty() || !typedSkeleton.chars().allMatch(Character::isLetter))
      return List.of();
    // A mark that Vietnamese does not put on this letter stands on its own, as in "x̂": no syllable has it.
    if (typedSkeleton.length() != typedBase.length()) return List.of();
    // The shaped letters the user typed (â ă ê ô ơ ư đ), by position; 0 where any form fits.
    char[] required = new char[typedBase.length()];
    for (int k = 0; k < required.length; k++) {
      char c = typedBase.charAt(k);
      if (c != typedSkeleton.charAt(k)) required[k] = c;
    }
    PriorityQueue<double[]> best = new PriorityQueue<>(Comparator.comparingDouble(a -> a[1]));
    for (int i = 0; i < text.length; i++) {
      if (!skeleton[i].startsWith(typedSkeleton) || !keepsMarks(required, typed.tone(), i)) continue;
      double cost = after.cost(number(i), alone(i));
      double score = -cost - COMPLETION_COST * (skeleton[i].length() - typedSkeleton.length());
      best.add(new double[] {i, score, Math.exp(-cost)});
      if (best.size() > limit) best.poll();
    }
    List<double[]> ordered = new ArrayList<>(best);
    ordered.sort((a, b) -> Double.compare(b[1], a[1]));
    List<Suggestion> result = new ArrayList<>();
    for (double[] item : ordered) result.add(new Suggestion(text[(int) item[0]], item[2]));
    return result;
  }

  /** Every shaped letter (â ă ê ô ơ ư đ) and the tone the user typed must stay. */
  private boolean keepsMarks(char[] required, int typedTone, int i) {
    if (typedTone != 0 && tone[i] != typedTone) return false;
    String candidate = base[i];
    if (candidate.length() < required.length) return false;
    for (int k = 0; k < required.length; k++)
      if (required[k] != 0 && candidate.charAt(k) != required[k]) return false;
    return true;
  }

  /** Lowercase, classic tone placement, as the model stores syllables. */
  public static String normalize(String word) {
    if (word == null || word.isEmpty()) return "";
    Telex.Word parsed = Telex.parse(word.toLowerCase(Locale.ROOT));
    return Telex.render(parsed.base(), parsed.tone());
  }

  /** Letters without any marks: tiếng and tiêng both become tieng, đ becomes d. */
  public static String fold(String value) {
    String parts = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
    StringBuilder plain = new StringBuilder(parts.length());
    for (int i = 0; i < parts.length(); i++) {
      char c = parts.charAt(i);
      if (Character.getType(c) != Character.NON_SPACING_MARK) plain.append(c == 'đ' ? 'd' : c);
    }
    return plain.toString();
  }
}
