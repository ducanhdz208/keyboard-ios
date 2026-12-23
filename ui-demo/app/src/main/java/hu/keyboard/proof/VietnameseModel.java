// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vietnamese suggestions from a syllable model: how often each syllable is used (subtitles for
 * conversation, Wikipedia for written text) and which syllable tends to follow which (Wikipedia
 * pairs, moved toward conversation). Typing completes and adds tone marks to the current syllable
 * ("tieng" offers tiếng, "vie" offers việt); after a space it predicts the next one. Read-only: it
 * never learns what is typed.
 */
final class VietnameseModel {
  /** Share of the conversational (subtitle) counts in a syllable's probability. */
  private static final double SPOKEN = 0.75;
  /** Weight of the pair model against the syllable model when a previous syllable is known. */
  private static final double PAIR = 0.6;
  /** Log-probability cost of each letter a completion adds beyond what was typed. */
  private static final double COMPLETION_COST = 1.1;

  private final String[] text, base, skeleton;
  private final int[] tone;
  /** Spelled the way Vietnamese is; the counts also hold foreign names and misspellings. */
  private final boolean[] real;
  private final double[] probability;
  private final Map<String, Integer> index = new HashMap<>();
  private final Map<Integer, int[]> nextIds = new HashMap<>();
  /** P(next | previous) as counted, for completing what is typed. */
  private final Map<Integer, double[]> nextCounted = new HashMap<>();
  /** The same moved toward conversation, for predicting the next syllable before any typing. */
  private final Map<Integer, double[]> nextProbability = new HashMap<>();

  record Suggestion(String text, double probability) {}

  private VietnameseModel(List<String[]> syllables, List<String[]> pairs) {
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
    Map<Integer, List<double[]>> following = new HashMap<>();
    for (String[] pair : pairs) {
      Integer first = index.get(pair[0]), second = index.get(pair[1]);
      if (first == null || second == null) continue;
      // The same correction as tools/extract_vietnamese_counts.py: a pair counts more when its
      // second syllable is more common in conversation than in Wikipedia.
      double ratio =
          ((spoken[second] + 1) / spokenTotal) / ((written[second] + 1) / writtenTotal);
      long count = Long.parseLong(pair[2]);
      double weight = count * Math.min(Math.max(ratio, 0.1), 20.0);
      following.computeIfAbsent(first, k -> new ArrayList<>()).add(new double[] {second, weight, count});
    }
    for (Map.Entry<Integer, List<double[]>> e : following.entrySet()) {
      List<double[]> list = e.getValue();
      list.sort((a, b) -> Double.compare(b[1], a[1]));
      double total = 0, counted = 0;
      for (double[] item : list) {
        total += item[1];
        counted += item[2];
      }
      int[] ids = new int[list.size()];
      double[] values = new double[list.size()], raw = new double[list.size()];
      for (int i = 0; i < ids.length; i++) {
        ids[i] = (int) list.get(i)[0];
        values[i] = list.get(i)[1] / total;
        raw[i] = list.get(i)[2] / counted;
      }
      nextIds.put(e.getKey(), ids);
      nextProbability.put(e.getKey(), values);
      nextCounted.put(e.getKey(), raw);
    }
  }

  /** Reads the app's assets/vietnamese/syllables.tsv and pairs.tsv (from data/vietnamese/). */
  static VietnameseModel load(InputStream syllables, InputStream pairs) throws IOException {
    return new VietnameseModel(rows(syllables), rows(pairs));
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

  int size() {
    return text.length;
  }

  String text(int i) {
    return text[i];
  }

  /** The syllable's letters with their shape marks but without the tone. */
  String base(int i) {
    return base[i];
  }

  int tone(int i) {
    return tone[i];
  }

  /** The syllable's letters without any marks. */
  String skeleton(int i) {
    return skeleton[i];
  }

  double probability(int i) {
    return probability[i];
  }

  /** What a syllable costs without any context. */
  float alone(int i) {
    return (float) -Math.log(probability[i]);
  }

  /** The syllable's number in {@link Phrases}. */
  static int number(int i) {
    return i + 3;
  }

  /** The numbers in {@link Phrases} of the last two words of a text, the older one first. */
  int[] context(String before) {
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
  boolean real(int i) {
    return real[i];
  }

  /** The syllable's number, or -1 for anything else. */
  int find(String word) {
    return index.getOrDefault(normalize(word), -1);
  }

  /** How likely each syllable is to follow a word. */
  Following following(String previous) {
    int before = find(previous);
    int[] ids = before < 0 ? null : nextIds.get(before);
    return ids == null ? new Following(new int[0], new double[0]) : new Following(ids, nextProbability.get(before));
  }

  /** The syllables that often follow one word, with their share among those. */
  final class Following {
    final int[] ids;
    private final double[] shares;

    private Following(int[] ids, double[] shares) {
      this.ids = ids;
      this.shares = shares;
    }

    /** The share of the syllable at a place in {@link #ids}, most likely first. */
    double share(int place) {
      return shares[place];
    }

    /** How likely a syllable is here, when the pair counts weigh {@code pairs} against its own. */
    double probability(int i, double pairs) {
      if (ids.length == 0) return probability[i];
      double pair = 0;
      for (int k = 0; k < ids.length; k++) if (ids[k] == i) pair = shares[k];
      return pairs * pair + (1 - pairs) * probability[i];
    }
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
   */
  List<Suggestion> suggest(String word, String previous, int limit) {
    Telex.Word typed = Telex.parse(word.toLowerCase(Locale.ROOT));
    String typedBase = typed.base(), typedSkeleton = fold(typedBase);
    if (typedSkeleton.isEmpty() || !typedSkeleton.chars().allMatch(Character::isLetter))
      return List.of();
    Integer before = index.get(normalize(previous));
    Map<Integer, Double> pair = new HashMap<>();
    if (before != null && nextIds.containsKey(before)) {
      int[] ids = nextIds.get(before);
      double[] values = nextCounted.get(before);
      for (int i = 0; i < ids.length; i++) pair.put(ids[i], values[i]);
    }
    // The shaped letters the user typed (â ă ê ô ơ ư đ), by position; 0 where any form fits.
    char[] required = new char[typedBase.length()];
    for (int k = 0; k < required.length; k++) {
      char c = typedBase.charAt(k);
      if (c != typedSkeleton.charAt(k)) required[k] = c;
    }
    PriorityQueue<double[]> best = new PriorityQueue<>(Comparator.comparingDouble(a -> a[1]));
    for (int i = 0; i < text.length; i++) {
      if (!skeleton[i].startsWith(typedSkeleton) || !keepsMarks(required, typed.tone(), i)) continue;
      double p =
          before == null || pair.isEmpty()
              ? probability[i]
              : PAIR * pair.getOrDefault(i, 0.0) + (1 - PAIR) * probability[i];
      double score =
          Math.log(p) - COMPLETION_COST * (skeleton[i].length() - typedSkeleton.length());
      best.add(new double[] {i, score, p});
      if (best.size() > limit) best.poll();
    }
    List<double[]> ordered = new ArrayList<>(best);
    ordered.sort((a, b) -> Double.compare(b[1], a[1]));
    List<Suggestion> result = new ArrayList<>();
    for (double[] item : ordered) result.add(new Suggestion(text[(int) item[0]], item[2]));
    return result;
  }

  /** The syllables most likely to follow {@code previous}, or none when it is unknown. */
  List<String> predict(String previous, int limit) {
    Integer before = index.get(normalize(previous));
    if (before == null || !nextIds.containsKey(before)) return List.of();
    int[] ids = nextIds.get(before);
    List<String> result = new ArrayList<>();
    for (int i = 0; i < ids.length && result.size() < limit; i++) result.add(text[ids[i]]);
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
  static String normalize(String word) {
    if (word == null || word.isEmpty()) return "";
    Telex.Word parsed = Telex.parse(word.toLowerCase(Locale.ROOT));
    return Telex.render(parsed.base(), parsed.tone());
  }

  /** Letters without any marks: tiếng and tiêng both become tieng, đ becomes d. */
  static String fold(String value) {
    String parts = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
    StringBuilder plain = new StringBuilder(parts.length());
    for (int i = 0; i < parts.length(); i++) {
      char c = parts.charAt(i);
      if (Character.getType(c) != Character.NON_SPACING_MARK) plain.append(c == 'đ' ? 'd' : c);
    }
    return plain.toString();
  }
}
