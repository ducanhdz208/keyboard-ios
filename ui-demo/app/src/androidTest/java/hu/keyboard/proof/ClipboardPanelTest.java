// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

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
}
