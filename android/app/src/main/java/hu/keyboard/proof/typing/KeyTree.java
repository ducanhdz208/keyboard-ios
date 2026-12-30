// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * A read-only prefix tree of the letter keys that type known words, with the share of all typing
 * that passes through each prefix. Nodes lie in depth-first order, so the children of a node follow
 * it and a subtree is one range.
 */
public final class KeyTree {
  public static final int LETTERS = 27;
  private static final int END = 0x80;

  /** The letter of each node, 0 to 26; the high bit marks the end of a word. */
  private byte[] letter = new byte[1024];
  /** The first node after each node's subtree. */
  private int[] after = new int[1024];
  /** Share of all words that start with the node's path. */
  private float[] mass = new float[1024];
  /** Negative log of the mass. */
  private float[] cost;
  private int size;

  private KeyTree() {}

  public int size() {
    return size;
  }

  public int letter(int node) {
    return letter[node] & ~END & 0xff;
  }

  public boolean ends(int node) {
    return (letter[node] & END) != 0;
  }

  public int after(int node) {
    return after[node];
  }

  float mass(int node) {
    return mass[node];
  }

  float cost(int node) {
    return cost[node];
  }

  /** Slot index for a letter key ('a'..'z' -> 0..25, 'ñ' -> 26), or -1 otherwise. */
  public static int slot(char letter) {
    return letter >= 'a' && letter <= 'z' ? letter - 'a' : letter == 'ñ' ? 26 : -1;
  }

  /** Letter key character for a slot in 0..26. */
  public static char letterChar(int slot) {
    if (slot < 0 || slot >= LETTERS) throw new IllegalArgumentException("Invalid slot: " + slot);
    return slot == 26 ? 'ñ' : (char) ('a' + slot);
  }

  /** Whether {@code keys} is non-empty and consists exclusively of letter keys in {@link #slot(char)}. */
  public static boolean isKeySequence(CharSequence keys) {
    if (keys == null || keys.length() == 0) return false;
    for (int i = 0; i < keys.length(); i++) if (slot(keys.charAt(i)) < 0) return false;
    return true;
  }

  /** The node for these keys, 0 for none typed yet, or -1 when no word starts with them. */
  public int find(CharSequence keys) {
    int node = 0;
    for (int i = 0; i < keys.length(); i++) {
      int wanted = slot(keys.charAt(i));
      if (wanted < 0) return -1;
      node = child(node, wanted);
      if (node < 0) return -1;
    }
    return node;
  }

  int child(int node, int wanted) {
    for (int c = node + 1; c < after[node]; c = after[c]) if (letter(c) == wanted) return c;
    return -1;
  }

  /** Share of the words that end exactly at a node. */
  public float word(int node) {
    if (node < 0 || !ends(node)) return 0;
    float rest = mass[node];
    for (int c = node + 1; c < after[node]; c = after[c]) rest -= mass[c];
    return Math.max(rest, 1e-9f);
  }

  /** Reads "word, tab, count" lines in alphabetical order; lines that start with # are notes. */
  public static KeyTree load(InputStream in) throws IOException {
    Builder builder = new Builder();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
      String line;
      while ((line = reader.readLine()) != null) {
        int tab = line.indexOf('\t');
        if (tab > 0 && line.charAt(0) != '#')
          builder.add(line.substring(0, tab), Integer.parseInt(line, tab + 1, line.length(), 10));
      }
    } catch (RuntimeException invalid) {
      throw new IOException("Invalid word list", invalid);
    }
    return builder.build();
  }

  /** Takes words in alphabetical order; the same keys may come again. */
  public static final class Builder {
    private final KeyTree tree = new KeyTree();
    /** The open nodes from the root to the last word's end, and what passed through each so far. */
    private final int[] open = new int[64];
    private final double[] passed = new double[64];
    private int depth;
    private String last = "";

    public Builder() {
      node(0);
    }

    private int node(int letter) {
      int n = tree.size++;
      if (n == tree.letter.length) {
        tree.letter = Arrays.copyOf(tree.letter, 2 * n);
        tree.after = Arrays.copyOf(tree.after, 2 * n);
        tree.mass = Arrays.copyOf(tree.mass, 2 * n);
      }
      tree.letter[n] = (byte) letter;
      return n;
    }

    /** Adds a word and returns the node it ends at. */
    public int add(String keys, double share) {
      if (keys.isEmpty() || keys.length() >= open.length || keys.compareTo(last) < 0)
        throw new IllegalArgumentException("Words must come in order");
      int common = 0;
      while (common < keys.length() && common < last.length() && keys.charAt(common) == last.charAt(common))
        common++;
      while (depth > common) close();
      for (int i = common; i < keys.length(); i++) {
        int l = slot(keys.charAt(i));
        if (l < 0) throw new IllegalArgumentException("Not a letter key");
        open[++depth] = node(l);
        passed[depth] = 0;
      }
      passed[depth] += share;
      tree.letter[open[depth]] |= (byte) END;
      last = keys;
      return open[depth];
    }

    private void close() {
      int n = open[depth];
      tree.after[n] = tree.size;
      tree.mass[n] = (float) passed[depth];
      if (depth > 0) passed[depth - 1] += passed[depth];
      depth--;
    }

    /** Finishes the tree and turns the counts into shares of the whole. */
    public KeyTree build() {
      while (depth > 0) close();
      close();
      KeyTree t = tree;
      float total = t.mass[0];
      t.letter = Arrays.copyOf(t.letter, t.size);
      t.after = Arrays.copyOf(t.after, t.size);
      t.mass = Arrays.copyOf(t.mass, t.size);
      t.cost = new float[t.size];
      for (int i = 0; i < t.size; i++) {
        if (total > 0) t.mass[i] /= total;
        t.cost[i] = (float) -Math.log(t.mass[i]);
      }
      return t;
    }
  }
}
