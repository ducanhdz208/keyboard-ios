// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;

public final class LatinEngineTest {
  private static LetterModel flatLetters() throws IOException {
    // Realistic uniform transition cost ~ 1/27 per letter (~3.3 nats/char).
    StringBuilder row = new StringBuilder("\t");
    for (int s = 0; s < KeyTree.LETTERS; s++) row.append(KeyTree.letterChar(s)).append((char) (33 + 19));
    row.append('\n');
    return LetterModel.load(new ByteArrayInputStream(row.toString().getBytes(StandardCharsets.UTF_8)));
  }

  private static Phrases phrases(int floor, int wordCount, int[][] bigrams) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    DataOutputStream out = new DataOutputStream(bytes);
    out.writeInt(0x4b425048); // KBPH
    out.writeInt(floor);
    out.writeInt(wordCount);
    out.writeInt(bigrams.length);
    out.writeInt(0); // contexts
    out.writeInt(0); // triples
    for (int w = 0; w < wordCount; w++) out.writeByte(6); // leavePairs cost = 0.5
    @SuppressWarnings("unchecked")
    List<int[]>[] byFirst = new List[wordCount];
    for (int w = 0; w < wordCount; w++) byFirst[w] = new ArrayList<>();
    for (int[] bg : bigrams) byFirst[bg[0]].add(bg);
    for (int w = 0; w < wordCount; w++) {
      byFirst[w].sort((a, b) -> Integer.compare(a[1], b[1]));
      writeVarint(out, byFirst[w].size());
    }
    for (int w = 0; w < wordCount; w++) {
      int prev = 0;
      for (int[] bg : byFirst[w]) {
        writeVarint(out, bg[1] - prev);
        prev = bg[1];
      }
    }
    for (int w = 0; w < wordCount; w++)
      for (int[] bg : byFirst[w]) out.writeByte(bg[2]);
    for (int w = 0; w < wordCount; w++) writeVarint(out, 0); // seconds
    return Phrases.load(new ByteArrayInputStream(bytes.toByteArray()));
  }

  private static void writeVarint(DataOutputStream out, int value) throws IOException {
    while ((value & ~127) != 0) {
      out.writeByte((value & 127) | 128);
      value >>>= 7;
    }
    out.writeByte(value);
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

  private static int[][] coordsFor(KeyTargets targets, String word) {
    int[] x = new int[word.length()], y = new int[word.length()];
    for (int i = 0; i < word.length(); i++) {
      char c = word.charAt(i);
      if (KeyTree.slot(c) >= 0) {
        try {
          float[] m = targets.middle(c);
          x[i] = Math.round(m[0]);
          y[i] = Math.round(m[1]);
        } catch (ArrayIndexOutOfBoundsException missing) {
          x[i] = CompositionSession.NO_TAP;
          y[i] = CompositionSession.NO_TAP;
        }
      } else {
        x[i] = CompositionSession.NO_TAP;
        y[i] = CompositionSession.NO_TAP;
      }
    }
    return new int[][] {x, y};
  }

  private static Taps tapsFor(KeyTargets targets, String keys) {
    int[][] xy = coordsFor(targets, keys);
    return targets.read(keys, xy[0], xy[1]);
  }

  @Test
  public void spanishFixesUnaccentedAndEnyeWithOrWithoutEnyeKey() throws Exception {
    LanguageProfile es = LanguageProfile.of("es");
    assertFalse(es.apostrophes());
    assertFalse(es.possessive());
    assertFalse(es.englishMorphology());
    assertFalse(es.telexGuard());
    assertFalse(es.hasMistakes());
    assertEquals(Set.of("a", "y", "o", "e", "u"), es.singleLetterPieces());

    String tsv =
        String.join(
            "\n",
            "como\t5000000",
            "espanol\t2000000\tespañol",
            "español\t2000000\tespañol",
            "esta\t4000000",
            "esta\t3000000\testá",
            "nino\t2000000\tniño",
            "niño\t2000000\tniño")
            + "\n";
    // IDs: 4=como, 5=español, 6=esta, 7=está, 8=niño
    Phrases p = phrases(0, 9, new int[][] {{4, 7, 1}}); // ("como", "está") very likely
    EnglishWords words = new EnglishWords(new ByteArrayInputStream(tsv.getBytes(StandardCharsets.UTF_8)), p, es);
    EnglishFixer fixer = new EnglishFixer(words, p, flatLetters(), Mistakes.EMPTY, es);

    KeyTargets qwerty = TypingData.TARGETS;
    KeyTargets enyeBoard = spanishTargets();

    assertEquals("español", fixer.fix("espanol", tapsFor(qwerty, "espanol"), "", List.of()).word);
    assertEquals("niño", fixer.fix("nino", tapsFor(qwerty, "nino"), "", List.of()).word);

    EnglishFixer.Fix directEnye = fixer.fix("niño", tapsFor(enyeBoard, "niño"), "", List.of());
    assertNull(directEnye.word);
    assertTrue(directEnye.known);
    assertNull(Mistakes.EMPTY.meant("niño"));
    assertEquals(5, Mistakes.EMPTY.in(tapsFor(enyeBoard, "niño")).length);

    assertEquals("niño", fixer.fix("niñp", tapsFor(enyeBoard, "niñp"), "", List.of()).word);
    assertEquals("está", fixer.fix("esta", tapsFor(qwerty, "esta"), "como ", List.of()).word);

    int[][] xy = coordsFor(enyeBoard, "niñp");
    CompositionSession.Result cmResult =
        CorrectionManager.english(fixer, "niñp", "", xy[0], xy[1], enyeBoard, new WordMemory(), true);
    assertEquals("niño", cmResult.fix());
  }

  @Test
  public void frenchAndItalianHandleBothFusedContractionsAndProductiveElisions() throws Exception {
    LanguageProfile fr = LanguageProfile.of("fr");
    assertTrue(fr.apostrophes());
    assertArrayEquals(new String[] {"l'", "ordinteur"}, fr.splitElision("l'ordinteur"));
    assertArrayEquals(new String[] {"L'", "ordinteur"}, fr.splitElision("L'ordinteur"));
    assertNull(fr.splitElision("l'"));
    assertNull(fr.splitElision("aujourd'hui"));

    String frTsv =
        String.join(
            "\n",
            "ai\t4000000",
            "ami\t3000000",
            "amie\t1000000",
            "cest\t5000000\tc'est",
            "est\t6000000",
            "et\t6000000",
            "j\t5000000\tj'\t!",
            "l\t8000000\tl'\t!",
            "ordinateur\t2000000",
            "rouge\t4000000",
            "vu\t3000000")
            + "\n";
    // IDs: 4=ai, 5=ami, 6=amie, 7=c'est, 8=est, 9=et, 10=j', 11=l', 12=ordinateur, 13=rouge, 14=vu
    Phrases frPhrases =
        phrases(0, 15, new int[][] {{11, 12, 1}, {11, 6, 1}, {6, 13, 1}});
    EnglishWords frWords =
        new EnglishWords(new ByteArrayInputStream(frTsv.getBytes(StandardCharsets.UTF_8)), frPhrases, fr);
    EnglishFixer frFixer = new EnglishFixer(frWords, frPhrases, flatLetters(), Mistakes.EMPTY, fr);

    assertEquals("c'est", frFixer.fix("cest", tapsFor(TypingData.TARGETS, "cest"), "", List.of()).word);
    assertEquals(
        "l'ordinateur",
        frFixer.fix("l'ordinteur", tapsFor(TypingData.TARGETS, "lordinteur"), "j'ai vu ", List.of()).word);
    assertEquals(
        "L'ordinateur",
        frFixer.fix("L'ordinteur", tapsFor(TypingData.TARGETS, "lordinteur"), "", List.of()).word);
    assertNull(frFixer.fix("l", tapsFor(TypingData.TARGETS, "l"), "", List.of()).word);

    int[] ctx = frWords.context("j'ai vu l'ordinateur");
    assertEquals(11, ctx[0]);
    assertEquals(12, ctx[1]);

    // LookBack preserves elided prefix when revising "l'ami" -> "l'amie" before "rouge" (bigram amie -> rouge).
    int[][] lamiXy = coordsFor(TypingData.TARGETS, "l'ami");
    int[][] rougeXy = coordsFor(TypingData.TARGETS, "rouge");
    CompositionSession.Finished finishedLami =
        new CompositionSession.Finished(
            "l'ami", "l'ami", "lami", new int[] {lamiXy[0][0], lamiXy[0][2], lamiXy[0][3], lamiXy[0][4]},
            new int[] {lamiXy[1][0], lamiXy[1][2], lamiXy[1][3], lamiXy[1][4]}, "", 600, 630, List.of());
    CompositionSession.Back back =
        frFixer.again.look(finishedLami, "rouge", TypingData.TARGETS.read("rouge", rougeXy[0], rougeXy[1]), TypingData.TARGETS);
    assertNotNull(back);
    assertEquals("l'amie", back.text());

    // Even when the typed stem was longer than the corrected stem ("l'amii" -> "l'ami"), LookBack still runs.
    int[][] lamiiXy = coordsFor(TypingData.TARGETS, "l'amii");
    CompositionSession.Finished finishedLamii =
        new CompositionSession.Finished(
            "l'ami", "l'amii", "lamii", new int[] {lamiiXy[0][0], lamiiXy[0][2], lamiiXy[0][3], lamiiXy[0][4], lamiiXy[0][5]},
            new int[] {lamiiXy[1][0], lamiiXy[1][2], lamiiXy[1][3], lamiiXy[1][4], lamiiXy[1][5]}, "", 600, 630, List.of());
    CompositionSession.Back backLonger =
        frFixer.again.look(finishedLamii, "rouge", TypingData.TARGETS.read("rouge", rougeXy[0], rougeXy[1]), TypingData.TARGETS);
    assertNotNull(backLonger);
    assertEquals("l'amie", backLonger.text());

    LanguageProfile it = LanguageProfile.of("it");
    assertTrue(it.apostrophes());
    assertArrayEquals(new String[] {"dell'", "universta"}, it.splitElision("dell'universta"));
    String itTsv =
        String.join(
            "\n",
            "ce\t5000000\tc'è",
            "dell\t6000000\tdell'\t!",
            "universita\t2000000\tuniversità")
            + "\n";
    // IDs: 4=c'è, 5=dell', 6=università
    Phrases itPhrases = phrases(0, 7, new int[][] {{5, 6, 1}});
    EnglishWords itWords =
        new EnglishWords(new ByteArrayInputStream(itTsv.getBytes(StandardCharsets.UTF_8)), itPhrases, it);
    EnglishFixer itFixer = new EnglishFixer(itWords, itPhrases, flatLetters(), Mistakes.EMPTY, it);

    assertEquals("c'è", itFixer.fix("ce", tapsFor(TypingData.TARGETS, "ce"), "", List.of()).word);
    assertEquals(
        "dell'università",
        itFixer.fix("dell'universta", tapsFor(TypingData.TARGETS, "delluniversta"), "", List.of()).word);
    int[] itCtx = itWords.context("dell'università");
    assertEquals(5, itCtx[0]);
    assertEquals(6, itCtx[1]);
  }

  @Test
  public void germanHandlesNounCapitalizationAndDualIndexedEszett() throws Exception {
    LanguageProfile de = LanguageProfile.of("de");
    assertFalse(de.apostrophes());
    assertFalse(de.englishMorphology());
    assertTrue(de.singleLetterPieces().isEmpty());

    String tsv =
        String.join(
            "\n",
            "haus\t5000000\tHaus",
            "kram\t5000",
            "strase\t2000000\tStraße",
            "strasse\t2000000\tStraße")
            + "\n";
    Phrases p = phrases(0, 7, new int[0][]);
    EnglishWords deWords = new EnglishWords(new ByteArrayInputStream(tsv.getBytes(StandardCharsets.UTF_8)), p, de);
    EnglishFixer deFixer = new EnglishFixer(deWords, p, flatLetters(), Mistakes.EMPTY, de);
    EnglishWords enWords =
        new EnglishWords(new ByteArrayInputStream(tsv.getBytes(StandardCharsets.UTF_8)), p, LanguageProfile.of("en"));
    EnglishFixer enFixer = new EnglishFixer(enWords, p, flatLetters(), Mistakes.EMPTY, LanguageProfile.of("en"));

    assertEquals("Haus", deFixer.fix("haus", tapsFor(TypingData.TARGETS, "haus"), "", List.of()).word);
    assertEquals("Straße", deFixer.fix("strasse", tapsFor(TypingData.TARGETS, "strasse"), "", List.of()).word);
    assertEquals("Straße", deFixer.fix("strase", tapsFor(TypingData.TARGETS, "strase"), "", List.of()).word);
    // English -ed/-ing morphology applies in English (MADE+MAKING=18), NOT in German (full novel cost > 22).
    assertEquals(18f, enFixer.unlisted("kramed"), 0.01f);
    assertTrue(deFixer.unlisted("kramed") > 22f);
  }

  @Test
  public void wordMemoryScopingAndProfileFlagsRemainSafe() {
    WordMemory memory = new WordMemory();
    memory.keep("rizz");
    memory.keep("niño");
    memory.keep("khôi");
    memory.keep("đẹp");

    List<String> enOwn =
        CorrectionManager.ownWords(memory, LanguageProfile.of("en")).stream().map(WordMemory.Own::text).toList();
    assertEquals(List.of("rizz"), enOwn);

    List<String> esOwn =
        CorrectionManager.ownWords(memory, LanguageProfile.of("es")).stream().map(WordMemory.Own::text).toList();
    assertTrue(esOwn.containsAll(List.of("rizz", "niño", "khôi")));
    assertFalse("Vietnamese đ must be filtered out", esOwn.contains("đẹp"));

    assertFalse(LanguageProfile.of("vi").apostrophes());
    assertTrue(LanguageProfile.of("en").apostrophes());
    assertFalse(LanguageProfile.of("pt").apostrophes());
    assertEquals(Set.of("a", "e", "o", "é", "à"), LanguageProfile.of("pt").singleLetterPieces());
    assertTrue(LanguageProfile.of("fr").confusables().get("et").containsKey("est"));
    assertTrue(LanguageProfile.of("de").confusables().get("das").containsKey("dass"));
    assertTrue(LanguageProfile.of("pt").confusables().get("mas").containsKey("mais"));
    assertTrue(LanguageProfile.of("it").confusables().get("ce").containsKey("c'è"));
    assertTrue(LanguageProfile.of("es").confusables().get("hay").containsKey("ahí"));
  }

  @Test
  public void typingModelsLruCapsActiveLatinModelsAndReloadsEvicted() {
    Map<String, Integer> loads = new HashMap<>();
    TypingModels.LatinCache<String> cache =
        new TypingModels.LatinCache<>(
            2,
            lang -> {
              loads.merge(lang, 1, Integer::sum);
              return lang + "#" + loads.get(lang);
            });

    assertEquals("es#1", cache.get("es"));
    assertEquals("fr#1", cache.get("fr"));
    assertEquals(2, cache.size());
    assertEquals("de#1", cache.get("de"));
    assertEquals(2, cache.size());
    assertFalse("es should be evicted", cache.contains("es"));
    assertTrue(cache.contains("fr"));
    assertTrue(cache.contains("de"));

    // Pinning en (while vi is active) keeps en pinned + at most 1 other Latin bundle.
    assertEquals("en#1", cache.pin("en"));
    assertEquals(2, cache.size());
    assertTrue(cache.contains("en"));
    assertEquals(1, cache.nonPinnedSize());

    // Cycling pt and it never evicts pinned en and keeps size <= 2.
    assertEquals("pt#1", cache.get("pt"));
    assertEquals(2, cache.size());
    assertTrue(cache.contains("en"));
    assertEquals("it#1", cache.get("it"));
    assertEquals(2, cache.size());
    assertTrue(cache.contains("en"));
    assertFalse(cache.contains("pt"));

    // Requesting evicted es reloads cleanly.
    assertEquals("es#2", cache.get("es"));
    assertEquals(2, cache.size());
    assertTrue(cache.contains("en"));
    assertEquals(Integer.valueOf(2), loads.get("es"));
  }
}
