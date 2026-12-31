// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import hu.keyboard.proof.typing.KeyDecoder;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.Likely;
import hu.keyboard.proof.typing.LookBack;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.Phrases;
import hu.keyboard.proof.typing.Splitter;
import hu.keyboard.proof.typing.Taps;
import hu.keyboard.proof.typing.WordMemory;
import hu.keyboard.proof.typing.WordTree;

/**
 * Fixes typos while typing Vietnamese. It weighs two stories about a finished word: that it was
 * typed as meant, or that the taps were meant for another word. Each story costs as much as its word
 * is rare after the previous one, plus how badly the taps fit. "khpng" turns into "không" because
 * the P lies next to the O and nobody writes "khpng"; a name tapped cleanly stays.
 *
 * <p>The same comparison gives back English words that Telex changed ("tét" → "test").
 *
 * <p>VNI types marks with digits, so there the keys of a word are not what was typed: its letters as they are, or
 * for a word with marks the Telex keys made up for it. Nothing may be read into them that nobody typed.
 */
public final class TelexFixer {
  /** How many times likelier the other word must be, as a natural log, to replace what was typed. */
  private static final float TYPO = 2, TYPO_KNOWN = 3.5f, ENGLISH = 0, SPLIT = 4;
  /** The same for an English word that Telex turned into something no list has, as "soon" → "sôn". */
  private static final float ENGLISH_ONLY = -2;
  /** The same for keys that no list has, as "xoets" for "xoét". */
  private static final float UNHEARD = 1.2f;
  /** Cost of an order of keys that {@link TelexKeys} does not list. */
  private static final float ODD_ORDER = 6.5f;
  /** Cost of meaning a word that Telex garbled, such as "ừii" for "wifi". */
  private static final float GARBLED = 6;
  /**
   * The same for a common syllable: "did" is "đi" and only an English sentence says otherwise. Who
   * means the English word can type "didd".
   */
  private static final float CLEARLY = 2.5f;
  /** The same when a key typed twice leaves two words, as "off" and "of", or "dessert" and "desert". */
  private static final float BOTH_WORDS = -1.5f;
  /** From this share on a syllable is common. */
  static final double COMMON_SYLLABLE = 1e-4;
  /** Above this share a syllable is no slip that happens to be one. */
  private static final double RARE = 2e-7;
  /**
   * Share of foreign words and of Vietnamese syllables that no list has, and of one chat spelling
   * or word of the user.
   */
  private static final double NOVEL = 0.02, NOVEL_SYLLABLE = 0.01, OWN = 2e-4;
  /**
   * The most that a word without any pattern can cost, such as the name of a school: so much plus
   * so much for each key.
   */
  private static final float STRANGE = 12, STRANGE_KEY = 1.2f;
  /**
   * A word in use, or one that sounds Vietnamese, is only a typo when its taps fit the other word
   * nearly as well.
   */
  private static final float FITS = 9;
  /**
   * A Vietnamese syllable gives way to a single English word this much less readily than to one of
   * an English sentence: "bún" is no "buns".
   */
  private static final double SINGLE = .1;
  /** Above this cost a foreign word is too rare for its typist to be sure to have meant it. */
  private static final float COMMON = 15;
  /** The least share of the uses of a syllable that are no mistakes for one that sounds alike. */
  private static final double SURE = .02;
  /** Cost of leaving out all marks of a word in a text that has them. */
  private static final float FORGOTTEN = 5;
  /**
   * The last words that tell whether a text has marks, and how much more common than a word without
   * marks one with them must be to tell that they were left out.
   */
  private static final int TELLING = 4;
  private static final double BARELY = 20;
  /** Shorter foreign words are too easily a Vietnamese word with a typo. */
  private static final int LONG_ENOUGH = 4;
  private static final int SHOWN = 6;
  private static final float WIDEST = 14;

  /** What to do with a word, best alternatives first. */
  static final class Fix {
    static final Fix NONE = new Fix(null, null, List.of(), true);

    /** The word to put in place of the typed one at a space, or null to leave it. */
    public final String word;
    /** The keys that were meant, when each tap stands for one of them; else null. */
    final String keys;
    public final List<String> others;
    /** Whether the typed word is in a list, or too short to say. */
    public final boolean known;

    Fix(String word, String keys, List<String> others, boolean known) {
      this.word = word;
      this.keys = keys;
      this.others = others;
      this.known = known;
    }
  }

  /** Another reading of the taps: its whole cost, and the part of it for the taps alone. */
  private record Guess(String text, String keys, float cost, float taps) {}

  private final VietnameseModel model;
  private final TelexKeys telex;
  private final LoanWords foreign;
  private final NextKeys next;
  private final LetterModel letters, englishLetters;
  /** What the syllables before make likely, and what the first of two does. */
  private final Likely usual, following;
  /** Looks at a finished word again once the next one is known. */
  final LookBack again;
  /** Knows the marks of words that are typed without them. */
  final Marks marks;

  public TelexFixer(
      VietnameseModel model,
      TelexKeys telex,
      LoanWords foreign,
      NextKeys next,
      LetterModel letters,
      LetterModel englishLetters,
      Phrases phrases) {
    this.model = model;
    this.telex = telex;
    this.foreign = foreign;
    this.next = next;
    this.letters = letters;
    this.englishLetters = englishLetters;
    usual = new Likely(phrases, telex.words);
    following = new Likely(phrases, telex.words);
    again = new LookBack.Vietnamese(model, telex, phrases);
    marks = new Marks(model, telex, foreign, phrases);
  }

  /**
   * @param typed the word as Telex composed it
   * @param taps the letter keys behind it and where they were tapped
   * @param before the text before the word
   */
  synchronized Fix fix(String typed, Taps taps, String before, WordMemory memory) {
    return fix(typed, taps, before, memory, false);
  }

  /** @param vni whether the marks were typed as digits, see above */
  synchronized Fix fix(String typed, Taps taps, String before, WordMemory memory, boolean vni) {
    String keys = taps.keys, text = typed.toLowerCase(Locale.ROOT);
    if (keys.length() < 2 || !TelexKeys.letters(keys)) return Fix.NONE;
    int[] context = model.context(before);
    usual.after(context[0], context[1]);
    WordTree words = telex.words;
    float tapped = taps.asTyped();
    double phrase = next.phrase(before);
    Phrases.After english = foreign.after(before);
    float here = cost((1 - LoanWords.BORROWED) * (1 - phrase));
    boolean marks = hasMarks(before);

    // Typed as meant: a syllable, a word without its marks, the user's own word, or a new one.
    boolean changed = !text.equals(keys);
    // In VNI these two tell what a guess may do: put marks on plain letters only where the letters are those of
    // the guess, and never give a marked word other marks, nor its made-up keys.
    boolean plain = vni && !changed, marked = vni && changed;
    Telex.Word parts = Telex.parse(text);
    int syllable = model.find(text);
    if (syllable >= 0 && changed && !model.real(syllable)) syllable = -1;
    boolean sounds = Telex.sounds(parts.base(), parts.tone(), false);
    boolean known = memory.knows(text) || Teencode.typed(text);
    float strange = STRANGE + STRANGE_KEY * keys.length();
    float foreignNovel = Math.min(strange, cost(NOVEL) + cost(englishLetters.start(keys)));
    float asTyped = Math.min(strange, cost(NOVEL_SYLLABLE) + cost(letters.start(keys)));
    if (syllable >= 0) asTyped = Float.POSITIVE_INFINITY; // Not new, so only as likely as listed.
    else if (!changed) asTyped = Math.min(asTyped, foreignNovel);
    else if (TelexKeys.letters(text)) asTyped += GARBLED;
    else if (!sounds && !Telex.onlyD(text)) asTyped += GARBLED;
    if (known) asTyped = Math.min(asTyped, cost(OWN));
    // A mark key typed twice gives its letter on purpose: "ass" is "as". But "class" is no "clas".
    boolean doubled = !marked && TelexKeys.doubled(text, keys) && foreign.plain(text);
    // So it does when nothing is spelled like the keys: "offc" is "ofc". A longer word may still be
    // a typo of an English one: "proffesor".
    boolean undone =
        !marked && foreign.alone(keys) == 0 && !Teencode.typed(keys) && !memory.chose(keys)
            && TelexKeys.undone(text, keys, model);
    if (undone) {
      asTyped = Math.min(asTyped, cost(OWN));
      known = known || keys.length() <= LONG_ENOUGH + 1;
    }
    if (doubled) {
      float word = cost(foreign.share(text, phrase, english));
      asTyped = Math.min(asTyped, word);
      if (word < COMMON) known = true;
    }
    List<Guess> guesses = new ArrayList<>();
    double[] mixedUp = {0};
    SoundAlikes.of(
        parts.base(),
        parts.tone(),
        syllable >= 0 && model.real(syllable),
        (base, tone, mixed) -> {
          int s = model.find(Telex.render(base, tone));
          if (s < 0 || !model.real(s)) return;
          float cost = mixed + usual.use(VietnameseModel.number(s), model.alone(s));
          mixedUp[0] += Math.exp(-cost);
          add(guesses, new Guess(model.text(s), keys, here + cost + tapped, tapped));
        });
    // The text that was counted has the same mistakes: "mạnh mẻ" is only there because of them.
    float doubt = 0;
    if (syllable >= 0) {
      if (model.probability(syllable) > RARE) known = true;
      float use = usual.use(VietnameseModel.number(syllable), model.alone(syllable));
      doubt = cost(Math.max(1 - mixedUp[0] / Math.exp(-use), SURE));
      // The keys of a word with VNI marks are made up, and their order says nothing: it counts as typed the usual
      // way, which in Telex the search below finds, with no order or doubt to pay for.
      asTyped = Math.min(asTyped, marked ? here + use : here + ODD_ORDER + use + doubt);
    }
    int node = telex.tree.find(keys);
    if (node > 0)
      for (int e = words.first(node); e < words.first(node + 1); e++) {
        int s = telex.syllable(e);
        boolean bare = !changed && s != syllable && VietnameseModel.fold(model.text(s)).equals(text);
        if (s == syllable) {
          known = true;
          asTyped = Math.min(asTyped, here + usual.word(e) + doubt);
        } else if (bare && marks) {
          float cost = here + FORGOTTEN + usual.word(e) - words.typed(e);
          if (model.real(s)) add(guesses, new Guess(model.text(s), keys, cost + tapped, tapped));
        } else if (bare) {
          known = true;
          asTyped = Math.min(asTyped, here + usual.word(e));
        }
      }
    double single = foreign.alone(keys), sentence = phrase * foreign.follows(keys, english);
    float foreignCost = cost(single + sentence);
    if (!changed && foreignCost < Float.POSITIVE_INFINITY) {
      if (foreignCost < COMMON) known = true;
      asTyped = Math.min(asTyped, foreignCost);
    }
    asTyped += tapped;

    boolean own = !marked && (memory.knows(keys) || Teencode.typed(keys));
    boolean common = !own && syllable >= 0 && model.probability(syllable) >= COMMON_SYLLABLE;
    if (changed && !vni) {
      // A real syllable only gives way to a word known to be foreign.
      float raw = syllable < 0 ? Math.min(foreignCost, foreignNovel) : cost(single * (foreign.today(keys) ? 1 : SINGLE) + sentence);
      if (own) raw = Math.min(raw, cost(OWN));
      boolean meant = undone || (doubled && !own && !foreign.replaces(keys, text));
      if (raw < Float.POSITIVE_INFINITY && !meant) add(guesses, new Guess(keys, keys, raw + tapped, tapped));
    }
    String chat = vni ? null : Teencode.meant(keys);
    if (chat != null) add(guesses, new Guess(chat, keys, cost(Teencode.share(chat)) + tapped, tapped));
    KeyDecoder decoder = new KeyDecoder(taps);
    float[] limit = {asTyped + 4};
    // The least cost of a word that was refused for its other marks.
    float[] refused = {Float.POSITIVE_INFINITY};
    decoder.search(
        telex.tree,
        usual,
        limit[0] - here,
        (found, length, cost) -> {
          for (int e = words.first(found); e < words.first(found + 1); e++) {
            int s = telex.syllable(e);
            float total = here + cost + usual.word(e);
            if (total >= limit[0] || !model.real(s)) continue;
            String path = decoder.path(length);
            if (plain && !path.equals(VietnameseModel.fold(model.text(s)))) continue;
            if (marked && !marks(model.text(s)).equals(marks(text))) {
              String other = model.text(s);
              if (guesses.stream().noneMatch(guess -> guess.text().equals(other)))
                refused[0] = Math.min(refused[0], total);
              continue;
            }
            add(guesses, new Guess(model.text(s), path, total, cost));
          }
          if (guesses.size() >= 2 * SHOWN) limit[0] = Math.min(limit[0], guesses.get(SHOWN).cost() + 1);
          return limit[0] - here;
        });
    if (!marked && keys.length() >= LONG_ENOUGH && foreignCost == Float.POSITIVE_INFINITY) {
      KeyDecoder.Found loan =
          (found, length, cost) -> {
            String word = decoder.path(length);
            float total = cost + cost(foreign.share(word, phrase, english));
            if (length >= LONG_ENOUGH && total < limit[0]) add(guesses, new Guess(word, word, total, cost));
            return limit[0];
          };
      decoder.search(foreign.counted, cost(LoanWords.BORROWED), limit[0], loan);
      decoder.search(foreign.english, cost(LoanWords.most(phrase)), limit[0], loan);
    }
    // Another way to type the same word may explain the taps better.
    for (Guess guess : guesses) if (guess.text().equals(text)) asTyped = Math.min(asTyped, guess.cost());

    String fix = null, meant = null;
    // What Telex reads in plain letters is offered at most: in VNI they are no mark keys.
    String reading = plain ? Telex.compose(keys) : null;
    List<String> others = new ArrayList<>();
    for (Guess guess : guesses) {
      if (guess.text().equals(text)) continue;
      // Only the likeliest word replaces the typed one, also where that word was refused above.
      if (fix == null && others.isEmpty() && guess.cost() <= refused[0] && !guess.text().equals(reading)) {
        float margin = known ? TYPO_KNOWN : TYPO;
        if (guess.text().equals(keys))
          margin =
              common
                  ? CLEARLY
                  : doubled && foreignCost < COMMON
                      ? BOTH_WORDS
                      : foreignCost == Float.POSITIVE_INFINITY ? UNHEARD : known ? ENGLISH : ENGLISH_ONLY;
        float fits = known || (changed && sounds) ? FITS : Float.POSITIVE_INFINITY;
        if (guess.taps() - tapped < fits && asTyped - guess.cost() >= margin) {
          fix = guess.text();
          meant = guess.keys();
          continue;
        }
      }
      if (others.size() < SHOWN && guess.cost() < guesses.get(0).cost() + WIDEST) others.add(guess.text());
    }
    if (!known) {
      float best = fix == null ? asTyped : guesses.get(0).cost() + SPLIT;
      Splitter.Word two = Splitter.split(taps, Math.min(asTyped, best) - SPLIT, syllables(context[1], plain));
      // In VNI two words have the letters that were typed, none of them read as a mark, and marks only as typed.
      if (two != null && vni) {
        String joined = two.text().replace(" ", "");
        if (VietnameseModel.fold(joined).length() != VietnameseModel.fold(text).length()
            || marked && !marks(joined).equals(marks(text))) two = null;
      }
      if (two != null) {
        if (fix != null) others.add(0, fix);
        return new Fix(two.text(), null, others, false);
      }
    }
    return new Fix(fix, meant != null && meant.length() == keys.length() ? meant : null, others, known);
  }

  /**
   * Whether a text is typed with its marks, so that a word without them has lost some: "không" says
   * so, "khong" that it is typed without, and "anh" nothing.
   */
  private boolean hasMarks(String before) {
    String[] words = before.split("[^\\p{L}\\p{M}]+");
    for (int i = words.length - 1; i >= Math.max(0, words.length - TELLING); i--) {
      String word = words[i].toLowerCase(Locale.ROOT);
      if (!TelexKeys.letters(word)) return !word.isEmpty();
      int node = telex.tree.find(word), own = model.find(word);
      if (node <= 0) continue;
      double marked = 0;
      for (int e = telex.first(node); e < telex.first(node + 1); e++)
        if (telex.syllable(e) != own) marked = Math.max(marked, model.probability(telex.syllable(e)));
      if (marked > BARELY * (own < 0 ? 1e-7 : model.probability(own))) return false;
    }
    return false;
  }

  /** The tone, the shapes and the đ of a word, in no order: the same for two words that have the same marks. */
  private static String marks(String word) {
    StringBuilder marks = new StringBuilder();
    Normalizer.normalize(word, Normalizer.Form.NFD)
        .chars()
        .filter(c -> c == 'đ' || Character.getType(c) == Character.NON_SPACING_MARK)
        .sorted()
        .forEach(c -> marks.append((char) c));
    return marks.toString();
  }

  /**
   * Vietnamese syllables for two words typed as one.
   *
   * @param plain whether their keys have to be their letters, without any for the marks
   */
  private Splitter.Words syllables(int last, boolean plain) {
    WordTree words = telex.words;
    return new Splitter.Words() {
      @Override
      public void starts(KeyDecoder decoder, float limit, Splitter.Word[] best) {
        decoder.starts(
            telex.tree,
            usual,
            limit,
            (node, length, costs, from, to) -> {
              for (int e = words.first(node); e < words.first(node + 1); e++) {
                int s = telex.syllable(e);
                if (!model.real(s) || plain && !decoder.path(length).equals(VietnameseModel.fold(model.text(s))))
                  continue;
                float use = usual.word(e);
                for (int i = Math.max(2, from); i <= to; i++)
                  if (best[i] == null || costs[i] + use < best[i].cost())
                    best[i] = new Splitter.Word(model.text(s), costs[i] + use);
              }
            });
      }

      @Override
      public Splitter.Word rest(Taps rest, String previous, float limit) {
        if (rest.size() < 2) return null;
        following.after(last, VietnameseModel.number(model.find(previous)));
        Splitter.Word[] best = {null};
        float[] bound = {limit};
        KeyDecoder decoder = new KeyDecoder(rest);
        decoder.search(
            telex.tree,
            following,
            limit,
            (node, length, taken) -> {
              for (int e = words.first(node); e < words.first(node + 1); e++) {
                float cost = taken + following.word(e);
                int s = telex.syllable(e);
                if (cost >= bound[0] || !model.real(s)) continue;
                if (plain && !decoder.path(length).equals(VietnameseModel.fold(model.text(s)))) continue;
                bound[0] = cost;
                best[0] = new Splitter.Word(model.text(s), cost);
              }
              return bound[0];
            });
        return best[0];
      }
    };
  }

  /** Keeps one guess for each word, the cheapest, sorted by cost. */
  private static void add(List<Guess> guesses, Guess guess) {
    for (int i = 0; i < guesses.size(); i++)
      if (guesses.get(i).text().equals(guess.text())) {
        if (guesses.get(i).cost() <= guess.cost()) return;
        guesses.remove(i);
        break;
      }
    int at = 0;
    while (at < guesses.size() && guesses.get(at).cost() <= guess.cost()) at++;
    guesses.add(at, guess);
  }

  private static float cost(double probability) {
    return probability <= 0 ? Float.POSITIVE_INFINITY : (float) -Math.log(probability);
  }
}
