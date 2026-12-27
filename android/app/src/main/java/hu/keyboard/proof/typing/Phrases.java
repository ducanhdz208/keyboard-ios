// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * How likely each word is after the one or two words before it, from pairs and triples of words
 * counted in public text. A word that was not counted after both words falls back to the last one
 * alone, and from there to how often it is used at all. Costs are negative natural logs. Words are
 * numbers here; {@link EnglishWords} and {@link VietnameseModel} give them. Never changes, and
 * never learns what is typed.
 */
public final class Phrases {
  /** The start of a sentence or a punctuation mark, a word without a number of its own, digits. */
  public static final int BREAK = 0, UNKNOWN = 1, NUMBER = 2;

  private static final int MAGIC = 0x4b425048;
  /** Stored costs are in twelfths. */
  private static final float UNIT = 1 / 12f;

  /** The fewest uses per billion of a word that has a number; 0 where every word has one. */
  final int floor;
  final int words;
  /** For each word, the cost of leaving its pairs, and where they start. */
  private final byte[] leavePairs;
  private final int[] pairs;
  private final char[] pairWord;
  private final byte[] pairCost;
  /** For each word, where the second words start that have triples with it. */
  private final int[] seconds;
  private final char[] second;
  private final byte[] leaveTriples;
  private final int[] triples;
  private final char[] tripleWord;
  private final byte[] tripleCost;

  private Phrases(ByteBuffer in) throws IOException {
    if (in.getInt() != MAGIC) throw new IOException("Not a phrase table");
    floor = in.getInt();
    words = in.getInt();
    int pairCount = in.getInt(), contexts = in.getInt(), tripleCount = in.getInt();
    leavePairs = bytes(in, words);
    pairs = starts(in, words, pairCount);
    pairWord = lists(in, pairs, pairCount);
    pairCost = bytes(in, pairCount);
    seconds = starts(in, words, contexts);
    second = lists(in, seconds, contexts);
    triples = starts(in, contexts, tripleCount);
    leaveTriples = bytes(in, contexts);
    tripleWord = lists(in, triples, tripleCount);
    tripleCost = bytes(in, tripleCount);
  }

  public static Phrases load(InputStream in) throws IOException {
    try {
      return new Phrases(ByteBuffer.wrap(in.readAllBytes()));
    } catch (RuntimeException damaged) {
      throw new IOException("Damaged phrase table", damaged);
    }
  }

  private static byte[] bytes(ByteBuffer in, int count) {
    byte[] result = new byte[count];
    in.get(result);
    return result;
  }

  private static int varint(ByteBuffer in) {
    int value = 0;
    for (int shift = 0; ; shift += 7) {
      byte b = in.get();
      value |= (b & 127) << shift;
      if (b >= 0) return value;
    }
  }

  /** Where each of the lists starts, from their lengths. */
  private static int[] starts(ByteBuffer in, int lists, int total) throws IOException {
    int[] starts = new int[lists + 1];
    for (int i = 0; i < lists; i++) starts[i + 1] = starts[i] + varint(in);
    if (starts[lists] != total) throw new IOException("Incomplete phrase table");
    return starts;
  }

  /** Lists of numbers in ascending order, stored as the steps between them. */
  private static char[] lists(ByteBuffer in, int[] starts, int total) {
    char[] values = new char[total];
    for (int list = 0; list + 1 < starts.length; list++)
      for (int i = starts[list], value = 0; i < starts[list + 1]; i++)
        values[i] = (char) (value += varint(in));
    return values;
  }

  private static int find(char[] values, int from, int to, int wanted) {
    return Arrays.binarySearch(values, from, to, (char) wanted);
  }

  private static float cost(byte[] costs, int i) {
    return (costs[i] & 255) * UNIT;
  }

  /** Takes the words listed after a context. */
  public interface Listed {
    void word(int word, float cost);
  }

  /** What follows after two words, the older one first. */
  public After after(int first, int last) {
    return new After(first, last);
  }

  public final class After {
    final int first, last;
    private final int triple, tripleEnd, pair, pairEnd;
    /** The cost of a word that only the last word lists, on top of its cost there. */
    private final float toPairs;
    /** The cost of a word that neither lists, on top of its own. */
    public final float unlisted;

    private After(int first, int last) {
      this.first = first;
      this.last = last;
      int context = find(second, seconds[first], seconds[first + 1], last);
      triple = context < 0 ? 0 : triples[context];
      tripleEnd = context < 0 ? 0 : triples[context + 1];
      toPairs = context < 0 ? 0 : Phrases.cost(leaveTriples, context);
      pair = pairs[last];
      pairEnd = pairs[last + 1];
      unlisted = toPairs + Phrases.cost(leavePairs, last);
    }

    /** The cost of a word here. {@code alone} is what it costs without any context. */
    public float cost(int word, float alone) {
      int i = find(tripleWord, triple, tripleEnd, word);
      if (i >= 0) return Phrases.cost(tripleCost, i);
      i = find(pairWord, pair, pairEnd, word);
      return i >= 0 ? toPairs + Phrases.cost(pairCost, i) : unlisted + alone;
    }

    /** Whether the word was counted often enough after these. */
    boolean lists(int word) {
      return find(pairWord, pair, pairEnd, word) >= 0 || find(tripleWord, triple, tripleEnd, word) >= 0;
    }

    /** Every word that is listed here, in no order. */
    public void each(Listed listed) {
      for (int i = triple; i < tripleEnd; i++) listed.word(tripleWord[i], Phrases.cost(tripleCost, i));
      for (int i = pair; i < pairEnd; i++)
        if (find(tripleWord, triple, tripleEnd, pairWord[i]) < 0)
          listed.word(pairWord[i], toPairs + Phrases.cost(pairCost, i));
    }
  }
}
