// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.*;
import android.os.Bundle;
import android.speech.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Disposable emulator fixture: delivers controlled partial/final text without opening the mic.
 * Every time it is asked to listen it plays the next of its sessions: a network error, a sentence
 * whose end waits for {@link #FINISH}, and silence.
 */
public final class SyntheticRecognitionService extends RecognitionService {
  static final String FINISH = "hu.keyboard.proof.test.FINISH_SPEECH";
  private static int session;
  private Callback callback;
  private final BroadcastReceiver finish = new BroadcastReceiver() {
    @Override public void onReceive(Context context, Intent intent) {
      if (callback == null) return;
      try { callback.results(result("próba beszéd")); }
      catch (android.os.RemoteException disconnected) { /* Test already closed its editor. */ }
      callback = null;
    }
  };

  private static Bundle result(String text) {
    Bundle result = new Bundle();
    result.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(List.of(text)));
    return result;
  }

  @Override public void onCreate() {
    super.onCreate();
    registerReceiver(finish, new IntentFilter(FINISH), Context.RECEIVER_EXPORTED);
  }

  @Override protected void onStartListening(Intent intent, Callback listener) {
    callback = listener;
    try {
      if (!intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)) {
        listener.error(SpeechRecognizer.ERROR_CLIENT);
        return;
      }
      switch (session++ % 3) {
        case 0 -> listener.error(SpeechRecognizer.ERROR_NETWORK);
        case 1 -> {
          listener.readyForSpeech(new Bundle());
          listener.beginningOfSpeech();
          listener.partialResults(result("próba"));
          listener.partialResults(result("")); // Some recognizers send these; nothing may go.
        }
        default -> {
          listener.readyForSpeech(new Bundle());
          listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
        }
      }
    } catch (android.os.RemoteException disconnected) { callback = null; }
  }

  @Override protected void onStopListening(Callback listener) {}
  @Override protected void onCancel(Callback listener) { callback = null; }
  @Override public void onDestroy() { unregisterReceiver(finish); super.onDestroy(); }
}
