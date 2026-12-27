// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.List;

/** Which recognizers to try, and in which order. */
final class SpeechEnginePolicy {
  /** Google's recognizer that takes the keyboard's own sound, so it works on every phone. */
  static final String GOOGLE = "com.google.android.tts";
  /** The Google app, which has a recognizer too. */
  static final String GOOGLE_APP = "com.google.android.googlequicksearchbox";

  private SpeechEnginePolicy() {}

  /**
   * The recognizers to try, best first; other apps are never picked on their own.
   *
   * @param chosen whether the user installed the configured one. One that came with the phone is
   *     nobody's choice, and often worse than Google's, so Google's goes before it.
   */
  static List<String> order(String configured, boolean chosen, List<String> available) {
    List<String> result = new ArrayList<>();
    boolean set = configured != null && available.contains(configured);
    if (set && chosen) result.add(configured);
    add(GOOGLE, available, result);
    if (set && !chosen && !result.contains(configured)) result.add(configured);
    add(GOOGLE_APP, available, result);
    return result;
  }

  private static void add(String wanted, List<String> available, List<String> result) {
    for (String component : available)
      if (component.startsWith(wanted + "/") && !result.contains(component)) result.add(component);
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

  /**
   * Whether Android lets a recognizer listen but hear only silence, as it does since version 15.
   *
   * @param known whether it came with the phone or is one that is set in Android; those may hear
   */
  static boolean needsSetup(int sdk, boolean known) {
    return sdk >= 35 && !known;
  }
}
