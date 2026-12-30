// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import org.junit.Test;

public final class MultilingualDictationTest {
  @Test
  public void recognizesLocalCommandsInLiveAndPhoneDictation() {
    for (String[] example : new String[][] {
        {"es-ES", "hola coma mundo signo de interrogación", "hola, mundo?"},
        {"fr-FR", "bonjour virgule monde point d’interrogation", "bonjour, monde?"},
        {"de-DE", "hallo komma welt fragezeichen", "hallo, welt?"},
        {"pt-BR", "olá vírgula mundo ponto de interrogação", "olá, mundo?"},
        {"it-IT", "ciao virgola mondo punto interrogativo", "ciao, mondo?"}
    }) {
      String tag = example[0], words = example[1], expected = example[2];
      assertEquals(tag, expected, SpokenText.forLanguage(tag).with(words, true, word -> false).text());
      LiveTranscript transcript = new LiveTranscript(word -> false, tag);
      transcript.hear(words);
      assertEquals(tag, expected, transcript.text());
      transcript.settle(words);
      assertEquals(tag, expected, transcript.text());
    }
  }

  @Test
  public void keepsAmbiguousWordsAndIgnoresCommandsFromOtherLanguages() {
    assertEquals("es un punto", phone("es-ES", "es un punto"));
    assertEquals("tout à fait au point", phone("fr-FR", "tout à fait au point"));
    assertEquals("Wir haben einen Punkt", phone("de-DE", "Wir haben einen Punkt"));
    assertEquals("Chegamos ao ponto", phone("pt-BR", "Chegamos ao ponto"));
    assertEquals("Veniamo al punto", phone("it-IT", "Veniamo al punto"));
    assertEquals("Mi artículo sobre period", phone("es-ES", "Mi artículo sobre period"));
    assertEquals("He was in a coma", phone("en-US", "He was in a coma"));
    assertEquals("Dijo (hola).\nHasta mañana", phone("es-ES",
        "Dijo abre paréntesis hola cierra paréntesis punto nueva línea hasta mañana"));
  }

  @Test
  public void liveRevisionsKeepTheLocalizedMark() {
    LiveTranscript transcript = new LiveTranscript(word -> false, "fr-FR");
    transcript.hear("Salut {virgule}");
    transcript.hear("Salut, Paul");
    transcript.settle("Salut, Paul.");
    assertEquals("Salut, Paul", transcript.text());
  }

  @Test
  public void spokenCorrectionsAreOnlySupportedInEnglishAndVietnamese() {
    assertTrue(Correction.supported("en-US"));
    assertTrue(Correction.supported("vi-VN"));
    for (String tag : new String[] {"es-ES", "fr-FR", "de-DE", "pt-BR", "it-IT", "", null})
      assertFalse(tag, Correction.supported(tag));
  }

  private static String phone(String tag, String words) {
    return SpokenText.forLanguage(tag).with(words, true, word -> false).text();
  }
}
