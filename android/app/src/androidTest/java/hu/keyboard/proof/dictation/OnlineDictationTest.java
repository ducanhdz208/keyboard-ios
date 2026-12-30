// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import hu.keyboard.proof.MicPermissionActivity;

/** Plays Google: every connection of the keyboard is one {@link Line} that the test answers on. */
@RunWith(AndroidJUnit4.class)
public final class OnlineDictationTest {
  private static final String KEY = "AQ.synthetic-key-for-a-synthetic-server-000";

  private MockWebServer server, elsewhere;
  /** Where the server sends everybody, if anywhere. */
  private volatile HttpUrl away;
  private OnlineDictation dictation;
  private SharedPreferences prefs;
  private final BlockingQueue<Line> lines = new LinkedBlockingQueue<>();
  /** What the text models are asked, and what they answer. */
  private final BlockingQueue<JSONObject> questions = new LinkedBlockingQueue<>();
  private final BlockingQueue<MockResponse> answers = new LinkedBlockingQueue<>();
  private final List<String> editors = Collections.synchronizedList(new ArrayList<>());
  private final FakeMicrophone microphone = new FakeMicrophone();
  private volatile String shown = "";
  private final List<String> written = Collections.synchronizedList(new ArrayList<>());
  private volatile Integer end;

  /** One connection, seen from Google's side. */
  private static final class Line extends WebSocketListener {
    final CountDownLatch open = new CountDownLatch(1);
    final BlockingQueue<JSONObject> setups = new LinkedBlockingQueue<>();
    final List<Integer> sound = Collections.synchronizedList(new ArrayList<>());
    volatile boolean ended;
    volatile WebSocket socket;

    @Override
    public void onOpen(WebSocket socket, Response response) {
      this.socket = socket;
      open.countDown();
    }

    @Override
    public void onMessage(WebSocket socket, String text) {
      try {
        JSONObject json = new JSONObject(text);
        if (json.has("setup")) setups.add(json.getJSONObject("setup"));
        JSONObject input = json.optJSONObject("realtimeInput");
        if (input == null) return;
        if (input.optBoolean("audioStreamEnd")) ended = true;
        JSONObject audio = input.optJSONObject("audio");
        if (audio == null) return;
        assertEquals("audio/pcm;rate=16000", audio.getString("mimeType"));
        byte[] pcm = Base64.getDecoder().decode(audio.getString("data"));
        if (Microphone.peak(pcm) > 0) sound.add((int) pcm[0]); // Not the silence that is put before a voice.
      } catch (JSONException broken) {
        throw new AssertionError(broken);
      }
    }

    @Override
    public void onClosing(WebSocket socket, int code, String reason) {
      socket.close(1000, null);
    }

    void say(String json) {
      assertTrue(socket.send(json));
    }

    void guess(String text) {
      say(guessed(text));
    }

    /** A guess that crosses with the end of the connection, which may come too late to be sent. */
    void lateGuess(String text) {
      socket.send(guessed(text));
    }

    private static String guessed(String text) {
      return "{\"serverContent\":{\"interimInputTranscription\":{\"text\":\"" + text + "\"}}}";
    }

    /** Settles the text; the words end at this many seconds of the connection's sound. */
    void settle(String text, String at) {
      say("{\"serverContent\":{\"inputTranscription\":{\"text\":\"" + text + "\"}}}");
      say("{\"voiceActivity\":{\"type\":\"ACTIVITY_END\",\"audioOffset\":\"" + at + "\"}}");
    }
  }

  private static final class FakeMicrophone extends Microphone {
    private volatile Sink sink;
    private int number;

    FakeMicrophone() {
      super(InstrumentationRegistry.getInstrumentation().getTargetContext());
    }

    @Override
    boolean start(Sink sink) {
      this.sink = sink;
      return true;
    }

    @Override
    void stop() {
      Sink old = sink;
      sink = null;
      if (old != null) old.end();
    }

    @Override
    void cancel() {
      sink = null;
    }

    @Override
    boolean mute() {
      return false;
    }

    /** Records pieces of 100 ms with a voice, numbered in their first byte. */
    void record(int pieces) throws IOException {
      record(pieces, 0x30);
    }

    void record(int pieces, int loudness) throws IOException {
      for (int i = 0; i < pieces; i++) {
        byte[] pcm = new byte[CHUNK];
        pcm[0] = (byte) number++;
        pcm[101] = (byte) loudness;
        sink.sound(pcm);
      }
    }
  }

  @Before
  public void serve() throws Exception {
    Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    prefs = target.getSharedPreferences("online-test-" + System.nanoTime(), 0);
    prefs.edit().putBoolean(MicPermissionActivity.CONSENT_KEY, true).commit();
    Context context = new ContextWrapper(target) {
      @Override
      public SharedPreferences getSharedPreferences(String name, int mode) {
        return prefs;
      }
    };
    HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName("localhost").build();
    var identity = new HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory();
    server = new MockWebServer();
    server.useHttps(identity, false);
    elsewhere = new MockWebServer();
    elsewhere.useHttps(identity, false);
    server.setDispatcher(new okhttp3.mockwebserver.Dispatcher() {
      @Override
      public MockResponse dispatch(RecordedRequest request) {
        assertEquals(KEY, request.getHeader("x-goog-api-key"));
        assertFalse("The key must not stand in an address", request.getPath().contains(KEY));
        if (away != null) return new MockResponse().setResponseCode(307).setHeader("Location", away);
        if (request.getPath().endsWith(":generateContent")) {
          editors.add(request.getPath());
          try {
            JSONObject body = new JSONObject(request.getBody().readUtf8());
            String text = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text");
            questions.add(new JSONObject(text));
          } catch (JSONException broken) {
            throw new AssertionError(broken);
          }
          MockResponse answer = answers.poll();
          return answer == null ? new MockResponse().setResponseCode(503) : answer;
        }
        Line line = new Line();
        lines.add(line);
        return new MockResponse().withWebSocketUpgrade(line);
      }
    });
    String url = server.url("/live").newBuilder().host("localhost").build().toString();
    HandshakeCertificates trust =
        new HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate()).build();
    OkHttpClient client =
        OnlineDictation.google().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager()).build();
    Dictation.Listener listener = new Dictation.Listener() {
      public void status(String value) {}
      public void partial(String text) { shown = text; }
      public void piece(String text) { written.add(text); shown = ""; }
      public void finished(int error) { end = error; }
    };
    String edits = server.url("/edits/").newBuilder().host("localhost").build().toString();
    main(() ->
        dictation =
            new OnlineDictation(context, listener, "Jimmy Gemini"::contains, microphone, client, url, edits));
  }

  @After
  public void close() throws Exception {
    main(() -> dictation.cancel());
    server.shutdown();
    elsewhere.shutdown();
  }

  private static void main(Runnable action) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
  }

  private static void await(String what, BooleanSupplier done) {
    long deadline = SystemClock.uptimeMillis() + 8000;
    while (!done.getAsBoolean()) {
      assertTrue("Timed out: " + what, SystemClock.uptimeMillis() < deadline);
      SystemClock.sleep(10);
    }
  }

  private void start(boolean smart) {
    main(() -> dictation.start(KEY, List.of("vi-VN", "en-US"), smart, false));
  }

  private static MockResponse answer(String text) throws JSONException {
    JSONObject part = new JSONObject().put("text", new JSONObject().put("text", text).toString());
    JSONObject content = new JSONObject().put("parts", new org.json.JSONArray().put(part));
    JSONObject first = new JSONObject().put("content", content).put("finishReason", "STOP");
    return new MockResponse().setBody(new JSONObject().put("candidates", new org.json.JSONArray().put(first)).toString());
  }

  /** A dictation in which the speaker pauses in the middle of a correction. */
  private Line gemini() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Hello, I am Gemini. I mean,");
    google.settle("Hello, I am Gemini. I mean,", "1.000s");
    google.guess(" Jimmy.");
    google.settle(" Jimmy.", "2.000s");
    return google;
  }

  private Line line() throws Exception {
    Line line = lines.poll(8, TimeUnit.SECONDS);
    assertNotNull("No connection", line);
    assertTrue(line.open.await(5, TimeUnit.SECONDS));
    return line;
  }

  private static JSONObject setup(Line line) throws Exception {
    JSONObject setup = line.setups.poll(5, TimeUnit.SECONDS);
    assertNotNull("No setup", setup);
    return setup;
  }

  @Test
  public void laterWordsCorrectEarlierOnesAndNothingSaidEarlyIsLost() throws Exception {
    start(true);
    microphone.record(3); // Said before the connection stands.
    Line google = line();
    JSONObject setup = setup(google);
    assertEquals("models/gemini-transcribe-live-1", setup.getString("model"));
    JSONObject options = setup.getJSONObject("inputAudioTranscription");
    assertFalse("Smart mode rewords what was said", options.has("mode"));
    assertEquals("[\"vi-VN\",\"en-US\"]", options.getJSONArray("languageCodes").toString());
    assertTrue("Sound must wait for the model", google.sound.isEmpty());
    google.say("{\"setupComplete\":{}}");
    await("early sound", () -> google.sound.size() == 3);
    microphone.record(2);
    await("all sound", () -> google.sound.equals(List.of(0, 1, 2, 3, 4)));
    google.guess("May mình đi ");
    await("first guess", () -> shown.equals("May mình đi"));
    google.guess("Mai mình đi học ");
    await("better guess", () -> shown.equals("Mai mình đi học"));
    google.settle("Mai mình đi học nhé.", "0.500s");
    await("settled", () -> shown.equals("Mai mình đi học nhé"));
    google.guess(" Nhớ mang sách ");
    await("next words", () -> shown.equals("Mai mình đi học nhé nhớ mang sách"));
    assertTrue("Nothing is final yet", written.isEmpty());
    main(dictation::stop);
    await("end of sound", () -> google.ended);
    google.settle(" Nhớ mang theo sách.", "0.900s");
    await("end", () -> end != null);
    assertEquals(0, (int) end);
    assertEquals(List.of("Mai mình đi học nhé nhớ mang theo sách"), written);
  }

  @Test
  public void aNewConnectionHearsWhatWasNotSettledAndKnowsTheTextSoFar() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    microphone.record(6);
    await("sound", () -> first.sound.size() == 6);
    // Google counts the short silence before the voice too.
    first.settle("Mai mình đi học nhé.", "0.600s");
    first.guess(" Nhớ mang ");
    await("shown", () -> shown.equals("Mai mình đi học nhé nhớ mang"));
    first.socket.close(1011, "This model is currently experiencing high demand.");
    Line second = line();
    JSONObject setup = setup(second);
    assertEquals("The other model steps in", "models/gemini-3.5-transcribe-live", setup.getString("model"));
    microphone.record(1);
    second.say("{\"setupComplete\":{}}");
    // Four pieces are settled; the rest is heard again, then what came meanwhile.
    await("replayed sound", () -> second.sound.equals(List.of(4, 5, 6)));
    assertEquals("What was shown stays meanwhile", "Mai mình đi học nhé nhớ mang", shown);
    second.settle(" Nhớ mang theo sách.", "0.300s");
    await("settled", () -> shown.equals("Mai mình đi học nhé nhớ mang theo sách"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(List.of("Mai mình đi học nhé nhớ mang theo sách"), written);
  }

  @Test
  public void aVoiceWithoutWordsIsHeardOnceMore() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    microphone.record(3);
    first.say("{\"voiceActivity\":{\"type\":\"ACTIVITY_START\"}}");
    Line second = line();
    assertEquals("The same model", "models/gemini-transcribe-live-1", setup(second).getString("model"));
    second.say("{\"setupComplete\":{}}");
    await("replayed sound", () -> second.sound.equals(first.sound));
    second.guess("Mai gặp nhé");
    await("shown", () -> shown.equals("Mai gặp nhé"));
    second.say("{\"voiceActivity\":{\"type\":\"ACTIVITY_START\"}}");
    assertNull("Once is enough", lines.poll(4500, TimeUnit.MILLISECONDS));
    main(dictation::stop);
    second.settle("Mai gặp nhé.", "0.300s");
    await("end", () -> end != null);
    assertEquals(List.of("Mai gặp nhé"), written);
  }

  /** Not even a sign of the voice: the keyboard itself knows that somebody spoke. */
  @Test
  public void aVoiceWithoutAnySignIsHeardOnceMoreEvenAfterTheEnd() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    microphone.record(1, 1);
    microphone.record(5);
    main(dictation::stop);
    Line second = line();
    setup(second);
    assertNull("It must not end meanwhile", end);
    second.say("{\"setupComplete\":{}}");
    await("replayed sound", () -> second.sound.equals(List.of(0, 1, 2, 3, 4, 5)));
    await("end of the sound", () -> second.ended);
    second.guess("Mai gặp nhé");
    second.settle("Mai gặp nhé.", "0.500s");
    await("end", () -> end != null);
    assertEquals(List.of("Mai gặp nhé"), written);
  }

  @Test
  public void anOverloadThatLastsEndsWithTheLastGuess() throws Exception {
    start(true);
    microphone.record(3);
    List<String> models = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      Line google = line();
      models.add(setup(google).getString("model"));
      google.say("{\"setupComplete\":{}}");
      await("sound " + i, () -> google.sound.equals(List.of(0, 1, 2)));
      google.guess("Mai mình đi học ");
      await("guess " + i, () -> shown.equals("Mai mình đi học"));
      google.socket.close(1011, "This model is currently experiencing high demand.");
    }
    await("end", () -> end != null);
    assertEquals(OnlineDictation.BUSY, (int) end);
    assertEquals("Both models had their chance", 2, new HashSet<>(models).size());
    assertEquals(List.of("Mai mình đi học"), written);
    assertTrue("The next recognizer must not write it again", dictation.unheard().isEmpty());
    assertTrue(lines.isEmpty());
  }

  @Test
  public void aLongReplayStaysOnOneConnection() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    first.guess("Mai ");
    await("guess", () -> shown.equals("Mai"));
    first.socket.close(1011, "This model is currently experiencing high demand.");
    Line second = line();
    setup(second);
    microphone.record(300); // Half a minute while nobody listened.
    second.say("{\"setupComplete\":{}}");
    await("all of it", () -> second.sound.size() == 300);
    SystemClock.sleep(2500);
    assertTrue("It must not take the long queue for a dead line", lines.isEmpty());
    assertNull(end);
  }

  @Test
  public void leavesForTheNextConnectionBeforeGoogleHangsUp() throws Exception {
    start(false);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    microphone.record(3);
    await("sound", () -> first.sound.size() == 3);
    first.say("{\"goAway\":{\"timeLeft\":\"30s\"}}");
    first.settle("One two.", "0.400s");
    Line second = line();
    setup(second);
    microphone.record(2);
    second.say("{\"setupComplete\":{}}");
    await("the rest of the sound", () -> second.sound.equals(List.of(2, 3, 4)));
    second.settle(" Three.", "0.100s");
    await("both", () -> shown.equals("One two three"));
  }

  @Test
  public void theKeyFollowsNoRedirect() throws Exception {
    away = elsewhere.url("/live").newBuilder().host("localhost").build();
    start(true);
    await("the end", () -> end != null);
    assertEquals(OnlineDictation.NO_CONNECTION, (int) end);
    away = null;
    Line google = gemini();
    away = elsewhere.url("/edits").newBuilder().host("localhost").build();
    google.guess(" I mean, Linh.");
    google.settle(" I mean, Linh.", "3.000s");
    await("a question", () -> server.getRequestCount() >= 4);
    assertNull("Another server got the key", elsewhere.takeRequest(1, TimeUnit.SECONDS));
  }

  @Test
  public void aRefusedKeyAndASpentLimitEndAtOnce() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.socket.close(1008, "API key not valid. Please pass a valid API key.");
    await("refusal", () -> end != null);
    assertEquals(OnlineDictation.KEY_REFUSED, (int) end);
    end = null;
    start(true);
    Line again = line();
    setup(again);
    microphone.record(2);
    again.socket.close(1011, "You exceeded your current quota, please check your plan");
    await("limit", () -> end != null);
    assertEquals(OnlineDictation.LIMIT_REACHED, (int) end);
    assertEquals("The phone's recognizer gets the sound", 2, dictation.unheard().size());
    assertTrue(lines.isEmpty());
    assertTrue(written.isEmpty());
  }

  @Test
  public void aCommandMayRemoveEverythingAndStoppingInSilenceIsNoError() throws Exception {
    answers.add(answer(""));
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Mua hai quả táo.");
    google.settle("Mua hai quả táo.", "1.000s");
    await("text", () -> shown.equals("Mua hai quả táo"));
    google.guess(" Xóa câu vừa rồi.");
    google.settle(" Xóa câu vừa rồi.", "2.000s");
    await("nothing", () -> shown.isEmpty());
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(0, (int) end);
    assertTrue(written.isEmpty());
  }

  @Test
  public void withoutCorrectionsEveryWordStays() throws Exception {
    start(false);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Gặp 7 giờ {phẩy} à nhầm 8 giờ");
    google.settle("Gặp 7 giờ, à nhầm 8 giờ.", "1.000s");
    await("text", () -> shown.equals("Gặp 7 giờ, à nhầm 8 giờ"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(List.of("Gặp 7 giờ, à nhầm 8 giờ"), written);
    assertTrue("Nobody is asked", editors.isEmpty());
  }

  @Test
  public void spanishDictationKeepsItsWordsEvenWithCorrectionsEnabled() throws Exception {
    main(() -> dictation.start(KEY, List.of("es-ES", "en-US"), true, false));
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("No {coma} gracias. I am Gemini. I mean, Jimmy.");
    google.settle("No, gracias. I am Gemini. I mean, Jimmy.", "1.000s");
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(List.of("No, gracias I am Gemini I mean Jimmy"), written);
    assertTrue("Nobody is asked", editors.isEmpty());
  }

  @Test
  public void silenceBeforeTheFirstWordIsNotSent() throws Exception {
    start(true);
    microphone.record(6, 0);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    microphone.record(6, 0);
    SystemClock.sleep(300);
    assertTrue("Nobody has spoken", google.sound.isEmpty());
    microphone.record(3);
    await("voice", () -> google.sound.equals(List.of(10, 11, 12, 13, 14)));
    // The places Google tells are counted from the first sound it got.
    google.guess("Mai mình");
    google.settle("Mai mình", "0.400s");
    google.socket.close(1011, "This model is currently experiencing high demand.");
    Line second = line();
    setup(second);
    second.say("{\"setupComplete\":{}}");
    microphone.record(2);
    await("the rest", () -> second.sound.equals(List.of(14, 15, 16)));
  }

  @Test
  public void aCorrectionThatWasWrittenDownIsCarriedOut() throws Exception {
    answers.add(answer("Hello, I am Jimmy."));
    Line google = gemini();
    JSONObject question = questions.poll(5, TimeUnit.SECONDS);
    assertEquals("Hello, I am Gemini. I mean, Jimmy.", question.getString("text"));
    assertEquals("[\"Hello, I am Gemini. I mean,\",\"Jimmy.\"]", question.getJSONArray("heard").toString());
    await("correction", () -> shown.equals("Hello I am Jimmy"));
    google.guess(" Nice to meet you");
    google.settle(" Nice to meet you.", "3.000s");
    await("more", () -> shown.equals("Hello I am Jimmy nice to meet you"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(List.of("Hello I am Jimmy nice to meet you"), written);
    assertEquals("Nothing else to look at", 1, editors.size());
  }

  @Test
  public void aPlainCorrectionNeedsNoTextModel() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Hello, I am Gemini. Jimmy,");
    google.settle("Hello, I am Gemini. Jimmy,", "1.000s");
    google.guess(" not Gemini.");
    google.settle(" not Gemini.", "2.000s");
    await("correction", () -> shown.equals("Hello I am Jimmy"));
    assertEquals(0, editors.size());
  }

  @Test
  public void stoppingWaitsForTheCorrection() throws Exception {
    answers.add(answer("Hello, I am Jimmy.").setBodyDelay(900, TimeUnit.MILLISECONDS));
    gemini();
    assertNotNull(questions.poll(5, TimeUnit.SECONDS));
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(List.of("Hello I am Jimmy"), written);
  }

  @Test
  public void nonsenseIsRefusedAndNobodyIsAskedForever() throws Exception {
    answers.add(answer("Hello, I am Jimmy. How can I help you today?"));
    gemini();
    await("all", () -> editors.size() == 4);
    assertEquals("Two models, twice each", 2, new HashSet<>(editors).size());
    SystemClock.sleep(1800);
    assertEquals("Hello I am Gemini I mean Jimmy", shown);
    assertEquals(4, editors.size());
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(0, (int) end);
    assertEquals(List.of("Hello I am Gemini I mean Jimmy"), written);
  }

  @Test
  public void theFasterTextModelWins() throws Exception {
    answers.add(answer("Hello, I am Gemini.").setHeadersDelay(5, TimeUnit.SECONDS));
    answers.add(answer("Hello, I am Jimmy."));
    gemini();
    long asked = SystemClock.uptimeMillis();
    await("correction", () -> shown.equals("Hello I am Jimmy"));
    assertTrue("It must not wait for the slow one", SystemClock.uptimeMillis() - asked < 3500);
    assertEquals(2, new HashSet<>(editors).size());
  }

  @Test
  public void aSpentLimitLeavesTheOtherTextModel() throws Exception {
    answers.add(new MockResponse().setResponseCode(429));
    answers.add(answer("Hello, I am Jimmy."));
    Line google = gemini();
    await("correction", () -> shown.equals("Hello I am Jimmy"));
    answers.add(answer("Hello, I am Tommy."));
    google.guess(" I mean, Tommy.");
    google.settle(" I mean, Tommy.", "3.000s");
    await("second correction", () -> shown.equals("Hello I am Tommy"));
    assertEquals("The first one rests", editors.get(1), editors.get(2));
  }

  @Test
  public void theNextDictationCorrectsTheLast() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    first.guess("Hello, I am Gemini.");
    first.settle("Hello, I am Gemini.", "1.000s");
    await("text", () -> shown.equals("Hello I am Gemini"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertTrue(dictation.canGoOn());
    end = null;
    written.clear();
    main(() -> dictation.start(KEY, List.of("en-US"), true, true));
    Line second = line();
    setup(second);
    second.say("{\"setupComplete\":{}}");
    second.guess("Jimmy, not Gemini.");
    await("guess", () -> shown.equals("Hello I am Gemini Jimmy not Gemini"));
    second.settle("Jimmy, not Gemini.", "1.000s");
    await("correction", () -> shown.equals("Hello I am Jimmy"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals("The whole text is written anew", List.of("Hello I am Jimmy"), written);
  }

  @Test
  public void typingEndsItWithoutAnotherWord() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Mai mình ");
    await("guess", () -> shown.equals("Mai mình"));
    main(dictation::cancel);
    google.lateGuess("Mai mình đi học ");
    SystemClock.sleep(300);
    assertEquals("Mai mình", shown);
    assertNull(end);
    assertTrue(written.isEmpty());
  }

  @Test
  public void closeCodesTellWhatWentWrong() {
    assertEquals(OnlineDictation.LIMIT_REACHED, OnlineDictation.reason(1011, "You exceeded your current quota"));
    assertEquals(OnlineDictation.LIMIT_REACHED, OnlineDictation.reason(429, ""));
    assertEquals(OnlineDictation.BUSY, OnlineDictation.reason(1011, "This model is currently experiencing high demand."));
    assertEquals(OnlineDictation.BUSY, OnlineDictation.reason(503, ""));
    assertEquals(OnlineDictation.KEY_REFUSED, OnlineDictation.reason(1008, "API key not valid."));
    assertEquals(OnlineDictation.KEY_REFUSED, OnlineDictation.reason(403, ""));
    assertEquals(OnlineDictation.NO_CONNECTION, OnlineDictation.reason(1000, ""));
    assertEquals(326400, OnlineDictation.place("10.200s"));
    assertEquals(0, OnlineDictation.place(""));
    assertNotEquals(0, SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
  }

  /** Then the microphone has to stay off, but what was said until then is not lost. */
  @Test
  public void anErrorAfterStoppingSaysThatTheUserHasStopped() throws Exception {
    for (String reason : new String[] {"API key not valid. Please pass a valid API key.", "You exceeded your current quota", ""}) {
      end = null;
      start(true);
      Line google = line();
      setup(google);
      google.say("{\"setupComplete\":{}}");
      microphone.record(5);
      main(dictation::stop);
      await("the end of the sound", () -> google.ended);
      google.socket.close(1008, reason);
      if (reason.isEmpty()) {
        // A connection that is only lost gets another chance first.
        Line again = line();
        setup(again);
        again.socket.close(1008, reason);
      }
      await("the end", () -> end != null);
      assertTrue("Error " + end, end < 0);
      assertTrue(dictation.stopped());
      assertEquals("The phone's recognizer can still read it", 5, dictation.unheard().size());
      assertTrue(written.isEmpty());
    }
    end = null;
    start(true);
    Line google = line();
    setup(google);
    google.socket.close(1008, "API key not valid. Please pass a valid API key.");
    await("the end", () -> end != null);
    assertFalse("Here the phone's recognizer may listen on", dictation.stopped());
  }

  @Test
  public void aRecordingThatIsOverSaysNothingMore() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    Microphone.Sink over = microphone.sink;
    main(dictation::cancel);
    start(true);
    Line second = line();
    setup(second);
    second.say("{\"setupComplete\":{}}");
    microphone.record(4);
    await("the sound", () -> second.sound.equals(List.of(0, 1, 2, 3)));
    // Its thread takes a moment to end, and by then the next one has begun.
    byte[] stray = new byte[Microphone.CHUNK];
    stray[0] = 99;
    stray[101] = 0x30;
    over.sound(stray);
    over.end();
    microphone.record(1);
    await("more of it", () -> second.sound.size() == 5);
    assertEquals(List.of(0, 1, 2, 3, 4), second.sound);
    assertFalse("It ended the new one", second.ended);
  }

  /** Neither what was said nor the key stays in memory longer than it is needed. */
  @Test
  public void nothingOfADictationStaysInMemory() throws Exception {
    start(true);
    setup(line());
    microphone.record(5);
    assertFalse("It is at work", dictation.forgotten());
    main(dictation::cancel);
    assertTrue("After typing on", dictation.forgotten());

    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    microphone.record(4);
    google.guess("Mai gặp");
    google.settle("Mai gặp.", "0.100s");
    await("text", () -> shown.equals("Mai gặp"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertEquals(0, (int) end);
    assertTrue("After an ordinary end", dictation.forgotten());

    // The phone's recognizer needs the sound, and takes it.
    end = null;
    start(true);
    Line refused = line();
    setup(refused);
    microphone.record(3);
    refused.socket.close(1008, "API key not valid. Please pass a valid API key.");
    await("end", () -> end != null);
    assertFalse(dictation.forgotten());
    assertEquals(3, dictation.unheard().size());
    assertTrue(dictation.forgotten());
  }

  /** The text that the next dictation could go on from belongs to its field. In another one it is forgotten. */
  @Test
  public void theTextIsForgottenWithItsField() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Mai gặp");
    google.settle("Mai gặp.", "0.100s");
    google.guess("nhé");
    await("text", () -> shown.equals("Mai gặp nhé"));
    assertFalse(dictation.forgotten());
    main(dictation::cancel); // The user types on, or taps into another field.
    assertTrue("Neither what was settled nor the last guess", dictation.forgotten());
    assertFalse(dictation.canGoOn());

    start(true);
    Line again = line();
    setup(again);
    again.say("{\"setupComplete\":{}}");
    again.guess("Hẹn gặp lại");
    again.settle("Hẹn gặp lại.", "0.100s");
    await("the next text", () -> shown.equals("Hẹn gặp lại"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertTrue("In the same field it can go on", dictation.canGoOn());
    main(dictation::forget);
    assertFalse(dictation.canGoOn());
    written.clear();
    end = null;
    main(() -> dictation.start(KEY, List.of("vi-VN"), true, true));
    Line last = line();
    setup(last);
    last.say("{\"setupComplete\":{}}");
    last.guess("Chào");
    last.settle("Chào.", "0.100s");
    await("only the new text", () -> shown.equals("Chào"));
  }

  /** Whoever has stopped and got their text needs no other recognizer, so the sound goes too. */
  @Test
  public void anErrorAfterTheTextIsWrittenKeepsNoSound() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    microphone.record(4);
    google.guess("Mai gặp nhé");
    google.settle("Mai gặp nhé.", "0.100s");
    await("text", () -> shown.equals("Mai gặp nhé"));
    main(dictation::stop);
    google.socket.close(1008, "API key not valid. Please pass a valid API key.");
    await("end", () -> end != null);
    assertEquals(0, (int) end);
    assertEquals(List.of("Mai gặp nhé"), written);
    assertTrue(dictation.forgotten());
  }

  @Test
  public void anEmptyGuessIsNoWord() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    google.say("{\"setupComplete\":{}}");
    google.guess("Mai gặp");
    await("guess", () -> shown.equals("Mai gặp"));
    google.say("{\"serverContent\":{\"interimInputTranscription\":{\"text\":null}}}");
    google.say("{\"serverContent\":{\"interimInputTranscription\":{}}}");
    SystemClock.sleep(300);
    assertEquals("Mai gặp", shown);
    google.guess("Mai gặp nhé");
    await("more", () -> shown.equals("Mai gặp nhé"));
    main(dictation::stop);
    await("end", () -> end != null);
    assertFalse(written.toString(), written.toString().contains("null"));
  }

  /** The connection took longer than Google may take to answer. Its time to do so begins when it can hear. */
  @Test
  public void aConnectionThatTakesLongGetsItsTimeToo() throws Exception {
    start(true);
    Line google = line();
    setup(google);
    microphone.record(1, 1);
    microphone.record(6); // Somebody speaks at once.
    SystemClock.sleep(3300);
    google.say("{\"setupComplete\":{}}");
    await("the sound", () -> google.sound.size() >= 6);
    assertNull("It hung up on a connection that had just begun", lines.poll(1700, TimeUnit.MILLISECONDS));
    google.guess("Mai gặp");
    await("words", () -> shown.equals("Mai gặp"));
  }

  /** A long text is written for good in the middle of a dictation. What was asked about it then says nothing any more. */
  @Test
  public void aQuestionAboutATextThatIsWrittenHoldsUpNoLaterCorrection() throws Exception {
    // Nobody answers the first question before the text is written.
    for (int i = 0; i < 2; i++) answers.add(answer("Hello, I am Tommy.").setHeadersDelay(5, TimeUnit.SECONDS));
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    String much = "one two three four five six seven eight nine ten ".repeat(64).strip();
    first.guess("Hello, I am Gemini. I mean,");
    first.settle("Hello, I am Gemini. I mean,", "1.000s");
    first.guess(" Jimmy.");
    first.settle(" Jimmy.", "2.000s");
    assertNotNull("The question", questions.poll(5, TimeUnit.SECONDS));
    first.settle(much, "3.000s");
    await("the text is written", () -> written.size() == 1);
    Line second = line();
    setup(second);
    second.say("{\"setupComplete\":{}}");
    questions.clear();
    answers.clear();
    answers.add(answer("Hello, I am Jimmy."));
    second.guess("Hello, I am Gemini. I mean,");
    second.settle("Hello, I am Gemini. I mean,", "1.000s");
    second.guess(" Jimmy.");
    second.settle(" Jimmy.", "2.000s");
    await("the correction", () -> shown.equals("Hello I am Jimmy"));
    assertEquals("Hello, I am Gemini. I mean, Jimmy.", questions.poll(5, TimeUnit.SECONDS).getString("text"));
  }

  /** When a continued dictation fails after stop before any new words arrive, the new audio is kept and the error reported. */
  @Test
  public void aContinuedDictationErrorAfterStopKeepsNewAudio() throws Exception {
    start(true);
    Line first = line();
    setup(first);
    first.say("{\"setupComplete\":{}}");
    first.guess("Mai gặp");
    first.settle("Mai gặp.", "0.100s");
    await("first text", () -> shown.equals("Mai gặp"));
    main(dictation::stop);
    await("first end", () -> end != null);
    assertEquals(0, (int) end);
    assertTrue(dictation.canGoOn());

    end = null;
    main(() -> dictation.start(KEY, List.of("vi-VN"), true, true));
    Line second = line();
    setup(second);
    microphone.record(3);
    main(dictation::stop);
    second.socket.close(1008, "API key not valid. Please pass a valid API key.");
    await("second end", () -> end != null);
    assertNotEquals(0, (int) end);
    assertEquals(3, dictation.unheard().size());
  }
}
