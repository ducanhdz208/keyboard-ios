// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Every English word: the letter keys that type it, how it is written ("im" types "I'm", "london"
 * types "London") and how often it is used. Made by tools/auto_correct.
 */
public final class EnglishWords {
  /** The ending of "John's", in {@link Phrases}. */
  static final int POSSESSIVE = 3;
  /** The first number of a word itself. */
  static final int FIRST = 4;
  /** Most people leave out the apostrophe, which takes another page of the keyboard, and capitals. */
  private static final float NO_APOSTROPHE = 0.22f, NO_CAPITAL = 0.1f;

  public final WordTree words;
  private final LanguageProfile profile;
  /** How the words are written whose keys do not say it, by entry. */
  private final Map<Integer, String> written = new HashMap<>();
  private final BitSet kept = new BitSet(), rare = new BitSet(), rude = new BitSet();

  public EnglishWords(InputStream in, Phrases phrases) throws IOException {
    this(in, phrases, LanguageProfile.of("en"));
  }

  /**
   * Reads "keys, tab, uses per billion[, tab, how it is written[, tab, mark]]" in alphabetical
   * order. The mark is ! for a word that never takes the place of another one, and ? for one that
   * is only known to exist.
   */
  public EnglishWords(InputStream in, Phrases phrases, LanguageProfile profile) throws IOException {
    this.profile = profile;
    byte[] file = in.readAllBytes();
    String[] keys = new String[1 << 18];
    int[] uses = new int[1 << 18];
    int n = 0;
    // Read by hand, as splitting 200,000 lines takes a phone a second.
    try {
      for (int at = 0; at < file.length; at++) {
        int start = at;
        while (at < file.length && file[at] != '\n') at++;
        if (at == start || file[start] == '#') continue;
        if (n == keys.length) {
          keys = Arrays.copyOf(keys, 2 * n);
          uses = Arrays.copyOf(uses, 2 * n);
        }
        int tab = start;
        boolean vowel = false;
        for (; file[tab] != '\t'; tab++)
          vowel |= file[tab] == 'a' || file[tab] == 'e' || file[tab] == 'i' || file[tab] == 'o' || file[tab] == 'u' || file[tab] == 'y';
        keys[n] = new String(file, start, tab - start, StandardCharsets.UTF_8);
        int count = 0, i = tab + 1;
        for (; i < at && file[i] != '\t'; i++) {
          if (file[i] < '0' || file[i] > '9') throw new IOException("Invalid word list");
          count = 10 * count + file[i] - '0';
        }
        uses[n] = count;
        boolean marked = false;
        if (i < at) {
          int from = ++i;
          while (i < at && file[i] != '\t') i++;
          if (i > from) written.put(n, new String(file, from, i - from, StandardCharsets.UTF_8));
          marked = i + 1 < at;
          if (marked) (file[i + 1] == '?' ? rare : rude).set(n);
        }
        if (marked || !vowel) kept.set(n);
        n++;
      }
    } catch (RuntimeException invalid) {
      throw new IOException("Invalid word list", invalid);
    }
    keys = Arrays.copyOf(keys, n);
    int number = FIRST;
    int[] word = new int[n];
    float[] typed = new float[n], alone = new float[n];
    Map<String, Integer> phraseIds = new HashMap<>();
    for (int e = 0; e < n; e++) {
      String text = written.get(e);
      String form = text == null ? keys[e] : text;
      if (uses[e] >= phrases.floor && !rare.get(e)) {
        Integer existing = phraseIds.get(form);
        if (existing != null) word[e] = existing;
        else if (number < phrases.words) {
          phraseIds.put(form, number);
          word[e] = number++;
        } else word[e] = Phrases.UNKNOWN;
      } else word[e] = Phrases.UNKNOWN;
      alone[e] = (float) -Math.log(uses[e] * 1e-9);
      typed[e] = text == null || text.equals(keys[e]) ? 0 : text.indexOf('\'') >= 0 ? NO_APOSTROPHE : NO_CAPITAL;
    }
    words = new WordTree(keys, word, typed, alone, kept, phrases.words);
  }

  /** How an entry's word is written. */
  public String text(int entry) {
    String text = written.get(entry);
    return text == null ? words.keys(words.node(entry)) : text;
  }

  /**
   * Whether the word may take the place of another one. Swear words never do, nor do abbreviations
   * and words that are only known to exist, so that they are left as typed.
   */
  public boolean target(int entry) {
    return !kept.get(entry);
  }

  /** Whether it is a swear word. */
  public boolean rude(int entry) {
    return rude.get(entry);
  }

  /** Whether the word is more than known to exist. */
  public boolean usual(int entry) {
    return !rare.get(entry);
  }

  /** The entry of a written word, or -1. A word that starts a sentence is rather no name. */
  int find(String text, boolean starts) {
    String plain = text.replace('\u2019', '\''), keys = LetterModel.keys(plain.replace("'", ""));
    if (!KeyTree.isKeySequence(keys)) return -1;
    int node = words.tree.find(keys), found = -1;
    if (node < 0) return -1;
    for (int e = words.first(node); e < words.first(node + 1); e++) {
      String own = text(e);
      if (!own.equalsIgnoreCase(plain)) continue;
      if (own.equals(starts ? plain.toLowerCase(Locale.ROOT) : plain)) return e;
      found = e;
    }
    return found;
  }

  /** Whether a word is a name: about as often written with a capital as without, or more often. */
  boolean name(String text) {
    String keys = LetterModel.keys(text.replace("\u2019", "").replace("'", ""));
    int node = KeyTree.isKeySequence(keys) ? words.tree.find(keys) : -1;
    if (node <= 0) return false;
    double capital = 0, small = 0;
    for (int e = words.first(node); e < words.first(node + 1); e++)
      if (Character.isUpperCase(text(e).codePointAt(0))) capital += Math.exp(-words.alone(e));
      else small += Math.exp(-words.alone(e));
    return capital > small / 3;
  }

  /** The numbers in {@link Phrases} of the last two words of a text, the older one first. */
  public int[] context(String before) {
    int[] context = {Phrases.BREAK, Phrases.BREAK};
    int from = 0;
    boolean starts = true;
    for (int i = 0; i <= before.length(); i++) {
      char c = i < before.length() ? before.charAt(i) : ' ';
      if (Character.isLetterOrDigit(c) || ((c == '\'' || c == '\u2019') && i > from)) continue;
      if (i > from) {
        String word = before.substring(from, i);
        boolean first = starts;
        starts = false;
        if (Character.isDigit(word.charAt(0))) push(context, Phrases.NUMBER);
        else pushWord(context, word, first);
      }
      from = i + 1;
      if (c != ' ') {
        context[0] = context[1] = Phrases.BREAK;
        starts = true;
      }
    }
    return context;
  }

  private void pushWord(int[] context, String word, boolean first) {
    String[] elided = profile.splitElision(word);
    if (elided != null) {
      int prefix = find(elided[0], first);
      if (prefix >= 0) {
        push(context, words.word(prefix));
        int stem = find(elided[1], false);
        push(context, stem < 0 ? Phrases.UNKNOWN : words.word(stem));
        return;
      }
    }
    int entry = find(word, first), quote = Math.max(word.lastIndexOf('\''), word.lastIndexOf('\u2019'));
    if (profile.possessive() && entry < 0 && quote > 0) {
      entry = find(word.substring(0, quote), first);
      push(context, entry < 0 ? Phrases.UNKNOWN : words.word(entry));
      boolean possessive = word.length() == quote + 2 && word.charAt(quote + 1) == 's';
      push(context, possessive ? POSSESSIVE : Phrases.UNKNOWN);
    } else push(context, entry < 0 ? Phrases.UNKNOWN : words.word(entry));
  }

  private static void push(int[] context, int word) {
    context[0] = context[1];
    context[1] = word;
  }
}
