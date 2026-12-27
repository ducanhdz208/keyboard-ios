// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.*;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.speech.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import hu.keyboard.proof.dictation.Microphone;

/**
 * Disposable emulator fixture: delivers controlled partial/final text without opening the mic.
 * Every time it is asked to listen it plays the next of its sessions: a network error, a sentence
 * whose end waits for {@link #FINISH}, and silence. If it is handed sound it tells how much that was. While the
 * global setting {@link #REFUSES} is 1, it says that it may not listen itself.
 */
public final class SyntheticRecognitionService extends RecognitionService {
  private static final String FIRST_WORD = "próba", SENTENCE = FIRST_WORD + " beszéd";
  /** The broadcast that ends the sentence. */
  static final String FINISH = "hu.keyboard.proof.test.THE_SENTENCE_ENDS";
  static final String REFUSES = "keyboard_synthetic_speech_refuses";
  private static int session;

  /** Who has asked last and still waits for the sentence, or null. */
  private Callback waiting;
  private final BroadcastReceiver end = new BroadcastReceiver() {
    @Override
    public void onReceive(Context context, Intent finish) {
      Callback listener = waiting;
      waiting = null;
      if (listener == null) return;
      try {
        listener.results(result(SENTENCE));
      } catch (android.os.RemoteException disconnected) {
        // Dictation is over already.
      }
    }
  };

  @Override
  public void onCreate() {
    // The tests send it from the keyboard's process, which belongs to another app than this one.
    registerReceiver(end, new IntentFilter(FINISH), Context.RECEIVER_EXPORTED);
    super.onCreate();
  }

  /** A receiver must not outlive its service. */
  @Override
  public void onDestroy() {
    unregisterReceiver(end);
    super.onDestroy();
  }

  /** Counts the pieces of a tenth of a second until the sound ends. */
  private static void hear(ParcelFileDescriptor sound, Callback listener) {
    try (var in = new ParcelFileDescriptor.AutoCloseInputStream(sound)) {
      listener.readyForSpeech(Bundle.EMPTY);
      listener.segmentResults(result("Heard " + in.readAllBytes().length / Microphone.CHUNK));
      listener.endOfSegmentedSession();
    } catch (IOException | android.os.RemoteException disconnected) { /* Nobody waits any more. */ }
  }

  @Override
  protected void onStartListening(Intent intent, Callback listener) {
    ParcelFileDescriptor sound =
        intent.getParcelableExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ParcelFileDescriptor.class);
    if (sound != null) {
      new Thread(() -> hear(sound, listener)).start();
      return;
    }
    waiting = listener;
    try {
      if (android.provider.Settings.Global.getInt(getContentResolver(), REFUSES, 0) == 1) {
        listener.error(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS);
        return;
      }
      boolean live = intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
      if (!live) {
        listener.error(SpeechRecognizer.ERROR_CLIENT); // The words have to show while they are spoken.
        return;
      }
      switch (session++ % 3) {
        case 0 -> listener.error(SpeechRecognizer.ERROR_NETWORK);
        case 1 -> {
          listener.readyForSpeech(Bundle.EMPTY);
          listener.beginningOfSpeech();
          listener.partialResults(result(FIRST_WORD));
          listener.partialResults(result("")); // Some recognizers send these; nothing may go.
        }
        default -> {
          listener.readyForSpeech(Bundle.EMPTY);
          listener.error(SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
        }
      }
    } catch (android.os.RemoteException disconnected) {
      // Dictation has let go of this recognizer meanwhile.
    }
  }

  /** Nothing: only {@link #FINISH} ends the sentence, so that a test decides when. */
  @Override
  protected void onStopListening(Callback listener) {}

  @Override
  protected void onCancel(Callback listener) {
    waiting = null;
  }

  private static Bundle result(String text) {
    Bundle heard = new Bundle();
    heard.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(List.of(text)));
    return heard;
  }
}
