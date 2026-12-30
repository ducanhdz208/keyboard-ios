// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import hu.keyboard.proof.MicPermissionActivity;
import hu.keyboard.proof.R;

/**
 * Speech through the phone's recognizer, Google's if there is one, until the user stops it or stays
 * silent. The provider may upload audio. Explicit approval is required; this keyboard stores
 * no recording.
 *
 * <p>Google's recognizer gets the sound from the keyboard's own {@link Microphone}: with its own it
 * often loses what is said after a pause, and on some phones it hears nothing at all. Others may
 * not know how to take sound from an app, so they use theirs.
 */
public final class Dictation implements Speech {
  /** Hears how dictation goes, on the main thread. */
  public interface Listener {
    /** Listening has begun, for the first time since the user asked for it. */
    default void ready() {}

    /** What is going on, in words for the user. */
    void status(String text);

    /** What is heard of the current piece so far; replaces the last partial text. */
    void partial(String text);

    /** The final text of a piece. More pieces may follow. */
    void piece(String text);

    /** Dictation is over; {@code error} is 0 unless it failed before writing anything. */
    void finished(int error);
  }

  private static final String TAG = "KeyboardDictation";
  /** How long the user may think between words before dictation ends. */
  private static final int SILENCE_MS = 4000;
  /** A recognizer that has not begun to listen by then does not work. */
  private static final int READY_MS = 8000;
  /** The last words arrive well within this after the user stops. */
  private static final int LAST_MS = 5000;
  private static final int RETRY_MS = 350;
  /** Pieces in a row that were heard but not understood. */
  private static final int UNCLEAR_MAX = 3;

  private final Context context;
  private final Listener listener;
  private final Predicate<String> names;
  private final Microphone microphone;
  private final Predicate<ComponentName> takesSound;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable late = () -> trouble(SpeechRecognizer.ERROR_SERVER_DISCONNECTED);
  /** Null while nothing listens. */
  private SpeechRecognizer recognizer;
  private boolean active, stopping, wrote, retried, notified, feeding;
  private int unclear, engine;
  private List<ComponentName> engines = List.of();
  private String tag, partial = "";
  private List<byte[]> before = List.of();
  // Recognizers that listened and heard nothing at all: some phones ship one that is deaf for
  // keyboards, so the next dictation begins with another.
  private final Set<ComponentName> silent = new HashSet<>();
  // Recognizers that made nothing of the keyboard's own recording although it held a voice.
  private final Set<ComponentName> unfed = new HashSet<>();

  /** @param names tells names, which keep their capital; see {@link SpokenText} */
  public Dictation(Context context, Listener listener, Predicate<String> names) {
    this(context, listener, names, new Microphone(context), service -> takesSound(context, service));
  }

  public Dictation(
      Context context,
      Listener listener,
      Predicate<String> names,
      Microphone microphone,
      Predicate<ComponentName> takesSound) {
    this.context = context;
    this.listener = listener;
    this.names = names;
    this.microphone = microphone;
    this.takesSound = takesSound;
  }

  @Override
  public boolean active() {
    return active;
  }

  /** The installed recognizers to try, best first. */
  private static List<ComponentName> services(Context context) {
    PackageManager phone = context.getPackageManager();
    Intent wanted = new Intent(RecognitionService.SERVICE_INTERFACE);
    List<ResolveInfo> services = phone.queryIntentServices(wanted, PackageManager.ResolveInfoFlags.of(0));
    String configured = configured(context);
    List<String> available = new ArrayList<>();
    for (ResolveInfo info : services) {
      String name = new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name).flattenToString();
      // Dictation picks Google's by itself, so an app that only has the name must be the user's own choice.
      boolean real = !name.startsWith("com.google.") || genuine(context, info.serviceInfo.packageName);
      if (info.serviceInfo.enabled && info.serviceInfo.exported && (real || name.equals(configured))) available.add(name);
    }
    List<ComponentName> result = new ArrayList<>();
    for (String name : SpeechEnginePolicy.order(configured, chosen(context), available))
      result.add(ComponentName.unflattenFromString(name));
    return result;
  }

  /** The recognizer that dictation begins with; one that can hear goes before one that cannot. */
  public static ComponentName service(Context context) {
    List<ComponentName> all = services(context);
    for (ComponentName one : all) if (!needsSetup(context, one)) return one;
    return all.isEmpty() ? null : all.get(0);
  }

  /** The recognizer that is set in Android, with its name in full, or null. */
  private static String configured(Context context) {
    // The setting has no constant in the SDK.
    String set = Settings.Secure.getString(context.getContentResolver(), "voice_recognition_service");
    ComponentName service = set == null ? null : ComponentName.unflattenFromString(set);
    return service == null ? null : service.flattenToString();
  }

  /** Whether the user installed the configured recognizer; one that came with the phone is no choice. */
  private static boolean chosen(Context context) {
    String value = configured(context);
    try {
      return value != null && !system(context, ComponentName.unflattenFromString(value));
    } catch (PackageManager.NameNotFoundException removed) {
      return false;
    }
  }

  private static boolean system(Context context, ComponentName service)
      throws android.content.pm.PackageManager.NameNotFoundException {
    return system(context, service.getPackageName());
  }

  private static boolean system(Context context, String name)
      throws android.content.pm.PackageManager.NameNotFoundException {
    return (context.getPackageManager().getApplicationInfo(name, 0).flags
            & ApplicationInfo.FLAG_SYSTEM)
        != 0;
  }

  /**
   * Whether an app with a name of Google's is one: it came with the phone, or it has the signature of the Google
   * app or the Play Store that did. On a phone without them anybody could use the name to get the sound.
   */
  private static boolean genuine(Context context, String name) {
    for (String known : List.of(name, SpeechEnginePolicy.GOOGLE_APP, "com.android.vending"))
      try {
        if (system(context, known)
            && context.getPackageManager().checkSignatures(name, known)
                == android.content.pm.PackageManager.SIGNATURE_MATCH) return true;
      } catch (android.content.pm.PackageManager.NameNotFoundException notOnThisPhone) {
        // The next one, then.
      }
    return false;
  }

  /** Whether the user must first choose the recognizer in Android's settings, as it would hear nothing. */
  public static boolean needsSetup(Context context) {
    ComponentName selected = service(context); // One that can hear, unless there is none.
    return selected != null && needsSetup(context, selected);
  }

  private static boolean needsSetup(Context context, ComponentName selected) {
    if (takesSound(context, selected)) return false; // It need not reach the microphone itself.
    try {
      boolean systemChoice = selected.flattenToString().equals(configured(context));
      if (systemChoice || system(context, selected)) return false;
      return SpeechEnginePolicy.needsSetup(Build.VERSION.SDK_INT, selected.equals(offlineChoice()));
    } catch (PackageManager.NameNotFoundException removed) {
      return false;
    }
  }

  /** The recognizer that the maker of the phone has set for recognition without a server, or null. */
  private static ComponentName offlineChoice() {
    Resources phone = Resources.getSystem();
    int id = phone.getIdentifier("config_defaultOnDeviceSpeechRecognitionService", "string", "android");
    String name = id == 0 ? "" : phone.getString(id);
    return name.isEmpty() ? null : ComponentName.unflattenFromString(name);
  }

  /** Opens the page of Android's settings that lists the speech apps. */
  public static void openSettings(Context context) {
    try {
      context.startActivity(
          new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    } catch (ActivityNotFoundException missing) {
      android.util.Log.w(TAG, "System voice input settings are unavailable");
    }
  }

  /** The name of the app that dictation begins with. */
  public static String providerName(Context context) {
    ComponentName used = service(context);
    if (used == null) return context.getString(R.string.system_default);
    try {
      PackageManager apps = context.getPackageManager();
      return apps.getApplicationLabel(apps.getApplicationInfo(used.getPackageName(), 0)).toString();
    } catch (PackageManager.NameNotFoundException removed) {
      return used.getPackageName();
    }
  }

  /** Whether there is a recognizer at all, be it one that only the system can see. */
  public static boolean available(Context context) {
    return !services(context).isEmpty() || SpeechRecognizer.isRecognitionAvailable(context);
  }

  /**
   * Returns false when no recognizer is installed.
   *
   * @param language a BCP 47 locale such as hu-HU
   */
  public boolean start(String language) {
    return start(language, List.of());
  }

  /** @param before sound from just now that this recognizer should hear first, if it can */
  public boolean start(String language, List<byte[]> before) {
    begin();
    List<ComponentName> usable = new ArrayList<>();
    for (ComponentName one : services(context)) if (!needsSetup(context, one)) usable.add(one);
    if (usable.isEmpty()) {
      if (!SpeechRecognizer.isRecognitionAvailable(context)) return false;
      usable.add(null); // The system's own choice, which this app cannot see.
    }
    if (silent.containsAll(usable)) silent.clear();
    usable.sort(Comparator.comparing(silent::contains));
    go(language, before, usable, false);
    return true;
  }

  /**
   * Writes what was said before the user stopped, with the microphone off.
   *
   * @return false when no recognizer here can do that
   */
  public boolean read(String language, List<byte[]> said) {
    begin();
    List<ComponentName> able = new ArrayList<>();
    for (ComponentName one : services(context)) if (takesSound.test(one) && !unfed.contains(one)) able.add(one);
    if (said.isEmpty() || able.isEmpty()) return false;
    go(language, said, able, true);
    return active; // It is over already if the sound could not be handed over.
  }

  private void begin() {
    MicPermissionActivity.requireConsent(context);
    cancel();
  }

  private void go(String language, List<byte[]> before, List<ComponentName> engines, boolean stopped) {
    this.before = List.copyOf(before);
    this.engines = engines;
    engine = unclear = 0;
    tag = language;
    wrote = retried = false;
    stopping = notified = stopped;
    active = true;
    listener.status(context.getString(stopped ? R.string.processing : R.string.connecting));
    listen(true);
  }

  private void listen(boolean anew) {
    if (anew) release();
    partial = "";
    ComponentName component = engines.get(engine);
    if (recognizer == null) {
      if (component == null) recognizer = SpeechRecognizer.createSpeechRecognizer(context);
      else recognizer = SpeechRecognizer.createSpeechRecognizer(context, component);
      recognizer.setRecognitionListener(new Answers(recognizer));
    }
    Intent intent =
        new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.getPackageName())
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
    int ready = READY_MS + (stopping ? before.size() * 100 : 0); // Each piece of sound is that long.
    feeding = takesSound.test(component) && !unfed.contains(component) && feed(intent);
    if (stopping && !feeding) {
      finish(0); // With a microphone of its own it would listen again.
      return;
    }
    android.util.Log.i(TAG, "Starting provider="
        + (component == null ? "system-default" : component.flattenToShortString())
        + " language=" + tag + " own microphone=" + feeding);
    handler.postDelayed(late, ready);
    recognizer.startListening(intent);
  }

  private static boolean takesSound(Context context, ComponentName component) {
    return component != null
        && component.getPackageName().equals(SpeechEnginePolicy.GOOGLE)
        && genuine(context, SpeechEnginePolicy.GOOGLE);
  }

  /** Lets the recognizer take the sound from the keyboard, as one session with many pieces. */
  private boolean feed(Intent intent) {
    ParcelFileDescriptor[] pipe;
    try {
      pipe = ParcelFileDescriptor.createPipe();
    } catch (IOException noPipe) {
      return false;
    }
    OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]);
    Microphone.Sink sink =
        new Microphone.Sink() {
          private List<byte[]> first = before;

          @Override
          public void sound(byte[] pcm) throws IOException {
            for (byte[] piece : first) out.write(piece);
            first = List.of();
            out.write(pcm);
          }

          @Override
          public void end() {
            close(out);
          }

          /** A recognizer that no longer takes anything would otherwise hold on to the microphone. */
          @Override
          public void drop() {
            close(out);
          }
        };
    if (stopping) play(sink);
    else if (!microphone.start(sink)) {
      close(out);
      close(pipe[0]);
      return false;
    }
    before = List.of();
    source = pipe[0];
    sound = out;
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
    intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, Microphone.RATE);
    intent.putExtra(
        RecognizerIntent.EXTRA_SEGMENTED_SESSION,
        RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS);
    // An int: the recognizer reads a long as 0, which ends dictation at the first short pause.
    intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS);
    return true;
  }

  /** Hands over the sound from before and a moment of silence, and nothing from the microphone. */
  private static void play(Microphone.Sink sink) {
    new Thread(
            () -> {
              try {
                sink.sound(new byte[Microphone.CHUNK]);
              } catch (IOException closed) {
                // The recognizer has stopped listening.
              } finally {
                sink.end();
              }
            },
            "dictation")
        .start();
  }

  /** The recognizer's end of the pipe, until it listens and holds a copy of its own. */
  private ParcelFileDescriptor source;
  /** Ours: closing it frees the microphone even if the recognizer no longer takes anything. */
  private OutputStream sound;

  private static void close(Closeable stream) {
    try {
      if (stream != null) stream.close();
    } catch (IOException alreadyGone) {
      // Nothing is lost.
    }
  }

  /** Stops recording; what was said last still arrives through {@link Listener#piece}. */
  @Override
  public void stop() {
    if (!active) return;
    if (stopping || recognizer == null) {
      finish(0);
      return;
    }
    stopping = true;
    listener.status(context.getString(R.string.processing));
    // The end of the sound ends the session; a recognizer with its own microphone has to be told.
    if (feeding) microphone.stop();
    else recognizer.stopListening();
    handler.removeCallbacks(late);
    handler.postDelayed(late, LAST_MS);
  }

  @Override
  public void cancel() {
    active = false;
    partial = "";
    before = List.of();
    handler.removeCallbacksAndMessages(null);
    release();
  }

  private void release() {
    handler.removeCallbacks(late);
    microphone.cancel();
    close(source);
    close(sound);
    source = null;
    sound = null;
    SpeechRecognizer old = recognizer;
    recognizer = null; // What it still says no longer counts.
    if (old != null) old.destroy();
  }

  private void finish(int error) {
    keep(partial);
    cancel();
    listener.finished(wrote ? 0 : error);
  }

  /** Writes a piece for good. */
  private void keep(String text) {
    String value = SpokenText.forLanguage(tag).with(text.isBlank() ? partial : text, true, names).text();
    partial = "";
    if (value.isBlank()) return;
    wrote = true;
    unclear = 0;
    silent.remove(engines.get(engine));
    listener.piece(value);
  }

  /** The recognizer itself failed: once more, then the next one. */
  private void trouble(int error) {
    if (!active) return;
    keep(partial);
    if (stopping) {
      finish(0);
      return;
    }
    if (!retried && SpeechEnginePolicy.passing(error)) retried = true;
    else if (engine + 1 < engines.size()) {
      engine++;
      retried = false;
    } else {
      finish(error);
      return;
    }
    release();
    listener.status(context.getString(R.string.connecting));
    handler.postDelayed(() -> listen(true), RETRY_MS);
  }

  /** The recognizer has heard nothing for a while, or nothing it understood. */
  private void silence(int error, boolean spoke) {
    boolean heard = spoke || !partial.isBlank();
    keep(partial);
    if (stopping || (!heard && wrote)) finish(0);
    else if (feeding) {
      // A whole session has passed without a word. If there was a voice in our recording that the
      // recognizer did not even notice, or Android muted us, let it use its own microphone.
      if (heard || !(microphone.heard() || microphone.mute())) finish(error);
      else {
        unfed.add(engines.get(engine));
        again();
      }
    } else if (heard && ++unclear < UNCLEAR_MAX) again();
    else {
      if (!heard) silent.add(engines.get(engine));
      finish(error);
    }
  }

  /** The recognizer has ended a piece; the user has not ended dictation. */
  private void again() {
    retried = false;
    boolean anew = feeding;
    if (anew) release();
    handler.post(() -> {
      if (active) listen(anew);
    });
  }

  /** The likeliest of the texts that a recognizer offers, or "". */
  private static String first(Bundle results) {
    List<String> texts = results == null ? null : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
    return texts == null || texts.isEmpty() || texts.get(0) == null ? "" : texts.get(0);
  }

  /** What a recognizer says. One that was let go of may still have something to say, which no longer counts. */
  private final class Answers implements RecognitionListener {
    private final SpeechRecognizer from;
    private boolean spoke;

    Answers(SpeechRecognizer from) {
      this.from = from;
    }

    private boolean current() {
      return active && from == recognizer;
    }

    @Override
    public void onReadyForSpeech(Bundle params) {
      android.util.Log.i(TAG, "Ready for speech; current=" + current());
      if (!current()) return;
      // It has an end of the pipe of its own by now. As long as ours is open too, Android sees somebody who may still
      // read, and a recording would wait in vain for room in the pipe of a recognizer that is gone.
      close(source);
      source = null;
      if (!stopping) handler.removeCallbacks(late);
      spoke = false;
      if (!notified) {
        notified = true;
        listener.ready();
      }
      if (!stopping) listener.status(context.getString(R.string.listening));
    }

    @Override
    public void onBeginningOfSpeech() {
      spoke = true;
    }

    @Override
    public void onRmsChanged(float loudness) {}

    @Override
    public void onBufferReceived(byte[] pcm) {}

    @Override
    public void onEndOfSpeech() {
      // In a session with many pieces this is only a pause.
      if (current() && !feeding) listener.status(context.getString(R.string.processing));
    }

    @Override
    public void onError(int error) {
      android.util.Log.w(TAG, "Recognition error=" + error + "; current=" + current());
      if (!current()) return;
      handler.removeCallbacks(late);
      if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        silence(error, spoke);
      else trouble(error);
    }

    @Override
    public void onResults(Bundle results) {
      android.util.Log.i(TAG, "Final result received; current=" + current());
      if (!current()) return;
      handler.removeCallbacks(late);
      keep(first(results));
      if (stopping) finish(0);
      else again();
    }

    @Override
    public void onPartialResults(Bundle results) {
      String text = current() ? first(results) : "";
      if (text.isBlank()) return; // An empty update must not wipe what was heard.
      partial = text;
      listener.partial(SpokenText.forLanguage(tag).with(text, false, names).text());
    }

    @Override
    public void onSegmentResults(Bundle results) {
      android.util.Log.i(TAG, "Piece received; current=" + current());
      if (current()) keep(first(results));
    }

    @Override
    public void onEndOfSegmentedSession() {
      android.util.Log.i(TAG, "End of session; current=" + current());
      if (!current()) return;
      handler.removeCallbacks(late);
      if (wrote || !partial.isBlank()) finish(0);
      else silence(SpeechRecognizer.ERROR_SPEECH_TIMEOUT, false);
    }

    @Override
    public void onEvent(int type, Bundle params) {}
  }
}
