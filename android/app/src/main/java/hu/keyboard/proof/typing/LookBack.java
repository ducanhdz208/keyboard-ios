// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.swipe.SwipeWords;
import hu.keyboard.proof.vietnamese.SoundAlikes;
import hu.keyboard.proof.vietnamese.Teencode;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.TelexKeys;
import hu.keyboard.proof.vietnamese.VietnameseModel;

/**
 * Looks at a finished word again once the next one is known: only "is" tells that "their" was meant as
 * "there". Every word that the taps may stand for costs as much as they fit it badly and as it is rare
 * between the words on both sides; the written one goes only where another is clearly cheaper. The same sum
 * joins two words that a stray tap on the space bar cut apart. Holds one word at a time.
 */
public abstract class LookBack {
  /** How many times likelier the other word must be, as a natural log. */
  private static final float SURE = 3;
  /** The same on top where the written word is just what was typed, and where that is a single letter. */
  private static final float AS_TYPED = 1.5f, SINGLE = 3;
  /** The same for a swiped word, which was only the best of some guesses. */
  private static final float SWIPED = 1.5f;
  /** How much more than the written word another one may cost before the next word is known. */
  private static final float REACH = 12;
  /** The cost of a space that nobody meant, and how much worse than typed the letters around it may fit. */
  private static final float STRAY = 7, FITS = 5;
  /** The most keys that two words may have to be one. */
  private static final int LONGEST = 24;

  /** A word that the taps may stand for, its preceding phrase ID (-1 for {@link #before}), its own ID, and cost. */
  record Reading(String text, int previous, int word, float cost) {
    Reading(String text, int word, float cost) {
      this(text, -1, word, cost);
    }
  }

  final WordTree words;
  final Phrases phrases;
  /** What the words before the finished one make likely. */
  final Likely left;
  private CompositionSession.Finished seen;
  private Taps taps;
  /** What the finished word may stand for, as it is written first; empty where it has to stay. */
  private List<Reading> readings = List.of();
  /** The word before the finished one. */
  private int before;

  private LookBack(WordTree words, Phrases phrases) {
    this.words = words;
    this.phrases = phrases;
    left = new Likely(phrases, words);
  }

  /** The numbers in {@link Phrases} of the last two words of a text. */
  abstract int[] context(String before);

  /** The written word first, then every other one that its taps may stand for. */
  abstract List<Reading> read(CompositionSession.Finished word, Taps taps, float most);

  /** The number of the next word, or -1 where it says nothing about the one before. */
  abstract int number(String next);

  /** What a word costs that follows after any other, and the taps that wrote it. */
  abstract float alone(String word);

  abstract float tapped(String word, Taps taps);

  abstract KeyDecoder decoder(Taps taps);

  /** How the word of an entry is written, or null for one that never takes the place of another. */
  abstract String written(int entry);

  /**
   * What a finished word should be now that the next one is known; null to leave it.
   *
   * @param next the next word as it will be written
   * @param tapped the taps of the next word, or null if it was swiped
   */
  public final synchronized CompositionSession.Back look(
      CompositionSession.Finished word, String next, Taps tapped, KeyTargets targets) {
    if (word != seen) {
      seen = word;
      int[] context = context(word.before());
      before = context[1];
      if (word.swiped()) readings = guesses(word.choices());
      else {
        taps = targets.read(word.keys(), word.x(), word.y());
        left.after(context[0], context[1]);
        readings = read(word, taps, REACH);
      }
    }
    if (readings.isEmpty() || next.indexOf(' ') >= 0) return null;
    int following = number(next);
    float alone = alone(next), own = Float.POSITIVE_INFINITY, least = Float.POSITIVE_INFINITY;
    String text = readings.get(0).text();
    Reading best = null;
    for (Reading reading : readings) {
      int prev = reading.previous() >= 0 ? reading.previous() : before;
      float cost = reading.cost() + phrases.after(prev, reading.word()).cost(Math.max(following, Phrases.UNKNOWN), alone);
      if (reading.text().equals(text)) own = Math.min(own, cost);
      else if (cost < least) {
        least = cost;
        best = reading;
      }
    }
    if (tapped != null && !word.swiped() && !Character.isUpperCase(next.charAt(0)) && canJoin(word)) {
      String one = joined(word, tapped, targets, own + tapped(next, tapped) - SURE);
      if (one != null) return new CompositionSession.Back(one, next, true, false);
    }
    if (following < 0 || best == null || own - least < (word.swiped() ? SWIPED : SURE)) return null;
    return new CompositionSession.Back(best.text(), next, false, false);
  }

  /** What a swipe may stand for, with the weight that words have there. */
  private List<Reading> guesses(List<SwipeWords.Word> choices) {
    List<Reading> result = new ArrayList<>();
    for (SwipeWords.Word choice : choices) {
      if (!choice.listed() && !result.isEmpty()) continue;
      int number = number(choice.text());
      float cost = (float) -choice.score() / SwipeWords.LANGUAGE;
      result.add(new Reading(choice.text(), number < 0 ? Phrases.UNKNOWN : number, cost));
    }
    return result;
  }

  /** One word for the finished one and the next, where the space between them was a letter or came by itself. */
  private String joined(CompositionSession.Finished word, Taps next, KeyTargets targets, float most) {
    if (taps.size() + next.size() >= LONGEST) return null;
    String[] best = {null};
    float[] limit = {most};
    if (word.spaceX() != CompositionSession.NO_TAP) {
      String letter = String.valueOf(targets.nearest(word.spaceX(), word.spaceY()));
      Taps space = targets.read(letter, new int[] {word.spaceX()}, new int[] {word.spaceY()});
      search(taps.and(space).and(next), 0, limit, best);
    }
    // "30 độ c": after a true space a letter alone is rather an abbreviation than a piece of a word.
    if (taps.size() > 1 && next.size() > 1) search(taps.and(next), STRAY, limit, best);
    return best[0];
  }

  private void search(Taps all, float extra, float[] limit, String[] best) {
    float worst = all.asTyped() + FITS;
    if (limit[0] <= extra) return;
    KeyDecoder decoder = decoder(all);
    decoder.search(
        words.tree,
        left,
        limit[0] - extra,
        (node, length, cost) -> {
          for (int e = words.first(node); e < words.first(node + 1); e++) {
            float whole = cost + left.word(e) + extra;
            String text = cost <= worst && whole < limit[0] ? written(e) : null;
            if (text == null) continue;
            limit[0] = whole;
            best[0] = text;
          }
          return limit[0] - extra;
        });
  }

  /** Whether the finished word may be joined with the next one; deliberate apostrophes must stay intact. */
  boolean canJoin(CompositionSession.Finished word) {
    return word.typed().indexOf('\'') < 0 && word.typed().indexOf('\u2019') < 0;
  }

  /** What another word must cost less than the written one, beyond {@link #SURE}. */
  private static float extra(CompositionSession.Finished word) {
    return extra(word.text().equalsIgnoreCase(word.typed()), word.keys().length() == 1);
  }

  private static float extra(boolean sameAsTyped, boolean singleKey) {
    return (sameAsTyped ? AS_TYPED : 0) + (singleKey ? SINGLE : 0);
  }

  /** Latin: slips, misspellings, and words that sound the same. */
  static final class English extends LookBack {
    private final EnglishWords english;
    private final Mistakes mistakes;
    private final EnglishFixer fixer;
    private final LanguageProfile profile;
    private Likely stemLeft;

    English(
        EnglishWords english,
        Phrases phrases,
        Mistakes mistakes,
        EnglishFixer fixer,
        LanguageProfile profile) {
      super(english.words, phrases);
      this.english = english;
      this.mistakes = mistakes;
      this.fixer = fixer;
      this.profile = profile;
    }

    @Override
    int[] context(String before) {
      return english.context(before);
    }

    @Override
    KeyDecoder decoder(Taps taps) {
      return new KeyDecoder(taps, mistakes);
    }

    @Override
    String written(int entry) {
      return english.target(entry) ? english.text(entry) : null;
    }

    private static String keys(String word) {
      return LetterModel.keys(word.replace("'", "").replace("\u2019", ""));
    }

    @Override
    int number(String next) {
      int entry = english.find(next, false);
      if (entry < 0) {
        String[] elided = profile.splitElision(next);
        if (elided != null) entry = english.find(elided[0], false);
      }
      return entry < 0 || !english.usual(entry) ? -1 : words.word(entry);
    }

    @Override
    float alone(String word) {
      int entry = english.find(word, false);
      if (entry < 0) {
        String[] elided = profile.splitElision(word);
        if (elided != null) entry = english.find(elided[0], false);
      }
      return entry < 0 ? fixer.unlisted(keys(word)) : words.alone(entry);
    }

    @Override
    float tapped(String word, Taps taps) {
      String keys = keys(word);
      return keys.equals(taps.keys) ? taps.asTyped() : decoder(taps).cost(keys);
    }

    @Override
    boolean canJoin(CompositionSession.Finished word) {
      return super.canJoin(word) && profile.splitElision(word.text()) == null;
    }

    @Override
    List<Reading> read(CompositionSession.Finished word, Taps taps, float most) {
      String[] elided = profile.splitElision(word.text());
      if (elided != null && (english.find(elided[0], true) >= 0 || english.find(word.text(), false) < 0)) {
        String prefix = elided[0], stem = elided[1];
        String prefixKeys = LetterModel.keys(prefix.replace("'", "").replace("\u2019", ""));
        String stemPlain = stem.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
        String typedStem =
            word.typed().length() > prefix.length()
                    && word.typed().toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))
                ? word.typed().substring(prefix.length())
                : stem;
        if (taps.size() > prefixKeys.length() && stemPlain.indexOf('\'') < 0 && profile.splitElision(stem) == null) {
          String stemBefore = EnglishFixer.appendContext(word.before(), prefix);
          int[] stemCtx = english.context(stemBefore);
          if (stemLeft == null) stemLeft = new Likely(phrases, words);
          stemLeft.after(stemCtx[0], stemCtx[1]);
          Taps stemTaps = taps.part(prefixKeys.length(), taps.size());
          List<Reading> stemReadings =
              readPlain(
                  stem,
                  typedStem,
                  stemTaps,
                  stemLeft,
                  stemCtx[1],
                  EnglishFixer.starts(stemBefore),
                  word.text().equalsIgnoreCase(word.typed()),
                  most);
          List<Reading> result = new ArrayList<>(stemReadings.size());
          for (Reading r : stemReadings)
            result.add(new Reading(prefix + EnglishFixer.cased(stem, r.text()), r.previous(), r.word(), r.cost()));
          // Where the keyboard put in the apostrophe, the keys may also be one word: "ce ne" rather than "c'è ne".
          if (!result.isEmpty() && word.typed().indexOf('\'') < 0 && word.typed().indexOf('\u2019') < 0)
            whole(taps, prefix, taps.part(0, prefixKeys.length()).asTyped(), result);
          return result;
        }
      }
      return readPlain(
          word.text(),
          word.typed(),
          taps,
          left,
          -1,
          EnglishFixer.starts(word.before()),
          word.text().equalsIgnoreCase(word.typed()),
          most);
    }

    /** Adds the words without an apostrophe on the same keys, at a cost that compares with those after a prefix. */
    private void whole(Taps taps, String prefix, float tapped, List<Reading> result) {
      int node = words.tree.find(taps.keys), first = english.find(prefix, true);
      if (node <= 0 || first < 0) return;
      // The readings above leave out what the prefix itself and its taps cost here.
      float before = left.word(first) + tapped;
      for (int e = words.first(node); e < words.first(node + 1); e++) {
        String text = english.text(e);
        if (english.target(e) && text.indexOf('\'') < 0)
          result.add(new Reading(text, words.word(e), taps.asTyped() + left.word(e) - before));
      }
    }

    private List<Reading> readPlain(
        String text,
        String typedText,
        Taps taps,
        Likely contextLeft,
        int prevWord,
        boolean startsSentence,
        boolean sameAsTyped,
        float most) {
      List<Reading> result = new ArrayList<>();
      String keys = keys(text), plain = text.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
      // Whoever typed the apostrophe meant it, though "it's" is often one too many.
      boolean hasApostrophe = typedText.indexOf('\'') >= 0 || typedText.indexOf('\u2019') >= 0;
      if (hasApostrophe && !(profile.possessive() && plain.equals("it's"))) return result;
      int entry = english.find(text, startsSentence);
      boolean valid = profile.acceptsEnye() ? KeyTree.isKeySequence(keys) : TelexKeys.letters(keys);
      if (!valid || (entry < 0 && keys.length() < text.length())) return result;
      float tapped = tapped(text, taps), extra = extra(sameAsTyped, keys.length() == 1);
      float own = tapped + (entry < 0 ? fixer.unlisted(keys) : contextLeft.word(entry));
      result.add(new Reading(text, prevWord, entry < 0 ? Phrases.UNKNOWN : words.word(entry), own));
      KeyDecoder decoder = decoder(taps);
      decoder.search(
          words.tree,
          contextLeft,
          own + most,
          (node, length, cost) -> {
            for (int e = words.first(node); e < words.first(node + 1); e++) {
              float whole = cost + contextLeft.word(e) + (decoder.path(length).equals(keys) ? 0 : extra);
              if (e != entry && whole < own + most && english.target(e))
                result.add(new Reading(english.text(e), prevWord, words.word(e), whole));
            }
            return own + most;
          });
      profile
          .confusables()
          .getOrDefault(plain, Map.of())
          .forEach(
              (other, mixed) -> {
                int e = english.find(other, true);
                if (e >= 0)
                  result.add(new Reading(other, prevWord, words.word(e), tapped + mixed + contextLeft.word(e)));
              });
      return result;
    }
  }

  /** Vietnamese: slips, and syllables that sound the same. */
  public static final class Vietnamese extends LookBack {
    /** The cost of an order of keys that {@link TelexKeys} does not list. */
    private static final float ODD_ORDER = 6.5f;
    /** The most that a name costs wherever it stands. */
    private static final float NAME = 8.5f;
    /** What a word costs that no list has: so much plus so much for each key. */
    private static final float STRANGE = 12, STRANGE_KEY = 1.2f;

    /** Syllables of names, which many write in small letters. */
    private static final Set<String> NAMES =
        Set.of(
            ("an anh ánh ân ấn bách bảo bằng bích bình bùi cao cẩm châu chi chiến chương công cúc cường"
                    + " danh diễm diệp diệu dung dũng duy duyên dương đan đào đạo đạt đặng đăng điền điệp đinh đình"
                    + " đoàn đoan đỗ đông đồng đức gia giang giao hà hạ hải hạnh hảo hào hân hằng hậu hiên hiền"
                    + " hiển hiếu hiệp hoa hòa hoài hoan hoàn hoàng hồ hồng hợp huân huệ hùng huy huyền huỳnh hưng"
                    + " hương hướng hường hữu hy kha khang khanh khánh khải khiêm khoa khôi khuê khương kiên kiệt"
                    + " kiều kim kỳ lam lan lâm lân lệ lê liên liễu linh loan long lộc lợi luân luận lương lưu ly"
                    + " lý mai mạnh mẫn mây mến mi minh mỹ my na nam nga ngà ngân nghi nghĩa ngọc ngô nguyên nguyễn"
                    + " nguyệt nhã nhàn nhân nhật nhi nhiên nhung như nhựt ninh nương oanh phạm phan phát phi phong"
                    + " phú phúc phụng phương phước phượng quang quân quế quốc quy quý quyên quyền quyết quỳnh san"
                    + " sang sinh sơn sương tài tâm tân tấn tạ thái thanh thành thảo thạch thắm thắng thiên thiện"
                    + " thiệu thịnh thoa thọ thông thơ thu thuần thuận thục thùy thủy thúy thư thương thức thy tiên"
                    + " tiến tín tịnh toàn toản tô trà trang trâm trân trần tri trí triết trinh trịnh trọng trúc"
                    + " trung trường tú tuân tuấn tuệ tùng tuyền tuyết tường tưởng tỵ uyên văn vân vi viên việt"
                    + " vinh võ vũ vương vỹ vy xuân xuyên yên yến ý")
                .split(" "));

    private final VietnameseModel model;
    private final TelexKeys telex;

    public Vietnamese(VietnameseModel model, TelexKeys telex, Phrases phrases) {
      super(telex.words, phrases);
      this.model = model;
      this.telex = telex;
    }

    @Override
    int[] context(String before) {
      return model.context(before);
    }

    @Override
    KeyDecoder decoder(Taps taps) {
      return new KeyDecoder(taps);
    }

    @Override
    String written(int entry) {
      int syllable = telex.syllable(entry);
      return model.real(syllable) ? model.text(syllable) : null;
    }

    @Override
    int number(String next) {
      int syllable = model.find(next);
      return syllable < 0 || !model.real(syllable) ? -1 : VietnameseModel.number(syllable);
    }

    @Override
    float alone(String word) {
      int syllable = model.find(word);
      double chat = Teencode.share(word.toLowerCase(Locale.ROOT));
      float cost = syllable < 0 ? STRANGE + STRANGE_KEY * word.length() : model.alone(syllable);
      return chat > 0 ? Math.min(cost, (float) -Math.log(chat)) : cost;
    }

    @Override
    float tapped(String word, Taps taps) {
      int syllable = model.find(word);
      if (syllable < 0 || word.equals(taps.keys)) return taps.asTyped();
      KeyDecoder decoder = decoder(taps);
      float least = taps.asTyped() + ODD_ORDER;
      for (TelexKeys.Way way : TelexKeys.ways(model.base(syllable), model.tone(syllable)))
        least = Math.min(least, decoder.cost(way.keys()) + (float) -Math.log(way.share()));
      return least;
    }

    @Override
    List<Reading> read(CompositionSession.Finished word, Taps taps, float most) {
      List<Reading> result = new ArrayList<>();
      String text = word.text().toLowerCase(Locale.ROOT);
      int syllable = model.find(text);
      if (syllable < 0 || !model.real(syllable) || Teencode.typed(text) || TelexKeys.doubled(text, word.keys())) return result;
      float tapped = tapped(text, taps), extra = extra(word);
      float own = tapped + left.use(VietnameseModel.number(syllable), model.alone(syllable));
      Map<Integer, Float> found = new HashMap<>();
      decoder(taps)
          .search(
              words.tree,
              left,
              own + most,
              (node, length, cost) -> {
                for (int e = words.first(node); e < words.first(node + 1); e++) {
                  float whole = cost + left.word(e) + extra;
                  if (whole < own + most && model.real(telex.syllable(e))) found.merge(words.word(e), whole, Math::min);
                }
                return own + most;
              });
      SoundAlikes.of(
          model.base(syllable),
          model.tone(syllable),
          true,
          (base, tone, mixed) -> {
            int s = model.find(Telex.render(base, tone));
            if (s < 0 || !model.real(s)) return;
            int number = VietnameseModel.number(s);
            found.merge(number, tapped + mixed + left.use(number, model.alone(s)), Math::min);
          });
      found.remove(VietnameseModel.number(syllable));
      result.add(new Reading(model.text(syllable), VietnameseModel.number(syllable), own));
      if (NAMES.contains(model.text(syllable)))
        result.add(new Reading(model.text(syllable), Phrases.UNKNOWN, tapped + NAME));
      found.forEach((number, cost) -> result.add(new Reading(model.text(number - VietnameseModel.number(0)), number, cost)));
      return result;
    }
  }
}
