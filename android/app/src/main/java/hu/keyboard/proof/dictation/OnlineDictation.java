// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import android.util.Log;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import hu.keyboard.proof.MicPermissionActivity;
import hu.keyboard.proof.R;

/**
 * Dictation through Google's live transcription model, with the user's own API key. The words
 * appear while they are spoken, and the model corrects them until the speaker pauses. It writes every
 * word as spoken: its smart mode, which edits, also rewords. What the speaker corrects ("Jimmy, not
 * Gemini") is carried out here if it is that plain, and otherwise by a text model that may only use
 * words that were said.
 *
 * <p>This is the only class that uses the network. It sends the sound of the microphone while
 * dictation is on, the languages it is in, and dictated text to look for corrections in it; nothing
 * that is typed.
 */
public final class OnlineDictation implements Speech {
  /** Reasons to go on with the phone's recognizer; other errors are {@link SpeechRecognizer}'s. */
  public static final int NO_CONNECTION = -1, KEY_REFUSED = -2, LIMIT_REACHED = -3, NO_MICROPHONE = -4, BUSY = -5;

  public static final String CORRECT = "online_smart";
  private static final String TAG = "OnlineDictation";
  /** The second one is older and steps in while the first is overloaded. */
  private static final List<String> MODELS =
      List.of("models/gemini-transcribe-live-1", "models/gemini-3.5-transcribe-live");
  private static final String HOST = "https://generativelanguage.googleapis.com";
  private static final String EDITS = HOST + "/v1beta/";
  /** Text models that carry out corrections, the better one first; the other steps in for it. */
  private static final List<String> EDITORS =
      List.of("models/gemini-3.5-flash-lite", "models/gemini-3.1-flash-lite");
  private static final String LIVE =
      HOST + "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";

  /** How long the connection may take before the phone's recognizer steps in. */
  private static final int CONNECT_MS = 6000;
  /** How long nobody may speak before dictation ends. */
  private static final int QUIET_MS = 15000;
  /**
   * After the user stops: how long to wait for the last words, for the first sign of any when all
   * else is settled, and for more after some came.
   */
  private static final int LAST_MS = 4000, SIGN_MS = 1300, MORE_MS = 450;
  /**
   * How long a text model may take, when to ask the other one as well, and how long to wait for
   * them after the user stops.
   */
  private static final int LOOK_MS = 6000, HEDGE_MS = 1300, LOOKS_MS = 5000;
  /** How long to leave a text model alone after its limit is reached. */
  private static final int REST_MS = 45 * 1000;
  /**
   * Google sometimes gives no words for a voice, or not even a sign that it hears one. A new
   * connection does. So many pieces of sound are a voice, not a click.
   */
  private static final int STUCK_MS = 3000, VOICES = 4;
  /** A microphone that Android has muted gives no noise at all, not even that of a quiet room. */
  private static final int MUTE_MS = 2500;
  /** Google ends a session after ten minutes; a long text is written for good now and then. */
  private static final int SESSION_MS = 8 * 60 * 1000, SESSION_LETTERS = 3000;
  /**
   * Pauses before each new try when the connection breaks; what is said meanwhile is sent then. So
   * many breaks without any settled words in between are the end.
   */
  private static final int[] RECONNECT_MS = {300, 800, 1500, 3000};
  private static final int OVERLOAD_MS = 10 * 60 * 1000;

  private final Context context;
  private final Dictation.Listener listener;
  private final Microphone microphone;
  private final OkHttpClient client;
  private final String url, edits;
  private final Predicate<String> names;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable slow = () -> lost(NO_CONNECTION);
  private final Runnable last = () -> finish(0);
  private final Runnable watch = this::watch;

  private String key;
  private List<String> languages = List.of();
  private boolean correct, active, stopping, wrote, spoken;
  /** Whether a new connection was tried because the last one gave no words. */
  private boolean retried;
  private int reconnects, model;
  private long started, lastVoice, overloaded = -OVERLOAD_MS;
  private LiveTranscript transcript;
  /** The text that the last dictation wrote, for the next one to go on from. */
  private LiveTranscript previous;
  private Session session;

  // The tape, and what guards it: it is shared with the recording thread.
  private final Tape tape = new Tape();
  private Session live;
  /** The recording that counts. The last one may still have something to say after this one has begun. */
  private Sound sound;
  /** Whether the session has got any sound; it waits for a voice. */
  private boolean begun;
  private boolean ended;
  /** Pieces with a voice since Google's last sign of one, and when there were enough of them. */
  private int voices;
  private long unanswered;
  private List<byte[]> unheard = List.of();

  /** The look at the text that is under way, and the text at the last one. */
  private Look look;
  private String seen = "";
  private final long[] rest = new long[EDITORS.size()];

  /** @param names tells names, which keep their capital; see {@link SpokenText} */
  public OnlineDictation(Context context, Dictation.Listener listener, Predicate<String> names) {
    this(
        context,
        listener,
        names,
        new Microphone(context),
        google()
            .connectTimeout(CONNECT_MS, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build(),
        LIVE,
        EDITS);
  }

  /** Connections that carry the key. They stay with Google: a redirect would take the key to another server. */
  static OkHttpClient.Builder google() {
    return new OkHttpClient.Builder().followRedirects(false);
  }

  public OnlineDictation(
      Context context,
      Dictation.Listener listener,
      Predicate<String> names,
      Microphone microphone,
      OkHttpClient client,
      String url,
      String edits) {
    this.context = context;
    this.listener = listener;
    this.microphone = microphone;
    this.client = client;
    this.url = url;
    this.edits = edits;
    this.names = names;
    transcript = new LiveTranscript(names);
  }

  @Override
  public boolean active() {
    return active;
  }

  /**
   * Starts to record at once; what is said before the connection stands is sent then.
   *
   * @param languages BCP 47 locales such as vi-VN that the user may speak, likeliest first
   * @param correct whether to carry out spoken corrections
   * @param goOn whether the text of the last dictation still stands before the cursor, so that it can
   *     be corrected and added to
   */
  public void start(String key, List<String> languages, boolean correct, boolean goOn) {
    MicPermissionActivity.requireConsent(context);
    cancel();
    this.key = key;
    this.languages = languages;
    String primary = languages.isEmpty() ? "" : languages.get(0);
    this.correct = correct && supportsCorrections(primary);
    transcript = this.correct && goOn && previous != null ? previous : new LiveTranscript(names, primary);
    previous = null;
    seen = transcript.whole();
    active = true;
    stopping = wrote = spoken = retried = false;
    reconnects = 0;
    started = lastVoice = SystemClock.elapsedRealtime();
    // After an overload, the model that stepped in begins for a while.
    if (started - overloaded > OVERLOAD_MS) model = 0;
    Sound recording = new Sound();
    synchronized (tape) {
      sound = recording;
      tape.clear();
      ended = false;
      voices = 0;
    }
    if (!microphone.start(recording)) {
      finish(NO_MICROPHONE);
      return;
    }
    listener.ready();
    listener.status(context.getString(R.string.listening));
    connect();
    handler.postDelayed(watch, 1000);
  }

  private void connect() {
    session = new Session();
    handler.removeCallbacks(slow);
    handler.postDelayed(slow, CONNECT_MS);
    session.open();
  }

  @Override
  public void stop() {
    if (!active) return;
    if (stopping) {
      finish(0);
      return;
    }
    stopping = true;
    listener.status(context.getString(R.string.processing));
    microphone.stop();
    // Without a connection yet, the sound is still to be sent.
    if (session == null || !session.ready) handler.postDelayed(last, LAST_MS + CONNECT_MS);
    else if (transcript.open() || session.speaking) handler.postDelayed(last, LAST_MS);
    else handler.postDelayed(last, look != null ? LOOKS_MS : answered() ? SIGN_MS : LAST_MS);
  }

  /** Whether the last dictation can go on, if its text still stands before the cursor. */
  public boolean canGoOn() {
    return previous != null;
  }

  public static boolean supportsCorrections(String language) {
    return Correction.supported(language);
  }

  /** Forgets the text of the last dictation, which no other text field may go on from. */
  public void forget() {
    previous = null;
  }

  /** Whether the user has stopped the last dictation, so that nobody may listen on. */
  public boolean stopped() {
    return stopping;
  }

  /**
   * Neither what was said nor the key stays here once dictation is over, but for the text that the next one may go on
   * from; see {@link #forget}.
   */
  @Override
  public void cancel() {
    active = false;
    transcript = new LiveTranscript(names);
    seen = "";
    synchronized (tape) {
      sound = null;
      tape.clear();
    }
    unheard = List.of();
    handler.removeCallbacksAndMessages(null);
    microphone.cancel();
    hangUp();
    stopLooking();
    key = null;
  }

  /** Whether the last dictation has left neither its sound nor an unfinished text nor the key here, for tests. */
  boolean forgotten() {
    synchronized (tape) {
      boolean text = transcript.open() || !transcript.whole().isEmpty() || !seen.isEmpty();
      return tape.pieces().isEmpty() && unheard.isEmpty() && key == null && !text;
    }
  }

  private void stopLooking() {
    if (look != null) look.cancel();
    look = null;
  }

  private void hangUp() {
    synchronized (tape) {
      live = null;
    }
    if (session != null) session.close();
    session = null;
  }

  private void finish(int error) {
    if (!active) return;
    boolean guessed = transcript.open();
    keep();
    // Without the model the phone's recognizer goes on, also in the middle of a text. Whoever has stopped and got
    // some text needs no other one.
    boolean goOn = error < 0 && (!stopping || !wrote);
    List<byte[]> left = List.of();
    synchronized (tape) {
      sound = null;
      // The last guess has been written, so nobody must hear its words again.
      if (goOn && !guessed) left = tape.pieces();
    }
    cancel();
    unheard = left;
    listener.finished(goOn || !wrote ? error : 0);
  }

  /** Hands over what was said and not written, once the phone's recognizer has to take over. */
  public List<byte[]> unheard() {
    List<byte[]> sound = unheard;
    unheard = List.of();
    return sound;
  }

  /** Writes the text so far for good. */
  private void keep() {
    stopLooking(); // Its answer would be about a text that is no longer open.
    String text = transcript.text();
    // A guess that was never settled is no text to go on from.
    previous = languages.isEmpty() || !supportsCorrections(languages.get(0)) || transcript.open() || text.isBlank()
        ? null : transcript;
    transcript = new LiveTranscript(names);
    seen = "";
    if (text.isBlank()) return;
    if (spoken) wrote = true;
    listener.piece(text);
  }

  /** The connection is gone or never stood. */
  private void lost(int reason) {
    if (!active) return;
    Log.w(TAG, "Connection lost: " + reason + ", reconnects " + reconnects);
    // Without any connection at the start, the phone's recognizer had better step in at once; an
    // overloaded model gets one more chance, and the other model two.
    int tries = spoken ? RECONNECT_MS.length : reason == BUSY ? 3 : stopping ? 1 : 0;
    if ((reason != BUSY && reason != NO_CONNECTION) || reconnects >= tries) {
      finish(reason);
      return;
    }
    if (reason == BUSY) {
      model = (model + 1) % MODELS.size();
      overloaded = SystemClock.elapsedRealtime();
    }
    hangUp();
    handler.removeCallbacks(slow);
    if (!stopping) listener.status(context.getString(R.string.connecting));
    else {
      handler.removeCallbacks(last);
      handler.postDelayed(last, LAST_MS + CONNECT_MS);
    }
    handler.postDelayed(this::connect, RECONNECT_MS[reconnects++]);
  }

  /** Carries out the corrections that were spoken: the plain ones at once, others with a text model. */
  private void look() {
    if (!correct) return;
    String whole = transcript.whole();
    transcript.correct(whole, Correction.plain(whole, names));
    if (look == null && Correction.due(transcript.whole(), seen, names)) {
      look = new Look();
      look.ask();
    }
  }

  /**
   * One look at the text. The text models are often overloaded, so the second one is asked as well
   * when the first takes long or fails, and whoever answers first wins.
   */
  private final class Look {
    final String whole = transcript.whole();
    final int from = Correction.start(whole);
    final String part = whole.substring(from);
    final List<String> heard = transcript.pieces();
    final List<Call> calls = new ArrayList<>();
    private final Runnable next = this::ask;
    private int asked, open;

    /** Asks the next model that is not resting, both of them twice at most. */
    void ask() {
      handler.removeCallbacks(next);
      int editor = -1;
      while (editor < 0 && asked < 2 * EDITORS.size()) {
        int turn = asked++ % EDITORS.size();
        if (SystemClock.elapsedRealtime() >= rest[turn]) editor = turn;
      }
      if (editor < 0) {
        if (open == 0) done(null);
        return;
      }
      open++;
      int turn = editor;
      Request request =
          new Request.Builder()
              .url(edits + EDITORS.get(editor) + ":generateContent")
              .header("x-goog-api-key", key)
              .post(RequestBody.create(question(heard, part), MediaType.get("application/json")))
              .build();
      Call call = client.newBuilder().callTimeout(LOOK_MS, TimeUnit.MILLISECONDS).build().newCall(request);
      calls.add(call);
      call.enqueue(
          new Callback() {
            @Override
            public void onFailure(Call call, IOException error) {
              handler.post(() -> answered(turn, NO_CONNECTION, null));
            }

            @Override
            public void onResponse(Call call, Response response) {
              try (response) {
                String answer = response.isSuccessful() ? answer(response.body().string()) : null;
                int error = response.isSuccessful() ? 0 : reason(response.code(), "");
                handler.post(() -> answered(turn, error, answer));
              } catch (IOException error) {
                handler.post(() -> answered(turn, NO_CONNECTION, null));
              }
            }
          });
      handler.postDelayed(next, HEDGE_MS);
    }

    private void answered(int editor, int error, String answer) {
      if (look != this || !active) return;
      open--;
      if (error == LIMIT_REACHED) rest[editor] = SystemClock.elapsedRealtime() + REST_MS;
      if (answer != null && Correction.plausible(part, heard, answer)) done(answer);
      else {
        Log.w(TAG, "No answer on corrections: " + error);
        ask();
      }
    }

    private void done(String answer) {
      cancel();
      look = null;
      String fixed = answer == null ? whole : (whole.substring(0, from) + answer).strip();
      seen = transcript.correct(whole, fixed) ? fixed : whole;
      look(); // The speaker may have gone on meanwhile.
      listener.partial(transcript.text());
      if (stopping && session != null) session.soon();
    }

    void cancel() {
      handler.removeCallbacks(next);
      for (Call call : calls) call.cancel();
    }
  }

  private static String question(List<String> heard, String text) {
    try {
      JSONObject schema =
          new JSONObject()
              .put("type", "OBJECT")
              .put("properties", new JSONObject().put("text", new JSONObject().put("type", "STRING")))
              .put("required", new JSONArray(List.of("text")));
      String input = new JSONObject().put("heard", new JSONArray(heard)).put("text", text).toString();
      return new JSONObject()
          .put("systemInstruction", parts(Correction.INSTRUCTION))
          .put("contents", new JSONArray().put(parts(input).put("role", "user")))
          .put(
              "generationConfig",
              new JSONObject()
                  .put("temperature", 0)
                  .put("maxOutputTokens", 2048)
                  .put("responseMimeType", "application/json")
                  .put("responseSchema", schema))
          .toString();
    } catch (JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static JSONObject parts(String text) throws JSONException {
    return new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", text)));
  }

  /** The text in an answer, or null when there is none. */
  private static String answer(String response) {
    try {
      JSONObject first = new JSONObject(response).getJSONArray("candidates").getJSONObject(0);
      if (!first.optString("finishReason", "STOP").equals("STOP")) return null; // Cut off.
      String text = first.getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text");
      return new JSONObject(text).getString("text").strip();
    } catch (JSONException unreadable) {
      return null;
    }
  }

  private void watch() {
    if (!active) return;
    long now = SystemClock.elapsedRealtime();
    if (session != null && session.ready && session.stall.seen(session.socket.queueSize())) {
      lost(NO_CONNECTION);
      if (!active) return;
    }
    if (session != null && session.stuck() && !retried) {
      Log.w(TAG, "No words for a voice");
      retried = true;
      if (stopping) handler.removeCallbacks(last);
      if (stopping) handler.postDelayed(last, LAST_MS + CONNECT_MS);
      hangUp();
      connect();
    }
    if (!stopping) {
      if (!spoken && now - started > MUTE_MS && microphone.mute()) {
        finish(NO_MICROPHONE);
        return;
      }
      // Without a connection nobody can tell whether the user is silent.
      if (session == null || !session.ready) lastVoice = now;
      if (now - lastVoice > QUIET_MS) {
        if (spoken) stop();
        else finish(SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
        return;
      }
    }
    handler.postDelayed(watch, 1000);
  }

  /** Whether Google has noticed every voice so far. */
  private boolean answered() {
    synchronized (tape) {
      return voices < VOICES;
    }
  }

  private void voice() {
    lastVoice = SystemClock.elapsedRealtime();
    spoken = true;
    synchronized (tape) {
      voices = 0;
    }
    if (stopping) handler.removeCallbacks(last);
    if (stopping) handler.postDelayed(last, LAST_MS);
  }

  /** The microphone's end, on the recording thread. */
  private final class Sound implements Microphone.Sink {
    @Override
    public void sound(byte[] pcm) {
      synchronized (tape) {
        if (sound != this) return;
        tape.add(pcm);
        if (tape.standsOut(pcm) && ++voices == VOICES) unanswered = SystemClock.elapsedRealtime();
        if (live != null && begun) live.send(pcm);
        else if (live != null) live.sendTape();
      }
    }

    @Override
    public void end() {
      synchronized (tape) {
        if (sound != this) return;
        ended = true;
        if (live != null) live.sendTape();
      }
    }
  }

  /** One connection. Google allows ten minutes each. */
  private final class Session extends WebSocketListener {
    private final long opened = SystemClock.elapsedRealtime();
    private WebSocket socket;
    private final Stall stall = new Stall();
    private boolean ready, speaking, leaving;
    /** When the voice began that is heard now, or its last words came. */
    private long since;
    /** The places on the tape where this session begins, and where the last words ended. */
    private volatile long from, quiet;

    void open() {
      socket =
          client.newWebSocket(
              new Request.Builder().url(url).header("x-goog-api-key", key).build(), this);
    }

    void close() {
      if (!socket.close(1000, null)) socket.cancel();
      // A server that does not answer must not keep the line open.
      handler.postDelayed(socket::cancel, 2000);
    }

    void send(byte[] pcm) {
      socket.send(
          "{\"realtimeInput\":{\"audio\":{\"data\":\""
              + Base64.getEncoder().encodeToString(pcm)
              + "\",\"mimeType\":\"audio/pcm;rate=" + Microphone.RATE + "\"}}}");
    }

    /** Sends what is on the tape once there is a voice, and the end when that has come. */
    void sendTape() {
      if (!begun) {
        int lead = tape.skipSilence();
        begun = lead >= 0 || ended;
        if (!begun) return;
        // Someone who speaks at once: the recognizer needs a moment of silence, though not a long one.
        int missing = lead < 0 ? 0 : Tape.LEAD - lead;
        from = quiet = tape.start() - (long) missing * Microphone.CHUNK;
        for (int i = 0; i < missing; i++) send(new byte[Microphone.CHUNK]);
        for (byte[] pcm : tape.pieces()) send(pcm);
      }
      if (ended) socket.send("{\"realtimeInput\":{\"audioStreamEnd\":true}}");
    }

    private boolean current() {
      return active && session == this;
    }

    boolean stuck() {
      long now = SystemClock.elapsedRealtime();
      synchronized (tape) {
        return ready && (speaking ? now - since > STUCK_MS : voices >= VOICES && now - unanswered > STUCK_MS);
      }
    }

    @Override
    public void onOpen(WebSocket socket, Response response) {
      handler.post(() -> {
        if (current()) socket.send(setup(MODELS.get(model), languages));
      });
    }

    @Override
    public void onMessage(WebSocket socket, String text) {
      handler.post(() -> {
        if (current()) read(text);
      });
    }

    @Override
    public void onMessage(WebSocket socket, ByteString bytes) {
      onMessage(socket, bytes.utf8());
    }

    @Override
    public void onClosing(WebSocket socket, int code, String reason) {
      socket.close(1000, null);
      gone(reason(code, reason), code + " " + reason);
    }

    @Override
    public void onFailure(WebSocket socket, Throwable error, Response response) {
      int reason = response == null ? NO_CONNECTION : reason(response.code(), "");
      gone(reason, (response == null ? "" : response.code() + " ") + error.getClass().getSimpleName());
    }

    private void gone(int reason, String detail) {
      handler.post(() -> {
        if (!current()) return;
        Log.w(TAG, "Closed: " + detail);
        lost(reason);
      });
    }

    private void read(String message) {
      JSONObject json;
      try {
        json = new JSONObject(message);
      } catch (JSONException unreadable) {
        return;
      }
      if (json.has("setupComplete")) begin();
      if (json.has("goAway")) leaving = true;
      JSONObject content = json.optJSONObject("serverContent");
      if (content != null) hear(content);
      JSONObject activity = json.optJSONObject("voiceActivity");
      if (activity != null) {
        speaking = activity.optString("type").equals("ACTIVITY_START");
        since = SystemClock.elapsedRealtime();
        if (speaking) voice();
        else {
          quiet = from + place(activity.optString("audioOffset"));
          settled();
          if (transcript.open()) return;
          if (stopping) soon();
          else renew();
        }
      }
    }

    private void hear(JSONObject content) {
      JSONObject settled = content.optJSONObject("inputTranscription");
      if (settled != null) {
        voice();
        reconnects = 0;
        retried = false;
        since = SystemClock.elapsedRealtime();
        transcript.settle(settled.isNull("text") ? "" : settled.optString("text"));
        look();
        listener.partial(transcript.text());
        settled();
        if (stopping) soon();
      }
      JSONObject guess = content.optJSONObject("interimInputTranscription");
      if (guess != null && !guess.isNull("text") && !guess.optString("text").isBlank()) {
        voice();
        since = SystemClock.elapsedRealtime();
        transcript.hear(guess.optString("text"));
        listener.partial(transcript.text());
      }
    }

    /** The words up to the last pause stand, so their sound need not be heard again. */
    private void settled() {
      if (transcript.open()) return;
      synchronized (tape) {
        tape.forget(quiet);
      }
    }

    /** The model listens: send what was said meanwhile, and what the last session left unsettled. */
    private void begin() {
      Log.i(TAG, "Listening after " + (SystemClock.elapsedRealtime() - opened) + " ms");
      ready = true;
      handler.removeCallbacks(slow);
      synchronized (tape) {
        live = this;
        begun = false;
        // Google hears a voice from before the connection stood only now, and gets its time to answer.
        if (voices >= VOICES) unanswered = SystemClock.elapsedRealtime();
        sendTape();
      }
      if (!stopping) listener.status(context.getString(R.string.listening));
      else {
        handler.removeCallbacks(last);
        handler.postDelayed(last, LAST_MS);
      }
    }

    /** The last words are here; more may follow if the user spoke on. */
    private void soon() {
      handler.removeCallbacks(last);
      handler.postDelayed(last, speaking ? LAST_MS : look != null ? LOOKS_MS : MORE_MS);
    }

    /** Changes to a new session at a pause, before this one ends or its text gets too long. */
    private void renew() {
      boolean old = SystemClock.elapsedRealtime() - opened > SESSION_MS;
      boolean full = transcript.text().length() > SESSION_LETTERS;
      if (!leaving && !old && !full) return;
      if (full) keep();
      hangUp();
      connect();
    }
  }

  /**
   * Tells a network that has stalled from one that is busy: sound that is played again after a break
   * waits in a long queue too, but that gets shorter.
   */
  public static final class Stall {
    /** Bytes that wait: some five seconds of sound. */
    public static final int LONG = 200_000;
    public static final int SECONDS = 5;

    private long before;
    private int still;

    /** Looks at the queue once a second. */
    public boolean seen(long queue) {
      still = queue > LONG && queue >= before ? still + 1 : 0;
      before = queue;
      return still >= SECONDS;
    }
  }

  /** Bytes of sound in a time such as "10.200s". */
  static long place(String time) {
    try {
      return Math.round(Double.parseDouble(time.replace("s", "")) * Microphone.RATE) * 2;
    } catch (NumberFormatException none) {
      return 0;
    }
  }

  static String setup(String model, List<String> languages) {
    try {
      return new JSONObject()
          .put(
              "setup",
              new JSONObject()
                  .put("model", model)
                  .put(
                      "generationConfig",
                      new JSONObject().put("responseModalities", new JSONArray(List.of("TEXT"))))
                  .put(
                      "inputAudioTranscription",
                      new JSONObject().put("languageCodes", new JSONArray(languages))))
          .toString();
    } catch (JSONException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** Why Google ended the connection: an HTTP status before it stood, a close code after. */
  static int reason(int code, String text) {
    String reason = text.toLowerCase(java.util.Locale.ROOT);
    if (code == 429 || reason.contains("quota") || reason.contains("rate limit")) return LIMIT_REACHED;
    if (code == 400 || code == 401 || code == 403 || reason.contains("api key") || reason.contains("permission"))
      return KEY_REFUSED;
    return code == 1011 || code == 1013 || code >= 500 && code < 600 ? BUSY : NO_CONNECTION;
  }

  /** Asks Google whether it takes the key: 0, or the reason why not, on the main thread. */
  public static void check(String key, IntConsumer result) {
    Handler handler = new Handler(Looper.getMainLooper());
    Request request =
        new Request.Builder().url(HOST + "/v1beta/" + MODELS.get(0)).header("x-goog-api-key", key).build();
    google()
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
        .newCall(request)
        .enqueue(
            new Callback() {
              @Override
              public void onFailure(Call call, IOException error) {
                handler.post(() -> result.accept(NO_CONNECTION));
              }

              @Override
              public void onResponse(Call call, Response response) {
                try (response) {
                  int code = response.isSuccessful() ? 0 : reason(response.code(), "");
                  handler.post(() -> result.accept(code));
                }
              }
            });
  }
}
