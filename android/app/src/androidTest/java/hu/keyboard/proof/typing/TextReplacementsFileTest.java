// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.OwnSettings;

/** The file of the shortcuts on a device. The test has a folder and settings of its own, so it changes no list. */
@RunWith(AndroidJUnit4.class)
public final class TextReplacementsFileTest {
  private static final String FILE = "text_replacements.json", OWN = "replacements-file-test";

  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context target = instrumentation.getTargetContext();
  private final File folder = new File(target.getCacheDir(), "replacements-" + System.nanoTime());
  private final File file = new File(folder, FILE), bad = new File(folder, FILE + ".bad");
  private final SharedPreferences own = target.getSharedPreferences(OWN, Context.MODE_PRIVATE);
  private final Context context =
      new ContextWrapper(new OwnSettings(target, own)) {
        @Override
        public Context getApplicationContext() {
          return this;
        }

        @Override
        public File getNoBackupFilesDir() {
          return folder;
        }
      };

  @Before
  public void begin() {
    assertTrue(folder.mkdirs());
    assertTrue(own.edit().clear().commit());
  }

  @After
  public void clean() {
    File[] left = folder.listFiles();
    if (left != null) for (File each : left) each.delete();
    folder.delete();
    target.deleteSharedPreferences(OWN);
  }

  /** What {@code after} of an update got, once it and the number that goes up are done. */
  private TextReplacements update(UnaryOperator<TextReplacements> change) throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    AtomicReference<TextReplacements> got = new AtomicReference<>();
    TextReplacements.update(
        context,
        change,
        list -> {
          got.set(list);
          done.countDown();
        });
    assertTrue("No answer", done.await(10, TimeUnit.SECONDS));
    instrumentation.runOnMainSync(() -> {}); // The number goes up right after the answer, on the main thread.
    return got.get();
  }

  private TextReplacements load() throws Exception {
    return TextReplacements.load(context).get(10, TimeUnit.SECONDS);
  }

  private int changes() {
    return new KeyboardSettings(context).prefs.getInt(TextReplacements.CHANGED_KEY, 0);
  }

  private String read(File from) throws IOException {
    return new String(Files.readAllBytes(from.toPath()), StandardCharsets.UTF_8);
  }

  @Test
  public void whatIsWrittenIsReadAgainAndCounted() throws Exception {
    assertTrue("Nothing to begin with", load().isEmpty());
    assertEquals(0, changes());
    String phrase = "Đường Trần Phú\n\"Số 5\" \\ 😀";
    TextReplacements written = update(list -> list.put("@@", "me@example.com").put("dc", phrase));
    assertEquals(2, written.size());
    assertEquals(written.entries(), load().entries());
    assertEquals(phrase, load().expand("dc"));
    assertEquals(1, changes());
    update(list -> list.remove("@@"));
    assertEquals(List.of(new TextReplacements.Entry("dc", phrase)), load().entries());
    assertEquals(2, changes());
  }

  /** The second is asked for before the first is written, and goes on from what that wrote. */
  @Test
  public void twoChangesOneAfterTheOtherBothCount() throws Exception {
    CountDownLatch done = new CountDownLatch(2);
    TextReplacements.update(context, list -> list.put("omw", "On my way!"), list -> done.countDown());
    TextReplacements.update(context, list -> list.put("brb", "be right back"), list -> done.countDown());
    assertTrue("No answer", done.await(10, TimeUnit.SECONDS));
    instrumentation.runOnMainSync(() -> {});
    assertEquals("On my way!", load().expand("omw"));
    assertEquals("be right back", load().expand("brb"));
    assertEquals(2, changes());
  }

  @Test
  public void aChangeThatFailsLeavesTheFile() throws Exception {
    update(list -> list.put("omw", "On my way!"));
    String before = read(file);
    assertNull(
        update(
            list -> {
              throw new IllegalStateException("Made to fail");
            }));
    assertNull("Nor one that cannot be used", update(list -> list.put("two words", "phrase")));
    assertEquals(before, read(file));
    assertEquals(1, changes());
    assertFalse("It was not damaged", bad.exists());
  }

  @Test
  public void aDamagedFileIsPutAsideAndTheNextChangeWorks() throws Exception {
    String damaged = "[{\"shortcut\": \"omw\", \"phr";
    Files.write(file.toPath(), damaged.getBytes(StandardCharsets.UTF_8));
    assertTrue(load().isEmpty());
    assertEquals("Kept as it was", damaged, read(bad));
    assertFalse(file.exists());
    assertNotNull(update(list -> list.put("brb", "be right back")));
    assertEquals("be right back", load().expand("brb"));
    assertEquals(1, changes());
    assertEquals(damaged, read(bad));
  }
}
