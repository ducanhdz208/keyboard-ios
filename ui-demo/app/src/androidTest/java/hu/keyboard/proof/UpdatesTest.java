// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.net.InetAddress;
import java.security.MessageDigest;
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

/** Updates against a made-up GitHub, and how the key for dictation is kept. */
@RunWith(AndroidJUnit4.class)
public final class UpdatesTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  private MockWebServer github, files;
  private Updates updates;
  private String api, downloads;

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
    api = github.url("/repos/x/").toString();
    downloads = github.url("/x/releases/download/").toString();
    updates =
        new Updates(
            context,
            new OkHttpClient.Builder()
                .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager())
                .followSslRedirects(false)
                .build(),
            api,
            downloads);
  }

  @After
  public void close() throws Exception {
    github.shutdown();
    files.shutdown();
  }

  private String release(String version, byte[] apk) throws Exception {
    return release(version, downloads + "v" + version + "/Keyboard-iOS-" + version + ".apk", apk);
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
    assertEquals("/repos/x/releases/latest", asked.getPath());
    assertNull("Nobody has to sign in", asked.getHeader("Authorization"));
    github.enqueue(new MockResponse().setBody(json));
    main(() -> updates.check("9.0.0"));
    await(Updates.State.CURRENT);
  }

  @Test
  public void aBusyGitHubAndNoConnectionAreTold() throws Exception {
    github.enqueue(new MockResponse().setResponseCode(403)); // Too many questions from this address.
    main(() -> updates.check("1.5.4"));
    await(Updates.State.FAILED);
    github.shutdown();
    main(() -> updates.check("1.5.4"));
    await(Updates.State.OFFLINE);
  }

  @Test
  public void onlyFilesOfTheProjectAreTaken() throws Exception {
    assertNotNull(Updates.parse(release("9.0.0", new byte[1]), downloads));
    assertNull(Updates.parse(release("9.0.0", "https://example.com/Keyboard-iOS-9.0.0.apk", new byte[1]), downloads));
    assertNull(Updates.parse(release("9.0.0", new byte[1]).replace("sha256:", "md5:"), downloads));
    assertNull(Updates.parse(release("9.0.0", new byte[1]).replace("Keyboard-iOS-", "Other-"), downloads));
    assertNull(Updates.parse("{}", downloads));
    assertNull(Updates.parse("<html>", downloads));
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
}
