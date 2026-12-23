// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.List;

/** Preserve the user's system recognizer choice before considering fallback providers. */
final class SpeechEnginePolicy {
  private SpeechEnginePolicy() {}

  /** The recognizers to try, best first; other apps are never picked on their own. */
  static List<String> order(String configured, List<String> available) {
    List<String> result = new ArrayList<>();
    if (configured != null && available.contains(configured)) result.add(configured);
    for (String wanted : List.of("com.google.android.tts", "com.google.android.googlequicksearchbox"))
      for (String component : available)
        if (component.startsWith(wanted + "/") && !result.contains(component)) result.add(component);
    return result;
  }

  /** Errors that often pass: worth a second try with the same recognizer. */
  static boolean passing(int error) {
    return switch (error) {
      case SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
          SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
          SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT,
          SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> true;
      default -> false;
    };
  }

  static boolean needsSetup(int api, boolean systemApp, boolean systemChoice, boolean onDeviceChoice) {
    return api >= 35 && !systemApp && !systemChoice && !onDeviceChoice;
  }
}
