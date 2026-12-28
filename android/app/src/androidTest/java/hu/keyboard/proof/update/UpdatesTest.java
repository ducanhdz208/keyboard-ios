// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.util.List;
import java.util.function.BooleanSupplier;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import okio.Buffer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.Secret;

/** Updates against a made-up GitHub, and how the key for dictation is kept. */
@RunWith(AndroidJUnit4.class)
public final class UpdatesTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  private MockWebServer github, files;
  private Updates updates;
  private Updates.Source open, closed;
  private OkHttpClient client;

  @Before
  public void serve() throws Exception {
    String name = InetAddress.getByName("localhost").getCanonicalHostName();
    HeldCertificate certificate = new HeldCertificate.Builder().addSubjectAlternativeName(name).build();
    HandshakeCertificates server = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
    HandshakeCertificates trust =
        new HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate()).build();
    github = new MockWebServer();
    files = new MockWebServer();
    for (MockWebServer one : new MockWebServer[] {github, files}) one.useHttps(server.sslSocketFactory(), false);
    github.start();
    files.start();
    String releases = github.url("/x/releases/").toString();
    open = new Updates.Source(releases + "latest/download/update.json", releases + "download/", null);
    closed = new Updates.Source(releases + "latest", releases + "assets/", "github_pat_synthetic");
    client =
        new OkHttpClient.Builder()
            .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager())
            .followSslRedirects(false)
            .build();
    updates = new Updates(context, client, () -> open);
  }

  @After
  public void close() throws Exception {
    github.shutdown();
    files.shutdown();
  }

  private String release(String version, byte[] apk) throws Exception {
    return release(version, open.files() + "v" + version + "/Keyboard-iOS-" + version + ".apk", apk);
  }

  private String release(String version, String url, byte[] apk) throws Exception {
    StringBuilder sum = new StringBuilder();
    for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) sum.append(String.format("%02x", b));
    return "{\"tag_name\":\"v" + version
        + "\",\"body\":\"## Tiếng Việt\\r\\n\\r\\nMới\\r\\n\\r\\n- Một\\r\\n- Hai\\r\\n\\r\\n## English\\r\\n\\r\\nNew\",\"assets\":[{\"name\":\"notes.txt\"},{\"name\":\"Keyboard-iOS-" + version
        + ".apk\",\"browser_download_url\":\"" + url + "\",\"digest\":\"sha256:" + sum + "\",\"size\":" + apk.length + "}]}";
  }

  private void main(Runnable action) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
  }

  private void await(Updates.State state) {
    await(state.name(), () -> updates.state() == state);
  }

  private static void await(String what, BooleanSupplier done) {
    for (int i = 0; i < 100 && !done.getAsBoolean(); i++) SystemClock.sleep(50);
    assertTrue("Timed out: " + what, done.getAsBoolean());
  }

  @Test
  public void findsANewVersionAndKnowsTheOldOne() throws Exception {
    String json = release("9.0.0", new byte[10]);
    github.enqueue(new MockResponse().setBody(json));
    main(() -> updates.check("1.5.4"));
    await(Updates.State.AVAILABLE);
    assertEquals("9.0.0", updates.version());
    assertEquals("Mới\n\n• Một\n• Hai", updates.news("Tiếng Việt"));
    assertEquals("New", updates.news("English"));
    assertEquals("", updates.news("Deutsch"));
    RecordedRequest asked = github.takeRequest();
    assertEquals("/x/releases/latest/download/update.json", asked.getPath());
    assertNull("Nobody has to sign in", asked.getHeader("Authorization"));
    github.enqueue(new MockResponse().setBody(json));
    main(() -> updates.check("9.0.0"));
    await(Updates.State.CURRENT);
  }

  /** As the developer beta asks. */
  @Test
  public void aPrivateRepositoryGetsTheTokenAndNobodyElse() throws Exception {
    String[] token = {""};
    updates = new Updates(context, client, () -> new Updates.Source(closed.latest(), closed.files(), token[0]));
    main(() -> updates.check("1.7.0-beta.1"));
    assertEquals("Without a token there is nobody to ask", Updates.State.IDLE, updates.state());
    token[0] = closed.token();
    github.enqueue(new MockResponse().setResponseCode(404));
    main(() -> updates.check("1.7.0-beta.1"));
    await(Updates.State.FAILED);
    assertTrue(updates.refused());
    String json = release("1.7.0-beta.2", closed.files() + "42", new byte[1000]).replace("browser_download_url", "url");
    github.enqueue(new MockResponse().setBody(json));
    github.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", files.url("/apk")));
    files.enqueue(new MockResponse().setBody(new Buffer().write(new byte[1000])));
    main(() -> updates.check("1.7.0-beta.1"));
    await(Updates.State.AVAILABLE);
    assertFalse(updates.refused());
    main(updates::fetch);
    await(Updates.State.READY);
    for (int i = 0; i < 3; i++) assertEquals("Bearer github_pat_synthetic", github.takeRequest().getHeader("Authorization"));
    assertNull("The file server is not GitHub's API", files.takeRequest().getHeader("Authorization"));
    // What waits to be let in is dropped, as it is no app.
    main(updates::commit);
    await(Updates.State.FAILED);
  }

  @Test
  public void aBusyGitHubAndNoConnectionAreTold() throws Exception {
    github.enqueue(new MockResponse().setResponseCode(503));
    main(() -> updates.check("1.5.4"));
    await(Updates.State.FAILED);
    github.shutdown();
    main(() -> updates.check("1.5.4"));
    await(Updates.State.OFFLINE);
  }

  @Test
  public void onlyFilesOfTheProjectAreTaken() throws Exception {
    assertNotNull(Updates.parse(release("9.0.0", new byte[1]), open));
    assertNull(Updates.parse(release("9.0.0", "https://example.com/Keyboard-iOS-9.0.0.apk", new byte[1]), open));
    assertNull(Updates.parse(release("9.0.0", new byte[1]).replace("sha256:", "md5:"), open));
    assertNull(Updates.parse(release("9.0.0", new byte[1]).replace("Keyboard-iOS-", "Other-"), open));
    assertNull(Updates.parse("{}", open));
    assertNull(Updates.parse("<html>", open));
  }

  /** GitHub sends the download on to a file server. */
  @Test
  public void anotherFileThanThePublishedOneIsNotInstalled() throws Exception {
    byte[] apk = new byte[200_000], other = apk.clone();
    other[150_000] = 1;
    github.enqueue(new MockResponse().setBody(release("9.0.0", apk)));
    github.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", files.url("/apk")));
    files.enqueue(new MockResponse().setBody(new Buffer().write(other)));
    main(() -> updates.check("1.5.4"));
    await(Updates.State.AVAILABLE);
    main(updates::install);
    await(Updates.State.FAILED);
    github.takeRequest();
    assertEquals("/x/releases/download/v9.0.0/Keyboard-iOS-9.0.0.apk", github.takeRequest().getPath());
    assertEquals("/apk", files.takeRequest().getPath());
    // Android takes a dropped session off its list a moment later.
    PackageInstaller installer = context.getPackageManager().getPackageInstaller();
    long deadline = SystemClock.uptimeMillis() + 5000;
    while (!installer.getMySessions().isEmpty() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50);
    assertTrue("Nothing is left behind", installer.getMySessions().isEmpty());
  }

  @Test
  public void theKeyIsEncryptedAndAnOldOneToo() {
    SharedPreferences store = context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
    String before = Secret.GOOGLE.read(context), key = "AQ." + "synthetic-".repeat(4);
    try {
      store.edit().putString("key", key).commit(); // As version 1.4.1 kept it.
      Secret.restart();
      assertEquals(key, Secret.GOOGLE.read(context));
      for (Object value : store.getAll().values()) assertFalse(value.toString().contains("synthetic"));
      Secret.restart();
      assertEquals(key, Secret.GOOGLE.read(context));
      store.edit().putString("key", "v1:12:bm90IGVuY3J5cHRlZCBieSB0aGlzIHBob25l").commit();
      Secret.restart();
      assertEquals("What this phone cannot open is as good as none", "", Secret.GOOGLE.read(context));
    } finally {
      Secret.restart();
      if (before.isEmpty()) Secret.GOOGLE.forget(context);
      else Secret.GOOGLE.save(context, before);
    }
  }

  @Test
  public void theTokenOfEarlierVersionsGoes() {
    SharedPreferences store = context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
    store.edit().putString("github", "v1:12:bm90IGVuY3J5cHRlZCBieSB0aGlzIHBob25l").commit();
    Secret.dropToken(context);
    assertFalse(store.contains("github"));
  }

  @Test
  public void interruptedMetadataAllowsRetry() throws Exception {
    String json = release("9.0.0", new byte[10]);
    github.enqueue(
        new MockResponse()
            .setBody(json)
            .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY));
    main(() -> updates.check("1.7.0"));
    assertNotNull(github.takeRequest(5, java.util.concurrent.TimeUnit.SECONDS));
    await("first request completed", () -> client.dispatcher().runningCallsCount() == 0);
    await("state leaves CHECKING", () -> updates.state() == Updates.State.OFFLINE);
    github.enqueue(new MockResponse().setBody(json));
    main(() -> updates.check("1.7.0"));
    await(Updates.State.AVAILABLE);
    assertEquals(2, github.getRequestCount());
  }

  /** A key that cannot be read for a moment must not be missing until the app ends. */
  @Test
  public void aKeyThatCannotBeReadIsLookedForAgain() {
    SharedPreferences store = context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
    String before = Secret.GOOGLE.read(context), key = "AQ." + "synthetic-".repeat(4), sealed = Secret.seal(key);
    try {
      store.edit().putString("key", "v1:12:bm90IGVuY3J5cHRlZCBieSB0aGlzIHBob25l").commit();
      Secret.restart();
      assertEquals("", Secret.GOOGLE.read(context));
      store.edit().putString("key", sealed).commit(); // The keystore answers again.
      assertEquals(key, Secret.GOOGLE.read(context));
      store.edit().remove("key").commit();
      assertEquals("What was read is remembered", key, Secret.GOOGLE.read(context));
      Secret.restart();
      assertEquals("", Secret.GOOGLE.read(context));
      store.edit().putString("key", sealed).commit();
      assertEquals("So is that there is none", "", Secret.GOOGLE.read(context));
    } finally {
      Secret.restart();
      if (before.isEmpty()) Secret.GOOGLE.forget(context);
      else Secret.GOOGLE.save(context, before);
    }
  }

  private List<Integer> sessions() {
    return context.getPackageManager().getPackageInstaller().getMySessions().stream()
        .map(PackageInstaller.SessionInfo::getSessionId)
        .collect(java.util.stream.Collectors.toList());
  }

  /** What is downloaded is handed over as it is, and never lies beside the next download. */
  @Test
  public void aDownloadIsUsedOnceAndNotKeptBesideTheNext() throws Exception {
    byte[] apk = new byte[50_000];
    String json = release("9.0.0", apk);
    github.enqueue(new MockResponse().setBody(json));
    main(() -> assertTrue(updates.check("1.5.4")));
    await(Updates.State.AVAILABLE);
    github.enqueue(new MockResponse().setBody(new Buffer().write(apk)));
    main(updates::fetch);
    await(Updates.State.READY);
    List<Integer> first = sessions();
    assertEquals(1, first.size());

    // Fetched once more, for example by the next look for updates.
    github.enqueue(new MockResponse().setBody(new Buffer().write(apk)));
    main(updates::fetch);
    await(Updates.State.READY);
    await("the first download goes", () -> sessions().size() == 1 && !sessions().equals(first));
    assertEquals(3, github.getRequestCount());

    // It is no app, so Android refuses it; what counts is that nothing is downloaded again.
    main(updates::install);
    await(Updates.State.FAILED);
    assertEquals("Downloaded again", 3, github.getRequestCount());
    await("nothing is left behind", () -> sessions().isEmpty());
  }

  @Test
  public void aStoppedDownloadLeavesNothingAndSaysNothing() throws Exception {
    byte[] apk = new byte[400_000];
    github.enqueue(new MockResponse().setBody(release("9.0.0", apk)));
    main(() -> updates.check("1.5.4"));
    await(Updates.State.AVAILABLE);
    github.enqueue(
        new MockResponse()
            .setBody(new Buffer().write(apk))
            .throttleBody(50_000, 200, java.util.concurrent.TimeUnit.MILLISECONDS));
    main(updates::fetch);
    await("some of it", () -> updates.percent() > 0);
    List<Updates.State> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    main(
        () -> {
          updates.listen(() -> seen.add(updates.state()));
          updates.cancel();
        });
    await("the connection ends", () -> client.dispatcher().runningCallsCount() == 0);
    await("nothing is left behind", () -> sessions().isEmpty());
    assertEquals("The version is still there to get", List.of(Updates.State.AVAILABLE), seen);
  }

  @Test
  public void onlyAQuestionThatIsAskedCounts() throws Exception {
    String[] token = {""};
    updates = new Updates(context, client, () -> new Updates.Source(closed.latest(), closed.files(), token[0]));
    main(() -> assertFalse("Nobody to ask", updates.check("1.7.0-beta.1")));
    token[0] = closed.token();
    github.enqueue(new MockResponse().setResponseCode(401).setHeadersDelay(300, java.util.concurrent.TimeUnit.MILLISECONDS));
    main(
        () -> {
          assertTrue(updates.check("1.7.0-beta.1"));
          assertFalse("One is under way", updates.check("1.7.0-beta.1"));
        });
    await(Updates.State.FAILED);
    assertTrue(updates.refused());
    main(updates::forgetRefusal);
    assertFalse("That token is gone", updates.refused());
  }

  /** Android takes a moment to answer, and the button is still there: whoever taps it twice has not failed. */
  @Test
  public void aSecondTapWhileAndroidThinksIsNoFailure() throws Exception {
    byte[] apk = new byte[50_000];
    github.enqueue(new MockResponse().setBody(release("9.0.0", apk)));
    main(() -> updates.check("1.5.4"));
    await(Updates.State.AVAILABLE);
    github.enqueue(new MockResponse().setBody(new Buffer().write(apk)));
    main(updates::fetch);
    await(Updates.State.READY);
    List<Updates.State> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    main(
        () -> {
          updates.listen(() -> seen.add(updates.state()));
          for (int i = 0; i < 3; i++) updates.install();
          assertEquals("Nobody has answered yet", List.of(), seen);
          assertEquals(Updates.State.READY, updates.state());
        });
    await(Updates.State.FAILED); // Android has looked at it, and it is no app.
    assertEquals("One answer", List.of(Updates.State.FAILED), seen);
    // The next download is a new one and may be handed over again.
    github.enqueue(new MockResponse().setBody(new Buffer().write(apk)));
    main(updates::fetch);
    await(Updates.State.READY);
    main(updates::commit);
    await(Updates.State.FAILED);
    await("nothing is left behind", () -> sessions().isEmpty());
  }

  private static final String KEY = "AQ." + "synthetic-".repeat(4);

  /** Runs a check on the key for dictation, and puts back what was there before. */
  private void withKey(java.util.concurrent.Callable<?> check) throws Exception {
    String before = Secret.GOOGLE.read(context);
    try {
      check.call();
    } finally {
      Secret.restart();
      if (before.isEmpty()) Secret.GOOGLE.forget(context);
      else Secret.GOOGLE.save(context, before);
    }
  }

  /** The keystore takes its time to encrypt a key. Whoever removes it meanwhile has removed it. */
  @Test
  public void aKeyThatIsRemovedWhileItIsSavedStaysAway() throws Exception {
    withKey(
        () -> {
          for (int i = 0; i < 20; i++) {
            Thread saving = new Thread(() -> Secret.GOOGLE.save(context, KEY));
            saving.start();
            while (Secret.GOOGLE.read(context).isEmpty()) Thread.yield(); // It is saved, or about to be.
            Secret.GOOGLE.forget(context);
            saving.join();
            Secret.restart();
            assertEquals("Round " + i, "", Secret.GOOGLE.read(context));
          }
          return null;
        });
  }

  /** Version 1.4.1 kept the key as it was. Where the keystore cannot encrypt it for now, that is better than none. */
  @Test
  public void aKeyOfTheFirstVersionIsNotLostWhereTheKeystoreFails() throws Exception {
    org.junit.Assume.assumeTrue(
        "It makes what else the app has encrypted unreadable", List.of("goldfish", "ranchu").contains(android.os.Build.HARDWARE));
    SharedPreferences store = context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
    var keys = java.security.KeyStore.getInstance("AndroidKeyStore");
    keys.load(null);
    withKey(
        () -> {
          store.edit().putString("key", KEY).commit();
          keys.deleteEntry("secrets");
          try {
            // A key of this name that is there, but good for something else: encrypting fails.
            var generator = javax.crypto.KeyGenerator.getInstance("HmacSHA256", "AndroidKeyStore");
            generator.init(
                new android.security.keystore.KeyGenParameterSpec.Builder(
                        "secrets", android.security.keystore.KeyProperties.PURPOSE_SIGN)
                    .build());
            generator.generateKey();
            Secret.restart();
            assertEquals("It works all the same", KEY, Secret.GOOGLE.read(context));
            assertEquals("And is still there", KEY, store.getString("key", ""));
          } finally {
            keys.deleteEntry("secrets"); // The keystore works again, with a new key.
            hu.keyboard.proof.clipboard.ClipboardFile.delete(context); // Nobody can read it any more.
          }
          Secret.restart();
          assertEquals(KEY, Secret.GOOGLE.read(context));
          assertFalse("Now it is encrypted", store.getString("key", "").contains("synthetic"));
          return null;
        });
  }
}
