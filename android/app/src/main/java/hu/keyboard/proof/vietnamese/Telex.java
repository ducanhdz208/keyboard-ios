// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/**
 * Extended Telex or VNI for Vietnamese, applied to the word being composed.
 *
 * <p>Standard Telex: aa→â, aw→ă, ee→ê, oo→ô, ow→ơ, uw→ư, dd→đ; s f r x j add the sắc, huyền,
 * hỏi, ngã and nặng tones and z removes the tone. Extended: a lone w gives ư, [ gives ơ and ] gives
 * ư; marks may be typed anywhere in the word ("tieengs" and "tiếng" alike); repeating a mark key
 * undoes it and types the key ("ass" → "as"). The tone sits where the classic spelling puts it
 * (hòa, thúy, khỏe), and moves as the word grows ("hòa" + n → "hoàn").
 *
 * <p>VNI types the marks with digits: 1 to 5 are the tones in the order above and 0 removes the tone,
 * 6 is the circumflex, 7 the horn, 8 the breve and 9 the đ. Its letters are only letters.
 *
 * <p>Tone and shape keys act only on a plausible Vietnamese syllable, so most foreign words
 * ("first", "class") stay as typed. Holds no text beyond one flag about the previous key.
 */
public final class Telex {
  /** How marks are typed: with letters, or with digits after or within the word. */
  public enum Mode {
    TELEX,
    VNI
  }

  /** Combining tone marks; index 0 is the level tone. */
  private static final char[] TONES = {0, '́', '̀', '̉', '̃', '̣'};

  private static final String TONE_KEYS = "sfrxj";
  private static final char CIRCUMFLEX = '̂', BREVE = '̆', HORN = '̛';
  private static final Set<String> INITIALS =
      Set.of(
          "", "b", "c", "ch", "d", "đ", "g", "gh", "gi", "h", "k", "kh", "l", "m", "n", "ng", "ngh",
          "nh", "p", "ph", "q", "qu", "r", "s", "t", "th", "tr", "v", "x");
  /** Every vowel group with its ending that Vietnamese spelling has, without the tone. */
  private static final Set<String> RIMES =
      Set.of(
          ("a ac ach ai am an ang anh ao ap at au ay ăc ăk ăm ăn ăng ăp ăt âc âm ân âng âp ât âu ây"
                  + " e ec em en eng eo ep et ê êch êm ên êng ênh êp êt êu"
                  + " i ia ich iêc iêm iên iêng iêp iêt iêu im in inh ip it iu"
                  + " o oa oac oach oai oam oan oang oanh oao oat oay oăc oăm oăn oăng oăt oc oe oen"
                  + " oeo oet oi om on ong ooc oong op ot ô ôc ôi ôm ôn ông ôp ôt ơ ơi ơm ơn ơp ơt"
                  + " u ua uân uâng uât uây uc uê uêch uênh ui um un ung uôc uôi uôm uôn uông uôt up"
                  + " ut uơ uy uya uych uyên uyêt uyn uynh uyp uyt uyu"
                  + " ư ưa ưc ưi ưm ưng ươc ươi ươm ươn ương ươp ươt ươu ưt ưu"
                  + " y ych yên yêm yêng yêt yêu ynh yp yt yu")
              .split(" "));
  private static final Set<String> FINALS = Set.of("", "c", "ch", "k", "m", "n", "ng", "nh", "p", "t");

  /** A word without its tone mark, and that tone (0 for none). */
  public record Word(String base, int tone) {}

  /** The same for a word of any kind, which is {@code text} in full and may have more than one tone mark. */
  private record Parsed(String text, String base, int tone, int tones) {}

  // The previous key turned a lone w into ư, so another w gives back a plain w.
  private boolean loneW;

  private final Mode mode;

  public Telex() {
    this(Mode.TELEX);
  }

  public Telex(Mode mode) {
    this.mode = mode;
  }

  public Mode mode() {
    return mode;
  }

  public static boolean isVniKey(String key) {
    return key.length() == 1 && key.charAt(0) >= '0' && key.charAt(0) <= '9';
  }

  /**
   * Whether a VNI digit marks this word, or takes a mark off it, rather than being just a digit. Asking changes
   * nothing, so that the caller can decide what a digit is before it types it.
   */
  public boolean canApply(String word, String key) {
    return mode == Mode.VNI && !word.isEmpty() && isVniKey(key) && vniMarked(parseAll(word), key) != null;
  }

  public void reset() {
    loneW = false;
  }

  /**
   * Whether Telex may go on with a word that stands there already. Not with "HàNội" or "café": they are more than
   * one syllable, and their marks have to stay. A word without a tone mark has none to lose.
   */
  public static boolean continues(String word) {
    Parsed w = parseAll(word);
    return w.tones() == 0 || w.tones() == 1 && !Syllable.of(w.base()).more();
  }

  /** A word that has lost its last letter, with its tone where it belongs now: "hoà" is "hòa". */
  public static String shortened(String word) {
    Parsed w = parseAll(word);
    return w.tones() == 1 && Syllable.of(w.base()).plausible() ? render(w.base(), w.tone()) : w.text();
  }

  /** The composed word after one more key. Keys other than single characters are appended. */
  public String type(String word, String key) {
    boolean wasLoneW = loneW;
    loneW = false;
    if (key.length() != 1) return word + key;
    if (mode == Mode.VNI) return typeVni(word, key);
    char k = key.charAt(0), lower = Character.toLowerCase(k);
    Parsed w = parseAll(word);
    String base = w.base();
    int tone = w.tone();
    Syllable s = Syllable.of(base);
    boolean single = single(w, s);

    int toneKey = TONE_KEYS.indexOf(lower);
    if (toneKey >= 0 && s.hasNucleus() && s.plausible()) {
      if (tone == toneKey + 1) return base + key;
      return render(base, toneKey + 1);
    }
    if (lower == 'z' && single && tone > 0) return base;

    if ((lower == 'a' || lower == 'e' || lower == 'o') && s.hasNucleus() && s.plausible()) {
      String shaped = circumflex(base, s, String.valueOf(lower), key);
      if (shaped != null) return render(shaped, tone);
    }

    if (lower == 'w') {
      int last = base.length() - 1;
      if (wasLoneW && last >= 0 && bare(base.charAt(last)) == 'u' && mark(base.charAt(last)) == HORN)
        return render(base.substring(0, last) + key, tone);
      if (s.hasNucleus() && s.plausible()) {
        String horned = horn(base, s, key, true);
        if (horned != null) return render(horned, tone);
      }
      // Extended Telex: lone w gives ư standalone, after a consonant initial, or after gi- (giwx → giữ).
      if ((!s.hasNucleus() && INITIALS.contains(s.initial))
          || bareRange(base, 0, base.length()).equals("gi")) {
        loneW = true;
        return render(base + (Character.isUpperCase(k) ? "Ư" : "ư"), tone);
      }
    }

    if (lower == 'd' && s.plausible()) {
      String struck = stroke(base, key);
      if (struck != null) return render(struck, tone);
    }

    if (k == '[' || k == '{' || k == ']' || k == '}') {
      boolean open = k == '[' || k == '{';
      char letter = open ? (k == '[' ? 'ơ' : 'Ơ') : (k == ']' ? 'ư' : 'Ư');
      int last = base.length() - 1;
      // Typing the bracket again gives the bracket itself.
      if (last >= 0 && Character.toLowerCase(base.charAt(last)) == Character.toLowerCase(letter))
        return single && s.plausible()
            ? render(base.substring(0, last), tone) + key
            : w.text().substring(0, w.text().length() - 1) + key;
      return grown(w, single, base + letter, String.valueOf(letter));
    }
    return grown(w, single, promoteUo(base + key), key);
  }

  /** In a word of more than one syllable, such as "HàNội" and "café", every mark stays where it is. */
  private static boolean single(Parsed word, Syllable s) {
    return word.tones() <= 1 && !s.more();
  }

  /** VNI: digits are the marks, and every letter is only a letter. */
  private static String typeVni(String word, String key) {
    Parsed w = parseAll(word);
    if (!isVniKey(key))
      return grown(w, single(w, Syllable.of(w.base())), promoteUo(w.base() + key), key);
    String marked = vniMarked(w, key);
    return marked != null ? marked : w.text() + key;
  }

  /** The word as a digit marks it, or with the mark it takes back; null where the digit is only a digit. */
  private static String vniMarked(Parsed w, String key) {
    String base = w.base();
    int tone = w.tone(), digit = key.charAt(0) - '0';
    Syllable s = Syllable.of(base);
    if (digit == 0) return single(w, s) && tone > 0 ? base : null;
    if (!s.plausible()) return null;
    if (digit == 9) {
      String struck = stroke(base, key);
      return struck == null ? null : render(struck, tone);
    }
    if (!s.hasNucleus()) return null;
    if (digit <= 5) return tone == digit ? base + key : render(base, digit);
    String shaped;
    if (digit == 6) shaped = circumflex(base, s, "aeo", key);
    else if (digit == 7) shaped = horn(base, s, key, false);
    else {
      int a = bareRange(base, s.start, s.end).indexOf('a');
      shaped = a < 0 ? null : shape(base, s.start + a, BREVE, key);
    }
    return shaped == null ? null : render(shaped, tone);
  }

  /**
   * Puts the circumflex on the last of these vowels in the nucleus, or takes it off and types the key when it
   * is there already; null without such a vowel.
   */
  private static String circumflex(String base, Syllable s, String vowels, String key) {
    for (int i = s.end - 1; i >= s.start; i--) {
      char c = base.charAt(i);
      if (vowels.indexOf(bare(c)) < 0) continue;
      if (mark(c) == CIRCUMFLEX) return replace(base, i, plain(c)) + key;
      String shaped = replace(base, i, withMark(c, CIRCUMFLEX));
      // No word has ưô, so an o after ươ means uô: "cưới" + o → "cuối".
      if (bare(c) == 'o' && i > 0 && bare(base.charAt(i - 1)) == 'u')
        shaped = replace(shaped, i - 1, plain(base.charAt(i - 1)));
      return shaped;
    }
    return null;
  }

  /** Turns a first d into đ, or back into d with the key typed; null for any other word. */
  private static String stroke(String base, String key) {
    char first = base.isEmpty() ? 0 : base.charAt(0);
    if (first == 'd' || first == 'D') return (first == 'd' ? "đ" : "Đ") + base.substring(1);
    if (first == 'đ' || first == 'Đ') return (first == 'đ' ? "d" : "D") + base.substring(1) + key;
    return null;
  }

  /** A word with one more letter. Its tone moves only within a syllable: "hòa" + n is "hoàn", but + b "hòab". */
  private static String grown(Parsed word, boolean single, String base, String letter) {
    boolean moves = single && (word.tone() == 0 || Syllable.of(base).plausible());
    return moves ? render(base, word.tone()) : word.text() + letter;
  }

  /**
   * Promotes uơ or ưo to ươ once an offglide or final consonant follows in a plausible syllable
   * (thuơ + n → thươn, ngưo + i → ngươi, đưo + c → đươc), while leaving open huơ / thuở intact.
   */
  private static String promoteUo(String base) {
    Syllable s = Syllable.of(base);
    if (!s.hasNucleus() || !s.plausible()) return base;
    String nucleus = bareRange(base, s.start, s.end);
    int uo = nucleus.indexOf("uo");
    if (uo < 0) return base;
    int u = s.start + uo, o = u + 1;
    if (o + 1 >= base.length()) return base;
    boolean uHorn = mark(base.charAt(u)) == HORN, oHorn = mark(base.charAt(o)) == HORN;
    if (uHorn == oHorn) return base;
    return replace(replace(base, u, withMark(base.charAt(u), HORN)), o, withMark(base.charAt(o), HORN));
  }

  /** The keys of the extended Telex brackets, which compose like letters. */
  public static boolean composes(String key) {
    return key.length() == 1 && "[]{}".indexOf(key.charAt(0)) >= 0;
  }

  /**
   * Applies w or 7 to the nucleus: uo → uơ (or ươ when followed by a coda/offglide or already ưo),
   * ua → ưa at word end, then a → ă, o → ơ, and first u → ư (luuw → lưu).
   *
   * @param breve whether the key makes ă too, as w does; in VNI that is 8
   */
  private static String horn(String base, Syllable s, String key, boolean breve) {
    String nucleus = bareRange(base, s.start, s.end);
    int uo = nucleus.indexOf("uo");
    if (uo >= 0) {
      int u = s.start + uo, o = u + 1;
      boolean uHorn = mark(base.charAt(u)) == HORN, oHorn = mark(base.charAt(o)) == HORN;
      if (uHorn && oHorn)
        return replace(replace(base, u, plain(base.charAt(u))), o, plain(base.charAt(o))) + key;
      if (!uHorn && oHorn) return replace(base, o, plain(base.charAt(o))) + key;
      boolean closed = o + 1 < base.length();
      if (uHorn || closed)
        return replace(replace(base, u, withMark(base.charAt(u), HORN)), o, withMark(base.charAt(o), HORN));
      return replace(base, o, withMark(base.charAt(o), HORN));
    }
    if (nucleus.equals("ua") && s.end == base.length()) return shape(base, s.start, HORN, key);
    int a = nucleus.indexOf('a');
    if (breve && a >= 0) return shape(base, s.start + a, BREVE, key);
    int o = nucleus.lastIndexOf('o');
    if (o >= 0) return shape(base, s.start + o, HORN, key);
    int u = nucleus.indexOf('u');
    if (u >= 0) return shape(base, s.start + u, HORN, key);
    return null;
  }

  /** Puts a shape mark on one vowel, or takes it off and types the key when it is already there. */
  private static String shape(String base, int i, char mark, String key) {
    char c = base.charAt(i);
    if (mark(c) == mark) return replace(base, i, plain(c)) + key;
    return replace(base, i, withMark(c, mark));
  }

  /** Splits a word into its letters without the tone mark and the tone. */
  public static Word parse(String word) {
    Parsed p = parseAll(word);
    return new Word(p.base(), p.tone());
  }

  private static Parsed parseAll(String word) {
    String nfc = Normalizer.normalize(word, Normalizer.Form.NFC);
    StringBuilder base = new StringBuilder();
    int tone = 0, tones = 0;
    for (int i = 0; i < nfc.length(); i++) {
      String decomposed = Normalizer.normalize(String.valueOf(nfc.charAt(i)), Normalizer.Form.NFD);
      StringBuilder kept = new StringBuilder();
      for (int j = 0; j < decomposed.length(); j++) {
        char m = decomposed.charAt(j);
        int t = toneOf(m);
        if (t > 0) {
          tone = t;
          tones++;
        } else kept.append(m);
      }
      base.append(Normalizer.normalize(kept, Normalizer.Form.NFC));
    }
    return new Parsed(nfc, base.toString(), tone, tones);
  }

  /** What these keys make when typed one after the other. */
  static String compose(String keys) {
    Telex telex = new Telex();
    String word = "";
    for (int i = 0; i < keys.length(); i++) word = telex.type(word, keys.substring(i, i + 1));
    return word;
  }

  /** The key that types a tone, for tones 1 to 5. */
  public static String toneKey(int tone) {
    return TONE_KEYS.substring(tone - 1, tone);
  }

  /** Keys that type a partly composed word, each mark right after its letter ("tiếng" → "tieesng"). */
  public static String keys(String word) {
    StringBuilder keys = new StringBuilder();
    for (char c : Normalizer.normalize(word, Normalizer.Form.NFC).toCharArray()) {
      if (c == 'đ' || c == 'Đ') {
        keys.append("dd");
        continue;
      }
      if (composes(String.valueOf(c))) {
        keys.append(c == '[' || c == '{' ? "ow" : "uw");
        continue;
      }
      String decomposed = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
      String letter = decomposed.substring(0, 1).toLowerCase(Locale.ROOT);
      keys.append(letter);
      String tone = "";
      for (int i = 1; i < decomposed.length(); i++) {
        char mark = decomposed.charAt(i);
        int t = toneOf(mark);
        if (t > 0) tone = TONE_KEYS.substring(t - 1, t);
        else keys.append(mark == CIRCUMFLEX ? letter : "w");
      }
      keys.append(tone);
    }
    return keys.toString();
  }

  /** The word with its tone on the vowel the classic spelling uses. */
  public static String render(String base, int tone) {
    if (tone == 0) return base;
    int at = tonePosition(base);
    if (at < 0) return base;
    char c = base.charAt(at);
    String marked =
        Normalizer.normalize(
            Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD) + TONES[tone],
            Normalizer.Form.NFC);
    return base.substring(0, at) + marked + base.substring(at + 1);
  }

  /**
   * Classic placement: a vowel with its own mark (ơ of ươ), the only vowel, the last vowel before
   * a final consonant (hoàn), the middle of three (ngoài), otherwise the first of two (hòa, thúy).
   */
  static int tonePosition(String base) {
    Syllable s = Syllable.of(base);
    if (!s.hasNucleus()) return -1;
    int marked = -1;
    for (int i = s.start; i < s.end; i++) if (mark(base.charAt(i)) != 0) marked = i;
    if (marked >= 0) return marked;
    int length = s.end - s.start;
    if (length == 1) return s.start;
    if (s.end < base.length()) return s.end - 1;
    if (length == 3) return s.start + 1;
    return s.start;
  }

  /** Initial consonant, vowel nucleus and final consonant of a toneless word. */
  private static final class Syllable {
    final String initial, coda;
    final int start, end;

    private Syllable(String initial, int start, int end, String coda) {
      this.initial = initial;
      this.start = start;
      this.end = end;
      this.coda = coda;
    }

    static Syllable of(String base) {
      int n = base.length(), start = 0;
      while (start < n && !vowel(base.charAt(start))) start++;
      // The u of qu- and the i of gi- belong to the consonant when another vowel follows.
      if (start < n - 1 && vowel(base.charAt(start + 1))) {
        char before = start > 0 ? bare(base.charAt(start - 1)) : 0;
        char first = bare(base.charAt(start));
        if ((before == 'q' && first == 'u') || (start == 1 && before == 'g' && first == 'i')) start++;
      }
      int end = start;
      while (end < n && vowel(base.charAt(end))) end++;
      return new Syllable(bareRange(base, 0, start), start, end, bareRange(base, end, n));
    }

    boolean hasNucleus() {
      return end > start;
    }

    boolean plausible() {
      return end - start <= 3 && INITIALS.contains(initial) && FINALS.contains(coda);
    }

    /** Whether another vowel follows after the consonants, so that this is more than one syllable. */
    boolean more() {
      return coda.chars().anyMatch(c -> vowel((char) c));
    }
  }

  /**
   * Whether a word could be Vietnamese by its sound: a real vowel group and ending, with a tone
   * that the ending allows. Informal beginnings such as "z" in "zậy" count unless {@code strict}.
   */
  public static boolean sounds(String base, int tone, boolean strict) {
    String lower = base.toLowerCase(Locale.ROOT);
    Syllable s = Syllable.of(lower);
    if (!s.hasNucleus() || (strict && !INITIALS.contains(s.initial))) return false;
    boolean stop = Set.of("c", "ch", "k", "p", "t").contains(s.coda);
    return RIMES.contains(lower.substring(s.start)) && (!stop || tone == 1 || tone == 5);
  }

  private static final Set<String> BARE_RIMES =
      RIMES.stream().map(VietnameseModel::fold).collect(java.util.stream.Collectors.toUnmodifiableSet());

  /** Whether a word in plain letters could be a Vietnamese syllable without its marks: "thuy". */
  public static boolean unmarked(String word) {
    Syllable s = Syllable.of(word);
    return s.hasNucleus() && INITIALS.contains(s.initial) && BARE_RIMES.contains(word.substring(s.start));
  }

  /** Whether đ is the only Vietnamese letter of a word, as in the abbreviations "đc" and "đhqg". */
  static boolean onlyD(String word) {
    return word.chars().allMatch(c -> c < 128 || c == 'đ' || c == 'Đ');
  }

  private static int toneOf(char m) {
    for (int t = 1; t < TONES.length; t++) if (TONES[t] == m) return t;
    return 0;
  }

  /** The lowercase letter without marks; đ stays đ. */
  private static char bare(char c) {
    if (c < 128) return Character.toLowerCase(c); // Most letters are; the normalizer takes its time.
    if (c == 'đ' || c == 'Đ') return 'đ';
    String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
    return Character.toLowerCase(d.charAt(0));
  }

  private static String bareRange(String s, int from, int to) {
    StringBuilder out = new StringBuilder();
    for (int i = from; i < to; i++) out.append(bare(s.charAt(i)));
    return out.toString();
  }

  private static boolean vowel(char c) {
    return "aeiouy".indexOf(bare(c)) >= 0;
  }

  /** The shape mark of a toneless vowel (circumflex, breve or horn), or 0. */
  private static char mark(char c) {
    if (c < 128) return 0;
    String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
    for (int i = 1; i < d.length(); i++) {
      char m = d.charAt(i);
      if (m == CIRCUMFLEX || m == BREVE || m == HORN) return m;
    }
    return 0;
  }

  /** The letter with its case and no marks. */
  private static char plain(char c) {
    if (c < 128) return c;
    return Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).charAt(0);
  }

  private static char withMark(char c, char mark) {
    return Normalizer.normalize(plain(c) + String.valueOf(mark), Normalizer.Form.NFC).charAt(0);
  }

  private static String replace(String s, int i, char c) {
    return s.substring(0, i) + c + s.substring(i + 1);
  }
}
