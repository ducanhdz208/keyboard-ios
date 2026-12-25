// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.Manifest;
import android.content.Context;
import android.content.ContextWrapper;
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

@RunWith(AndroidJUnit4.class)
public final class PrivacyBoundaryTest {
  @Test
  public void asksForNothingButTheMicrophoneTheNetworkAndUpdates() throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    String[] permissions = context.getPackageManager()
        .getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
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

  @Test
  public void speechCannotStartWithoutSeparateApproval() {
    Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    SharedPreferences prefs = target.getSharedPreferences("speech-test-" + System.nanoTime(), 0);
    Context context = new ContextWrapper(target) {
      @Override
      public SharedPreferences getSharedPreferences(String name, int mode) { return prefs; }
    };
    AtomicBoolean callback = new AtomicBoolean();
    Dictation.Listener listener = new Dictation.Listener() {
      public void status(String value) { callback.set(true); }
      public void partial(String value) { callback.set(true); }
      public void piece(String value) { callback.set(true); }
      public void finished(int error) { callback.set(true); }
    };
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      OnlineDictation online = new OnlineDictation(context, listener, word -> false);
      try {
        online.start("AQ.synthetic", List.of("en-US"), true, false);
        fail("Online speech started before approval");
      } catch (IllegalStateException expected) {
        assertFalse(online.active());
        assertFalse(callback.get());
      } finally {
        online.cancel();
      }
      Dictation dictation = new Dictation(context, listener, word -> false);
      try {
        dictation.start("en-US");
        fail("Speech started before approval");
      } catch (IllegalStateException expected) {
        assertEquals("External speech recognition has not been approved", expected.getMessage());
        assertFalse(dictation.active());
        assertFalse(callback.get());
      } finally {
        dictation.cancel();
      }
    });
  }

  @Test
  public void turningClipboardHistoryOffDeletesFileWithoutActiveService() throws Exception {
    Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    SharedPreferences prefs = target.getSharedPreferences("clip-pref-test-" + System.nanoTime(), 0);
    java.io.File tempDir = new java.io.File(target.getCacheDir(), "clip-dir-" + System.nanoTime());
    assertTrue(tempDir.mkdirs());
    Context context =
        new ContextWrapper(target) {
          @Override
          public SharedPreferences getSharedPreferences(String name, int mode) {
            return prefs;
          }

          @Override
          public java.io.File getNoBackupFilesDir() {
            return tempDir;
          }
        };
    try {
      KeyboardSettings settings = new KeyboardSettings(context);
      ClipboardHistory history = new ClipboardHistory();
      history.add("SYNTHETIC_PINNED", 1, false);
      history.togglePin("SYNTHETIC_PINNED");
      history.add("SYNTHETIC_REGULAR", 2, false);
      java.io.File file = KeyboardService.clipboardFile(context);
      java.nio.file.Files.write(
          file.toPath(),
          history.encode(Secret::seal).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      assertTrue(file.exists());
      settings.setClipboardHistory(false);
      assertFalse(settings.enabled("clipboard_suggest", true));
      assertFalse("History file must be deleted immediately", file.exists());
      settings.setClipboardHistory(true);
      assertFalse("Re-enabling must not resurrect deleted items", file.exists());
    } finally {
      java.io.File[] children = tempDir.listFiles();
      if (children != null) for (java.io.File child : children) child.delete();
      tempDir.delete();
    }
  }
}
