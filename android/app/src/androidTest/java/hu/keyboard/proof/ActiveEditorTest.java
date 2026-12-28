// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Apps answer the keyboard's questions about their text in many ways, and some hardly at all. */
@RunWith(AndroidJUnit4.class)
public final class ActiveEditorTest {
  /** What an app says about its cursor: around it, and in the whole text; null where it does not answer. */
  private record Answers(SurroundingText around, ExtractedText whole) {}

  private static int cursor(Answers app) {
    int[] cursor = {0};
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      View view = new View(InstrumentationRegistry.getInstrumentation().getTargetContext());
      InputConnection connection = new BaseInputConnection(view, true) {
        @Override
        public SurroundingText getSurroundingText(int before, int after, int flags) {
          return app.around;
        }

        @Override
        public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
          return app.whole;
        }
      };
      cursor[0] = new ActiveEditor(new InputMethodService() {
        @Override
        public InputConnection getCurrentInputConnection() {
          return connection;
        }
      }).cursor();
    });
    return cursor[0];
  }

  private static ExtractedText whole(int offset, int end) {
    ExtractedText text = new ExtractedText();
    text.text = "synthetic";
    text.startOffset = offset;
    text.selectionStart = text.selectionEnd = end;
    return text;
  }

  @Test
  public void theCursorIsWhereTheAppSays() {
    assertEquals(12, cursor(new Answers(new SurroundingText("", 0, 0, 12), null)));
    assertEquals(15, cursor(new Answers(new SurroundingText("abc", 3, 3, 12), null)));
    assertEquals(9, cursor(new Answers(null, whole(4, 5))));
    assertEquals("It does not know its place", 9, cursor(new Answers(new SurroundingText("abc", 3, 3, -1), whole(4, 5))));
  }

  /** Before anybody has touched its text an app may have no cursor at all, which is no place one before the text. */
  @Test
  public void withoutACursorThereIsNoPlace() {
    assertEquals(-1, cursor(new Answers(new SurroundingText("abc", -1, -1, 12), null)));
    assertEquals(9, cursor(new Answers(new SurroundingText("abc", -1, -1, 12), whole(4, 5))));
    assertEquals(-1, cursor(new Answers(null, whole(4, -1))));
    assertEquals(-1, cursor(new Answers(null, whole(-1, 5))));
    assertEquals(-1, cursor(new Answers(null, null)));
  }

  /** When getSurroundingText returns null, follows() falls back to getTextBeforeCursor and getSelectedText. */
  @Test
  public void followsFallsBackWhenSurroundingTextIsNull() {
    boolean[] results = new boolean[3];
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      View view = new View(InstrumentationRegistry.getInstrumentation().getTargetContext());
      String[] selected = {""};
      InputConnection connection = new BaseInputConnection(view, true) {
        @Override
        public SurroundingText getSurroundingText(int before, int after, int flags) {
          return null;
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
          return "hello ";
        }

        @Override
        public CharSequence getSelectedText(int flags) {
          return selected[0];
        }
      };
      ActiveEditor editor = new ActiveEditor(new InputMethodService() {
        @Override
        public InputConnection getCurrentInputConnection() {
          return connection;
        }
      });
      results[0] = editor.follows("hello ");
      results[1] = editor.follows("world ");
      selected[0] = "x";
      results[2] = editor.follows("hello ");
    });
    assertTrue(results[0]);
    assertFalse(results[1]);
    assertFalse(results[2]);
  }
}
