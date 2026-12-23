// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public final class SpeechEnginePolicyTest {
  private final List<String> engines = List.of("com.google.android.tts/Recognizer", "chosen.engine/Recognizer");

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

  @Test public void missingOrRemovedChoiceFallsBackWithoutSelectingUnapprovedArbitraryApps() {
    assertEquals(engines.subList(0, 1), SpeechEnginePolicy.order(null, false, engines));
    assertEquals(engines.subList(0, 1), SpeechEnginePolicy.order("removed/Engine", false, engines));
    assertEquals(List.of(), SpeechEnginePolicy.order(null, false, List.of("other.app/Recognizer")));
  }

  @Test public void unconfiguredDownloadedEngineNeedsSetupOnModernAndroid() {
    assertTrue(SpeechEnginePolicy.needsSetup(35, false, false, false));
    assertFalse(SpeechEnginePolicy.needsSetup(36, false, true, false));
    assertFalse(SpeechEnginePolicy.needsSetup(36, true, false, false));
    assertFalse(SpeechEnginePolicy.needsSetup(36, false, false, true));
    assertFalse(SpeechEnginePolicy.needsSetup(33, false, false, false));
  }
}
