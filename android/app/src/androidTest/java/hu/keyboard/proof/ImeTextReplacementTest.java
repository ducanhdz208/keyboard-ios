// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.os.SystemClock;
import android.widget.EditText;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.typing.TextReplacements;

/** Shortcuts typed on the keyboard into real fields. */
@RunWith(AndroidJUnit4.class)
public class ImeTextReplacementTest extends ImeFixture {
  /** The phone's own list, which is put back afterwards. Null where the test is skipped. */
  private TextReplacements kept;

  @Before
  public void shortcuts() throws Exception {
    kept = TextReplacements.load(context).get(10, TimeUnit.SECONDS);
    store(list -> TextReplacements.empty().put("omw", "On my way!").put("@@", "me@example.com"));
  }

  @After
  public void putBack() throws Exception {
    if (kept != null) store(list -> kept);
  }

  /** Changes the list as the settings do, and waits until the keyboard has been told. */
  private void store(UnaryOperator<TextReplacements> change) throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    TextReplacements[] written = {null};
    TextReplacements.update(
        context,
        change,
        list -> {
          written[0] = list;
          done.countDown();
        });
    assertTrue(done.await(10, TimeUnit.SECONDS));
    assertNotNull("The list is written", written[0]);
    instrumentation.waitForIdleSync();
  }

  private void type(String keys) throws Exception {
    for (char key : keys.toCharArray()) {
      if (key == '@') tap(686, 2280); // The key that address fields have beside the space bar.
      else key(key == ' ' ? "space" : String.valueOf(Character.toUpperCase(key)), false);
    }
  }

  private void write(EditText field, String text) {
    instrumentation.runOnMainSync(
        () -> {
          field.setText(text);
          field.setSelection(field.length());
        });
    SystemClock.sleep(300);
  }

  /** A keyboard that has just started may still be reading the list: the first shortcut is typed until it works. */
  private void typeUntil(EditText field, String keys, String wanted) throws Exception {
    for (int i = 0; i < 20 && !wanted.contentEquals(field.getText()); i++) {
      if (i > 0) SystemClock.sleep(500);
      write(field, "");
      type(keys);
      SystemClock.sleep(300);
    }
    expect(field, wanted);
  }

  private void expandsAndComesBack(EditText field) throws Exception {
    typeUntil(field, "omw ", "On my way! ");
    key("delete", false);
    expect(field, "omw");
    type(" ");
    SystemClock.sleep(300);
    expect(field, "omw ");
    // Only that one stays as typed.
    type("omw ");
    expect(field, "omw On my way! ");
  }

  @Test
  public void aShortcutExpandsAndBackspaceBringsItBack() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    expandsAndComesBack(field);
    write(field, "");
    type("omw");
    key("return", false);
    expect(field, "On my way!\n");
  }

  /** Without the strip and auto-correct no word is composed. */
  @Test
  public void aShortcutExpandsAlsoWhereNoWordIsComposed() throws Exception {
    expandsAndComesBack(focus(R.id.test_message));
  }

  @Test
  public void anAtShortcutExpandsInAnEmailField() throws Exception {
    EditText field = focus(R.id.test_email);
    typeUntil(field, "@@ ", "me@example.com ");
    key("delete", false);
    expect(field, "@@");
    type(" ");
    SystemClock.sleep(300);
    expect(field, "@@ ");
    // Only a shortcut that stands on its own.
    write(field, "");
    type("foo@@ ");
    SystemClock.sleep(300);
    expect(field, "foo@@ ");
  }

  @Test
  public void nothingExpandsInAPasswordField() throws Exception {
    typeUntil(focus(R.id.test_message), "omw ", "On my way! "); // The list is there.
    EditText field = focus(R.id.test_password);
    write(field, "");
    type("omw ");
    SystemClock.sleep(500);
    expect(field, "omw ");
    write(field, "");
    type("@@ ");
    SystemClock.sleep(500);
    expect(field, "@@ ");
  }

  @Test
  public void aChangeSavedWhileTheKeyboardIsOpenWorksAtOnce() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    typeUntil(field, "omw ", "On my way! ");
    int height = keyboardBounds().height();

    store(list -> list.put("brb", "be right back"));
    SystemClock.sleep(500);
    write(field, "");
    type("brb ");
    expect(field, "be right back ");

    store(list -> list.put("omw", "Almost there").remove("brb"));
    SystemClock.sleep(500);
    write(field, "");
    type("omw brb ");
    expect(field, "Almost there brb ");
    assertEquals("The keyboard stayed as it was", height, keyboardBounds().height());
  }
}
