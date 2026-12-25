// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.InputStream;
import java.net.InetAddress;
import java.security.MessageDigest;
import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import okio.Buffer;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The beta replaces itself with the next one, which waits in /data/local/tmp/next.apk, from a made-up GitHub.
 * That ends the app and this test with it; docs/RELEASE.md tells what to look at then.
 */
@RunWith(AndroidJUnit4.class)
public final class BetaUpdatesTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  private byte[] shell(String command) throws Exception {
    try (InputStream in =
        new ParcelFileDescriptor.AutoCloseInputStream(
            InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command))) {
      return in.readAllBytes();
    }
  }

  @Test
  public void theNextBetaGoesInWhileTheScreenIsOff() throws Exception {
    byte[] apk = shell("cat /data/local/tmp/next.apk");
    org.junit.Assume.assumeTrue("No next beta to install", apk.length > 1_000_000);
    shell("appops set " + context.getPackageName() + " REQUEST_INSTALL_PACKAGES allow");
    HeldCertificate certificate =
        new HeldCertificate.Builder()
            .addSubjectAlternativeName(InetAddress.getByName("localhost").getCanonicalHostName())
            .build();
    HandshakeCertificates server = new HandshakeCertificates.Builder().heldCertificate(certificate).build();
    HandshakeCertificates trust =
        new HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate()).build();
    MockWebServer github = new MockWebServer();
    github.useHttps(server.sslSocketFactory(), false);
    github.start();
    String releases = github.url("/x/releases/").toString();
    StringBuilder sum = new StringBuilder();
    for (byte b : MessageDigest.getInstance("SHA-256").digest(apk)) sum.append(String.format("%02x", b));
    github.enqueue(
        new MockResponse()
            .setBody(
                "{\"tag_name\":\"v99.0.0-beta.1\",\"body\":\"\",\"assets\":[{\"name\":\"Keyboard-iOS-99.0.0-beta.1.apk\",\"url\":\""
                    + releases + "assets/1\",\"digest\":\"sha256:" + sum + "\",\"size\":" + apk.length + "}]}"));
    github.enqueue(new MockResponse().setBody(new Buffer().write(apk)));
    Updates[] updates = new Updates[1];
    InstrumentationRegistry.getInstrumentation()
        .runOnMainSync(
            () -> {
              BetaUpdates.start(context);
              updates[0] =
                  new Updates(
                      context,
                      new OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager()).build(),
                      () -> new Updates.Source(releases + "latest", releases + "assets/", "github_pat_synthetic"));
              updates[0].listen(
                  () -> {
                    if (updates[0].state() == Updates.State.AVAILABLE) updates[0].fetch();
                    if (updates[0].state() == Updates.State.READY) BetaUpdates.waiting = updates[0];
                  });
              updates[0].check(Updates.installed(context));
            });
    for (int i = 0; i < 200 && BetaUpdates.waiting == null; i++) SystemClock.sleep(50);
    assertNotNull("Not downloaded: " + updates[0].state(), BetaUpdates.waiting);
    SystemClock.sleep(1500);
    assertNotNull("It waits while the screen is on", BetaUpdates.waiting);
    shell("input keyevent KEYCODE_SLEEP");
    SystemClock.sleep(15_000);
    fail("Still here: " + updates[0].state());
  }
}
