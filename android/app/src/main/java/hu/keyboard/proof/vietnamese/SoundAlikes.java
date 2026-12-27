// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

/**
 * Vietnamese syllables that sound the same somewhere in the country, so that people write one for
 * the other: hỏi and ngã, "dành" and "giành", "xử" and "sử", "biếc" and "biết".
 */
public final class SoundAlikes {
  /** Takes a syllable, without its tone and with it, and how rare the mistake is as a negative log. */
  public interface Found {
    void syllable(String base, int tone, float cost);
  }

  private static final float TONE = 2, INITIAL = 3.5f, FINAL = 4.5f, VOWEL = 4.5f, SPELLING = 2;
  /** The tones hỏi and ngã. */
  private static final int HOI = 3, NGA = 4;

  private static final String[][] INITIALS = {
    {"d", "gi"}, {"di", "gi"}, {"d", "r"}, {"gi", "r"}, {"d", "v"}, {"gi", "v"},
    {"s", "x"}, {"ch", "tr"}, {"l", "n"}
  };
  /** Letters that are written differently before e, ê and i. */
  private static final String[][] SPELLINGS = {{"ng", "ngh"}, {"g", "gh"}, {"c", "k"}, {"k", "q"}, {"c", "q"}};
  private static final String[][] FINALS = {{"n", "ng"}, {"c", "t"}, {"n", "nh"}};
  private static final String[][] VOWELS = {
    {"iu", "iêu"}, {"ưu", "ươu"}, {"im", "iêm"}, {"ip", "iêp"}, {"ui", "uôi"},
    {"ay", "ây"}, {"ao", "au"}, {"au", "âu"}, {"ai", "ay"}
  };

  private SoundAlikes() {}

  /** @param real whether the syllable is spelled the way Vietnamese is; "nghành" is not */
  public static void of(String base, int tone, boolean real, Found found) {
    if (tone == HOI || tone == NGA) found.syllable(base, HOI + NGA - tone, TONE);
    starts(base, tone, INITIALS, INITIAL, found);
    if (!real) starts(base, tone, SPELLINGS, SPELLING, found);
    ends(base, tone, FINALS, FINAL, found);
    ends(base, tone, VOWELS, VOWEL, found);
  }

  private static void starts(String base, int tone, String[][] pairs, float cost, Found found) {
    for (String[] pair : pairs)
      for (int i = 0; i < 2; i++)
        if (base.startsWith(pair[i]) && vowel(base, pair[i].length()))
          found.syllable(pair[1 - i] + base.substring(pair[i].length()), tone, cost);
  }

  private static void ends(String base, int tone, String[][] pairs, float cost, Found found) {
    for (String[] pair : pairs)
      for (int i = 0; i < 2; i++) {
        int at = base.length() - pair[i].length();
        if (at > 0 && base.endsWith(pair[i])) found.syllable(base.substring(0, at) + pair[1 - i], tone, cost);
      }
  }

  private static boolean vowel(String base, int at) {
    return at >= base.length() || "aeiouy".indexOf(VietnameseModel.fold(base.substring(at, at + 1))) >= 0;
  }
}
