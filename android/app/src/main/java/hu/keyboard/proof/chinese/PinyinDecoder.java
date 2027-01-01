// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import hu.keyboard.proof.typing.Phrases;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns pinyin without spaces or tones into Chinese. It follows every way to cut the keys into the
 * syllables of words, and keeps the likeliest texts after each key: a text costs as much as its words are
 * rare after the two before them ({@link Phrases}). One more key only adds what ends there, and taking one
 * back forgets that. Costs are negative natural logs. For one thread.
 */
public final class PinyinDecoder {
  /** Only the first letter of a syllable was typed, or zh, ch or sh. */
  private static final float INITIAL = 5f;
  /** The last syllable is not finished yet. */
  private static final float UNFINISHED = 2f;
  /** The letters of the longest syllable, as in "zhuang". */
  private static final int SYLLABLE = 6;
  /** So many texts stay open after each key, and so many words for the same keys are tried with each. */
  private static final int OPEN = 40, TRIED = 80;
  /** A text that costs so much more than the best one is given up. */
  private static final float HOPELESS = 14f;
  /** What each key that a word explains is worth when words for more and for fewer keys are compared. */
  private static final float KEY = 6f;

  /** @param keys how many of the keys, from the first one on, this text stands for */
  public record Candidate(String text, int keys, float cost) {}

  /** A text up to some key: its last word, or one of {@link #own} below zero, and the text before that. */
  private record Text(Text before, int word, int first, int last, float cost) {}

  /** A word that may stand between two places. */
  private record Edge(int from, int entry, float cost) {}

  /** What is known about the place after a key. */
  private static final class Place {
    /** The open texts that end here, the best first, and those whose last syllable is not finished. */
    List<Text> texts = List.of(), unfinished = List.of();
    List<Edge> words = new ArrayList<>(), unfinishedWords = new ArrayList<>();
    /** The nodes of the word tree that the keys lead to here, and the place where each word began. */
    int[] node = new int[16], from = new int[16];
    float[] cost = new float[16];
    int nodes;

    void reach(int node, int from, float cost) {
      if (nodes == this.node.length) {
        this.node = Arrays.copyOf(this.node, 2 * nodes);
        this.from = Arrays.copyOf(this.from, 2 * nodes);
        this.cost = Arrays.copyOf(this.cost, 2 * nodes);
      }
      this.node[nodes] = node;
      this.from[nodes] = from;
      this.cost[nodes++] = cost;
    }
  }

  private final PinyinWords words;
  private final Phrases phrases;
  /** What the user chose before, or null. */
  private final PinyinMemory memory;
  /** The texts out of {@link #memory} that stand for the keys; the first is never used. */
  private final List<String> own = new ArrayList<>();
  private final StringBuilder keys = new StringBuilder();
  private final List<Place> places = new ArrayList<>();

  public PinyinDecoder(PinyinWords words, Phrases phrases, PinyinMemory memory) {
    this.words = words;
    this.phrases = phrases;
    this.memory = memory;
    start(Phrases.BREAK, Phrases.BREAK);
  }

  /** Forgets the keys. The numbers are those of the two words that stand before, the older one first. */
  public void start(int before, int last) {
    keys.setLength(0);
    places.clear();
    own.clear();
    own.add("");
    Place place = new Place();
    place.texts = List.of(new Text(null, -1, before, last, 0));
    place.reach(0, 0, 0);
    places.add(place);
  }

  public void type(char letter) {
    keys.append(letter);
    int end = keys.length();
    Place place = new Place();
    for (int at = Math.max(0, end - SYLLABLE); at < end; at++) {
      String typed = keys.substring(at, end);
      // "lue" and "nue" are how many people write "lve" and "nve".
      if (typed.equals("lue") || typed.equals("nue")) typed = typed.charAt(0) + "ve";
      int first = words.syllableFrom(typed), past = words.syllableFrom(typed + '{');
      if (first == past) continue;
      boolean whole = words.isSyllable(first, typed), initial = initial(typed);
      Place before = places.get(at);
      for (int i = 0; i < before.nodes; i++) {
        int node = before.node[i], from = before.from[i], child = words.childFrom(node, first);
        int last = words.childFrom(node, past);
        float cost = before.cost[i];
        for (boolean exact = whole; child < last; child++, exact = false) {
          // The first of them is the syllable itself only where the node has that one.
          exact = exact && words.syllable(child) == first;
          if (exact || initial) {
            float paid = exact ? cost : cost + INITIAL;
            place.reach(child, from, paid);
            add(place.words, child, from, paid);
          }
          if (!exact) add(place.unfinishedWords, child, from, cost + UNFINISHED);
        }
      }
    }
    place.texts = texts(place.words);
    place.unfinished = texts(place.unfinishedWords);
    if (memory != null) remember(place, end);
    if (!place.texts.isEmpty()) place.reach(0, end, 0);
    places.add(place);
  }

  /** Adds the texts that the user chose before for the last keys. */
  private void remember(Place place, int end) {
    List<Text> added = new ArrayList<>();
    for (int at = 0; at < end; at++) {
      if (places.get(at).texts.isEmpty()) continue;
      Text before = places.get(at).texts.get(0);
      memory.each(keys.substring(at, end), (text, cost) -> {
        added.add(new Text(before, -own.size(), before.last, words.number(text), before.cost + cost));
        own.add(text);
      });
    }
    if (added.isEmpty()) return;
    added.addAll(place.texts);
    added.sort(Comparator.comparingDouble(Text::cost));
    place.texts = added;
  }

  /** Takes the last key back. */
  public void back() {
    if (keys.length() == 0) return;
    places.remove(places.size() - 1);
    keys.setLength(keys.length() - 1);
  }

  static boolean initial(String typed) {
    return typed.length() == 1 ? "aeiouv".indexOf(typed.charAt(0)) < 0
        : typed.equals("zh") || typed.equals("ch") || typed.equals("sh");
  }

  private void add(List<Edge> edges, int node, int from, float cost) {
    int first = words.firstEntry(node), last = Math.min(words.lastEntry(node), first + TRIED);
    for (int entry = first; entry < last; entry++) edges.add(new Edge(from, entry, cost + words.alone[entry]));
  }

  /** The best texts that end with one of these words. */
  private List<Text> texts(List<Edge> edges) {
    edges.sort(Comparator.comparingInt(Edge::from).thenComparingDouble(Edge::cost));
    Map<Long, Text> found = new HashMap<>();
    float best = Float.POSITIVE_INFINITY;
    for (int i = 0; i < edges.size(); ) {
      int from = edges.get(i).from, end = i;
      while (end < edges.size() && edges.get(end).from == from) end++;
      int tried = Math.min(end, i + TRIED);
      for (Text before : places.get(from).texts) {
        Phrases.After after = phrases.after(before.first, before.last);
        for (int e = i; e < tried; e++) {
          Edge edge = edges.get(e);
          int word = words.word[edge.entry], number = PinyinWords.number(word);
          float alone = words.alone[edge.entry];
          float cost = before.cost + edge.cost - alone + after.cost(number, alone);
          if (cost > best + HOPELESS) continue;
          best = Math.min(best, cost);
          long same = (long) before.last << 32 | word;
          Text other = found.get(same);
          if (other == null || cost < other.cost) found.put(same, new Text(before, word, before.last, number, cost));
        }
      }
      i = end;
    }
    List<Text> sorted = new ArrayList<>(found.values());
    sorted.sort(Comparator.comparingDouble(Text::cost));
    return sorted.size() <= OPEN ? sorted : new ArrayList<>(sorted.subList(0, OPEN));
  }

  /** The likeliest texts for all keys, the best first. */
  public List<Candidate> sentences(int most) {
    if (keys.length() == 0) return List.of();
    Place place = places.get(keys.length());
    List<Candidate> all = new ArrayList<>();
    for (List<Text> texts : List.of(place.texts, place.unfinished))
      for (Text text : texts) all.add(new Candidate(written(text), keys.length(), text.cost));
    return best(all, Candidate::cost, most);
  }

  /** The likeliest words for the first keys; those for more keys tend to come first. */
  public List<Candidate> words(int most) {
    List<Candidate> all = new ArrayList<>();
    for (int end = 1; end <= keys.length(); end++)
      for (Text text : places.get(end).texts)
        if (text.word < 0 && text.before.before == null) all.add(new Candidate(written(text), end, text.cost));
    Text start = places.get(0).texts.get(0);
    Phrases.After after = phrases.after(start.first, start.last);
    for (int end = 1; end <= keys.length(); end++) {
      Place place = places.get(end);
      for (List<Edge> edges : List.of(place.words, end == keys.length() ? place.unfinishedWords : List.<Edge>of()))
        for (Edge edge : edges) {
          if (edge.from > 0) break; // They are sorted by where they begin.
          int word = words.word[edge.entry];
          float alone = words.alone[edge.entry];
          all.add(new Candidate(
              words.text(word), end, edge.cost - alone + after.cost(PinyinWords.number(word), alone)));
        }
    }
    return best(all, c -> c.cost - KEY * c.keys, most);
  }

  /** The likeliest words to come next, before any key. */
  public List<Candidate> next(int most) {
    List<Candidate> all = new ArrayList<>();
    Text start = places.get(0).texts.get(0);
    phrases.after(start.first, start.last).each((number, cost) -> {
      String word = words.numbered(number);
      if (word != null) all.add(new Candidate(word, 0, cost));
    });
    return best(all, Candidate::cost, most);
  }

  private interface Price {
    float of(Candidate candidate);
  }

  private static List<Candidate> best(List<Candidate> all, Price price, int most) {
    all.sort((a, b) -> Float.compare(price.of(a), price.of(b)));
    List<Candidate> result = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (Candidate candidate : all) {
      if (result.size() == most) break;
      if (seen.add(candidate.text)) result.add(candidate);
    }
    return result;
  }

  private String written(Text text) {
    if (text.before == null) return "";
    return written(text.before) + (text.word < 0 ? own.get(-text.word) : words.text(text.word));
  }
}
