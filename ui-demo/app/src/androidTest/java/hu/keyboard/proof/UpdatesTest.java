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

/** Updates against a made-up GitHub, and how keys and tokens are kept. */
@RunWith(AndroidJUnit4.class)
public final class UpdatesTest {
  private static final String TOKEN = "github_pat_" + "Ab1_".repeat(20);
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  private MockWebServer github, files;
  private Updates updates;
  private String api;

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
    updates =
        new Updates(
            context,
            new OkHttpClient.Builder()
                .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager())
                .followSslRedirects(false)
                .build(),
            api);
  }

  @After
  public void close() throws Exception {
    github.shutdown();
    files.shutdown();
  }

  private String release(String version, String url, byte[] apk) throws Exception {
    StringBuilder sum = new StringBuilder();
    for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) sum.append(String.format("%02x", b));
    return "{\"tag_name\":\"v" + version
        + "\",\"body\":\"## Tiếng Việt\\r\\n\\r\\nMới\\r\\n\\r\\n- Một\\r\\n- Hai\\r\\n\\r\\n## English\\r\\n\\r\\nNew\",\"assets\":[{\"name\":\"notes.txt\"},{\"name\":\"Keyboard-iOS-" + version
        + ".apk\",\"url\":\"" + url + "\",\"digest\":\"sha256:" + sum + "\",\"size\":" + apk.length + "}]}";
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
    String json = release("9.0.0", api + "releases/assets/7", new byte[10]);
    github.enqueue(new MockResponse().setBody(json));
    main(() -> updates.check(TOKEN, "1.4.2"));
    await(Updates.State.AVAILABLE);
    assertEquals("9.0.0", updates.version());
    assertEquals("Mới\n\n• Một\n• Hai", updates.news("Tiếng Việt"));
    assertEquals("New", updates.news("English"));
    assertEquals("", updates.news("Deutsch"));
    RecordedRequest asked = github.takeRequest();
    assertEquals("/repos/x/releases/latest", asked.getPath());
    assertEquals("Bearer " + TOKEN, asked.getHeader("Authorization"));
    github.enqueue(new MockResponse().setBody(json));
    main(() -> updates.check(TOKEN, "9.0.0"));
    await(Updates.State.CURRENT);
  }

  @Test
  public void aRefusedTokenAndNoConnectionAreTold() throws Exception {
    github.enqueue(new MockResponse().setResponseCode(404));
    main(() -> updates.check(TOKEN, "1.4.2"));
    await(Updates.State.REFUSED);
    github.shutdown();
    main(() -> updates.check(TOKEN, "1.4.2"));
    await(Updates.State.OFFLINE);
  }

  @Test
  public void theTokenGoesToNoOtherAddress() throws Exception {
    assertNotNull(Updates.parse(release("9.0.0", api + "releases/assets/7", new byte[1]), api));
    assertNull(Updates.parse(release("9.0.0", "https://example.com/releases/assets/7", new byte[1]), api));
    assertNull(Updates.parse(release("9.0.0", api + "releases/assets/7", new byte[1]).replace("sha256:", "md5:"), api));
    assertNull(Updates.parse("{}", api));
    assertNull(Updates.parse("<html>", api));
  }

  /** GitHub sends the download on to a file server, which must not see the token. */
  @Test
  public void anotherFileThanThePublishedOneIsNotInstalled() throws Exception {
    byte[] apk = new byte[200_000], other = apk.clone();
    other[150_000] = 1;
    github.enqueue(new MockResponse().setBody(release("9.0.0", api + "releases/assets/7", apk)));
    github.enqueue(new MockResponse().setResponseCode(302).setHeader("Location", files.url("/apk")));
    files.enqueue(new MockResponse().setBody(new Buffer().write(other)));
    main(() -> updates.check(TOKEN, "1.4.2"));
    await(Updates.State.AVAILABLE);
    main(() -> updates.install(TOKEN));
    await(Updates.State.FAILED);
    assertNull(files.takeRequest().getHeader("Authorization"));
    PackageInstaller installer = context.getPackageManager().getPackageInstaller();
    assertTrue("Nothing is left behind", installer.getMySessions().isEmpty());
  }

  @Test
  public void secretsAreEncryptedAndOldOnesToo() {
    SharedPreferences store = context.getSharedPreferences("online_speech", Context.MODE_PRIVATE);
    String before = Secret.GOOGLE.read(context), key = "AQ." + "synthetic-".repeat(4);
    try {
      Secret.GITHUB.save(context, TOKEN);
      store.edit().putString("key", key).commit(); // As version 1.4.1 kept it.
      Secret.restart();
      assertEquals(key, Secret.GOOGLE.read(context));
      assertEquals(TOKEN, Secret.GITHUB.read(context));
      for (Object value : store.getAll().values()) {
        assertFalse(value.toString().contains("synthetic"));
        assertFalse(value.toString().contains("github_pat_"));
      }
      Secret.restart();
      assertEquals(key, Secret.GOOGLE.read(context));
      store.edit().putString("github", "v1:12:bm90IGVuY3J5cHRlZCBieSB0aGlzIHBob25l").commit();
      Secret.restart();
      assertEquals("What this phone cannot open is as good as none", "", Secret.GITHUB.read(context));
    } finally {
      Secret.GITHUB.forget(context);
      if (before.isEmpty()) Secret.GOOGLE.forget(context);
      else Secret.GOOGLE.save(context, before);
    }
    assertFalse(store.contains("github"));
  }
}
