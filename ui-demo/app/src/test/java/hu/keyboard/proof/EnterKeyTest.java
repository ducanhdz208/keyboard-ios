// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.view.inputmethod.EditorInfo;
import org.junit.Test;

public class EnterKeyTest {
  private static EditorInfo editor(int imeOptions) {
    EditorInfo info = new EditorInfo();
    info.imeOptions = imeOptions;
    return info;
  }

  private static EditorInfo editor(int imeOptions, String label, int id) {
    EditorInfo info = editor(imeOptions);
    info.actionLabel = label;
    info.actionId = id;
    return info;
  }

  @Test public void primaryActionsKeepTheirEditorIds() {
    for (int action :
        new int[] {
          EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_DONE
        }) {
      assertTrue(EnterKey.primary(editor(action), false));
      assertTrue(EnterKey.acts(editor(action)));
      assertEquals(action, EnterKey.action(editor(action)));
    }
  }

  @Test public void navigationAndNewlinesUseANeutralKey() {
    assertFalse(EnterKey.primary(editor(EditorInfo.IME_ACTION_NEXT), false));
    assertTrue(EnterKey.acts(editor(EditorInfo.IME_ACTION_NEXT)));
    for (int action : new int[] {EditorInfo.IME_ACTION_UNSPECIFIED, EditorInfo.IME_ACTION_NONE}) {
      assertFalse(EnterKey.primary(editor(action), false));
      assertFalse("A new line", EnterKey.acts(editor(action)));
    }
    assertFalse("No field", EnterKey.primary(null, false));
  }

  @Test public void theActionsOfAndroidHaveIcons() {
    int[] actions = {
      EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEND,
      EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_PREVIOUS
    };
    String[] icons = {
      EnterKey.SEARCH, EnterKey.SEARCH, EnterKey.SEND, EnterKey.DONE, EnterKey.NEXT, EnterKey.PREVIOUS
    };
    for (int i = 0; i < actions.length; i++) {
      assertEquals(icons[i], EnterKey.label(editor(actions[i]), false));
      assertEquals("The name of an app", "Post", EnterKey.label(editor(actions[i], " Post ", 0), false));
      assertEquals("", EnterKey.label(editor(actions[i] | EditorInfo.IME_FLAG_NO_ENTER_ACTION), false));
    }
    assertEquals("The emoji search", EnterKey.SEARCH, EnterKey.label(null, true));
    assertEquals("A new line", "", EnterKey.label(editor(EditorInfo.IME_ACTION_NONE), false));
    assertEquals("No field", "", EnterKey.label(null, false));
  }

  @Test public void noEnterActionWinsOverAnAppLabel() {
    int options = EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_ENTER_ACTION;
    for (EditorInfo info : new EditorInfo[] {editor(options), editor(options, "Post", 4242)}) {
      assertFalse(EnterKey.primary(info, false));
      assertFalse(EnterKey.acts(info));
    }
  }

  @Test public void emojiSearchHasItsOwnPrimaryAction() {
    assertTrue(EnterKey.primary(editor(EditorInfo.IME_ACTION_UNSPECIFIED), true));
    assertTrue(EnterKey.primary(null, true));
  }

  /** An app may name an action of its own, which then counts for more than the one of Android's next to it. */
  @Test public void anActionOfTheAppsOwnIsAskedFor() {
    for (int standard : new int[] {EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_UNSPECIFIED}) {
      EditorInfo info = editor(standard, "Post", 4242);
      assertTrue(EnterKey.acts(info));
      assertEquals(4242, EnterKey.action(info));
      assertTrue(EnterKey.primary(info, false));
    }
    assertFalse(EnterKey.primary(editor(EditorInfo.IME_ACTION_NEXT, "Onward", 7), false));
    EditorInfo blank = editor(EditorInfo.IME_ACTION_SEARCH, " ", 4242);
    assertEquals("Without a name it is none", EditorInfo.IME_ACTION_SEARCH, EnterKey.action(blank));
  }

  /** android:imeOptions="actionSend" with android:imeActionLabel="Post", and no android:imeActionId. */
  @Test public void aNameWithoutANumberLeavesTheActionAsItIs() {
    for (int action : new int[] {EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_PREVIOUS}) {
      EditorInfo info = editor(action, "Post", 0);
      assertTrue(EnterKey.acts(info));
      assertEquals(action, EnterKey.action(info));
    }
    assertEquals(EditorInfo.IME_ACTION_UNSPECIFIED, EnterKey.action(editor(EditorInfo.IME_ACTION_UNSPECIFIED, "Post", 0)));
  }
}
