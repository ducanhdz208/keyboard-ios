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
  public void commaNamesCanBeOrdinaryWords() {
    for (String[] example : new String[][] {
        {"es-ES", "El paciente está en coma"},
        {"es-ES", "Espero que coma bien"},
        {"es-ES", "No coma eso"},
        {"fr-FR", "Il manque une virgule"},
        {"de-DE", "Das Komma fehlt"},
        {"pt-BR", "Falta uma vírgula"},
        {"it-IT", "Manca una virgola"}
    }) {
      String tag = example[0], words = example[1];
      assertEquals(words, phone(tag, words));
      LiveTranscript transcript = new LiveTranscript(word -> false, tag);
      transcript.hear(words);
      transcript.settle(words + ".");
      assertEquals(words, transcript.text());
    }
    assertEquals("No, gracias", phone("es-ES", "No {coma} gracias"));
    assertEquals("No, gracias", phone("es-ES", "No signo de coma gracias"));
    LiveTranscript transcript = new LiveTranscript(word -> false, "es-ES");
    transcript.hear("No coma gracias");
    transcript.settle("No, gracias.");
    assertEquals("No, gracias", transcript.text());
  }

  @Test
  public void aNewLineIsNoneInTheMiddleOfAPhrase() {
    assertEquals("Lui è a capo di tutto", phone("it-IT", "Lui è a capo di tutto"));
    assertEquals("È a capo dell'azienda", phone("it-IT", "È a capo dell'azienda"));
    assertEquals("Il est à la ligne de départ", phone("fr-FR", "Il est à la ligne de départ"));
    assertEquals("Il arrive à la ligne d'arrivée", phone("fr-FR", "Il arrive à la ligne d'arrivée"));
    assertEquals("Ciao\nCome stai", phone("it-IT", "Ciao a capo come stai"));
    // A pause ends the command, whatever comes next.
    assertEquals("Ciao\nDi niente", phone("it-IT", "Ciao a capo. Di niente"));
    assertEquals("Merci\nDes nouvelles bientôt", phone("fr-FR", "Merci à la ligne. Des nouvelles bientôt"));
    assertEquals("Bonjour\nÇa va", phone("fr-FR", "Bonjour à la ligne ça va"));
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
