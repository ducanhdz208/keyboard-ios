// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

/** Which recognizers dictation tries, and which of them have to be chosen in Android first. */
public class SpeechEnginePolicyTest {
  private final List<String> engines =
      List.of("com.google.android.tts/Recognizer", "chosen.engine/Recognizer", "other.app/Recognizer");

  @Test public void whatTheUserInstalledAndChoseComesFirst() {
    assertEquals(List.of("chosen.engine/Recognizer", "com.google.android.tts/Recognizer"),
        SpeechEnginePolicy.order("chosen.engine/Recognizer", true, engines));
  }

  @Test public void googleComesBeforeWhatThePhoneMakerPreset() {
    List<String> phone = List.of("com.google.android.googlequicksearchbox/G", "maker/Recognizer", "com.google.android.tts/T");
    assertEquals(List.of("com.google.android.tts/T", "maker/Recognizer", "com.google.android.googlequicksearchbox/G"),
        SpeechEnginePolicy.order("maker/Recognizer", false, phone));
    assertEquals(List.of("com.google.android.tts/T", "com.google.android.googlequicksearchbox/G"),
        SpeechEnginePolicy.order("com.google.android.tts/T", false, phone));
  }

  @Test public void otherAppsAreNeverPickedOnTheirOwn() {
    assertEquals(engines.subList(0, 1), SpeechEnginePolicy.order(null, false, engines));
    assertEquals(engines.subList(0, 1), SpeechEnginePolicy.order("removed/Engine", false, engines));
    assertEquals(List.of(), SpeechEnginePolicy.order(null, false, List.of("other.app/Recognizer")));
  }

  @Test public void sinceAndroid15ADownloadedRecognizerHasToBeChosen() {
    for (int sdk = 33; sdk < 38; sdk++) {
      assertEquals("Downloaded, Android API " + sdk, sdk >= 35, SpeechEnginePolicy.needsSetup(sdk, false));
      assertFalse("Chosen or from the maker, Android API " + sdk, SpeechEnginePolicy.needsSetup(sdk, true));
    }
  }
}
