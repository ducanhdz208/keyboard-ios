// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.R;
import hu.keyboard.proof.TypingActivity;

/** The emoji panel and its strip, without a window. */
@RunWith(AndroidJUnit4.class)
public final class EmojiViewsTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context target = instrumentation.getTargetContext();
  private final SharedPreferences prefs = target.getSharedPreferences("emoji-test-" + System.nanoTime(), 0);
  private final Context context =
      new ContextWrapper(target) {
        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
          return prefs;
        }
      };
  private final List<String> written = new ArrayList<>();
  private int cleared, erased, languages, pickers;
  /** Whether the panel stands in a field of which something may be kept. */
  private boolean keeps = true;
  private EmbeddedEmojiView panel;

  private static void size(View view, int width, int height) {
    view.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
    view.layout(0, 0, width, height);
  }

  private static void touch(View view, long down, long time, int action, float x, float y) {
    MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
    event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
    view.dispatchTouchEvent(event);
    event.recycle();
  }

  // ---- The strip ----

  /** Android asks for the nodes of a view, draws it and hands it touches in any size, also in none. */
  @Test
  public void theStripTakesAnySize() {
    instrumentation.runOnMainSync(
        () -> {
          EmojiCatalog catalog = EmojiCatalog.get(context);
          KeyboardSettings settings = new KeyboardSettings(context);
          List<EmojiStrip.Section> many = new ArrayList<>();
          for (int group = 1; group < 9; group++)
            many.add(new EmojiStrip.Section("Group", catalog.filter(settings, group, "", "en")));
          int[] picked = {0};
          EmojiStrip strip =
              new EmojiStrip(
                  context,
                  Typeface.DEFAULT,
                  Typeface.DEFAULT,
                  false,
                  "en",
                  new EmojiStrip.Listener() {
                    public void pick(EmojiCatalog.Entry entry) { picked[0]++; }
                    public void hold(EmojiCatalog.Entry entry) {}
                    public void section(int index) {}
                  });
          Bitmap bitmap = Bitmap.createBitmap(1080, 700, Bitmap.Config.ARGB_8888);
          int header = Math.round(18 * context.getResources().getDisplayMetrics().density);
          int[][] sizes = {
            {0, 0}, {1080, 0}, {0, 600}, {1080, 1}, {1080, header - 1}, {1080, header}, {1080, header + 1}, {1080, 600},
            {1080, 0}, {1080, 300}
          };
          for (int[] size : sizes)
            for (List<EmojiStrip.Section> sections : List.of(many, List.<EmojiStrip.Section>of(), many.subList(0, 2), many)) {
              String what = size[0] + " x " + size[1] + ", " + sections.size() + " sections";
              strip.setSections(sections);
              size(strip, size[0], size[1]);
              for (int s = -1; s < 9; s++) strip.showSection(s, s % 2 == 0);
              strip.setSections(sections);
              strip.draw(new Canvas(bitmap));
              long now = SystemClock.uptimeMillis();
              for (float y : new float[] {-50, 0, header - 1, header, header + 1, size[1] - 1, size[1], size[1] + 50}) {
                touch(strip, now, now, MotionEvent.ACTION_DOWN, 40, y);
                touch(strip, now, now + 30, MotionEvent.ACTION_UP, 40, y);
              }
              var nodes = strip.getAccessibilityNodeProvider();
              assertNotNull(what, nodes.createAccessibilityNodeInfo(View.NO_ID));
              for (int id : new int[] {0, 1, 1 << 16, 7 << 16, 9 << 16, 0xffff, Integer.MAX_VALUE})
                nodes.createAccessibilityNodeInfo(id);
              nodes.performAction(8 << 16, AccessibilityNodeInfo.ACTION_CLICK, null);
              strip.goTo(strip.place() + 200);
            }
          bitmap.recycle();
          assertTrue("Where there is room a tap still counts", picked[0] > 0);
        });
  }

  @Test
  public void aSectionThatIsAskedForBeforeTheLayoutIsShownAfterIt() {
    instrumentation.runOnMainSync(
        () -> {
          EmojiCatalog catalog = EmojiCatalog.get(context);
          KeyboardSettings settings = new KeyboardSettings(context);
          List<EmojiStrip.Section> two =
              List.of(
                  new EmojiStrip.Section("One", catalog.filter(settings, 1, "", "en")),
                  new EmojiStrip.Section("Two", catalog.filter(settings, 2, "", "en")));
          int[] shown = {-1};
          EmojiStrip strip =
              new EmojiStrip(
                  context, Typeface.DEFAULT, Typeface.DEFAULT, false, "en",
                  new EmojiStrip.Listener() {
                    public void pick(EmojiCatalog.Entry entry) {}
                    public void hold(EmojiCatalog.Entry entry) {}
                    public void section(int index) { shown[0] = index; }
                  });
          strip.setSections(two);
          size(strip, 1080, 0);
          strip.showSection(1, false);
          size(strip, 1080, 600);
          assertEquals(1, shown[0]);
          assertTrue(strip.place() > 1080);
        });
  }

  // ---- The panel ----

  private void open(String query) {
    instrumentation.runOnMainSync(
        () -> {
          panel =
              new EmbeddedEmojiView(
                  context,
                  new KeyboardSettings(context),
                  keeps,
                  query,
                  () -> cleared++,
                  written::add,
                  () -> erased++,
                  () -> {},
                  () -> {},
                  () -> {},
                  () -> languages++,
                  () -> pickers++);
          FrameLayout parent = new FrameLayout(context);
          parent.addView(panel, new FrameLayout.LayoutParams(-1, -1));
          layout();
        });
  }

  private void layout() {
    size((View) panel.getParent(), 1080, 1050);
  }

  private static View find(View view, Predicate<View> match) {
    if (match.test(view)) return view;
    if (view instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        View found = find(group.getChildAt(i), match);
        if (found != null) return found;
      }
    return null;
  }

  private EmojiStrip strip() {
    return (EmojiStrip) find(panel, view -> view instanceof EmojiStrip);
  }

  private View named(int name) {
    View view = find(panel, one -> context.getString(name).contentEquals(String.valueOf(one.getContentDescription())));
    assertNotNull(context.getString(name), view);
    return view;
  }

  /** The emoji that the strip shows. */
  private List<String> shown() {
    List<String> shown = new ArrayList<>();
    var nodes = strip().getAccessibilityNodeProvider();
    for (int s = 0; s < 10; s++)
      for (int i = 0; i < 40; i++) {
        AccessibilityNodeInfo node = nodes.createAccessibilityNodeInfo(s << 16 | i);
        if (node != null) shown.add(node.getText().toString());
      }
    return shown;
  }

  private boolean says(int text) {
    return find(
            panel,
            view ->
                view instanceof TextView label
                    && view.getVisibility() == View.VISIBLE
                    && context.getString(text).contentEquals(label.getText()))
        != null;
  }

  @Test
  public void choosingASkinToneLeadsBackToTheEmoji() {
    prefs.edit().putInt("emoji_category", 1).commit();
    open("");
    float[] place = {0};
    List<String> before = new ArrayList<>();
    instrumentation.runOnMainSync(
        () -> {
          // The hands come after the faces.
          var entries = EmojiCatalog.get(context).filter(new KeyboardSettings(context), 1, "", "en");
          int hand = 0;
          while (EmojiCatalog.get(context).variants(entries.get(hand)).size() < 6) hand++;
          strip().goTo(hand / 4 * strip().getWidth() / 9f);
          place[0] = strip().place();
          before.addAll(shown());
          hold(EmojiCatalog.get(context).filter(new KeyboardSettings(context), 1, "", "en").get(hand));
          layout();
          assertEquals("All tones", 6, shown().size());
          assertTrue(strip().getAccessibilityNodeProvider().performAction(3, AccessibilityNodeInfo.ACTION_CLICK, null));
          layout();
          assertEquals(1, written.size());
          assertTrue("With a tone: " + written, written.get(0).codePoints().anyMatch(cp -> cp >= 0x1f3fb && cp <= 0x1f3ff));
          assertEquals("Back where the strip stood", place[0], strip().place(), 1);
          assertEquals(before, shown());
        });
  }

  /** As a long press on an emoji does. */
  private void hold(EmojiCatalog.Entry entry) {
    try {
      var listener = EmojiStrip.class.getDeclaredField("listener");
      listener.setAccessible(true);
      ((EmojiStrip.Listener) listener.get(strip())).hold(entry);
    } catch (ReflectiveOperationException changed) {
      throw new AssertionError(changed);
    }
  }

  @Test
  public void recentEmojiThatAreNotThereYetAreSaidToBeMissing() {
    prefs.edit().putInt("emoji_category", 2).commit();
    open("");
    instrumentation.runOnMainSync(
        () -> {
          assertFalse(shown().isEmpty());
          named(R.string.emoji_recent).performClick();
          layout();
          assertTrue(says(R.string.no_recent_emoji));
          assertEquals("Not those of another category", List.of(), shown());
          assertTrue(named(R.string.emoji_recent).isSelected());
          named(R.string.emoji_food).performClick();
          layout();
          assertFalse(says(R.string.no_recent_emoji));
          assertFalse(shown().isEmpty());
          assertTrue(named(R.string.emoji_food).isSelected());
          prefs.edit().putString("emoji_recent", "🦖|🥖").commit();
          named(R.string.emoji_recent).performClick();
          layout();
          assertEquals("Now there are some", List.of("🦖", "🥖"), shown().subList(0, 2));
        });
    prefs.edit().putInt("emoji_category", 0).putString("emoji_recent", "").commit();
    open("");
    instrumentation.runOnMainSync(
        () -> {
          assertFalse("It opens with something to choose from", shown().isEmpty());
          assertFalse(says(R.string.no_recent_emoji));
          assertTrue(named(R.string.emoji_people).isSelected());
        });
  }

  /** In a private window one can look at all emoji, and the panel opens next time as if nobody had. */
  @Test
  public void theCategoryIsKeptOnlyWhereItMayBe() {
    prefs.edit().putInt("emoji_category", 2).commit();
    for (boolean may : new boolean[] {false, true}) {
      keeps = may;
      open("");
      instrumentation.runOnMainSync(
          () -> {
            named(R.string.emoji_food).performClick();
            layout();
            assertTrue("It is shown all the same", named(R.string.emoji_food).isSelected());
          });
      assertEquals(may ? 3 : 2, prefs.getInt("emoji_category", -1));
    }
  }

  /** The search runs elsewhere, and its answer comes when the panel is there already. */
  @Test
  public void theSearchBringsItsEmojiLaterAndACategoryEndsIt() {
    prefs.edit().putString("languages", "en,vi").putString("language", "vi").commit();
    open("heảt");
    instrumentation.runOnMainSync(
        () -> {
          assertEquals("Not yet", List.of(), shown());
          assertFalse("And nothing is missing either", says(R.string.no_results));
          panel.show(EmojiCatalog.get(context).find(context, new KeyboardSettings(context), "heảt", "heart"));
          layout();
          assertTrue(shown().contains("❤️"));
          assertNotNull("For the keys", find(panel, view -> view instanceof TextView t && "heart".contentEquals(t.getText())));
          assertEquals(0, cleared);
          named(R.string.emoji_food).performClick();
          layout();
          assertEquals("The keyboard forgets the search too", 1, cleared);
          assertTrue(says(R.string.search_emoji));
          List<String> food = shown();
          panel.show(new EmojiCatalog.Found("heart", List.of()));
          layout();
          assertEquals("An answer that comes too late", food, shown());
          named(R.string.emoji_travel).performClick();
          assertEquals(1, cleared);
        });
    open("zzzz");
    instrumentation.runOnMainSync(
        () -> {
          panel.show(new EmojiCatalog.Found("zzzz", List.of()));
          assertTrue(says(R.string.no_results));
        });
  }

  @Test
  public void aFingerThatLeavesTheGlobeMeansSomethingElse() {
    open("");
    instrumentation.runOnMainSync(
        () -> {
          View globe = named(R.string.language);
          long now = SystemClock.uptimeMillis();
          float middle = globe.getWidth() / 2f;
          touch(globe, now, now, MotionEvent.ACTION_DOWN, middle, middle);
          touch(globe, now, now + 20, MotionEvent.ACTION_MOVE, middle + 4, middle - 4);
          touch(globe, now, now + 40, MotionEvent.ACTION_UP, middle + 4, middle - 4);
          assertEquals("A finger that only rolls", 1, languages);
          touch(globe, now, now, MotionEvent.ACTION_DOWN, middle, middle);
          touch(globe, now, now + 20, MotionEvent.ACTION_MOVE, middle, -300);
          touch(globe, now, now + 40, MotionEvent.ACTION_MOVE, middle, middle);
          touch(globe, now, now + 900, MotionEvent.ACTION_UP, middle, middle);
          assertEquals(1, languages);
          assertEquals(0, pickers);
        });
  }

  @Test
  public void aHeldDeleteKeyStopsWhenTheFingerLeavesIt() throws Exception {
    TypingActivity activity =
        (TypingActivity)
            instrumentation.startActivitySync(
                new android.content.Intent(target, TypingActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      open("");
      instrumentation.runOnMainSync(
          () -> {
            ((ViewGroup) panel.getParent()).removeView(panel);
            activity.setContentView(panel, new ViewGroup.LayoutParams(1080, 1050));
          });
      instrumentation.waitForIdleSync();
      long down = SystemClock.uptimeMillis();
      instrumentation.runOnMainSync(() -> touch(named(R.string.delete), down, down, MotionEvent.ACTION_DOWN, 20, 20));
      SystemClock.sleep(900);
      int[] gone = {0};
      instrumentation.runOnMainSync(
          () -> {
            assertTrue("It goes on while it is held", erased > 1);
            touch(named(R.string.delete), down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 20, -400);
            gone[0] = erased;
          });
      SystemClock.sleep(500);
      instrumentation.runOnMainSync(
          () -> {
            assertEquals("Nobody holds it any more", gone[0], erased);
            touch(named(R.string.delete), down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 20, -400);
            assertEquals(gone[0], erased);
          });
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }
}
