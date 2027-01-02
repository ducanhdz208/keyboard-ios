// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import hu.keyboard.proof.typing.Phrases;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The Chinese words, how often each is used, and a tree of them by their syllables. Never changes, and
 * never learns what is typed.
 *
 * <p>The children of a node stand in a row in the order of their syllables, and so do the syllables that
 * begin with the same letters. One way to read a word is an entry; the entries of a node are in a row too,
 * the most used word first.
 */
public final class PinyinWords {
  /** The numbers of {@link Phrases} start with its three signs and fit into 16 bits. */
  private static final int SIGNS = 3, NUMBERS = 1 << 16;

  /** All words in one text, to save a hundred thousands of objects. */
  private final String text;
  private final int[] starts;
  private final String[] syllables;
  private final short[] syllable;
  private final int[] children, firstEntry, lastEntry;
  final int[] word;
  /** The cost of each entry without any context, as a negative natural log. */
  final float[] alone;

  private static final int MAGIC = 0x4b425a48;
  /** Stored costs are in parts of this. */
  private static final float UNIT = 1 / 2000f;

  private PinyinWords(ByteBuffer in) throws IOException {
    if (in.getInt() != MAGIC) throw new IOException("Not a word list");
    int words = in.getInt(), ways = in.getInt(), nodes = in.getInt();
    byte[] spelled = new byte[in.getInt()], written = new byte[in.getInt()], lengths = new byte[words];
    in.get(spelled).get(written).get(lengths);
    syllables = new String(spelled, StandardCharsets.UTF_8).split("\n");
    text = new String(written, StandardCharsets.UTF_8);
    starts = new int[words + 1];
    for (int i = 0; i < words; i++) starts[i + 1] = starts[i] + lengths[i];
    children = sums(in, nodes + 1);
    firstEntry = sums(in, nodes);
    lastEntry = sums(in, nodes);
    syllable = new short[nodes];
    in.asShortBuffer().get(syllable);
    in.position(in.position() + 2 * nodes);
    word = ints(in, ways);
    alone = new float[ways];
    for (int i = 0; i < ways; i++) alone[i] = in.getChar() * UNIT;
    if (words == 0 || starts[words] != text.length() || children[nodes] != nodes || in.hasRemaining())
      throw new IOException("Damaged word list");
  }

  private static int[] ints(ByteBuffer in, int count) {
    int[] result = new int[count];
    in.asIntBuffer().get(result);
    in.position(in.position() + 4 * count);
    return result;
  }

  /** Numbers that are stored as the steps between them. */
  private static int[] sums(ByteBuffer in, int count) {
    int[] result = ints(in, count);
    for (int i = 1; i < count; i++) result[i] += result[i - 1];
    return result;
  }

  /** Reads the app's assets/chinese/words.bin, which tools/chinese/build.py makes. */
  public static PinyinWords load(InputStream in) throws IOException {
    try {
      return new PinyinWords(ByteBuffer.wrap(in.readAllBytes()));
    } catch (RuntimeException damaged) {
      throw new IOException("Damaged word list", damaged);
    }
  }

  String text(int word) {
    return text.substring(starts[word], starts[word + 1]);
  }

  /** The number of a word in {@link Phrases}. */
  static int number(int word) {
    return word + SIGNS < NUMBERS ? word + SIGNS : Phrases.UNKNOWN;
  }

  /** The same for a word as it is written. */
  public int number(String written) {
    for (int i = 0; i + SIGNS < NUMBERS && i + 1 < starts.length; i++)
      if (starts[i + 1] - starts[i] == written.length() && text.startsWith(written, starts[i])) return i + SIGNS;
    return Phrases.UNKNOWN;
  }

  /** The word with a number of {@link Phrases}, or null for the signs there. */
  String numbered(int number) {
    return number < SIGNS || number - SIGNS + 1 >= starts.length ? null : text(number - SIGNS);
  }

  /** The number of the longest word that a text ends with, and where that word begins. */
  private int[] ending(String before, int end) {
    if (end == 0) return new int[] {Phrases.BREAK, 0};
    int last = before.codePointBefore(end);
    if (Character.isDigit(last)) return new int[] {Phrases.NUMBER, end - 1};
    if (!Character.isIdeographic(last)) return new int[] {Character.isLetter(last) ? Phrases.UNKNOWN : Phrases.BREAK, 0};
    int best = Phrases.UNKNOWN, length = Character.charCount(last) - 1;
    for (int i = 0; i + SIGNS < NUMBERS && i + 1 < starts.length; i++) {
      int letters = starts[i + 1] - starts[i];
      if (letters > length && letters <= end && before.startsWith(text.substring(starts[i], starts[i + 1]), end - letters)) {
        best = i + SIGNS;
        length = letters;
      }
    }
    return new int[] {best, end - Math.max(length, 1)};
  }

  /** The numbers in {@link Phrases} of the last two words of a text, the older one first. */
  int[] context(String before) {
    int[] last = ending(before, before.length());
    return new int[] {last[0] == Phrases.BREAK ? Phrases.BREAK : ending(before, last[1])[0], last[0]};
  }

  /**
   * Parts pinyin into syllables with spaces, in as few as there can be.
   * shortcut: it does not ask which words are meant, so "fangan" is always "fang an"; take the cut of the best
   * text if that bothers anybody.
   */
  String split(String keys) {
    int n = keys.length();
    float[] cost = new float[n + 1];
    int[] next = new int[n + 1];
    for (int at = n - 1; at >= 0; at--) {
      cost[at] = Float.POSITIVE_INFINITY;
      for (int end = Math.min(n, at + 6); end > at; end--) {
        String part = keys.substring(at, end);
        String spelled = part.equals("lue") || part.equals("nue") ? part.charAt(0) + "ve" : part;
        int first = syllableFrom(spelled);
        float price =
            isSyllable(first, spelled) ? 1
                : end == n && first < syllables.length && syllables[first].startsWith(spelled) ? 1.5f
                : PinyinDecoder.initial(part) ? 3 : part.length() == 1 ? 10 : Float.POSITIVE_INFINITY;
        if (price + cost[end] < cost[at]) {
          cost[at] = price + cost[end];
          next[at] = end;
        }
      }
    }
    StringBuilder result = new StringBuilder(keys.substring(0, n == 0 ? 0 : next[0]));
    for (int at = n == 0 ? 0 : next[0]; at < n; at = next[at]) result.append(' ').append(keys, at, next[at]);
    return result.toString();
  }

  /** The first syllable that does not come before these letters in the alphabet. */
  int syllableFrom(String letters) {
    int at = Arrays.binarySearch(syllables, letters);
    return at < 0 ? -at - 1 : at;
  }

  boolean isSyllable(int number, String letters) {
    return number < syllables.length && syllables[number].equals(letters);
  }

  /** Longer and rarer words than these are swiped in parts. */
  private static final int SWIPED = 16;
  private static final float SELDOM = 14;

  /** The letters that spell each word, and how often that is typed; words that sound the same count together. */
  public SortedMap<String, Double> spelled() {
    SortedMap<String, Double> shares = new TreeMap<>();
    spelled(0, "", shares);
    return shares;
  }

  private void spelled(int node, String before, SortedMap<String, Double> shares) {
    for (int child = children[node]; child < children[node + 1]; child++) {
      String letters = before + syllables[syllable[child]];
      if (letters.length() > SWIPED) continue;
      double share = 0;
      for (int entry = firstEntry[child]; entry < lastEntry[child]; entry++)
        if (alone[entry] < SELDOM) share += Math.exp(-alone[entry]);
      // No swipe is a single key.
      if (share > 0 && letters.length() > 1) shares.merge(letters, share, Double::sum);
      spelled(child, letters, shares);
    }
  }

  /** The first child of a node whose syllable has at least this number. */
  int childFrom(int node, int number) {
    int from = children[node], to = children[node + 1];
    while (from < to) {
      int middle = (from + to) >>> 1;
      if (syllable[middle] < number) from = middle + 1;
      else to = middle;
    }
    return from;
  }

  int syllable(int node) {
    return syllable[node];
  }

  int firstEntry(int node) {
    return firstEntry[node];
  }

  /** Where the entries of a node end. */
  int lastEntry(int node) {
    return lastEntry[node];
  }
}
