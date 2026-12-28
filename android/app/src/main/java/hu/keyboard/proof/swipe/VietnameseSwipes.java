// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import hu.keyboard.proof.typing.KeyTree;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.Phrases;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.typing.WordTree;
import hu.keyboard.proof.vietnamese.LoanWords;
import hu.keyboard.proof.vietnamese.Teencode;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * Vietnamese syllables, chat spellings and foreign words for swipes. A syllable is swiped with the Telex
 * key of its tone at the end or before its last letter, and mostly without its shape marks: "khong" is
 * "không", "chaof" and "chafo" are "chào", and "guir", "guri" and "gwri" are "gửi". {@link Teencode} such
 * as "vcl" is as good a word as any.
 */
public final class VietnameseSwipes extends SwipeWords {
  /** Who swipes a syllable without a tone key rarely means one with a tone. */
  private static final double TONE_LEFT_OUT = 0.02;
  /** The share of swipes that go over the W of ă, ơ and ư, and of those that add it to the end, "duocw". */
  private static final double WITH_W = 0.28, W_LAST = 0.08;
  /**
   * The share of swipes that add the second key of â, ê, ô and đ to the end, "cana" for "cân". Right after
   * the first one it leaves no trace.
   */
  private static final double DOUBLED_LAST = 0.03;
  /** A word with more ư is drawn out, "ưưưưưư", and the ways to swipe each of them would add up to millions. */
  private static final int HORNS = 2;
  /**
   * The share of tones that come right after the vowels, "tiesng", or before the last of them, "chafo",
   * and of those that come before the very last letter, "tiensg". The others stand at the end.
   */
  private static final double TONE_INSIDE = 0.36, TONE_IN_ENDING = 0.03;

  private final EnglishSwipes foreign;
  private final LoanWords loans;
  private final VietnameseModel syllables;
  private final Phrases phrases;
  private final NextKeys next;
  private final LetterModel letters;
  private final KeyTree keys;
  private final SwipeSearch.Tree tree;
  /** The entries of each node start here: a syllable or, from their number on, a chat word. */
  private int[] first, entry;
  /** What it costs to swipe the entry's word this way; for a chat word also to use it at all. */
  private float[] way;
  private String[] chat;

  public VietnameseSwipes(
      EnglishSwipes foreign,
      LoanWords loans,
      VietnameseModel syllables,
      Phrases phrases,
      NextKeys next,
      LetterModel letters) {
    this.foreign = foreign;
    this.loans = loans;
    this.syllables = syllables;
    this.phrases = phrases;
    this.next = next;
    this.letters = letters;
    keys = build();
    int[] nodes = new int[entry.length];
    float[] costs = new float[entry.length];
    for (int n = 0; n < keys.size(); n++)
      for (int e = first[n]; e < first[n + 1]; e++) {
        nodes[e] = n;
        costs[e] = way[e] + (entry[e] < syllables.size() ? syllables.alone(entry[e]) : 0);
      }
    tree = new SwipeSearch.Tree(keys, promise(keys, nodes, costs));
  }

  /** Every way to swipe a syllable given without its tone, with its share. */
  static Map<String, Double> ways(String base, int tone) {
    return ways(base, VietnameseModel.fold(base), tone);
  }

  private static Map<String, Double> ways(String base, String plain, int tone) {
    // The user's own words may come from any language. A mark that Vietnamese does not put on a letter stands on its
    // own there, "l\u0304a", and which letters the others are on is hard to say then. They do not matter much.
    if (base.length() != plain.length()) base = plain;
    Map<String, Double> ways = new HashMap<>();
    double bare = 1;
    String all = Telex.keys(base);
    if (all.indexOf('w') >= 0) {
      bare -= WITH_W;
      Map<String, Double> spelled = new HashMap<>();
      int horns = 0;
      for (int i = 0; i < base.length(); i++) if (plain.charAt(i) == 'u' && shaped(base, i)) horns++;
      if (horns > HORNS) spelled.put(all, WITH_W * (1 - W_LAST));
      else withW(base, plain, 0, "", WITH_W * (1 - W_LAST), spelled);
      spelled.forEach((keys, share) -> toned(ways, keys, tone, share));
      toned(ways, plain + "w", tone, WITH_W * W_LAST);
    } else if (!base.equals(plain)) {
      bare -= DOUBLED_LAST;
      StringBuilder late = new StringBuilder(plain);
      for (int i = 0; i < base.length(); i++) if (base.charAt(i) != plain.charAt(i)) late.append(plain.charAt(i));
      toned(ways, late.toString(), tone, DOUBLED_LAST);
    }
    // Who dwells on a key may mean it twice, as in "xoong".
    if (!plain.equals(once(plain))) {
      bare /= 2;
      ways.put(plain + (tone == 0 ? "" : Telex.toneKey(tone)), bare);
    }
    toned(ways, plain, tone, bare);
    return ways;
  }

  /** The letters from a place on, with the W of ă, ơ and ư where people type it. */
  private static void withW(
      String base, String plain, int from, String keys, double share, Map<String, Double> into) {
    if (from == base.length()) {
      into.merge(keys, share, Double::sum);
      return;
    }
    char letter = plain.charAt(from), next = from + 1 < plain.length() ? plain.charAt(from + 1) : 0;
    boolean shaped = shaped(base, from), both = shaped && letter == 'u' && next == 'o' && shaped(base, from + 1);
    if (both) {
      // One W does for both letters of ươ, and W alone is ư.
      for (Map.Entry<String, Double> way : UO.entrySet())
        withW(base, plain, from + 2, keys + way.getKey(), share * way.getValue(), into);
    } else if (shaped && letter == 'u' && next == 'a' && from + 2 == plain.length()) {
      for (Map.Entry<String, Double> way : UA.entrySet())
        withW(base, plain, from + 2, keys + way.getKey(), share * way.getValue(), into);
    } else if (shaped && letter == 'u') {
      withW(base, plain, from + 1, keys + "w", share * W_ALONE, into);
      withW(base, plain, from + 1, keys + "uw", share * (1 - W_ALONE), into);
    } else withW(base, plain, from + 1, keys + letter + (shaped ? "w" : ""), share, into);
  }

  /** Whether the letter there is ă, ơ or ư. */
  private static boolean shaped(String base, int at) {
    return "ăơư".indexOf(Character.toLowerCase(base.charAt(at))) >= 0;
  }

  private static final double W_ALONE = 0.6;
  private static final Map<String, Double> UO = Map.of("uow", 0.35, "uwow", 0.15, "uwo", 0.15, "wo", 0.2, "wow", 0.15);
  private static final Map<String, Double> UA = Map.of("uaw", 0.25, "uwa", 0.35, "wa", 0.4);

  /** Adds the ways to put the tone's key among the other keys. */
  private static void toned(Map<String, Double> ways, String keys, int tone, double share) {
    if (tone == 0) {
      add(ways, keys, share);
      return;
    }
    String mark = Telex.toneKey(tone);
    int last = keys.length() - 1, vowel = last;
    while (vowel >= 0 && !vowel(keys, vowel)) vowel--;
    double left = 1 - TONE_LEFT_OUT;
    add(ways, keys, share * TONE_LEFT_OUT);
    // Before the ending, or without one before the last of several vowels.
    int inside = vowel < last ? vowel + 1 : vowel > 0 && vowel(keys, vowel - 1) ? vowel : -1;
    if (vowel >= 0 && inside > 0) {
      add(ways, keys.substring(0, inside) + mark + keys.substring(inside), share * TONE_INSIDE);
      left -= TONE_INSIDE;
    }
    if (vowel >= 0 && vowel < last - 1) {
      add(ways, keys.substring(0, last) + mark + keys.substring(last), share * TONE_IN_ENDING);
      left -= TONE_IN_ENDING;
    }
    add(ways, keys + mark, share * left);
  }

  private static boolean vowel(String keys, int at) {
    return "aeiouyw".indexOf(keys.charAt(at)) >= 0;
  }

  private static void add(Map<String, Double> ways, String keys, double share) {
    ways.merge(once(keys), share, Double::sum);
  }

  /** The keys without the second one of a pair, which a finger goes over only once. */
  static String once(String keys) {
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < keys.length(); i++)
      if (i == 0 || keys.charAt(i) != keys.charAt(i - 1)) result.append(keys.charAt(i));
    return result.toString();
  }

  private record Entry(int word, float cost) {}

  /** Lays out all syllables and chat words by the keys that a finger goes over. */
  private KeyTree build() {
    TreeMap<String, List<Entry>> all = new TreeMap<>();
    int size = syllables.size();
    for (int i = 0; i < size; i++) {
      if (!syllables.real(i)) continue;
      int word = i;
      ways(syllables.base(i), syllables.skeleton(i), syllables.tone(i)).forEach((keys, share) -> enter(all, keys, word, share));
    }
    List<String> chats = new ArrayList<>();
    Teencode.shares()
        .forEach(
            (word, share) -> {
              int known = syllables.find(word);
              if (known >= 0 && syllables.real(known) && syllables.probability(known) > share) return;
              Telex.Word parts = Telex.parse(word);
              int number = size + chats.size();
              ways(parts.base(), parts.tone()).forEach((keys, part) -> enter(all, keys, number, share * part));
              chats.add(word);
            });
    chat = chats.toArray(new String[0]);
    int count = 0, at = 0, k = 0;
    for (List<Entry> entries : all.values()) count += entries.size();
    entry = new int[count];
    way = new float[count];
    int[] ends = new int[all.size()], sizes = new int[all.size()];
    KeyTree.Builder builder = new KeyTree.Builder();
    // The builder numbers the nodes in the order of the keys, so the entries lie in that order too.
    for (Map.Entry<String, List<Entry>> keys : all.entrySet()) {
      ends[k] = builder.add(keys.getKey(), 1);
      sizes[k++] = keys.getValue().size();
      for (Entry e : keys.getValue()) {
        entry[at] = e.word();
        way[at++] = e.cost();
      }
    }
    KeyTree tree = builder.build();
    first = new int[tree.size() + 1];
    for (int i = 0; i < ends.length; i++) first[ends[i] + 1] = sizes[i];
    for (int n = 0; n < tree.size(); n++) first[n + 1] += first[n];
    return tree;
  }

  /** A single key is a tap, not a swipe. */
  private static void enter(Map<String, List<Entry>> all, String keys, int word, double share) {
    if (keys.length() > 1 && TelexKeys.letters(keys))
      all.computeIfAbsent(keys, k -> new ArrayList<>()).add(new Entry(word, cost(share)));
  }

  @Override
  List<Word> find(SwipeSearch swipe, String before, List<WordMemory.Own> own, int most) {
    int[] context = syllables.context(before);
    Phrases.After after = phrases.after(context[0], context[1]);
    double phrase = next.phrase(before);
    float here = cost((1 - LoanWords.BORROWED) * (1 - phrase));
    int size = syllables.size();
    Best best = new Best();
    swipe.words(
        tree,
        (node, fit) -> {
          int length = depth(node);
          for (int e = first[node]; e < first[node + 1]; e++) {
            int word = entry[e];
            float cost = here + way[e];
            // No text was counted that has chat words, so they are as unexpected as any other word is there.
            cost += word < size ? after.cost(VietnameseModel.number(word), syllables.alone(word)) : after.unlisted;
            best.add(word < size ? syllables.text(word) : chat[word - size], true, fit, cost, length);
          }
        });
    foreign(best, swipe, before, phrase);
    for (WordMemory.Own word : own) {
      Telex.Word parts = Telex.parse(word.text().toLowerCase(Locale.ROOT));
      ways(parts.base(), parts.tone()).forEach((keys, share) -> own(best, swipe, word, keys, cost(share)));
    }
    literal(best, swipe, letters, here, keys, foreign.english.words.tree);
    return best.list(most);
  }

  /** English words, which Vietnamese sentences borrow; more so once a whole sentence is English. */
  private void foreign(Best best, SwipeSearch swipe, String before, double phrase) {
    Phrases.After sentence = loans.after(before);
    WordTree words = foreign.english.words;
    swipe.words(
        foreign.tree,
        (node, fit) -> {
          String keys = words.keys(node);
          double counted = loans.counted(keys);
          for (int e = words.first(node); e < words.first(node + 1); e++) {
            double alone = Math.exp(-words.alone(e));
            double inside = phrase * Math.exp(-sentence.cost(words.word(e), words.alone(e)));
            float cost = cost(counted + LoanWords.borrowed(alone) + inside) + foreign.rude(e);
            best.add(foreign.english.text(e), true, fit, cost, keys.length());
          }
        });
  }

  /** How many keys lead to a node. */
  private int depth(int node) {
    int depth = 0;
    for (int at = 0; at != node; depth++) {
      int c = at + 1;
      while (keys.after(c) <= node) c = keys.after(c);
      at = c;
    }
    return depth;
  }

  @Override
  float plain() {
    return 0;
  }
}
