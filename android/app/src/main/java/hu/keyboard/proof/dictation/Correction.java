// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Corrections that someone speaks. The plainest kind, "I am Gemini. Jimmy, not Gemini.", is carried
 * out here at once. A text model does the others, but it also takes "It's a cat, not a dog" for one,
 * so it is only asked where the words before bear a correction out, and its answer only counts if it
 * is made of what was said.
 */
final class Correction {
  private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
  /** A word, also 9.5 and 7:30, and up to four of them. */
  private static final String WORD = "[^\\s.,;:!?]+(?:[.,:]\\d+)*";
  private static final String FEW = WORD + "(?: " + WORD + "){0,3}?", MANY = WORD + "(?: " + WORD + "){0,3}";
  private static final String BEGIN = "(?:^|(?<=[.,!?] )|(?<=\n))", END = "(?:[.!?]+(?=\\s|$)|[,;]?$)";
  private static final String NOT = "(?:chứ )?(?:không phải|not)(?: là)?";

  /** "Jimmy, not Gemini." and "Not Gemini, Jimmy." */
  private static final Pattern RIGHT_WRONG =
          Pattern.compile(BEGIN + "(" + FEW + ")[.,;]? " + NOT + " (" + MANY + ")" + END, FLAGS),
      WRONG_RIGHT =
          Pattern.compile(
              BEGIN + NOT + " (" + FEW + ")(?:[.,;]?(?: mà)? là|[.,;]? mà|[.,;]? but|[.,;]) (" + MANY + ")" + END, FLAGS);

  /** What is wrong, if it was said before: "not Gemini", "đổi Lan thành Linh", "replace five with six". */
  private static final Pattern WRONG =
      Pattern.compile(
          "(?<![\\p{L}\\p{M}])(?:(?:không phải|not)(?: là| at| in| on| the| a| lúc| ở)*"
              + "|(?:sửa|đổi|thay|chỉnh)(?: lại)?(?: chữ| từ)?|(?:change|replace|correct)(?: the)?(?: word)?) (" + WORD + ")",
          FLAGS);
  /** Said by someone who corrects themself. */
  private static final Pattern REPAIR =
      Pattern.compile(
          "(?<![\\p{L}\\p{M}])(?:(?:à|ủa|ấy|ý|nói) (?:nhầm|lộn)|(?:nhầm|lộn)(?=[,.] | \\d)|à không|à quên|khoan(?: đã)?(?=[,.] )"
              + "|ý (?:là|(?:tao|tôi|tớ|mình|em|anh|chị|t|m) là)|(?:nói|viết|ghi|sửa) lại (?:là|thành)|nói lại(?=[,.] )"
              + "|mới đúng(?=[.!,]|$)|i mean|i meant|or rather|no,? wait|wait(?=[,.] )|sorry(?=[,.] )|oops|correction(?=[,.:] )"
              + "|(?<=[.,!?] )(?:no,|actually|make (?:it|that)))(?![\\p{L}\\p{M}])",
          FLAGS);
  /** About the text itself. */
  private static final Pattern DELETE =
      Pattern.compile(
          "(?<![\\p{L}\\p{M}])(?:(?:xóa|xoá|bỏ|hủy|huỷ)(?: đi| hết| cả| cái| mấy| hai| ba| \\d+)*(?: câu| chữ| từ| đoạn| dòng"
              + "| vừa rồi| vừa nói|(?<= hết)(?: đi)?[.!]?$)|scratch (?:that|it)|(?:delete|remove|undo|cancel)"
              + " (?:that|it|this|everything|all|last|the (?:last|word|sentence|line|previous)))(?![\\p{L}\\p{M}])",
          FLAGS);
  /** "Jimmy chứ.", "8 giờ chứ.": only of names and numbers, as people often end a sentence with it. */
  private static final Pattern SURELY = Pattern.compile("(?<=[.,!?] )(" + FEW + ") chứ" + END, FLAGS);

  /** Whoever says these after "not" hardly corrects a word. */
  private static final Set<String> NO_SLIP =
      Set.of(
          "tao", "tôi", "tớ", "mình", "em", "anh", "chị", "mày", "nó", "bạn", "cậu", "ai", "gì", "vậy", "thế", "đâu", "đó",
          "đây", "này", "kia", "đi", "làm", "học", "có", "được", "lo", "như", "vì", "do", "để", "me", "you", "him", "her",
          "it", "us", "them", "this", "that", "to", "my", "your", "sure", "so", "only", "going", "be", "have");
  /** No correction shortens a text by more words than this, unless it is a command. */
  private static final int SHORTER = 15;
  /** Of a long text only the end is looked at: corrections are about what was just said. */
  private static final int LOOKED_AT = 700;

  static final String INSTRUCTION =
      """
      You check text that someone dictated on a phone keyboard, in Vietnamese, English or both mixed. \
      The input is JSON: "heard" lists what the speech recognizer heard, one entry per pause; "text" is \
      what stands in the text field now.

      Speakers correct themselves, and the correcting words were written down too. Find those, change the \
      earlier words they are about, and remove the correcting words:
      - "I am Gemini. Jimmy, not Gemini." -> "I am Jimmy."
      - "Mua hai ly trà sữa. Ba ly chứ không phải hai." -> "Mua ba ly trà sữa."
      - "Gửi cho Lan nhé. Không phải Lan mà là Linh." -> "Gửi cho Linh nhé."
      - "Tên tao là Gemini. Jimmy chứ." -> "Tên tao là Jimmy."
      - "Gặp lúc ba giờ. À nhầm, bốn giờ." -> "Gặp lúc bốn giờ."
      - "Tao ở nhà. Sửa nhà thành trường." -> "Tao ở trường."
      Commands about the text itself are carried out and removed too: "xóa câu vừa rồi", "bỏ chữ mai \
      đi", "scratch that".

      Everything else stays exactly as it is, letter by letter, with its punctuation, capitals and line \
      breaks:
      - What the speaker tells the reader is text, also when it asks for something or contrasts two \
      things: "Xóa cái file cũ đi nhé", "Đổi lịch sang thứ ba giúp mình nhé", "Nó là bạn tao chứ không \
      phải người yêu đâu".
      - Never answer, translate, explain, complete, shorten or improve the text. When in doubt, return it \
      unchanged.""";

  private Correction() {}

  static boolean supported(String tag) {
    if (tag == null) return false;
    String code = Locale.forLanguageTag(tag).getLanguage();
    return code.equals("en") || code.equals("vi");
  }

  // ---- Without a model ----

  /**
   * The text after its plain corrections: a name or a number that was said before is not that one
   * but this one.
   *
   * @param names tells names, which keep their capital
   */
  static String plain(String text, Predicate<String> names) {
    for (int i = 0; i < 5; i++) {
      String next = plain(text, RIGHT_WRONG, 1, 2, names);
      if (next == null) next = plain(text, WRONG_RIGHT, 2, 1, names);
      if (next == null) break;
      text = next;
    }
    return text;
  }

  private static String plain(String text, Pattern pattern, int rightGroup, int wrongGroup, Predicate<String> names) {
    for (Matcher match = pattern.matcher(text); match.find(); ) {
      String right = match.group(rightGroup), wrong = match.group(wrongGroup);
      int cut = match.start();
      // "I am Gemini Jimmy, not Gemini": there was no pause before the right word.
      Matcher inside = said(right, wrong);
      if (rightGroup == 1 && inside.find() && inside.end() < right.length()) {
        cut += inside.end();
        right = right.substring(inside.end() + 1);
      }
      int from = -1, to = -1;
      for (Matcher earlier = said(text.substring(0, cut), wrong); earlier.find(); to = earlier.end())
        from = earlier.start();
      if (from < 0 || right.equalsIgnoreCase(wrong)) continue;
      String before = text.substring(0, from), after = text.substring(to, cut);
      right = fit(right, before, after);
      Kind kind = kind(right, names);
      if (kind == Kind.OTHER || kind != kind(text.substring(from, to), names)) continue;
      after = after.replaceAll("[\\s,;.]+$", "");
      boolean ends = after.endsWith("?") || after.endsWith("!");
      return (before + right + after + (ends ? "" : ".") + text.substring(match.end())).strip();
    }
    return null;
  }

  private enum Kind { NUMBER, NAME, OTHER }

  /** A number and what is counted, or a name. Anything else is left to a model. */
  private static Kind kind(String phrase, Predicate<String> names) {
    String[] words = phrase.strip().split("\\s+");
    if (words[0].isEmpty()) return Kind.OTHER;
    if (Character.isDigit(words[0].charAt(0))) return words.length <= 2 ? Kind.NUMBER : Kind.OTHER;
    for (String word : words) if (!Character.isUpperCase(word.charAt(0))) return Kind.OTHER;
    return words.length > 1 || SpokenText.name(words[0], names) ? Kind.NAME : Kind.OTHER;
  }

  private static Matcher said(String text, String words) {
    return Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}])" + Pattern.quote(words) + "(?![\\p{L}\\p{M}\\p{N}])", FLAGS)
        .matcher(text);
  }

  /** Leaves out what stands there already: "3 ly" for the 2 in "Mua 2 ly trà". */
  private static String fit(String right, String before, String after) {
    List<String> words = new ArrayList<>(List.of(right.split(" ")));
    List<String> left = words(before), next = words(after);
    for (int n = Math.min(words.size() - 1, left.size()); n > 0; n--)
      if (words(String.join(" ", words.subList(0, n))).equals(left.subList(left.size() - n, left.size()))) {
        words = words.subList(n, words.size());
        break;
      }
    for (int n = Math.min(words.size() - 1, next.size()); n > 0; n--)
      if (words(String.join(" ", words.subList(words.size() - n, words.size()))).equals(next.subList(0, n))) {
        words = words.subList(0, words.size() - n);
        break;
      }
    return String.join(" ", words);
  }

  // ---- With a model ----

  /**
   * Whether the text may hold a correction that was not looked at yet.
   *
   * @param seen the text at the last look
   */
  static boolean due(String text, String seen, Predicate<String> names) {
    int from = 0;
    while (from < Math.min(text.length(), seen.length()) && text.charAt(from) == seen.charAt(from)) from++;
    for (Matcher cue = REPAIR.matcher(text); cue.find(); ) {
      // What is right may still be to come: "I am Gemini. I mean,".
      boolean whole = cue.start() > 0 && (goesOn(text, cue.end()) || cue.group().equalsIgnoreCase("mới đúng"));
      if (whole && cue.end() > from) return true;
    }
    for (Matcher cue = DELETE.matcher(text); cue.find(); ) if (cue.end() > from) return true;
    for (Matcher cue = SURELY.matcher(text); cue.find(); ) {
      boolean number = cue.group(1).matches(".*\\d.*");
      if (cue.end() > from && (number || kind(cue.group(1), names) == Kind.NAME)) return true;
    }
    for (Matcher cue = WRONG.matcher(text); cue.find(); ) {
      String wrong = cue.group(1).toLowerCase(Locale.ROOT);
      if (cue.end() <= from || NO_SLIP.contains(wrong)) continue;
      String lead = text.substring(0, cue.start()).stripTrailing();
      List<String> before = words(lead);
      // In the same sentence the last word is the right one: "my friend, not girlfriend".
      boolean apart = lead.endsWith(".") || lead.endsWith("!") || lead.endsWith("?");
      if (apart && !goesOn(text, cue.end())) continue;
      if (!apart && !before.isEmpty()) before.remove(before.size() - 1);
      for (String word : before) if (alike(word, wrong)) return true;
    }
    return false;
  }

  private static boolean goesOn(String text, int from) {
    for (int i = from; i < text.length(); i++) if (Character.isLetterOrDigit(text.charAt(i))) return true;
    return false;
  }

  /** The recognizer may write a name it does not know in two ways. */
  private static boolean alike(String a, String b) {
    if (a.equals(b)) return true;
    if (Math.min(a.length(), b.length()) < 4) return false;
    int[] row = new int[b.length() + 1];
    for (int j = 0; j <= b.length(); j++) row[j] = j;
    for (int i = 1; i <= a.length(); i++)
      for (int j = 1, corner = row[0]++, above; j <= b.length(); j++, corner = above) {
        above = row[j];
        row[j] = Math.min(Math.min(row[j], row[j - 1]) + 1, corner + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
      }
    return row[b.length()] * 2 <= Math.max(a.length(), b.length());
  }

  /** Where the part to look at begins: with a sentence, not too far back. */
  static int start(String text) {
    if (text.length() <= LOOKED_AT) return 0;
    for (int i = text.length() - LOOKED_AT; i < text.length() - LOOKED_AT / 2; i++)
      if (".!?\n".indexOf(text.charAt(i - 1)) >= 0) return i;
    return text.length() - LOOKED_AT;
  }

  /**
   * Whether an answer can be the corrected text. It only moves, replaces and removes what was said,
   * so a word that nobody said is made up; and only a command takes away the end.
   */
  static boolean plausible(String text, List<String> heard, String answer) {
    boolean deletes = DELETE.matcher(text).find() || DELETE.matcher(String.join(" ", heard)).find();
    if (answer.isBlank()) return deletes;
    List<String> said = words(text), left = words(answer);
    int shorter = said.size() - left.size();
    if (!deletes && (shorter > SHORTER || (shorter > 0 && left.equals(said.subList(0, left.size()))))) return false;
    said.addAll(words(String.join(" ", heard)));
    return said.containsAll(left);
  }

  private static List<String> words(String text) {
    List<String> words = new ArrayList<>();
    String plain = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    for (String word : plain.split("[^\\p{L}\\p{M}\\p{N}]+")) if (!word.isEmpty()) words.add(word);
    return words;
  }
}
