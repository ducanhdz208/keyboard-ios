// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.clipboard.ClipboardFile;
import hu.keyboard.proof.clipboard.ClipboardHistory;
import hu.keyboard.proof.clipboard.Envelope;
import hu.keyboard.proof.dictation.Dictation;
import hu.keyboard.proof.dictation.OnlineDictation;

/** What the app may do, who can open which part of it, and that nobody else gets to read what it keeps. */
@RunWith(AndroidJUnit4.class)
public final class PrivacyBoundaryTest {
  @Test
  public void asksForNothingButTheMicrophoneTheNetworkAndUpdates() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    PackageManager packages = context.getPackageManager();
    String[] permissions =
        packages.getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
    // The network is for dictation and updates alone, see NetworkBoundaryTest.
    assertEquals(Set.of(Manifest.permission.INTERNET, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.REQUEST_INSTALL_PACKAGES),
        Set.of(permissions));
  }

  /** Whatever other apps can open is a way in, so it is only what Android and the launcher need. */
  @Test
  public void otherAppsReachTheKeyboardAndTheSettingsOnly() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    PackageInfo app = context.getPackageManager().getPackageInfo(context.getPackageName(),
        PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS
            | PackageManager.GET_PROVIDERS);
    Set<String> open = new HashSet<>();
    for (ComponentInfo[] all : new ComponentInfo[][] {app.activities, app.services, app.receivers, app.providers})
      if (all != null)
        for (ComponentInfo one : all)
          if (one.exported && !one.name.startsWith("hu.keyboard.proof.debug.")) open.add(one.name);
    assertEquals(Set.of(KeyboardService.class.getName(), SettingsActivity.class.getName()), open);
    for (ServiceInfo service : app.services)
      if (service.exported) assertEquals(Manifest.permission.BIND_INPUT_METHOD, service.permission);
  }

  /** Neither way to dictate may hand the sound to anybody before the user has agreed to that, whoever starts it. */
  @Test
  public void speechCannotStartWithoutSeparateApproval() {
    Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    String name = "speech-test-" + System.nanoTime();
    Context context = new OwnSettings(target, target.getSharedPreferences(name, Context.MODE_PRIVATE));
    String refusal = "The user has not agreed to speech recognition";
    AtomicBoolean callback = new AtomicBoolean();
    Dictation.Listener listener = new Dictation.Listener() {
      public void ready() { callback.set(true); }
      public void status(String value) { callback.set(true); }
      public void partial(String value) { callback.set(true); }
      public void piece(String value) { callback.set(true); }
      public void finished(int error) { callback.set(true); }
    };
    main(() -> {
      OnlineDictation online = new OnlineDictation(context, listener, word -> false);
      try {
        online.start("AQ.synthetic", List.of("en-US"), true, false);
        fail("Online speech started before approval");
      } catch (IllegalStateException refused) {
        assertEquals(refusal, refused.getMessage());
        assertFalse(online.active());
        assertFalse("Somebody has heard of it", callback.get());
      } finally {
        online.cancel();
      }
      Dictation dictation = new Dictation(context, listener, word -> false);
      try {
        dictation.start("en-US");
        fail("The phone's speech service started before approval");
      } catch (IllegalStateException refused) {
        assertEquals(refusal, refused.getMessage());
        assertFalse(dictation.active());
        assertFalse("Somebody has heard of it", callback.get());
      } finally {
        dictation.cancel();
      }
    });
    target.deleteSharedPreferences(name);
  }

  private interface Check {
    void run(Context context, java.io.File file) throws Exception;
  }

  /** Runs a check with preferences and a clipboard list of its own. */
  private static void withClipboardFile(Check check) throws Exception {
    Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    SharedPreferences prefs = target.getSharedPreferences("clip-pref-test-" + System.nanoTime(), 0);
    java.io.File tempDir = new java.io.File(target.getCacheDir(), "clip-dir-" + System.nanoTime());
    assertTrue(tempDir.mkdirs());
    Context context =
        new OwnSettings(target, prefs) {
          @Override
          public java.io.File getNoBackupFilesDir() {
            return tempDir;
          }
        };
    try {
      check.run(context, ClipboardFile.of(context));
    } finally {
      java.io.File[] children = tempDir.listFiles();
      if (children != null) for (java.io.File child : children) child.delete();
      tempDir.delete();
    }
  }

  private static String text(java.io.File file) throws Exception {
    return new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
  }

  @Test
  public void theClipboardListIsEncryptedAsAWhole() throws Exception {
    withClipboardFile((context, file) -> {
      assertEquals(List.of(), ClipboardFile.read(context).join().items());
      ClipboardHistory history = new ClipboardHistory();
      history.add("SYNTHETIC_ORDINARY", 1, false);
      history.add("SYNTHETIC_MARKED", 2, true);
      history.add("SYNTHETIC_LONG " + "x".repeat(ClipboardHistory.MAX_CHARS - 20), 3, false);
      ClipboardFile.write(context, history);
      assertEquals(history.items(), ClipboardFile.read(context).join().items());
      assertFalse(text(file).contains("SYNTHETIC"));
      java.nio.file.Files.write(file.toPath(), "clipboard-sealed\ndamaged".getBytes());
      assertEquals(List.of(), ClipboardFile.read(context).join().items());
    });
  }

  /** Up to 1.7.1 only what looked like a secret was encrypted. The update must not leave the rest behind. */
  @Test
  public void aListFromAnEarlierVersionIsEncryptedWhenItIsRead() throws Exception {
    withClipboardFile((context, file) -> {
      String old = "clipboard-v2\nt7\n" + Secret.seal("SYNTHETIC_MARKED\n") + "\n4\t3\t\n3\t0\tSYNTHETIC_ORDINARY\n";
      java.nio.file.Files.write(file.toPath(), old.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      for (int start = 0; start < 2; start++) {
        ClipboardHistory history = ClipboardFile.read(context).join();
        assertEquals(2, history.items().size());
        assertEquals("SYNTHETIC_MARKED", history.items().get(0).text());
        assertTrue(history.items().get(0).pinned() && history.items().get(0).secret());
        assertEquals("SYNTHETIC_ORDINARY", history.items().get(1).text());
        assertTrue(history.seen("t7"));
        assertFalse(text(file), text(file).contains("SYNTHETIC"));
      }
    });
  }

  @Test
  public void turningClipboardHistoryOffDeletesFileWithoutActiveService() throws Exception {
    withClipboardFile((context, file) -> {
      KeyboardSettings settings = new KeyboardSettings(context);
      ClipboardHistory history = new ClipboardHistory();
      history.add("SYNTHETIC_PINNED", 1, false);
      history.togglePin("SYNTHETIC_PINNED");
      history.add("SYNTHETIC_REGULAR", 2, false);
      ClipboardFile.write(context, history);
      ClipboardFile.read(context).join();
      assertTrue(file.exists());
      ClipboardFile.write(context, history); // Still on its way when the history is turned off.
      settings.setClipboardHistory(false);
      assertFalse(settings.enabled("clipboard_suggest", true));
      assertFalse("History file must be deleted immediately", file.exists());
      ClipboardFile.read(context).join();
      assertFalse("What was still to be written comes too late", file.exists());
      settings.setClipboardHistory(true);
      assertFalse("Re-enabling must not resurrect deleted items", file.exists());
    });
  }

  /** allowBackup="false" is not enough for that since Android 12. */
  @Test
  public void nothingIsCopiedToAnotherPhoneOrTheCloud() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    int rules = 0;
    try (var manifest = context.getAssets().openXmlResourceParser("AndroidManifest.xml")) {
      while (manifest.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT)
        for (int i = 0; i < Math.max(0, manifest.getAttributeCount()); i++)
          if (manifest.getAttributeNameResource(i) == android.R.attr.dataExtractionRules)
            rules = manifest.getAttributeResourceValue(i, 0);
    }
    assertEquals(R.xml.data_extraction_rules, rules);
    Set<String> cloud = new HashSet<>(), phone = new HashSet<>();
    try (var parser = context.getResources().getXml(rules)) {
      Set<String> section = null;
      while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
        if (parser.getEventType() != org.xmlpull.v1.XmlPullParser.START_TAG) continue;
        switch (parser.getName()) {
          case "cloud-backup" -> section = cloud;
          case "device-transfer" -> section = phone;
          case "exclude" -> {
            assertEquals(".", parser.getAttributeValue(null, "path"));
            section.add(parser.getAttributeValue(null, "domain"));
          }
          case "include" -> fail("Something is copied after all");
          default -> {}
        }
      }
    }
    Set<String> all =
        Set.of("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database",
            "device_sharedpref");
    assertEquals(all, cloud);
    assertEquals(all, phone);
  }

  /** Lets everything run that the clipboard file has under way, also what comes back to the main thread. */
  private static void settleClipboardFile(Context context) {
    for (int round = 0; round < 3; round++) {
      ClipboardFile.read(context).join();
      InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
  }

  private static void main(Runnable action) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
  }

  /** The keystore turns questions down while it is busy. That must cost nobody their list. */
  @Test
  public void aKeystoreThatFailsLeavesTheListInItsFileAlone() throws Exception {
    Envelope works = ClipboardFile.envelope;
    try {
      withClipboardFile((context, file) -> {
        ClipboardHistory history = new ClipboardHistory();
        history.add("SYNTHETIC_PINNED", 1, false);
        history.togglePin("SYNTHETIC_PINNED");
        main(() -> ClipboardFile.write(context, history));
        settleClipboardFile(context);
        String before = text(file);

        // It cannot encrypt. A file that could be written before stays.
        ClipboardFile.envelope = new Envelope(text -> "", text -> "");
        history.add("SYNTHETIC_NEW", 2, false);
        main(() -> ClipboardFile.write(context, history));
        settleClipboardFile(context);
        assertEquals(before, text(file));

        // It cannot decrypt at the start of the next keyboard, which has an empty list then, and a new copy.
        ClipboardHistory next = ClipboardFile.read(context).join();
        assertTrue(next.unread());
        assertEquals(List.of(), next.items());
        next.add("SYNTHETIC_COPY", 3, false);
        main(() -> ClipboardFile.write(context, next));
        settleClipboardFile(context);
        assertEquals("One copy took the place of the whole list", before, text(file));
        assertEquals("SYNTHETIC_COPY", next.items().get(0).text());

        // It works again: both are there, in the list and in the file.
        ClipboardFile.envelope = new Envelope(Secret::seal, Secret::open);
        int[] done = {0};
        main(() -> ClipboardFile.recover(context, next, () -> done[0]++));
        settleClipboardFile(context);
        assertEquals(1, done[0]);
        assertFalse(next.unread());
        for (ClipboardHistory one : List.of(next, ClipboardFile.read(context).join()))
          assertEquals(
              List.of("SYNTHETIC_PINNED", "SYNTHETIC_COPY"),
              one.items().stream().map(ClipboardHistory.Item::text).collect(java.util.stream.Collectors.toList()));
      });
    } finally {
      ClipboardFile.envelope = works;
    }
  }

  @Test
  public void turningTheHistoryOffWinsOverAListThatIsReadLate() throws Exception {
    withClipboardFile((context, file) -> {
      java.nio.file.Files.write(file.toPath(), "clipboard-sealed\ndamaged".getBytes());
      ClipboardHistory history = ClipboardFile.read(context).join();
      assertTrue(history.unread());
      main(() -> {
        ClipboardFile.recover(context, history, () -> fail("Nobody wants it any more"));
        ClipboardFile.delete(context);
        history.clear();
        history.add("SYNTHETIC_AFTERWARDS", 1, false);
        ClipboardFile.write(context, history);
      });
      settleClipboardFile(context);
      assertEquals("A new list", 1, ClipboardFile.read(context).join().items().size());
    });
  }
}
