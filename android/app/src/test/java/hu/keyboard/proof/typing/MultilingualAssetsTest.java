// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.swipe.SwipeTestHelper;
import hu.keyboard.proof.swipe.SwipeWords;

/** Exercises the real generated assets for es, fr, de, pt, and it end to end. */
public final class MultilingualAssetsTest {
  private record LangModel(
      String code, LanguageProfile profile, Phrases phrases, EnglishWords words, LetterModel letters, EnglishFixer fixer) {}

  private static LangModel load(String code) throws IOException {
    LanguageProfile profile = LanguageProfile.of(code);
    Phrases phrases = Phrases.load(TypingData.open("phrases/" + code + ".bin"));
    EnglishWords words = new EnglishWords(TypingData.open("letters/" + code + "_words.tsv"), phrases, profile);
    LetterModel letters = TypingData.letters(code);
    EnglishFixer fixer = new EnglishFixer(words, phrases, letters, Mistakes.EMPTY, profile);
    return new LangModel(code, profile, phrases, words, letters, fixer);
  }

  private static KeyTargets spanishTargets() {
    float step = TypingData.STEP, row = TypingData.ROW;
    String[] rows = {"qwertyuiop", "asdfghjklñ", "zxcvbnm"};
    float[] left = {67.95f, 67.95f, 241.8f};
    char[] letters = new char[27];
    float[] x = new float[27], y = new float[27];
    int n = 0;
    for (int r = 0; r < rows.length; r++) {
      for (int i = 0; i < rows[r].length(); i++) {
        letters[n] = rows[r].charAt(i);
        x[n] = left[r] + i * step;
        y[n++] = 144 + r * row;
      }
    }
    return new KeyTargets(letters, x, y, step, row, 300, 879, TapHabit.Shift.NONE);
  }

  private static int[][] coords(KeyTargets targets, String word) {
    int[] x = new int[word.length()], y = new int[word.length()];
    for (int i = 0; i < word.length(); i++) {
      char c = word.charAt(i);
      if (KeyTree.slot(c) >= 0) {
        float[] m = targets.middle(c);
        x[i] = Math.round(m[0]);
        y[i] = Math.round(m[1]);
      } else {
        x[i] = CompositionSession.NO_TAP;
        y[i] = CompositionSession.NO_TAP;
      }
    }
    return new int[][] {x, y};
  }

  private static float[] between(KeyTargets targets, char from, char to, float part) {
    float[] a = targets.middle(from), b = targets.middle(to);
    return new float[] {a[0] + (b[0] - a[0]) * part, a[1] + (b[1] - a[1]) * part};
  }

  private static Taps taps(KeyTargets targets, String typed) {
    StringBuilder keys = new StringBuilder();
    int[] xs = new int[2 * typed.length()], ys = new int[2 * typed.length()]; // ß has two keys.
    for (int i = 0; i < typed.length(); i++) {
      char c = typed.charAt(i);
      if (c == '\'' || c == '\u2019') continue;
      String k = LetterModel.keys(String.valueOf(c));
      if (!KeyTree.isKeySequence(k)) continue;
      for (int j = 0; j < k.length(); j++) {
        float[] m = targets.middle(k.charAt(j));
        xs[keys.length()] = Math.round(m[0]);
        ys[keys.length()] = Math.round(m[1]);
        keys.append(k.charAt(j));
      }
    }
    return targets.read(keys.toString(), xs, ys);
  }

  private static String fix(LangModel m, KeyTargets targets, String typed, String before) {
    return m.fixer().fix(typed, taps(targets, typed), before, List.of()).word;
  }

  private static CompositionSession.Back lookBack(
      LangModel m, KeyTargets targets, String written, String before, String next) {
    String keys = LetterModel.keys(written.replace("'", ""));
    String nextKeys = LetterModel.keys(next.replace("'", ""));
    int[][] wXy = coords(targets, keys);
    int[][] nXy = coords(targets, nextKeys);
    return m.fixer().again.look(
        new CompositionSession.Finished(written, written, keys, wXy[0], wXy[1], before, 600, 630, List.of()),
        next,
        targets.read(nextKeys, nXy[0], nXy[1]),
        targets);
  }

  private static void assertProfanityBlocked(LangModel m, String swear) {
    int entry = m.words().find(swear, false);
    assertTrue(m.code() + " missing rude entry: " + swear, entry >= 0);
    assertTrue(m.code() + " should mark rude: " + swear, m.words().rude(entry));
    assertFalse(m.code() + " profanity must never be target: " + swear, m.words().target(entry));
  }

  private static void assertAllElisionsReady(LangModel m) {
    for (String pref : m.profile().elisions()) {
      int entry = m.words().find(pref, true);
      assertTrue(m.code() + " missing elision prefix: " + pref, entry >= 0);
      assertFalse(m.code() + " elision prefix must not be target: " + pref, m.words().target(entry));
      assertTrue(
          m.code() + " elision prefix lacks phrase ID: " + pref,
          m.words().words.word(entry) >= EnglishWords.FIRST);
    }
  }

  private static void assertNoBoilerplateSentenceStart(LangModel m) {
    List<String> starts = m.fixer().next("", 5);
    assertFalse(m.code() + " sentence-start predictions must not be empty", starts.isEmpty());
    for (String word : starts) {
      String low = word.toLowerCase(Locale.ROOT);
      assertFalse(
          m.code() + " sentence-start must not contain Tatoeba boilerplate " + word + ": " + starts,
          low.equals("tom") || low.equals("mary") || low.equals("john") || low.equals("boston"));
    }
  }

  private static void assertElisionTransitionsHealthy(
      LangModel m, String[] expectedAfterL, String[] expectedAfterD) {
    int lPrimeId = m.words().words.word(m.words().find("l'", true));
    int dPrimeId = m.words().words.word(m.words().find("d'", true));
    float lPrimeCost = m.phrases().after(Phrases.BREAK, Phrases.BREAK).cost(lPrimeId, Float.POSITIVE_INFINITY);
    float dPrimeCost = m.phrases().after(Phrases.BREAK, Phrases.BREAK).cost(dPrimeId, Float.POSITIVE_INFINITY);
    assertTrue(m.code() + " P(l'|BREAK) too high (p_vec scaling?): " + lPrimeCost, lPrimeCost < 4.5f);
    assertTrue(
        m.code() + " P(d'|BREAK) missing or too high (p_vec scaling?): " + dPrimeCost,
        Float.isFinite(dPrimeCost) && dPrimeCost < 7.9f);
    List<String> afterL = m.fixer().next("l'", 5);
    assertTrue(
        m.code() + " next after l' missing expected stem: " + afterL,
        java.util.Arrays.stream(expectedAfterL).anyMatch(afterL::contains));
    List<String> afterD = m.fixer().next("d'", 5);
    assertTrue(
        m.code() + " next after d' missing expected stem: " + afterD,
        java.util.Arrays.stream(expectedAfterD).anyMatch(afterD::contains));
  }

  /** The source marks all of these as possibly offensive, and such words are never put in place of a typo. */
  @Test
  public void everydayWordsWithASecondMeaningAreCorrectedLikeOthers() throws Exception {
    KeyTargets qwerty = TypingData.TARGETS;
    String[][] typos = {
      {"de", "wir ", "kommem", "kommen"}, {"de", "ich bin ", "gekommwn", "gekommen"}, {"de", "ein ", "schritt", "Schritt"},
      {"es", "el ", "perrp", "perro"}, {"es", "una ", "seroe", "serie"}, {"es", "", "estupido", "estúpido"},
      {"pt", "as ", "criancas", "crianças"}, {"pt", "o ", "botao", "botão"}, {"pt", "os ", "labios", "lábios"},
      {"it", "le ", "ragazzw", "ragazze"}, {"it", "", "cinesw", "cinese"},
      {"fr", "une ", "relatiom", "relation"}, {"fr", "les ", "series", "séries"}, {"fr", "les ", "levres", "lèvres"},
    };
    Map<String, LangModel> models = new HashMap<>();
    for (String[] typo : typos) {
      LangModel m = models.get(typo[0]);
      if (m == null) models.put(typo[0], m = load(typo[0]));
      assertEquals(typo[0] + ": " + typo[2], typo[3], fix(m, qwerty, typo[2], typo[1]));
    }
  }

  /** Rare forms are only known to exist: they stay as typed and are never put in place of another word. */
  @Test
  public void rareWordsStayAsTyped() throws Exception {
    String[][] rare = {
      {"de", "sie ", "trommelten"}, {"de", "", "Isabela"}, {"fr", "ils ", "rangeaient"}, {"fr", "", "apprenions"},
      {"it", "non voglio ", "credervi"}, {"it", "devi ", "riposarti"}, {"it", "il cane ", "abbaiava"},
    };
    Map<String, LangModel> models = new HashMap<>();
    for (String[] word : rare) {
      LangModel m = models.get(word[0]);
      if (m == null) models.put(word[0], m = load(word[0]));
      assertNull(word[0] + ": " + word[2], fix(m, TypingData.TARGETS, word[2], word[1]));
    }
    int entry = models.get("fr").words().find("rangeaient", false);
    assertFalse(models.get("fr").words().usual(entry));
    assertFalse(models.get("fr").words().target(entry));
    // "Toms" is in half of the German example sentences, but nowhere else.
    assertNull(fix(models.get("de"), TypingData.TARGETS, "Tom", "ich sah "));
    assertEquals("weiß", fix(models.get("de"), TypingData.TARGETS, "weiss", "ich "));
  }

  /** Two words that many write as one on the web are still two. */
  @Test
  public void wordsRunTogetherArePartedAndRareOnesNeverSwiped() throws Exception {
    Map<String, LangModel> models = new HashMap<>();
    for (String[] typo : new String[][] {
      {"es", "sinembargo", "sin embargo"}, {"es", "apesar", "a pesar"}, {"pt", "porfavor", "por favor"},
      {"pt", "apartir", "a partir"}, {"pt", "derrepente", "de repente"},
      {"es", "porfavor", "por favor"}, {"de", "garnicht", "gar nicht"}, {"fr", "parceque", "parce que"}
    }) {
      LangModel m = models.get(typo[0]);
      if (m == null) models.put(typo[0], m = load(typo[0]));
      assertEquals(typo[0], typo[2], fix(m, TypingData.TARGETS, typo[1], ""));
    }
    for (String code : new String[] {"es", "fr", "de", "pt", "it"}) {
      LangModel m = load(code);
      String rare = null;
      for (int e = 0; e < m.words().words.entries() && rare == null; e += 7) {
        String text = m.words().text(e);
        if (!m.words().usual(e) && text.length() > 7 && LetterModel.keys(text).equals(text)) rare = text;
      }
      String swiped = rare;
      assertTrue(
          code + ": " + rare,
          SwipeTestHelper.decode(m.words(), m.phrases(), m.letters(), rare, "").stream()
              .noneMatch(word -> word.listed() && word.text().equals(swiped)));
    }
  }

  /** The Portuguese source is older than the spelling reform. */
  @Test
  public void portugueseIsSpelledAsToday() throws Exception {
    LangModel pt = load("pt");
    for (String[] word : new String[][] {
      {"voo", "o "}, {"cinquenta", ""}, {"ideia", "uma "}, {"europeia", "a "}, {"frequente", "mais "}, {"leem", "eles "}, {"deem", ""},
      {"heroico", "um "}, {"joia", "uma "}, {"feiura", "a "}
    }) assertNull(word[0], fix(pt, TypingData.TARGETS, word[0], word[1]));
    for (String old : new String[] {"vôo", "cinqüenta", "idéia", "européia", "freqüente", "lêem", "heróico", "jóia"})
      assertEquals(old, -1, pt.words().find(old, false));
    for (String today : new String[] {"herói", "papéis", "dói", "têm", "pôde", "destróier"})
      assertTrue(today, pt.words().find(today, false) >= 0);
  }

  /** "L'État" is the state of a people, "l'état" the state of things. */
  @Test
  public void aCapitalAfterAnElisionStays() throws Exception {
    LangModel fr = load("fr");
    assertEquals("l'État", fix(fr, TypingData.TARGETS, "l'Etat", "dans "));
    assertEquals("l'Église", fix(fr, TypingData.TARGETS, "l'Eglise", "dans "));
    assertEquals("l'école", fix(fr, TypingData.TARGETS, "l'ecole", "dans "));
  }

  /** "Ce" alone is rather "c'è", until the next word tells. */
  @Test
  public void anElisionThatTheKeyboardMadeCanBeTakenBack() throws Exception {
    LangModel it = load("it");
    KeyTargets targets = TypingData.TARGETS;
    int[][] ce = coords(targets, "ce"), ne = coords(targets, "ne");
    CompositionSession.Back back =
        it.fixer().again.look(
            new CompositionSession.Finished("c'è", "ce", "ce", ce[0], ce[1], "", 600, 630, List.of()),
            "ne", targets.read("ne", ne[0], ne[1]), targets);
    assertNotNull("ce ne", back);
    assertEquals("ce", back.text());
    int[][] un = coords(targets, "un");
    assertNull(
        "c'è un",
        it.fixer().again.look(
            new CompositionSession.Finished("c'è", "ce", "ce", ce[0], ce[1], "", 600, 630, List.of()),
            "un", targets.read("un", un[0], un[1]), targets));
    // With the apostrophe typed, it was meant.
    assertNull(
        it.fixer().again.look(
            new CompositionSession.Finished("c'è", "c'e", "ce", ce[0], ce[1], "", 600, 630, List.of()),
            "ne", targets.read("ne", ne[0], ne[1]), targets));
  }

  /** The list has the keys "dell" for the beginning "dell'" alone, which cannot be swiped. */
  @Test
  public void wordsOnTheKeysOfAnElisionCanBeSwiped() throws Exception {
    LangModel it = load("it");
    assertTrue(
        SwipeTestHelper.decode(it.words(), it.phrases(), it.letters(), "dell", "un ").stream()
            .anyMatch(word -> word.text().equalsIgnoreCase("dell")));
  }

  @Test
  public void realAssetsAutocorrectAccentNextWordLookBackAndSwipeForAllFiveLanguages() throws Exception {
    KeyTargets qwerty = TypingData.TARGETS;
    KeyTargets enyeBoard = spanishTargets();

    // --- Spanish (es) ---
    LangModel es = load("es");
    assertEquals("español", fix(es, qwerty, "espanol", ""));
    assertEquals("niño", fix(es, qwerty, "nino", ""));
    assertEquals("mañana", fix(es, qwerty, "manana", ""));
    float[] opTap = between(enyeBoard, 'o', 'p', 0.6f);
    int[][] ninoSlipXy = coords(enyeBoard, "niño");
    ninoSlipXy[0][3] = Math.round(opTap[0]);
    ninoSlipXy[1][3] = Math.round(opTap[1]);
    assertEquals(
        "niño",
        es.fixer().fix("niñp", enyeBoard.read("niñp", ninoSlipXy[0], ninoSlipXy[1]), "", List.of()).word);
    assertEquals("gracias", fix(es, qwerty, "gracas", "muchas "));
    int ninoNode = es.words().words.tree.find("nino");
    int enyeNode = es.words().words.tree.find("niño");
    assertEquals(
        es.words().words.word(es.words().words.first(ninoNode)),
        es.words().words.word(es.words().words.first(enyeNode)));
    List<String> esNext = es.fixer().next("muchas ", 5);
    assertTrue("es next after muchas: " + esNext, esNext.contains("gracias"));
    assertNoBoilerplateSentenceStart(es);
    assertProfanityBlocked(es, "puta");
    assertProfanityBlocked(es, "gilipollez");
    assertNotEquals("gilipollez", fix(es, qwerty, "gilipolles", ""));
    CompositionSession.Back esBack = lookBack(es, qwerty, "esta", "él ", "bien");
    assertNotNull("es LookBack expected", esBack);
    assertEquals("está", esBack.text());
    CompositionSession.Back esConfusable = lookBack(es, qwerty, "ahí", "", "mucho");
    assertNotNull("es LookBack confusable expected", esConfusable);
    assertEquals("hay", esConfusable.text());
    assertEquals(
        "gracias",
        SwipeTestHelper.decode(es.words(), es.phrases(), es.letters(), "gracias", "muchas ").get(0).text());

    // --- French (fr) ---
    LangModel fr = load("fr");
    assertEquals("français", fix(fr, qwerty, "francais", ""));
    assertEquals("c'est", fix(fr, qwerty, "cest", ""));
    assertEquals("l'ordinateur", fix(fr, qwerty, "l'ordinteur", ""));
    assertEquals("bonjour", fix(fr, qwerty, "bonjur", ""));
    assertAllElisionsReady(fr);
    int[] frCtx = fr.words().context("j'ai vu l'ordinateur");
    assertEquals(fr.words().words.word(fr.words().find("l'", true)), frCtx[0]);
    assertEquals(fr.words().words.word(fr.words().find("ordinateur", false)), frCtx[1]);
    List<String> frNext = fr.fixer().next("merci ", 5);
    assertTrue("fr next after merci: " + frNext, frNext.contains("beaucoup"));
    assertNoBoilerplateSentenceStart(fr);
    assertElisionTransitionsHealthy(fr, new String[] {"on", "eau", "air"}, new String[] {"un", "une"});
    assertProfanityBlocked(fr, "putain");
    assertProfanityBlocked(fr, "merde");
    CompositionSession.Back frBack = lookBack(fr, qwerty, "et", "il ", "vrai");
    assertNotNull("fr LookBack expected", frBack);
    assertEquals("est", frBack.text());
    assertEquals(
        "merci",
        SwipeTestHelper.decode(fr.words(), fr.phrases(), fr.letters(), "merci", "").get(0).text());

    // --- German (de) ---
    LangModel de = load("de");
    assertEquals("über", fix(de, qwerty, "uber", ""));
    assertEquals("Straße", fix(de, qwerty, "strasse", ""));
    assertEquals("Straße", fix(de, qwerty, "strase", ""));
    assertEquals("Haus", fix(de, qwerty, "haus", ""));
    int strasseNode = de.words().words.tree.find("strasse");
    int straseNode = de.words().words.tree.find("strase");
    assertEquals(
        de.words().words.word(de.words().words.first(strasseNode)),
        de.words().words.word(de.words().words.first(straseNode)));
    List<String> deNext = de.fixer().next("vielen ", 5);
    assertTrue("de next after vielen: " + deNext, deNext.contains("Dank"));
    assertNoBoilerplateSentenceStart(de);
    assertProfanityBlocked(de, "porno");
    assertProfanityBlocked(de, "bastard");
    CompositionSession.Back deBack = lookBack(de, qwerty, "isst", "das ", "gut");
    assertNotNull("de LookBack expected", deBack);
    assertEquals("ist", deBack.text());
    assertEquals(
        "Straße",
        SwipeTestHelper.decode(de.words(), de.phrases(), de.letters(), "strasse", "").get(0).text());

    // --- Portuguese (pt) ---
    LangModel pt = load("pt");
    assertEquals("não", fix(pt, qwerty, "nao", ""));
    assertEquals("você", fix(pt, qwerty, "voce", ""));
    assertEquals("coração", fix(pt, qwerty, "coracao", ""));
    assertEquals("obrigado", fix(pt, qwerty, "obrigdo", ""));
    List<String> ptNext = pt.fixer().next("muito ", 5);
    assertTrue("pt next after muito: " + ptNext, ptNext.contains("obrigado") || ptNext.contains("bem"));
    assertNoBoilerplateSentenceStart(pt);
    assertNull("pt lowercase 'tom' (tone) should not be forced to Tom", fix(pt, qwerty, "tom", "em "));
    assertProfanityBlocked(pt, "porra");
    assertProfanityBlocked(pt, "boquete");
    CompositionSession.Back ptBack = lookBack(pt, qwerty, "mas", "muito ", "tarde");
    assertNotNull("pt LookBack expected", ptBack);
    assertEquals("mais", ptBack.text());
    assertEquals(
        "obrigado",
        SwipeTestHelper.decode(pt.words(), pt.phrases(), pt.letters(), "obrigado", "muito ").get(0).text());

    // --- Italian (it) ---
    LangModel it = load("it");
    assertEquals("perché", fix(it, qwerty, "perche", ""));
    assertEquals("città", fix(it, qwerty, "citta", ""));
    assertEquals("c'è", fix(it, qwerty, "ce", ""));
    assertEquals("l'amore", fix(it, qwerty, "l'amroe", ""));
    assertAllElisionsReady(it);
    int[] itCtx = it.words().context("dell'amore");
    assertEquals(it.words().words.word(it.words().find("dell'", true)), itCtx[0]);
    assertEquals(it.words().words.word(it.words().find("amore", false)), itCtx[1]);
    List<String> itNext = it.fixer().next("grazie ", 5);
    assertTrue("it next after grazie: " + itNext, itNext.contains("mille"));
    assertNoBoilerplateSentenceStart(it);
    assertElisionTransitionsHealthy(it, new String[] {"amore", "uomo", "ho"}, new String[] {"accordo", "acqua"});
    assertProfanityBlocked(it, "cazzata");
    assertProfanityBlocked(it, "zoccola");
    CompositionSession.Back itBack = lookBack(it, qwerty, "ha", "torna ", "casa");
    assertNotNull("it LookBack expected", itBack);
    assertEquals("a", itBack.text());
    assertEquals(
        "grazie",
        SwipeTestHelper.decode(it.words(), it.phrases(), it.letters(), "grazie", "").get(0).text());
    List<SwipeWords.Word> dellSwipes = SwipeTestHelper.decode(it.words(), it.phrases(), it.letters(), "dell", "");
    assertFalse(dellSwipes.isEmpty());
    for (SwipeWords.Word w : dellSwipes) {
      assertFalse("Elision prefix must never be swiped: " + w.text(), w.text().endsWith("'"));
    }
  }
}
