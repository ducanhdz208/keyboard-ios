// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dictated text with only the punctuation that was spoken. Recognizers put full stops and commas
 * wherever someone pauses. What they heard tells which ones were meant: "phẩy", "{dấu chấm}",
 * "question mark". Their words are taken as they are. The question mark is the one mark that may
 * come on its own, because a question reads like a statement without it.
 */
final class SpokenText {
  /** A word, or a mark such as "," or a line break. */
  private record Token(String text, boolean mark) {}

  /** A spoken mark, and whether these words hardly mean anything else. */
  private record Command(String mark, boolean sure) {}

  /**
   * Something heard: a word, or one word of a command.
   *
   * @param place which of the words between two spaces it is from, as "foo_bar" and "{comma}" have several pieces; or -1
   */
  private record Heard(String text, String key, int command, int place) {
    Heard(String text, int command, int place) {
      this(text, SpokenText.key(text), command, place);
    }

    Heard(String text, int command) {
      this(text, command, -1);
    }
  }

  /**
   * A command where it was heard.
   *
   * @param sure whether it is one for certain. Otherwise it is only when the model left out the words
   * @param from where the words that name it begin among all heard words, and
   * @param to where they end
   */
  private record Spoken(String mark, boolean sure, int from, int to) {}

  private static final class Punctuation {
    final Map<String, Command> commands = new HashMap<>();
    final Map<String, String> named = new HashMap<>();
    final Set<String> takeAway, before, lines, beginnings, literalCommaAfter;
    /** Words after which the name of a mark is part of the sentence, by that name. */
    final Map<String, Set<String>> parts = new HashMap<>();
    int longest;

    Punctuation(String takeAway, String before, String lines, String beginnings, String literalCommaAfter) {
      this.takeAway = Set.of(takeAway.split(" "));
      this.before = Set.of(before.split(" "));
      this.lines = Set.of(lines.split(" "));
      this.beginnings = Set.of(beginnings.split(" "));
      this.literalCommaAfter = Set.of(literalCommaAfter.split(" "));
    }

    Punctuation add(String mark, boolean sure, String... names) {
      for (String name : names) {
        commands.put(name, new Command(mark, sure));
        longest = Math.max(longest, name.split(" ").length);
      }
      if (sure) named.put(mark, names[0]);
      return this;
    }

    /** "A capo di" and "à la ligne de départ" go on, so they are no new lines. */
    Punctuation part(String name, String next) {
      parts.put(name, Set.of(next.split(" ")));
      return this;
    }

    boolean goesOn(String name, String next) {
      Set<String> after = parts.get(name);
      return after != null && (after.contains(next) || after.contains(next.substring(0, next.indexOf('\'') + 1)));
    }
  }

  private static final Punctuation EN_VI = new Punctuation(
      "bỏ xóa xoá bớt delete remove the",
      "nước đồ đang giáo khảo a the long short first second third last trial",
      "xuống new next dòng đoạn", "", "")
      .add(",", true, "phẩy", "dấu phẩy", "comma")
      .add(".", true, "dấu chấm", "full stop")
      .add(".", false, "chấm", "period")
      .add("?", true, "chấm hỏi", "dấu chấm hỏi", "dấu hỏi", "dấu hỏi chấm", "hỏi chấm", "question mark")
      .add("!", true, "chấm than", "dấu chấm than", "dấu than", "exclamation mark", "exclamation point")
      .add(":", true, "hai chấm", "dấu hai chấm", "colon")
      .add(";", true, "chấm phẩy", "dấu chấm phẩy", "semicolon", "semi colon")
      .add("…", true, "ba chấm", "dấu ba chấm", "chấm chấm chấm", "dot dot dot", "ellipsis")
      .add("\n", true, "xuống dòng", "xuống hàng", "new line", "newline")
      .add("\n", false, "dòng mới", "next line")
      .add("\n\n", true, "new paragraph")
      .add("\n\n", false, "đoạn mới")
      .add("(", true, "mở ngoặc", "mở ngoặc đơn", "open parenthesis", "open paren", "open bracket")
      .add(")", true, "đóng ngoặc", "đóng ngoặc đơn", "close parenthesis", "close paren", "close bracket")
      .add("“", true, "mở ngoặc kép", "open quote", "open quotes")
      .add("”", true, "đóng ngoặc kép", "close quote", "close quotes");

  private static final Map<String, Punctuation> LOCALIZED = Map.of(
      "es", new Punctuation("borra quita elimina", "un el este ese otro al cada en la una", "nueva nuevo salto",
          "yo tú él ella nosotros usted el la los las un una que y pero entonces después no sí mañana",
          "en el la un una esa esta otra del de que no quien cuando aunque")
          .add(",", true, "coma", "signo de coma").add(".", true, "punto y seguido", "punto final").add(".", false, "punto")
          .add("?", true, "signo de interrogación", "interrogación")
          .add("!", true, "signo de exclamación", "signo de admiración")
          .add(":", true, "dos puntos").add(";", true, "punto y coma").add("…", true, "puntos suspensivos")
          .add("\n", true, "nueva línea", "salto de línea").add("\n\n", true, "nuevo párrafo", "punto y aparte")
          .add("(", true, "abre paréntesis", "abrir paréntesis").add(")", true, "cierra paréntesis", "cerrar paréntesis")
          .add("“", true, "abre comillas", "abrir comillas").add("”", true, "cierra comillas", "cerrar comillas"),
      "fr", new Punctuation("supprime retire efface", "un le ce du au en des dernier", "nouvelle nouveau retour",
          "je tu il elle nous vous ils elles le la les un une et mais donc alors ensuite pas non oui demain",
          "une la cette aucune chaque sans")
          .add(",", true, "virgule").add(".", true, "point final").add(".", false, "point")
          .add("?", true, "point d'interrogation").add("!", true, "point d'exclamation")
          .add(":", true, "deux points", "double point").add(";", true, "point virgule", "point-virgule")
          .add("…", true, "points de suspension").add("\n", true, "nouvelle ligne", "retour à la ligne", "à la ligne")
          .add("\n\n", true, "nouveau paragraphe")
          .add("(", true, "ouvrez la parenthèse", "ouvrir parenthèse").add(")", true, "fermez la parenthèse", "fermer parenthèse")
          .add("“", true, "ouvrez les guillemets", "ouvrir les guillemets").add("”", true, "fermez les guillemets", "fermer les guillemets")
          .part("à la ligne", "de du des d'"),
      "de", new Punctuation("lösche entferne streiche", "ein einen der den dem diesem anderen",
          "neue neuer nächster", "ich du er sie es wir ihr der die das ein eine und aber dann danach nein ja",
          "das dem ein einem kein keinem dieses jedem ohne")
          .add(",", true, "komma").add(".", true, "satzpunkt").add(".", false, "punkt")
          .add("?", true, "fragezeichen").add("!", true, "ausrufezeichen")
          .add(":", true, "doppelpunkt").add(";", true, "semikolon", "strichpunkt")
          .add("…", true, "auslassungspunkte", "drei punkte")
          .add("\n", true, "neue zeile", "zeilenumbruch").add("\n\n", true, "neuer absatz")
          .add("(", true, "klammer auf").add(")", true, "klammer zu")
          .add("“", true, "anführungszeichen auf", "anführungszeichen unten")
          .add("”", true, "anführungszeichen zu", "anführungszeichen oben"),
      "pt", new Punctuation("apague retire remova", "um o este esse outro ao cada no", "nova novo quebra",
          "eu tu ele ela nós vocês eles elas o a os as um uma e mas então depois não sim amanhã",
          "uma a essa esta nenhuma cada sem")
          .add(",", true, "vírgula").add(".", true, "ponto final").add(".", false, "ponto")
          .add("?", true, "ponto de interrogação").add("!", true, "ponto de exclamação")
          .add(":", true, "dois pontos").add(";", true, "ponto e vírgula").add("…", true, "reticências")
          .add("\n", true, "nova linha", "quebra de linha").add("\n\n", true, "novo parágrafo")
          .add("(", true, "abre parênteses", "abrir parênteses").add(")", true, "fecha parênteses", "fechar parênteses")
          .add("“", true, "abre aspas", "abrir aspas").add("”", true, "fecha aspas", "fechar aspas"),
      "it", new Punctuation("togli cancella elimina", "un il al dal questo quel ogni altro sul", "nuova nuovo a",
          "io tu lui lei noi voi loro il la lo gli le un una e ma allora poi non no sì domani",
          "una la questa quella nessuna ogni senza")
          .add(",", true, "virgola").add(".", true, "punto fermo").add(".", false, "punto")
          .add("?", true, "punto interrogativo", "punto di domanda").add("!", true, "punto esclamativo")
          .add(":", true, "due punti").add(";", true, "punto e virgola").add("…", true, "puntini di sospensione")
          .add("\n", true, "a capo", "nuova riga").add("\n\n", true, "nuovo paragrafo")
          .add("(", true, "apri parentesi", "aperta parentesi").add(")", true, "chiudi parentesi", "chiusa parentesi")
          .add("“", true, "apri virgolette", "aperte virgolette").add("”", true, "chiudi virgolette", "chiuse virgolette")
          .part("a capo", "di del dello della dell' dei degli delle d'"));

  private static final Set<String> NUMBERS =
      Set.of("không", "một", "hai", "ba", "bốn", "năm", "lăm", "sáu", "bảy", "tám", "chín", "mười", "mốt", "tư");
  private static final String ENDS = ".!?…\n";

  static final SpokenText EMPTY = new SpokenText(EN_VI, List.of());

  private final Punctuation punctuation;
  private final List<Token> tokens;

  private SpokenText(Punctuation punctuation, List<Token> tokens) {
    this.punctuation = punctuation;
    this.tokens = tokens;
  }

  static SpokenText forLanguage(String tag) {
    String code = tag == null ? "" : Locale.forLanguageTag(tag).getLanguage();
    Punctuation localized = LOCALIZED.get(code);
    return localized == null ? EMPTY : new SpokenText(localized, List.of());
  }

  // ---- What the recognizer says ----

  /** The words of a text as it was heard, with the commands among them. */
  private void hear(String guess, List<Heard> words, List<Spoken> spoken) {
    String text = guess.replace("_", CUT).replaceAll("\\{([^{}]*)\\}", CUT + "{" + CUT + "$1" + CUT + "}" + CUT);
    int open = text.lastIndexOf('{');
    if (open >= 0 && text.indexOf('}', open) < 0) text = text.substring(0, open); // Still being said.
    List<String> keys = new ArrayList<>();
    List<Integer> places = new ArrayList<>();
    int place = 0;
    for (String word : text.trim().split("\\s+")) {
      for (String part : word.split(CUT))
        if (!part.isEmpty()) {
          keys.add(part);
          places.add(place);
        }
      place++;
    }
    for (int i = 0; i < keys.size(); ) {
      String part = keys.get(i);
      boolean marked = part.equals("{");
      if (marked) i++;
      int end = i;
      while (marked && end < keys.size() && !keys.get(end).equals("}")) end++;
      // "dấu {phẩy}": the brace came a word late.
      boolean late = punctuation == EN_VI && marked && !words.isEmpty()
          && last(words).key().equals("dấu") && last(words).command() < 0;
      int before = words.size(), length = 0;
      Command command = null;
      if (marked) {
        length = end - i;
        command = punctuation.commands.get(phrase(keys, i, length));
        // "{chấm} than": the brace closed a word early.
        String more = end + 1 < keys.size() ? phrase(keys, i, length) + " " + key(keys.get(end + 1)) : "";
        if (command != null && punctuation.commands.containsKey(more)) {
          command = punctuation.commands.get(more);
          keys.remove(end + 1);
          places.remove(end + 1);
        }
      } else
        for (int n = Math.min(punctuation.longest, keys.size() - i); n > 0 && command == null; n--) {
          command = punctuation.commands.get(phrase(keys, i, n));
          length = n;
        }
      String next = i + length < keys.size() ? keys.get(i + length) : "";
      boolean number =
          !marked && !next.isEmpty() && (NUMBERS.contains(key(next)) || Character.isDigit(next.charAt(0)))
              && (length == 2 || (before > 0 && NUMBERS.contains(last(words).key())));
      boolean away = command != null && before > 0 && punctuation.takeAway.contains(last(words).key());
      boolean ordinary = punctuation != EN_VI && command != null && !command.sure() && !marked
          && before > 0 && punctuation.before.contains(last(words).key())
          || command != null && !marked && Character.isLetterOrDigit(last(keys.subList(i, i + length)).codePointBefore(
              keys.get(i + length - 1).length())) && punctuation.goesOn(phrase(keys, i, length), key(next));
      if (command == null || number || away || ordinary) {
        // Words, or a command that is no mark ("{xóa câu vừa rồi}").
        for (int k = 0; k < (marked || away ? length : 1); k++) {
          if (!key(keys.get(i + k)).isEmpty()) words.add(new Heard(keys.get(i + k), -1, places.get(i + k)));
        }
        i += marked ? length + 1 : away ? length : 1;
        continue;
      }
      if (late) words.set(before - 1, new Heard(last(words).text(), spoken.size(), last(words).place()));
      for (int k = 0; k < length; k++) words.add(new Heard(keys.get(i + k), spoken.size(), places.get(i + k)));
      // The model may settle an ambiguous "coma" as a comma, or keep it as part of a sentence.
      boolean literalComma = length == 1 && command.mark().equals(",") && before > 0
          && punctuation.literalCommaAfter.contains(words.get(before - 1).key());
      boolean sure = marked || (!literalComma && (command.sure() || meant(words, before, keys.get(i + length - 1), next)));
      spoken.add(new Spoken(command.mark(), sure, late ? before - 1 : before, words.size()));
      i += marked ? length + 1 : length;
    }
  }

  /** Parts the pieces of one word, which is no space: they still count as one word. */
  private static final String CUT = "\u0001";

  /** Whether a word that may be a mark is one: at the end of what is said, or where a new sentence starts. */
  private boolean meant(List<Heard> words, int place, String word, String next) {
    if (place < 2 || punctuation.before.contains(words.get(place - 1).key())) return false;
    if (next.isEmpty()) return true;
    return !word.equals(key(word)) && !Character.isLetterOrDigit(word.charAt(word.length() - 1))
        || next.equals("{") || Character.isUpperCase(next.charAt(0)) || punctuation.lines.contains(key(next));
  }

  private static <T> T last(List<T> list) {
    return list.get(list.size() - 1);
  }

  private static String phrase(List<String> parts, int from, int length) {
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < length; i++) {
      String part = parts.get(from + i), key = key(part);
      // A mark in the middle ("Chấm. Xuống dòng") parts two commands.
      if (key.isEmpty() || (i < length - 1 && !key.equals(part.toLowerCase(Locale.ROOT).replace('’', '\'')))) return "";
      if (i > 0) result.append(' ');
      result.append(key);
    }
    return result.toString();
  }

  /** A word without its marks and capitals, for comparing. */
  private static String key(String word) {
    String plain = Normalizer.normalize(word, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replace('’', '\'');
    int from = 0, to = plain.length();
    while (from < to && !Character.isLetterOrDigit(plain.charAt(from))) from++;
    while (to > from && !Character.isLetterOrDigit(plain.charAt(to - 1))) to--;
    return plain.substring(from, to);
  }

  private static String fold(String key) {
    return Normalizer.normalize(key, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace('đ', 'd');
  }

  // ---- What the model wrote ----

  /** A written word, and the marks the model put after it. */
  private static final class Written {
    final String text, key;
    String after = "";
    /** Whether the model began a sentence, a line or a list item here. */
    boolean starts;

    Written(String text) {
      this.text = text;
      key = key(text);
    }

    /** A word with its marks; null when there are only marks. */
    static Written of(String part) {
      int end = part.length();
      // 9.5, 7:30, a.m. and $5 keep what belongs to them.
      boolean own = part.matches("(\\p{L}\\.)+\\p{L}\\.");
      while (!own && end > 0 && ".,;:!?…".indexOf(part.charAt(end - 1)) >= 0) end--;
      if (end == 0 || key(part.substring(0, end)).isEmpty()) return null;
      Written word = new Written(part.substring(0, end));
      word.after = part.substring(end);
      return word;
    }

    /** Whether the next word begins something after this one. */
    boolean ends() {
      return SpokenText.ends(after) || after.indexOf(':') >= 0;
    }
  }

  private static List<Written> read(String whole) {
    List<Written> result = new ArrayList<>();
    boolean starts = true;
    for (String line : whole.split("\n", -1)) {
      boolean first = true;
      for (String part : line.trim().split("\\s+")) {
        if (part.isEmpty()) continue;
        boolean item = first && part.matches("[-•*–]|\\d+[.)]") && line.trim().length() > part.length();
        first = false;
        if (item && !part.matches("\\d.*")) continue; // A list nobody asked for.
        Written word = Written.of(part);
        if (word == null) {
          if (!result.isEmpty()) last(result).after += part;
          starts |= ends(part);
          continue;
        }
        word.starts = starts;
        starts = word.ends();
        result.add(word);
      }
      starts = true;
      if (!result.isEmpty()) last(result).after += "\n";
    }
    if (!result.isEmpty()) last(result).after = last(result).after.replaceAll("\n+$", "");
    return result;
  }

  private static boolean ends(String marks) {
    for (int i = 0; i < marks.length(); i++) if (ENDS.indexOf(marks.charAt(i)) >= 0) return true;
    return false;
  }

  // ---- Both together ----

  /**
   * The text after another pause.
   *
   * @param heard what was heard since the pause before
   * @param whole the whole text as the model writes it, with marks of its own
   * @param names tells names, which keep their capital where a sentence no longer starts
   */
  SpokenText settle(String heard, String whole, Predicate<String> names) {
    List<Heard> words = new ArrayList<>();
    List<Spoken> spoken = new ArrayList<>();
    for (Token token : tokens)
      if (token.mark()) spoken.add(new Spoken(token.text(), true, words.size(), words.size()));
      else words.add(new Heard(token.text(), -1));
    int old = words.size();
    List<Heard> fresh = new ArrayList<>();
    List<Spoken> commands = new ArrayList<>();
    hear(heard, fresh, commands);
    for (Heard word : fresh) words.add(new Heard(word.text(), word.command() < 0 ? -1 : word.command() + spoken.size()));
    for (Spoken one : commands) spoken.add(new Spoken(one.mark, one.sure, one.from + old, one.to + old));

    List<Written> written = read(whole);
    int[] at = align(words, written);
    int n = written.size();
    if (punctuation == EN_VI) misheard(words, spoken, written, at);
    boolean[] named = new boolean[n];
    List<List<String>> marks = new ArrayList<>();
    for (int i = 0; i <= n; i++) marks.add(new ArrayList<>());
    List<Spoken> open = new ArrayList<>();
    boolean[] taken = new boolean[n + 1];
    for (Spoken one : spoken) {
      boolean kept = one.to > one.from;
      for (int w = one.from; w < one.to; w++) kept &= at[w] >= 0;
      // The model wrote the words: they are part of the text, unless they can only be a command.
      if (kept && !one.sure) continue;
      for (int w = one.from; w < one.to; w++) if (at[w] >= 0) named[at[w]] = true;
      int before = one.from - 1, after = one.to;
      while (before >= 0 && words.get(before).command() >= 0 && at[before] < 0) before--;
      while (after < words.size() && words.get(after).command() >= 0 && at[after] < 0) after++;
      int left = before < 0 ? -1 : at[before], right = after >= words.size() ? n : at[after];
      boolean next = (before < 0 || left >= 0) && (after >= words.size() || right >= 0);
      // The words of a command that the model took for others: "em {dấu phẩy} cảm ơn", "em nhé cảm ơn".
      // Or it wrote down the name of a mark that is known already.
      int extra = right - left - 1;
      boolean mistaken =
          next && extra > 0 && (one.sure && extra <= one.to - one.from || one.mark.equals(mark(written, left + 1, right)));
      if (mistaken) for (int i = left + 1; i < right; i++) named[i] = true;
      if (kept) place(marks, taken, at[one.from], one.mark);
      else if (next && extra == 0 || mistaken) place(marks, taken, left + 1, one.mark);
      else open.add(one);
    }
    // Names of marks that only the model wrote down, or more of them than were heard.
    StringBuilder again = new StringBuilder();
    for (Written word : written) again.append(word.text).append(word.after.replaceAll("\\s+", "")).append(' ');
    List<Heard> spelling = new ArrayList<>();
    List<Spoken> spelled = new ArrayList<>();
    hear(again.toString(), spelling, spelled);
    for (Spoken one : spelled) {
      if (!one.sure) continue;
      // One written word may be several there, so its place tells which it is, not the count.
      int from = spelling.get(one.from).place(), to = spelling.get(one.to - 1).place() + 1, known = 0;
      for (int i = from; i < to; i++) if (named[i]) known++;
      for (int i = from; i < to; i++) named[i] = true;
      if (known == 0) place(marks, taken, from, one.mark);
      else if (known < to - from) // More of the name than was heard: "chấm", "dấu chấm than".
        for (int i = from; i < to; i++)
          if (!marks.get(i).isEmpty()) marks.get(i).set(marks.get(i).size() - 1, one.mark);
    }
    // Where words were corrected around a mark, it goes where the model has one.
    for (Spoken one : open) {
      int left = -1, right = n;
      for (int w = one.from - 1; w >= 0; w--)
        if (at[w] >= 0) {
          left = at[w];
          break;
        }
      for (int w = one.to; w < words.size(); w++)
        if (at[w] >= 0) {
          right = at[w];
          break;
        }
      boolean there = false;
      for (int i = left + 1; i <= right; i++) there |= marks.get(i).contains(one.mark);
      if (there) continue;
      int best = -1;
      for (int i = Math.max(0, left); i < n && i <= right; i++)
        if (!taken[i + 1] && !written.get(i).after.isEmpty()) {
          boolean same = written.get(i).after.contains(one.mark);
          if (best < 0 || (same && !written.get(best).after.contains(one.mark))) best = i;
        }
      if (best >= 0) place(marks, taken, best + 1, one.mark);
    }
    List<Token> result = new ArrayList<>();
    for (String mark : marks.get(0)) result.add(new Token(mark, true));
    for (int i = 0; i < n; i++) {
      Written word = written.get(i);
      if (!named[i]) result.add(new Token(cased(result, written, i, names), false));
      for (String mark : marks.get(i + 1)) if (!repeats(result, mark)) result.add(new Token(mark, true));
      if (marks.get(i + 1).isEmpty() && word.after.contains("?") && !named[i]) result.add(new Token("?", true));
    }
    return new SpokenText(punctuation, List.copyOf(result));
  }

  /**
   * Finds names of marks that were taken for other words: "Lan ơi phải mai" for "Lan ơi phẩy mai". The
   * model did not write such a word, but the mark in its place.
   */
  private static void misheard(List<Heard> words, List<Spoken> spoken, List<Written> written, int[] at) {
    for (int w = 0; w < words.size(); w++) {
      String key = fold(words.get(w).key());
      String mark = key.matches("ph[aeo]*[iy]|fay|com+[aeo]\\w{0,2}") ? "," : key.matches("(ch|tr)am|periods?") ? "." : "";
      if (mark.isEmpty() || at[w] >= 0 || words.get(w).command() >= 0) continue;
      int before = w - 1, after = w + 1;
      while (before >= 0 && words.get(before).command() >= 0 && at[before] < 0) before--;
      while (after < words.size() && words.get(after).command() >= 0 && at[after] < 0) after++;
      if (before < 0 || at[before] < 0 || !written.get(at[before]).after.contains(mark)) continue;
      if ((after < words.size() ? at[after] : written.size()) != at[before] + 1) continue;
      words.set(w, new Heard(words.get(w).text(), spoken.size()));
      spoken.add(new Spoken(mark, true, w, w + 1));
    }
    spoken.sort(Comparator.comparingInt(Spoken::from));
  }

  /** The mark that these written words name, or null. */
  private String mark(List<Written> written, int from, int to) {
    StringBuilder name = new StringBuilder();
    for (int i = from; i < to; i++) name.append(i > from ? " " : "").append(written.get(i).key);
    Command command = punctuation.commands.get(name.toString());
    return command == null ? null : command.mark();
  }

  private static void place(List<List<String>> marks, boolean[] taken, int gap, String mark) {
    marks.get(gap).add(mark);
    taken[gap] = true;
  }

  private static boolean repeats(List<Token> tokens, String mark) {
    return !tokens.isEmpty() && last(tokens).mark() && last(tokens).text().equals(mark);
  }

  /** For each heard word, the written word it became, or -1: the most alike in the same order. */
  private static int[] align(List<Heard> heard, List<Written> written) {
    int n = heard.size(), m = written.size();
    String[] a = new String[n], b = new String[m];
    for (int i = 0; i < n; i++) a[i] = fold(heard.get(i).key());
    for (int j = 0; j < m; j++) b[j] = fold(written.get(j).key);
    int[][] best = new int[n + 1][m + 1];
    for (int i = n - 1; i >= 0; i--)
      for (int j = m - 1; j >= 0; j--)
        best[i][j] =
            Math.max(
                Math.max(best[i + 1][j], best[i][j + 1]),
                best[i + 1][j + 1] + alike(heard.get(i), written.get(j), a[i], b[j]));
    int[] at = new int[n];
    Arrays.fill(at, -1);
    for (int i = 0, j = 0; i < n && j < m; ) {
      int same = alike(heard.get(i), written.get(j), a[i], b[j]);
      if (same > 0 && best[i][j] == best[i + 1][j + 1] + same) at[i++] = j++;
      else if (best[i][j] == best[i + 1][j]) i++;
      else j++;
    }
    return at;
  }

  private static int alike(Heard heard, Written written, String a, String b) {
    if (heard.key().equals(written.key)) return 3;
    return heard.command() < 0 && a.equals(b) ? 2 : 0;
  }

  /** A word with the capital it needs now that some sentences have grown together. */
  private String cased(List<Token> before, List<Written> written, int i, Predicate<String> names) {
    Written word = written.get(i);
    int first = word.text.codePointAt(0), rest = Character.charCount(first);
    if (before.isEmpty()) return word.text;
    if (last(before).mark() && ends(last(before).text()))
      return Character.toString(Character.toTitleCase(first)) + word.text.substring(rest);
    if (!Character.isUpperCase(first)) return word.text;
    // A capital inside a sentence is a name, but for the words that one begins with after a pause.
    boolean plain = i + 1 == written.size() || !Character.isUpperCase(written.get(i + 1).text.charAt(0));
    if (punctuation == EN_VI) {
      if (!word.starts && !(plain && BEGINNINGS.contains(word.key))) return word.text;
      if (word.starts && name(written, i, names)) return word.text;
    } else if (!word.starts || !punctuation.beginnings.contains(word.key)) return word.text;
    return Character.toString(Character.toLowerCase(first)) + word.text.substring(rest);
  }

  /** Vietnamese names that hardly begin a clause as an ordinary word. */
  private static final Set<String> NAMES =
      Set.of(
          "linh", "hùng", "tuấn", "dũng", "huy", "khánh", "ngọc", "vy", "nhi", "ngân", "hân", "duy", "khang", "phúc",
          "minh", "nam", "lan", "hoàng", "tùng", "việt", "quang", "hiếu", "hiền", "huyền", "giang", "loan", "nga",
          "oanh", "quỳnh", "thủy", "thuỷ", "trâm", "tú", "uyên", "yến", "vân", "nhung", "diệp", "dương", "trí", "kiên",
          "cường", "hải", "thịnh", "lâm", "trang", "đức", "nguyễn", "phạm", "hà", "khôi", "bách", "châu", "thư");
  /** Words that begin many clauses and are no names. */
  private static final Set<String> BEGINNINGS =
      Set.of(
          "được", "là", "thì", "mà", "và", "nhưng", "nên", "vì", "nếu", "để", "cho", "với", "có", "không", "tôi", "tao",
          "mày", "mình", "nó", "này", "đó", "đây", "nhớ", "rồi", "vậy", "thế", "sao", "còn", "cũng", "đã", "đang",
          "sẽ", "phải", "hay", "hoặc", "khi", "lúc", "hôm", "tối", "sáng", "chiều", "đi", "em", "anh", "chị", "con",
          "the", "a", "and", "but", "so", "is", "are", "we", "you", "he", "she", "it", "they", "my", "your", "to",
          "in", "on", "at", "for", "if", "that", "this", "what", "when", "then", "or", "not");
  /** Whom one calls without a name. */
  private static final Set<String> CALLED =
      Set.of(
          "anh", "em", "chị", "mẹ", "bố", "ba", "má", "cô", "chú", "bác", "cậu", "ông", "bà", "con", "cháu", "mày",
          "bạn", "thầy", "dì", "vợ", "chồng", "cưng", "bé", "trời", "giời", "sếp", "ê", "này", "alo");

  /** Whether a word is a name wherever it stands. */
  static boolean name(String word, Predicate<String> names) {
    return NAMES.contains(key(word)) || names.test(word);
  }

  private static boolean name(List<Written> written, int i, Predicate<String> names) {
    Written word = written.get(i);
    String text = word.text;
    if (text.equals("I") || text.startsWith("I'") || text.startsWith("I’")) return true;
    for (int k = 1; k < text.length(); k++) if (Character.isUpperCase(text.charAt(k))) return true;
    if (name(text, names)) return true;
    Written next = i + 1 < written.size() ? written.get(i + 1) : null;
    if (next != null && word.after.isEmpty()) {
      // Hà Nội; Trang ơi, but not Em ơi.
      if (Character.isUpperCase(next.text.charAt(0)) && !next.starts && !next.text.equals("I") && !next.text.startsWith("I'"))
        return true;
      if (next.key.equals("ơi") && !CALLED.contains(word.key)) return true;
    }
    for (int k = 0; k < written.size(); k++)
      if (k != i && !written.get(k).starts && written.get(k).text.equals(text)) return true;
    return false;
  }

  // ---- Several guesses ----

  /**
   * A guess with the marks of the ones before it. The recognizer tells a spoken mark only as long as it
   * is the last one: "Mẹ ơi {phẩy}" becomes "Mẹ ơi, con về trễ nha {chấm}".
   */
  static String merge(String before, String guess) {
    return EMPTY.mergeGuesses(before, guess);
  }

  String mergeGuesses(String before, String guess) {
    List<Heard> heard = new ArrayList<>();
    List<Spoken> spoken = new ArrayList<>();
    hear(before, heard, spoken);
    if (spoken.isEmpty()) return guess;
    List<String> parts = new ArrayList<>();
    for (Matcher part = PART.matcher(guess); part.find(); ) parts.add(part.group());
    List<Written> words = new ArrayList<>();
    for (String part : parts) if (!part.startsWith("{")) words.add(new Written(part));
    int[] at = align(heard, words);
    String[] marks = new String[words.size()];
    for (Spoken one : spoken) {
      int word = one.from - 1;
      // It is still there as words, or nothing tells where it belongs.
      if (!one.sure || word < 0 || at[word] < 0 || (one.to > one.from && at[one.from] >= 0)) continue;
      marks[at[word]] = (marks[at[word]] == null ? "" : marks[at[word]]) + " {" + punctuation.named.get(one.mark) + "}";
    }
    StringBuilder merged = new StringBuilder();
    for (int i = 0, word = 0; i < parts.size(); i++) {
      merged.append(i > 0 ? " " : "").append(parts.get(i));
      if (parts.get(i).startsWith("{")) continue;
      boolean told = i + 1 < parts.size() && parts.get(i + 1).startsWith("{");
      if (marks[word] != null && !told) merged.append(marks[word]);
      word++;
    }
    return merged.toString();
  }

  private static final Pattern PART = Pattern.compile("\\{[^}]*\\}?|[^\\s{]+");

  // ---- Text to show ----

  /**
   * This text and what is heard since the last pause.
   *
   * @param done whether this is all there is to know about these words. A word that may be a mark
   *     ("chấm") is one then at the end, and a word everywhere else.
   */
  SpokenText with(String heard, boolean done, Predicate<String> names) {
    List<Heard> words = new ArrayList<>();
    List<Spoken> spoken = new ArrayList<>();
    hear(heard, words, spoken);
    List<Written> written = new ArrayList<>();
    List<Spoken> order = new ArrayList<>(); // For each step the mark, or null for the next word.
    boolean starts = true;
    for (int w = 0; w < words.size(); w++) {
      Spoken one = words.get(w).command() < 0 ? null : spoken.get(words.get(w).command());
      boolean mark = one != null && (one.sure || (punctuation == EN_VI && done && one.to == words.size() && one.from > 1));
      Written word = Written.of(words.get(w).text());
      if (mark) {
        if (w == one.from) order.add(one);
      } else if (word != null) {
        word.starts = starts;
        written.add(word);
        order.add(null);
      }
      starts = word != null && word.ends();
    }
    List<Token> result = new ArrayList<>(tokens);
    int next = 0;
    for (Spoken one : order) {
      if (one != null) {
        if (!repeats(result, one.mark)) result.add(new Token(one.mark, true));
        continue;
      }
      Written word = written.get(next);
      result.add(new Token(cased(result, written, next++, names), false));
      if (word.after.contains("?")) result.add(new Token("?", true));
    }
    return new SpokenText(punctuation, List.copyOf(result));
  }

  String text() {
    StringBuilder out = new StringBuilder();
    boolean glue = true;
    for (Token token : tokens) {
      String text = token.text();
      boolean opens = token.mark() && (text.equals("(") || text.equals("“")), breaks = text.startsWith("\n");
      if (!glue && !(token.mark() && !opens)) out.append(' ');
      out.append(text);
      glue = opens || breaks;
    }
    return out.toString();
  }

  boolean isEmpty() {
    return tokens.isEmpty();
  }
}
