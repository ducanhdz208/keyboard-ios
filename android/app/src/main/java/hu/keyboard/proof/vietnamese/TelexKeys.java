// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.WordTree;

/**
 * The keys that type each Vietnamese syllable in Telex. Most people add a shape right after its
 * vowel and the tone at the very end ("tieengs"); the other orders Telex accepts get a small share.
 */
public final class TelexKeys {
  /** One way to type a syllable, and how often it is typed that way. */
  public record Way(String keys, double share) {}

  private static final double TONE_LAST = 0.80, TONE_EARLY = 0.10, SHAPES_LAST = 0.05;
  /** The share of those who type a word without any of its marks. */
  static final double BARE = 0.05;
  /**
   * With more ư than this a word is no syllable, but one that somebody stresses by holding the key. Each ư can be
   * typed in several ways, and for twenty of them all ways together are more than the memory holds.
   */
  private static final int HORNS = 2;

  /** The words are the numbers of {@link VietnameseModel#number}. */
  public final WordTree words;
  public final KeyTree tree;

  public TelexKeys(VietnameseModel model) {
    record Typed(String keys, int syllable, double share) {}
    List<Typed> all = new ArrayList<>();
    for (int i = 0; i < model.size(); i++)
      // Foreign words and chat spellings such as "ko" are in the counts too; misspellings go.
      if (model.real(i) || model.text(i).equals(VietnameseModel.fold(model.text(i))))
        for (Way way : ways(model.base(i), model.tone(i)))
          if (letters(way.keys())) all.add(new Typed(way.keys(), i, way.share()));
    all.sort((a, b) -> a.keys().compareTo(b.keys()));
    int n = all.size();
    String[] keys = new String[n];
    int[] word = new int[n];
    float[] typed = new float[n], alone = new float[n];
    BitSet kept = new BitSet();
    for (int k = 0; k < n; k++) {
      Typed way = all.get(k);
      keys[k] = way.keys();
      word[k] = VietnameseModel.number(way.syllable());
      typed[k] = (float) -Math.log(way.share());
      alone[k] = model.alone(way.syllable());
      if (!model.real(way.syllable())) kept.set(k);
    }
    words = new WordTree(keys, word, typed, alone, kept, VietnameseModel.number(model.size()));
    tree = words.tree;
  }

  /** The syllables typed by the keys that lead to a node are numbered from here to the next node. */
  int first(int node) {
    return words.first(node);
  }

  public int syllable(int entry) {
    return words.word(entry) - VietnameseModel.number(0);
  }

  /** Negative log of how often the syllable is typed this way. */
  float cost(int entry) {
    return words.typed(entry);
  }

  public static boolean letters(String keys) {
    for (int i = 0; i < keys.length(); i++)
      if (keys.charAt(i) < 'a' || keys.charAt(i) > 'z') return false;
    return !keys.isEmpty();
  }

  /** Whether a word is its keys with a repeated key typed only once, as Telex makes "as" of "ass". */
  public static boolean doubled(String word, String keys) {
    int at = 0;
    for (int i = 0; i < keys.length(); i++) {
      char key = keys.charAt(i);
      if (at < word.length() && word.charAt(at) == key) at++;
      else if (i == 0 || keys.charAt(i - 1) != key) return false;
    }
    return at == word.length() && at < keys.length();
  }

  /**
   * Whether a mark was taken back on purpose, as in "offc" for "ofc": a mark key was typed twice in
   * a row where typed once it makes no Vietnamese word, so that it is no slip as in "banss". A key
   * alone, as in "www", is only held or stressed.
   */
  static boolean undone(String word, String keys, VietnameseModel model) {
    if (!letters(word) || !doubled(word, keys) || keys.chars().distinct().count() < 2) return false;
    for (int i = 1; i < keys.length(); i++)
      if (keys.charAt(i) == keys.charAt(i - 1) && "sfrxjwd".indexOf(keys.charAt(i)) >= 0) {
        int once = model.find(Telex.compose(keys.substring(0, i) + keys.substring(i + 1)));
        if (once < 0 || !model.real(once)) return true;
      }
    return false;
  }

  /**
   * Every usual way to type a syllable given without its tone, the first of them with each shape right after its vowel
   * and the tone at the end. The shares add up to one.
   */
  public static List<Way> ways(String base, int tone) {
    int n = base.length();
    char[] plain = new char[n], shape = new char[n];
    int vowelEnd = 0, horns = 0;
    boolean shaped = false;
    for (int i = 0; i < n; i++) {
      String keys = Telex.keys(base.substring(i, i + 1));
      plain[i] = keys.isEmpty() ? '?' : keys.charAt(0);
      shape[i] = keys.length() > 1 ? keys.charAt(1) : 0;
      if ("aeiouy".indexOf(plain[i]) >= 0) vowelEnd = i + 1;
      if (shape[i] != 0) shaped = true;
      if (horned(plain, shape, i)) horns++;
    }
    String mark = tone == 0 ? "" : Telex.toneKey(tone), bare = new String(plain);
    Map<String, Double> ways = new LinkedHashMap<>();
    if (!shaped && tone == 0) return List.of(new Way(bare, 1));
    boolean every = horns <= HORNS;
    Map<String, Double> inline = inline(plain, shape, 0, n, every), early = inline(plain, shape, 0, vowelEnd, every);
    String tail = bare.substring(vowelEnd);
    inline.forEach((keys, share) -> ways.merge(keys + mark, TONE_LAST * share, Double::sum));
    early.forEach((keys, share) -> ways.merge(keys + mark + tail, TONE_EARLY * share, Double::sum));
    ways.merge(bare, BARE, Double::sum);
    StringBuilder late = new StringBuilder(bare);
    for (int i = 0; i < n; i++)
      if (shape[i] != 0 && late.indexOf(String.valueOf(shape[i]), n) < 0) late.append(shape[i]);
    ways.merge(late + mark, SHAPES_LAST, Double::sum);
    List<Way> result = new ArrayList<>();
    ways.forEach((keys, share) -> result.add(new Way(keys, share)));
    return result;
  }

  private static boolean horned(char[] plain, char[] shape, int at) {
    return plain[at] == 'u' && shape[at] == 'w';
  }

  /**
   * Shapes typed right where they belong; ươ, ưa and ư have more than one usual way.
   *
   * @param every whether all of these count, or only the first one at each place
   */
  private static Map<String, Double> inline(char[] plain, char[] shape, int from, int to, boolean every) {
    Map<String, Double> result = new LinkedHashMap<>();
    if (from >= to) {
      result.put("", 1.0);
      return result;
    }
    boolean horn = horned(plain, shape, from);
    char next = from + 1 < to ? plain[from + 1] : 0;
    boolean uo = horn && next == 'o' && shape[from + 1] == 'w', ua = horn && next == 'a' && from + 2 == plain.length;
    Map<String, Double> rest = inline(plain, shape, from + (uo || ua ? 2 : 1), to, every);
    if (uo) {
      join(result, "uow", every ? 0.5 : 1, rest);
      if (every) join(result, "uwow", 0.25, rest);
      if (every) join(result, "uwo", 0.25, rest);
    } else if (ua) {
      join(result, "uwa", every ? 0.5 : 1, rest);
      if (every) join(result, "uaw", 0.5, rest);
    } else if (horn) {
      join(result, "uw", every ? 0.92 : 1, rest);
      if (every) join(result, "w", 0.08, rest);
    } else {
      String keys = shape[from] == 0 ? plain[from] + "" : "" + plain[from] + shape[from];
      join(result, keys, 1, rest);
    }
    return result;
  }

  private static void join(
      Map<String, Double> into, String keys, double share, Map<String, Double> rest) {
    rest.forEach((tail, part) -> into.merge(keys + tail, share * part, Double::sum));
  }
}
