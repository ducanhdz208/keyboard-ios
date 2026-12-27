// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.clipboard;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.Animations;
import hu.keyboard.proof.R;
import hu.keyboard.proof.TypingActivity;

/** Deleting rows in an attached clipboard list, with its real collapse animation. */
@RunWith(AndroidJUnit4.class)
public final class ClipboardPanelTest {
  /** Longer than the 260 ms row collapse, with room for a slow emulator. */
  private static final long SETTLE_MS = 900;

  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final ClipboardHistory history = new ClipboardHistory();
  private TypingActivity activity;
  private FrameLayout host;
  private ClipboardPanel panel;

  @Before
  public void open() {
    Context context = instrumentation.getTargetContext();
    activity =
        (TypingActivity)
            instrumentation.startActivitySync(
                new Intent(context, TypingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  @After
  public void close() {
    instrumentation.runOnMainSync(activity::finish);
  }

  @Test
  public void deletingTheLastItemShowsTheEmptyState() {
    history.add("synthetic", 1, false);
    show();
    assertFalse(emptyStateShown());

    delete("synthetic");
    settle();
    assertTrue("The list stayed blank after its last item was deleted", emptyStateShown());
  }

  @Test
  public void deletingTheLastPinnedItemDropsItsHeader() {
    history.add("synthetic pinned", 1, false);
    history.togglePin("synthetic pinned");
    history.add("synthetic recent", 2, false);
    show();
    assertTrue(shown(R.string.clipboard_pinned));

    delete("synthetic pinned");
    settle();
    assertFalse("The header outlived its last item", shown(R.string.clipboard_pinned));
    assertNotNull(row("synthetic recent"));
    assertFalse(emptyStateShown());
  }

  @Test
  public void leavingDuringACollapseIsSafe() {
    for (int i = 1; i <= 4; i++) history.add("synthetic " + i, i, false);
    show();
    instrumentation.runOnMainSync(
        () -> {
          row("synthetic 3").performAccessibilityAction(R.id.clipboard_delete, null);
          host.removeView(panel);
        });
    settle();
    assertEquals(3, history.items().size());
  }

  private void show() {
    instrumentation.runOnMainSync(
        () -> {
          panel =
              new ClipboardPanel(
                  activity,
                  false,
                  false,
                  history,
                  new ClipboardPanel.Actions() {
                    public void paste(String text) {}
                    public void changed() {}
                    public void letters() {}
                  });
          host = new FrameLayout(activity);
          host.addView(panel, new FrameLayout.LayoutParams(-1, 900));
          activity.setContentView(host);
        });
    settle();
  }

  private void settle() {
    SystemClock.sleep(SETTLE_MS);
    instrumentation.waitForIdleSync();
  }

  private void delete(String text) {
    instrumentation.runOnMainSync(
        () -> row(text).performAccessibilityAction(R.id.clipboard_delete, null));
  }

  private View row(String text) {
    return find(panel, view -> text.contentEquals(String.valueOf(view.getContentDescription())));
  }

  private boolean emptyStateShown() {
    return shown(R.string.clipboard_empty_title);
  }

  /** Section headers are upper-cased, so this ignores case. */
  private boolean shown(int name) {
    String wanted = activity.getString(name);
    return find(
            panel,
            view -> view instanceof TextView t && wanted.equalsIgnoreCase(t.getText().toString()))
        != null;
  }

  private static View find(View view, java.util.function.Predicate<View> match) {
    if (match.test(view)) return view;
    if (view instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        View found = find(group.getChildAt(i), match);
        if (found != null) return found;
      }
    return null;
  }

  /** Rows and the lines between them, as "row" and "line". */
  private List<String> card() {
    List<String> children = new ArrayList<>();
    instrumentation.runOnMainSync(
        () -> {
          View row = row("synthetic 1");
          while (row.getParent() instanceof ViewGroup parent && !(parent instanceof LinearLayout)) row = parent;
          ViewGroup card = (ViewGroup) row.getParent();
          for (int i = 0; i < card.getChildCount(); i++)
            children.add(card.getChildAt(i) instanceof FrameLayout ? "row" : "line");
        });
    return children;
  }

  /** The second one goes while the first still folds up, and both look at the same line. */
  @Test
  public void rowsThatGoAtOnceLeaveNoLineBehind() throws Exception {
    try (Animations on = new Animations()) {
      for (String[] going : new String[][] {{"5", "4"}, {"4", "5"}, {"5", "4", "3"}, {"4", "2", "3"}, {"2", "4"}}) {
        while (!history.items().isEmpty()) history.remove(history.items().get(0).text());
        for (int i = 1; i <= 5; i++) history.add("synthetic " + i, i, false);
        show();
        assertEquals(9, card().size());
        for (String one : going) delete("synthetic " + one);
        assertEquals("They still fold up", 9, card().size());
        settle();
        List<String> wanted = new ArrayList<>(List.of("row"));
        for (int i = 1; i < 5 - going.length; i++) wanted.addAll(List.of("line", "row"));
        assertEquals(String.join(", ", going), wanted, card());
      }
    }
  }

  /** A swipe far enough to delete, which then belongs to somebody else, such as the list or the phone. */
  @Test
  public void aSwipeThatThePhoneTakesAwayDeletesNothing() {
    history.add("synthetic 1", 1, false);
    history.add("synthetic 2", 2, false);
    show();
    for (float far : new float[] {0.3f, 0.8f}) {
      swipe("synthetic 1", far, MotionEvent.ACTION_CANCEL);
      settle();
      assertEquals("Nothing is deleted", 2, history.items().size());
      instrumentation.runOnMainSync(
          () -> assertEquals("Nor left open", 0, row("synthetic 1").getTranslationX(), 0.5f));
    }
    swipe("synthetic 1", 0.8f, MotionEvent.ACTION_UP);
    settle();
    assertEquals("The finger itself does", 1, history.items().size());
  }

  private void swipe(String text, float far, int last) {
    instrumentation.runOnMainSync(
        () -> {
          View row = (View) row(text).getParent();
          long down = SystemClock.uptimeMillis();
          float from = row.getWidth() * 0.95f, y = row.getHeight() / 2f;
          for (int i = 0; i <= 11; i++) {
            int action = i == 0 ? MotionEvent.ACTION_DOWN : i > 10 ? last : MotionEvent.ACTION_MOVE;
            float x = from - row.getWidth() * far * Math.min(i, 10) / 10;
            MotionEvent event = MotionEvent.obtain(down, down + 16 * i, action, x, y, 0);
            row.dispatchTouchEvent(event);
            event.recycle();
          }
        });
  }
}
