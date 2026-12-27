// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.InputStream;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.SocketPolicy;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import okio.Buffer;
import org.junit.After;
import org.junit.Before;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;
import hu.keyboard.proof.Secret;

/**
 * The beta looks for the next one at a made-up GitHub. In the last test it replaces itself with the one that waits in
 * /data/local/tmp/next.apk. That ends the app and this test with it; docs/RELEASE.md tells what to look at then.
 */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public final class BetaUpdatesTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  private MockWebServer github;
  private String releases;
  private OkHttpClient client;
  private Updates updates;

  @Before
  public void serve() throws Exception {
    HeldCertificate certificate =
        new HeldCertificate.Builder()
            .addSubjectAlternativeName(InetAddress.getByName("localhost").getCanonicalHostName())
            .build();
    HandshakeCertificates server = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
    HandshakeCertificates trust =
        new HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate()).build();
    github = new MockWebServer();
    github.useHttps(server.sslSocketFactory(), false);
    github.start();
    releases = github.url("/x/releases/").toString();
    client = new OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager()).build();
    updates =
        new Updates(
            context, client, () -> new Updates.Source(releases + "latest", releases + "assets/", "github_pat_synthetic"));
    shell("appops set " + context.getPackageName() + " REQUEST_INSTALL_PACKAGES allow");
  }

  @After
  public void close() throws Exception {
    Secret.GITHUB.forget(context);
    github.shutdown();
  }

  private static byte[] shell(String command) throws Exception {
    try (InputStream in =
        new ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command))) {
      return in.readAllBytes();
    }
  }

  private static void main(Runnable action) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
  }

  private void await(Updates.State state) {
    await(state.name(), () -> updates.state() == state);
  }

  private static void await(String what, BooleanSupplier done) {
    for (int i = 0; i < 200 && !done.getAsBoolean(); i++) SystemClock.sleep(50);
    assertTrue("Timed out: " + what, done.getAsBoolean());
  }

  /** Android stops a job when Wi-Fi goes away, for one. */
  @Test
  public void aStoppedJobLetsGoOfItsConnectionAndTheNextOneGoesOn() throws Exception {
    String job = " " + context.getPackageName() + " 1";
    github.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
    github.enqueue(new MockResponse().setResponseCode(503));
    Secret.GITHUB.save(context, "github_pat_synthetic");
    main(
        () -> {
          BetaUpdates.updates = updates;
          BetaUpdates.start(context);
        });
    shell("cmd jobscheduler run -f" + job);
    assertNotNull("The job asks", github.takeRequest(10, TimeUnit.SECONDS));
    assertEquals(Updates.State.CHECKING, updates.state());
    shell("cmd jobscheduler timeout" + job);
    await(Updates.State.IDLE);
    await("The connection ends", () -> client.dispatcher().runningCallsCount() == 0);
    shell("cmd jobscheduler run -f" + job);
    assertNotNull("The next job asks as well", github.takeRequest(10, TimeUnit.SECONDS));
    await(Updates.State.FAILED);
  }

  @Test
  public void theNextBetaGoesInWhileTheScreenIsOff() throws Exception {
    byte[] apk = shell("cat /data/local/tmp/next.apk");
    org.junit.Assume.assumeTrue("No next beta to install", apk.length > 1_000_000);
    StringBuilder sum = new StringBuilder();
    for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) sum.append(String.format("%02x", b));
    github.enqueue(
        new MockResponse()
            .setBody(
                "{\"tag_name\":\"v99.0.0-beta.1\",\"body\":\"\",\"assets\":[{\"name\":\"Keyboard-iOS-99.0.0-beta.1.apk\",\"url\":\""
                    + releases + "assets/1\",\"digest\":\"sha256:" + sum + "\",\"size\":" + apk.length + "}]}"));
    github.enqueue(new MockResponse().setBody(new Buffer().write(apk)));
    main(
        () -> {
          BetaUpdates.start(context);
          updates.listen(
              () -> {
                if (updates.state() == Updates.State.AVAILABLE) updates.fetch();
                if (updates.state() == Updates.State.READY) BetaUpdates.waiting = updates;
              });
          updates.check(Updates.installed(context));
        });
    for (int i = 0; i < 200 && BetaUpdates.waiting == null; i++) SystemClock.sleep(50);
    assertNotNull("Not downloaded: " + updates.state(), BetaUpdates.waiting);
    SystemClock.sleep(1500);
    assertNotNull("It waits while the screen is on", BetaUpdates.waiting);
    shell("input keyevent KEYCODE_SLEEP");
    SystemClock.sleep(15_000);
    fail("Still here: " + updates.state());
  }
}
