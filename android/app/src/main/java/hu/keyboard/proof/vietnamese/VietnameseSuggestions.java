// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.SuggestionQueue;
import hu.keyboard.proof.typing.EnglishFixer;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.LookBack;
import hu.keyboard.proof.typing.Taps;
import hu.keyboard.proof.typing.TypingModels;
import hu.keyboard.proof.typing.WordMemory;

/**
 * Suggests Vietnamese words and finds typos on one background thread. Skips what is no longer asked
 * for; nothing typed is stored.
 */
public final class VietnameseSuggestions implements AutoCloseable {
  /** From this chance on that a text is English, its words are fixed as such. */
  private static final double ENGLISH = 0.5;
  /** The same for a word that is Vietnamese as it stands: "ko" after "ok" is no "ok". */
  private static final double CLEARLY = 0.8;
  /** Shorter words are too easily an abbreviation or a name. */
  private static final int LONG_ENOUGH = 5;

  private final TypingModels models;
  private final WordMemory memory;
  private final SuggestionQueue queue;

  public VietnameseSuggestions(TypingModels models, WordMemory memory) {
    this.models = models;
    queue = new SuggestionQueue("Vietnamese suggestions", models.main);
    this.memory = memory;
  }

  /**
   * An empty {@code word} asks for the syllables likely to come next.
   *
   * @param keys the letter keys behind the word, one for each tap in {@code x} and {@code y}
   * @param raw the same as typed, with capitals
   * @param before the text before the word
   * @param last the word before it, where that may still change; else null
   * @param marks whether words typed without marks get them
   * @param learns whether the field is one to learn from: elsewhere the learned words are only read
   * @param targets where the taps for each key land
   */
  public void request(
      String word,
      String keys,
      String raw,
      String before,
      CompositionSession.Finished last,
      boolean marks,
      boolean learns,
      int[] x,
      int[] y,
      KeyTargets targets,
      Consumer<CompositionSession.Result> callback) {
    request(word, keys, raw, before, last, marks, learns, x, y, targets, false, callback);
  }

  /** @param vni whether the marks are typed as digits, so that the keys of a marked word are made up */
  public void request(
      String word,
      String keys,
      String raw,
      String before,
      CompositionSession.Finished last,
      boolean marks,
      boolean learns,
      int[] x,
      int[] y,
      KeyTargets targets,
      boolean vni,
      Consumer<CompositionSession.Result> callback) {
    queue.submit(word.isEmpty(), () -> {
      try {
        TypingModels.Vietnamese loaded = models.vietnamese();
        if (loaded != null) {
          if (word.isEmpty()) return predict(loaded.following(), before);
          var candidates = suggest(loaded, word, keys, raw, before, x, y, targets, memory, learns, vni);
          return again(loaded, last, marks, word, keys, before, x, y, targets, candidates, vni);
        }
      } catch (RuntimeException | OutOfMemoryError failed) {
        // The exception message may contain the word itself.
        android.util.Log.w("VietnameseSuggestions", "Lookup failed: " + failed.getClass().getSimpleName());
      }
      return new CompositionSession.Result(true, List.of());
    }, callback);
  }

  public static CompositionSession.Result predict(NextSyllables following, String before) {
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    for (String next : following.words(before, 3))
      candidates.add(new CompositionSession.Candidate(next, 1, true));
    return new CompositionSession.Result(false, List.copyOf(candidates));
  }

  /** The same for a field to learn from. */
  public static CompositionSession.Result suggest(
      TypingModels.Vietnamese loaded,
      String word,
      String keys,
      String raw,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory) {
    return suggest(loaded, word, keys, raw, before, x, y, targets, memory, true);
  }

  /** @param learns whether what is found out about the learned words is kept, or these are only read */
  public static CompositionSession.Result suggest(
      TypingModels.Vietnamese loaded,
      String word,
      String keys,
      String raw,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory,
      boolean learns) {
    return suggest(loaded, word, keys, raw, before, x, y, targets, memory, learns, false);
  }

  /** @param vni whether the marks were typed as digits, see {@link TelexFixer} */
  public static CompositionSession.Result suggest(
      TypingModels.Vietnamese loaded,
      String word,
      String keys,
      String raw,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      WordMemory memory,
      boolean learns,
      boolean vni) {
    // Nobody typed the keys of a word with VNI marks: they are no abbreviation, learned word or English one.
    boolean marked = vni && !word.equalsIgnoreCase(keys);
    if (marked) {
      // Only the letters were tapped. The keys that were made up for the marks are left out.
      String letters = VietnameseModel.fold(word).replaceAll("[0-9]", "");
      int[] tapX = new int[letters.length()], tapY = new int[letters.length()];
      int n = 0;
      for (int i = 0; i < keys.length() && n < letters.length(); i++)
        if (keys.charAt(i) == letters.charAt(n)) {
          tapX[n] = x[i];
          tapY[n++] = y[i];
        }
      if (n == letters.length()) {
        keys = letters;
        x = tapX;
        y = tapY;
      }
      // A digit that marks nothing: only a word with just these marks may take its place.
      if (word.chars().anyMatch(Character::isDigit)) {
        TelexFixer.Fix loose = loaded.fixer().loose(word, targets.read(keys, x, y), before, memory);
        List<CompositionSession.Candidate> others = new ArrayList<>();
        near(others, loose);
        return new CompositionSession.Result(false, List.copyOf(others), loose.word, null);
      }
    }
    // The list offers what Telex made of the keys.
    if (!marked && abbreviation(word, keys, raw, before, loaded.syllables()))
      return new CompositionSession.Result(
          true,
          List.of(new CompositionSession.Candidate(word, 0, true)),
          word.equalsIgnoreCase(keys) ? null : keys,
          null);
    if (learns && !marked) memory.sift(keys, own -> loaded.english().misspelled(own, targets));
    Taps taps = targets.read(keys, x, y);
    TelexFixer.Fix fix = loaded.fixer().fix(word, taps, before, memory, vni);
    // Typing a mark key twice already said which word is meant.
    boolean meantSo =
        !marked && fix.known && fix.word == null && TelexKeys.doubled(word.toLowerCase(Locale.ROOT), keys);
    // The keys themselves may have been learned when "offc" still turned back from "ofc".
    if (meantSo && learns) memory.unlearn(keys);
    if (!marked && TelexKeys.letters(keys) && !meantSo) {
      // Inside an English sentence, words are fixed as on the English keyboard.
      String meant = (fix.word == null ? word : fix.word).toLowerCase(Locale.ROOT);
      double least = vietnamese(loaded.syllables(), word, keys) ? CLEARLY : ENGLISH;
      if (TelexKeys.letters(meant) && loaded.next().phrase(before) > least)
        return english(loaded.english(), word, taps, before, false, memory);
      // So is a word that is no Vietnamese at all: "nộp asignment".
      boolean open = !fix.known && (fix.word == null || meant.equals(keys));
      if (open && keys.length() >= LONG_ENOUGH && !sounds(word)) {
        CompositionSession.Result english = english(loaded.english(), word, taps, "", true, memory);
        if (english.fix() != null && !english.fix().equalsIgnoreCase(keys)) return english;
      }
    }
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    for (String own : memory.complete(word, 1))
      candidates.add(new CompositionSession.Candidate(own, 0, true));
    // Words that go on from the typed one come first, unless it is a typo.
    if (fix.word != null) near(candidates, fix);
    for (VietnameseModel.Suggestion s : loaded.syllables().suggest(word, loaded.following().after(before), 6))
      candidates.add(new CompositionSession.Candidate(s.text(), (float) s.probability(), true));
    if (fix.word == null) near(candidates, fix);
    return new CompositionSession.Result(fix.known, List.copyOf(candidates), fix.word, fix.keys);
  }

  /** Written in capitals, these are hardly "gì" and "mã". */
  private static final Set<String> FILES = Set.of("gif", "max");

  /**
   * Whether capitals say that a word is one letter by letter and no syllable: "iOS", or "WLAN" and "US" after
   * a word in small letters. A common syllable may still be stressed: "tao KHÔNG đi".
   */
  private static boolean abbreviation(
      String word, String keys, String raw, String before, VietnameseModel model) {
    if (raw.length() < 2 || raw.substring(1).equals(raw.substring(1).toLowerCase(Locale.ROOT))) return false;
    if (Character.isLowerCase(raw.charAt(0))) return true;
    String[] words = before.split("[^\\p{L}\\p{M}]+");
    String last = words.length == 0 ? "" : words[words.length - 1];
    if (!shouted(raw) || last.isEmpty() || (last.length() > 1 && shouted(last))) return false;
    int syllable = model.find(word);
    if (syllable < 0 || !model.real(syllable) || model.probability(syllable) < TelexFixer.COMMON_SYLLABLE) return true;
    // "APFS" is an odd way to type "ÁP".
    boolean usual =
        TelexKeys.ways(model.base(syllable), model.tone(syllable)).stream().anyMatch(way -> way.keys().equals(keys));
    return !usual || FILES.contains(keys);
  }

  private static boolean shouted(String word) {
    return word.equals(word.toUpperCase(Locale.ROOT));
  }

  /**
   * The answer for a word, with the marks it was typed without and with what it says about the one before. In VNI
   * ({@code vni}) the word before is not looked at again, as that reads its keys as Telex.
   */
  public static CompositionSession.Result again(
      TypingModels.Vietnamese loaded,
      CompositionSession.Finished last,
      boolean marks,
      String word,
      String keys,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      CompositionSession.Result result) {
    return again(loaded, last, marks, word, keys, before, x, y, targets, result, false);
  }

  public static CompositionSession.Result again(
      TypingModels.Vietnamese loaded,
      CompositionSession.Finished last,
      boolean marks,
      String word,
      String keys,
      String before,
      int[] x,
      int[] y,
      KeyTargets targets,
      CompositionSession.Result result,
      boolean vni) {
    if (!TelexKeys.letters(keys) || vni && word.chars().anyMatch(Character::isDigit)) return result;
    boolean english = english(loaded, before);
    String fixed = result.written(word).toLowerCase(Locale.ROOT), marked = null;
    if (marks && !english && Marks.bare(word) && fixed.indexOf(' ') < 0) {
      Marks.Choice choice = loaded.fixer().marks.choose(VietnameseModel.fold(fixed), before, last);
      if (choice != null) {
        marked = choice.word();
        result = result.with(marked, null);
        if (choice.before() != null)
          return result.with(marked, new CompositionSession.Back(choice.before(), marked, false, true));
      }
    }
    if (vni || last == null) return result;
    Taps taps = targets.read(keys, x, y);
    return result.with(marked, lookBack(loaded, before).look(last, result.written(word), taps, targets));
  }

  /** Whether a text is clearly an English sentence so far. */
  private static boolean english(TypingModels.Vietnamese loaded, String before) {
    return loaded.next().phrase(before) > CLEARLY;
  }

  /** What looks at the last word of a text again. */
  public static LookBack lookBack(TypingModels.Vietnamese loaded, String before) {
    return english(loaded, before) ? loaded.english().again : loaded.fixer().again;
  }

  /** Whether a word is a chat word or a common syllable, as "ib" and "tao" are. */
  private static boolean vietnamese(VietnameseModel model, String word, String keys) {
    String text = word.toLowerCase(Locale.ROOT);
    int syllable = model.find(text);
    return Teencode.typed(text)
        || Teencode.typed(keys)
        || (syllable >= 0 && model.probability(syllable) >= TelexFixer.COMMON_SYLLABLE);
  }

  /** Whether a word is built like a Vietnamese syllable, listed or not. */
  private static boolean sounds(String word) {
    Telex.Word parts = Telex.parse(word.toLowerCase(Locale.ROOT));
    return Telex.sounds(parts.base(), parts.tone(), false);
  }

  /**
   * The answer of the English keyboard for the same keys.
   *
   * @param named whether the word may as well be a name, as between Vietnamese words
   */
  private static CompositionSession.Result english(
      EnglishFixer fixer, String word, Taps taps, String before, boolean named, WordMemory memory) {
    String typed = taps.keys, capitals = typed.toUpperCase(Locale.ROOT);
    if (word.length() > 1 && word.equals(word.toUpperCase(Locale.ROOT))) typed = capitals;
    else if (Character.isUpperCase(word.charAt(0))) typed = capitals.charAt(0) + typed.substring(1);
    // The user's own words with marks belong into Vietnamese sentences. In an English one they are only offered.
    EnglishFixer.Fix fix = fixer.fix(typed, taps, before, named ? memory.own() : memory.plain(), named);
    List<CompositionSession.Candidate> candidates = new ArrayList<>();
    for (String own : memory.complete(typed, 1)) candidates.add(new CompositionSession.Candidate(own, 0, true));
    for (String other : fix.others) candidates.add(new CompositionSession.Candidate(other, 0, true));
    // A chat word is no name: "nyc" is "người yêu cũ" and "dc" is "được", also after "ok" or "hello".
    boolean capitalsOnly = fix.word != null && fix.word.equalsIgnoreCase(typed) && Teencode.has(taps.keys);
    String meant = capitalsOnly ? null : fix.word;
    // What Telex made of an English word goes back to its keys.
    String result = meant == null && !word.equals(typed) ? typed : meant;
    return new CompositionSession.Result(fix.known, List.copyOf(candidates), result, null);
  }

  private static void near(List<CompositionSession.Candidate> candidates, TelexFixer.Fix fix) {
    for (String other : fix.others)
      candidates.add(new CompositionSession.Candidate(other, 0, true));
  }

  @Override
  public void close() {
    queue.close();
  }
}
