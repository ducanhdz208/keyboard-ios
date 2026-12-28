// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
import java.io.File;
import java.io.FileOutputStream;
import java.util.function.BooleanSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.emoji.EmojiCatalog;
import hu.keyboard.proof.ui.IosPage;
import hu.keyboard.proof.ui.IosSheet;
import hu.keyboard.proof.ui.IosUi;
import hu.keyboard.proof.ui.LiquidGlass;
import hu.keyboard.proof.ui.LiquidSlider;
import hu.keyboard.proof.ui.LiquidTabs;

/** The settings' own controls, and what they do away from the main thread. */
@RunWith(AndroidJUnit4.class)
public final class SettingsControlsTest {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context target = instrumentation.getTargetContext();
  private SettingsActivity activity;

  @Before
  public void open() {
    new KeyboardSettings(target).prefs.edit()
        .putBoolean("donate_prompt_shown", true).putBoolean("update_auto", false).commit();
    activity =
        (SettingsActivity)
            instrumentation.startActivitySync(
                new Intent(target, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  @After
  public void close() {
    instrumentation.runOnMainSync(activity::finish);
  }

  private void main(Runnable action) {
    instrumentation.runOnMainSync(action);
  }

  private static void await(String what, BooleanSupplier done) {
    long deadline = SystemClock.uptimeMillis() + 10_000;
    while (!done.getAsBoolean()) {
      assertTrue("Timed out: " + what, SystemClock.uptimeMillis() < deadline);
      SystemClock.sleep(20);
    }
  }

  private static void size(View view, int width, int height) {
    view.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
    view.layout(0, 0, width, height);
  }

  private static void touch(View view, int action, float x, float y) {
    long now = SystemClock.uptimeMillis();
    MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
    event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
    view.dispatchTouchEvent(event);
    event.recycle();
  }

  /** A double tap with TalkBack has no place on the track. It used to send the slider to its lowest value. */
  @Test
  public void aClickWithoutAFingerLeavesTheSliderWhereItIs() {
    main(
        () -> {
          int[] value = {100};
          LiquidSlider slider = new LiquidSlider(new IosUi(activity), 75, 115, 107, 100, to -> value[0] = to);
          FrameLayout parent = new FrameLayout(activity);
          parent.addView(slider);
          size(parent, 800, 200);
          slider.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null);
          slider.performClick();
          assertEquals(100, value[0]);
          touch(slider, MotionEvent.ACTION_DOWN, 780, 20);
          touch(slider, MotionEvent.ACTION_UP, 780, 20);
          assertTrue("A finger still sends it there: " + value[0], value[0] > 112);
          slider.performClick();
          assertTrue("Only once", value[0] > 112);
          slider.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null);
          assertTrue(value[0] > 111);
        });
  }

  /** Before the first layout, or in a window without any room. What they divide by is their size. */
  @Test
  public void aButtonWithoutASizeTakesTouches() {
    LiquidGlass.Button[] made = {null};
    main(
        () -> {
          IosUi ui = new IosUi(activity);
          made[0] = new LiquidGlass.Button(ui, new LiquidGlass.Backdrop(activity, 0xffffffff), 0xffffffff);
          size(made[0], 400, 0);
        });
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
      main(() -> touch(made[0], action, action == MotionEvent.ACTION_DOWN ? 10 : 90, 10));
      SystemClock.sleep(150); // Its springs move from frame to frame, and Android ends an app that asks for no number.
      main(
          () -> {
            for (float at : new float[] {made[0].getTranslationX(), made[0].getScaleX(), made[0].getTranslationY()})
              assertTrue(Float.isFinite(at));
          });
    }
  }

  @Test
  public void controlsWithoutASizeTakeTouches() {
    main(
        () -> {
          IosUi ui = new IosUi(activity);
          int[] value = {100}, tab = {1}, clicks = {0};
          LiquidGlass.Backdrop backdrop = new LiquidGlass.Backdrop(activity, 0xffffffff);
          LiquidGlass.Button button = new LiquidGlass.Button(ui, backdrop, 0xffffffff);
          button.setOnClickListener(v -> clicks[0]++);
          View[] views = {
            new LiquidSlider(ui, 75, 115, 107, 100, to -> value[0] = to),
            new LiquidTabs(ui, new String[] {"One", "Two", "Three"}, null, 1, to -> tab[0] = to),
            button,
            new LiquidGlass.ScrollEdge(ui, backdrop)
          };
          for (View view : views)
            for (int[] size : new int[][] {{0, 0}, {400, 0}, {0, 100}, {1, 1}, {400, 100}}) {
              FrameLayout parent = new FrameLayout(activity);
              parent.addView(view, new FrameLayout.LayoutParams(size[0], size[1]));
              size(parent, 500, 200);
              for (int action :
                  new int[] {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_CANCEL
                  }) touch(view, action, action == MotionEvent.ACTION_MOVE ? 90 : 10, 10);
              view.draw(new android.graphics.Canvas());
              for (float at : new float[] {view.getTranslationX(), view.getScaleX(), view.getTranslationY()})
                assertTrue(Float.isFinite(at));
              parent.removeView(view);
            }
          assertTrue(value[0] >= 75 && value[0] <= 115);
          assertTrue(tab[0] >= 0 && tab[0] <= 2);
        });
  }

  /** The file comes from a slow place, such as the network: here from a pipe into which nobody writes yet. */
  @Test
  public void importingAFontHoldsNobodyUp() throws Exception {
    File font = new File(target.getFilesDir(), "emoji-font.ttf"), kept = new File(target.getCacheDir(), "kept.ttf");
    kept.delete();
    if (font.exists()) assertTrue(font.renameTo(kept));
    File pipe = new File(target.getCacheDir(), "font-" + System.nanoTime());
    android.system.Os.mkfifo(pipe.getPath(), 0600);
    try {
      long start = SystemClock.uptimeMillis();
      main(
          () ->
              activity.onActivityResult(24, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(pipe))));
      assertTrue(SystemClock.uptimeMillis() - start < 2000);
      assertFalse(font.exists());
      try (var in = target.getAssets().open("fonts/Inter.ttf");
          var out = new FileOutputStream(pipe)) {
        in.transferTo(out);
      }
      await("the font", font::exists);
      assertTrue(EmojiCatalog.isFont(font));
      // What is no font takes nobody's place.
      File text = new File(target.getCacheDir(), "no-font.txt");
      java.nio.file.Files.write(text.toPath(), "not a font".getBytes());
      long size = font.length();
      main(() -> activity.onActivityResult(24, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(text))));
      File temp = new File(target.getFilesDir(), "emoji-font-import.tmp");
      SystemClock.sleep(500);
      await("it is cleared away", () -> !temp.exists());
      assertEquals(size, font.length());
      text.delete();
    } finally {
      pipe.delete();
      font.delete();
      if (kept.exists()) assertTrue(kept.renameTo(font));
    }
  }

  private static TextView text(View view, String wanted) {
    if (view instanceof TextView label && wanted.contentEquals(label.getText())) return label;
    if (view instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        TextView found = text(group.getChildAt(i), wanted);
        if (found != null) return found;
      }
    return null;
  }

  private void click(String label) {
    View view = text(activity.getWindow().getDecorView(), label);
    assertNotNull(label, view);
    while (!view.isClickable()) view = (View) view.getParent();
    view.performClick();
  }

  /** The page is left in the middle of its slide, and the phone is turned at the same time. */
  @Test
  public void aPageThatStillSlidesEndsWithItsActivity() throws Exception {
    var sliding = SettingsActivity.class.getDeclaredField("sliding");
    sliding.setAccessible(true);
    try (Animations on = new Animations()) {
      android.animation.ValueAnimator[] slide = {null};
      main(
          () -> {
            click(activity.getString(R.string.keyboard));
            slide[0] = (android.animation.ValueAnimator) assertNotThrown(() -> sliding.get(activity));
            assertTrue("It slides", slide[0].isStarted());
            slide[0].setDuration(20_000); // So that it is still at it.
            activity.finish();
          });
      await("the end of the activity", () -> activity.isDestroyed());
      main(() -> assertFalse("It slides on for nobody", slide[0].isStarted()));
    }
  }

  private static Object assertNotThrown(java.util.concurrent.Callable<?> question) {
    try {
      return question.call();
    } catch (Exception failed) {
      throw new AssertionError(failed);
    }
  }

  /** Back comes before the sheet has. It used to come up after that all the same, and then nothing closed it any more. */
  @Test
  public void aSheetThatIsSentAwayAtOnceGoes() throws Exception {
    IosSheet[] sheet = {null};
    Runnable both =
        () -> {
          sheet[0] = new IosSheet(new IosUi(activity), "Synthetic", "Done");
          sheet[0].show();
          sheet[0].dismiss();
        };
    main(both);
    await("the sheet goes", () -> !sheet[0].isShowing());
    try (Animations on = new Animations()) {
      main(both);
      await("the sheet slides away", () -> !sheet[0].isShowing());
      main(
          () -> {
            sheet[0] = new IosSheet(new IosUi(activity), "Synthetic", "Done");
            sheet[0].show();
          });
      SystemClock.sleep(800);
      assertTrue("One that may stay does", sheet[0].isShowing());
      main(sheet[0]::dismiss);
      await("the sheet slides away later on", () -> !sheet[0].isShowing());
    } finally {
      main(() -> {
        if (sheet[0].isShowing()) sheet[0].dismissNow();
      });
    }
  }

  private static android.widget.EditText entry(View view) {
    if (view instanceof android.widget.EditText field) return field;
    if (view instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) {
        android.widget.EditText found = entry(group.getChildAt(i));
        if (found != null) return found;
      }
    return null;
  }

  /** A key is shown as it is entered: not to those who watch a shared screen, and not to whoever comes back later. */
  @Test
  public void aKeyThatIsEnteredIsHiddenFromOthersAndForgotten() throws Exception {
    String before = Secret.GOOGLE.read(target);
    var draft = SettingsActivity.class.getDeclaredField("draft");
    draft.setAccessible(true);
    try {
      Secret.GOOGLE.forget(target);
      main(
          () -> {
            click(activity.getString(R.string.dictation));
            android.widget.EditText field = entry(activity.getWindow().getDecorView());
            assertNotNull("There is a field for the key", field);
            if (android.os.Build.VERSION.SDK_INT >= 35)
              assertEquals(View.CONTENT_SENSITIVITY_SENSITIVE, field.getContentSensitivity());
            field.setText("AQ.synthetic");
            assertEquals("AQ.synthetic", assertNotThrown(() -> draft.get(activity)));
            activity.refresh();
            assertEquals("It outlives a page that is drawn anew", "AQ.synthetic",
                entry(activity.getWindow().getDecorView()).getText().toString());
            activity.onBackPressed();
            assertEquals("Nobody has left the page behind", "", assertNotThrown(() -> draft.get(activity)));
          });
    } finally {
      if (!before.isEmpty()) Secret.GOOGLE.save(target, before);
    }
  }

  /** Only the row changes from one percent to the next, so nobody loses their place on the page. */
  @Test
  public void aRowChangesItsValueInPlace() {
    main(
        () -> {
          IosPage page = new IosPage(new IosUi(activity), "Page", "Back", null);
          page.section(null);
          View row = page.row("Update to 9.0.0", "5 %", "", IosPage.Accessory.NONE, () -> {});
          assertNotNull(text(row, "5 %"));
          IosPage.value(row, "6 %");
          assertNotNull(text(row, "6 %"));
          assertNull(text(row, "5 %"));
        });
  }
}
