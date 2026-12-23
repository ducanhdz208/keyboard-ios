// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;
import java.util.List;
import org.junit.Test;

public final class SpeechEnginePolicyTest {
  private final List<String> engines = List.of("com.google.android.tts/Recognizer", "chosen.engine/Recognizer");

  @Test public void configuredEngineWinsOverGoogleFallback() {
    assertEquals(List.of("chosen.engine/Recognizer", "com.google.android.tts/Recognizer"),
        SpeechEnginePolicy.order("chosen.engine/Recognizer", engines));
  }

  @Test public void missingOrRemovedChoiceFallsBackWithoutSelectingUnapprovedArbitraryApps() {
    assertEquals(engines.subList(0, 1), SpeechEnginePolicy.order(null, engines));
    assertEquals(engines.subList(0, 1), SpeechEnginePolicy.order("removed/Engine", engines));
    assertEquals(List.of(), SpeechEnginePolicy.order(null, List.of("other.app/Recognizer")));
  }

  @Test public void unconfiguredDownloadedEngineNeedsSetupOnModernAndroid() {
    assertTrue(SpeechEnginePolicy.needsSetup(35, false, false, false));
    assertFalse(SpeechEnginePolicy.needsSetup(36, false, true, false));
    assertFalse(SpeechEnginePolicy.needsSetup(36, true, false, false));
    assertFalse(SpeechEnginePolicy.needsSetup(36, false, false, true));
    assertFalse(SpeechEnginePolicy.needsSetup(33, false, false, false));
  }
}
