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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.emoji.EmojiCatalog;
import hu.keyboard.proof.typing.TextReplacements;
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
    click(activity.getWindow().getDecorView(), label);
  }

  private static void click(View root, String label) {
    View view = text(root, label);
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

  // ---- Text replacement ----

  /** Changes the stored list and waits until that is done. */
  private void store(UnaryOperator<TextReplacements> change) throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    TextReplacements[] written = {null};
    TextReplacements.update(
        target,
        change,
        list -> {
          written[0] = list;
          done.countDown();
        });
    assertTrue(done.await(10, TimeUnit.SECONDS));
    assertNotNull("The list is written", written[0]);
  }

  private TextReplacements stored() throws Exception {
    return TextReplacements.load(target).get(10, TimeUnit.SECONDS);
  }

  private interface Steps {
    void run() throws Exception;
  }

  /** Runs on the page of the shortcuts, which hold this to begin with, and puts the phone's own back afterwards. */
  private void onShortcuts(UnaryOperator<TextReplacements> holding, Steps steps) throws Exception {
    TextReplacements kept = stored();
    try {
      store(list -> holding.apply(TextReplacements.empty()));
      main(() -> click(activity.getString(R.string.keyboard)));
      main(() -> click(activity.getString(R.string.text_replacement)));
      main(activity::refresh); // Ends the slide.
      steps.run();
    } finally {
      main(
          () -> {
            if (activity.editing != null && activity.editing.sheet().isShowing())
              activity.editing.sheet().dismissNow();
          });
      store(list -> kept);
    }
  }

  private boolean shows(String wanted) {
    boolean[] there = {false};
    main(() -> there[0] = text(activity.getWindow().getDecorView(), wanted) != null);
    return there[0];
  }

  private void enter(String phrase, String shortcut) {
    main(
        () -> {
          activity.editing.phrase().setText(phrase);
          activity.editing.shortcut().setText(shortcut);
        });
  }

  private void press(int label) {
    main(() -> click(activity.editing.sheet().getWindow().getDecorView(), activity.getString(label)));
  }

  private void openRow(String shortcut) {
    await("the row " + shortcut, () -> shows(shortcut));
    main(() -> click(shortcut));
  }

  @Test
  public void aShortcutIsAddedWithItsPhrase() throws Exception {
    onShortcuts(
        list -> list,
        () -> {
          await("it says what this is for", () -> shows(activity.getString(R.string.replacement_empty)));
          assertFalse("Nothing to export", shows(activity.getString(R.string.replacement_export)));
          main(() -> click(activity.getString(R.string.replacement_add)));
          enter("On my way!", "omw");
          press(R.string.replacement_save);
          await("it is listed", () -> shows("omw") && shows("On my way!"));
          assertTrue(shows(activity.getString(R.string.replacement_export)));
          assertEquals("On my way!", stored().expand("omw"));
          await("the sheet is gone", () -> !activity.editing.sheet().isShowing());
        });
  }

  @Test
  public void aChangedShortcutTakesTheOldOnesPlace() throws Exception {
    onShortcuts(
        list -> list.put("omw", "On my way!"),
        () -> {
          openRow("omw");
          main(
              () -> {
                assertEquals("On my way!", activity.editing.phrase().getText().toString());
                assertEquals("omw", activity.editing.shortcut().getText().toString());
              });
          enter("Be right back", "brb");
          press(R.string.replacement_save);
          await("it is listed", () -> shows("brb") && !shows("omw"));
          assertEquals(1, stored().size());
          assertEquals("Be right back", stored().expand("brb"));
        });
  }

  @Test
  public void aShortcutIsDeleted() throws Exception {
    onShortcuts(
        list -> list.put("omw", "On my way!"),
        () -> {
          openRow("omw");
          press(R.string.replacement_delete);
          await("it is gone", () -> !shows("omw"));
          assertTrue(stored().isEmpty());
        });
  }

  @Test
  public void whatCannotBeAShortcutStaysInTheSheet() throws Exception {
    onShortcuts(
        list -> list,
        () -> {
          main(() -> click(activity.getString(R.string.replacement_add)));
          main(
              () -> {
                View sheet = activity.editing.sheet().getWindow().getDecorView();
                TextView label = text(sheet, activity.getString(R.string.replacement_save));
                View save = label;
                while (!save.isClickable()) save = (View) save.getParent();
                save.performClick();
                assertEquals(activity.getString(R.string.replacement_invalid), label.getText().toString());
                activity.editing.phrase().setText("On my way!");
                activity.editing.shortcut().setText("on my");
                save.performClick();
                assertEquals(activity.getString(R.string.replacement_space), label.getText().toString());
                assertTrue(activity.editing.sheet().isShowing());
                assertEquals("on my", activity.editing.shortcut().getText().toString());
                assertEquals("On my way!", activity.editing.phrase().getText().toString());
              });
          assertTrue(stored().isEmpty());
        });
  }

  @Test
  public void theSearchLooksThroughAllShortcuts() throws Exception {
    onShortcuts(
        list -> {
          for (int i = 100; i < 205; i++) list = list.put("x" + i, "Phrase " + i);
          return list.put("zz", "Far away");
        },
        () -> {
          // A hundred rows, and how many there are besides them.
          await("the list", () -> shows(activity.getString(R.string.replacement_more, 6)));
          assertFalse(shows("zz"));
          EditText[] search = {null};
          main(
              () -> {
                search[0] = entry(activity.getWindow().getDecorView());
                search[0].setText("far AWAY");
              });
          assertTrue("By the phrase", shows("zz"));
          assertFalse(shows("x100"));
          main(() -> search[0].setText("x204"));
          assertTrue("By the shortcut", shows("Phrase 204"));
          assertFalse(shows("zz"));
          main(() -> assertSame("The field stays", search[0], entry(activity.getWindow().getDecorView())));
          main(activity::refresh);
          main(() -> assertEquals("x204", entry(activity.getWindow().getDecorView()).getText().toString()));
          main(() -> entry(activity.getWindow().getDecorView()).setText("nowhere"));
          assertTrue(shows(activity.getString(R.string.no_results)));
        });
  }

  // ---- Telex and VNI ----

  /** Follows a row, or goes back, and ends the slide, so that only the page that is meant is there. */
  private void go(Runnable there) {
    main(there);
    main(activity::refresh);
  }

  @Test
  public void vniIsChosenAndTelexAgain() {
    KeyboardSettings settings = new KeyboardSettings(target);
    String[] keys = {"languages", "language", KeyboardSettings.VI_INPUT};
    String[] kept = new String[keys.length];
    for (int i = 0; i < keys.length; i++) kept[i] = settings.prefs.getString(keys[i], null);
    try {
      settings.prefs.edit().remove(KeyboardSettings.VI_INPUT).commit();
      settings.setLanguages(java.util.List.of("en"));
      go(() -> click(activity.getString(R.string.languages_layout)));
      assertFalse("Nothing about Vietnamese", shows(activity.getString(R.string.vi_input)));
      settings.setLanguages(java.util.List.of("en", "vi"));
      main(activity::refresh);
      assertTrue("Telex to begin with", shows("aa"));
      assertFalse(shows(activity.getString(R.string.vni_note)));
      assertFalse("Looking writes nothing", settings.prefs.contains(KeyboardSettings.VI_INPUT));

      go(() -> click(activity.getString(R.string.vi_input)));
      go(() -> click("VNI"));
      assertEquals("vni", settings.prefs.getString(KeyboardSettings.VI_INPUT, null));
      go(activity::onBackPressed);
      assertTrue("The guide of VNI", shows("6"));
      assertFalse(shows("aa"));
      assertTrue(shows(activity.getString(R.string.vni_note)));

      go(() -> click(activity.getString(R.string.vi_input)));
      go(() -> click("Telex"));
      assertEquals("telex", settings.prefs.getString(KeyboardSettings.VI_INPUT, null));
      go(activity::onBackPressed);
      assertTrue(shows("aa"));
      assertFalse(shows("6"));
      assertFalse(shows(activity.getString(R.string.vni_note)));
    } finally {
      android.content.SharedPreferences.Editor edit = settings.prefs.edit();
      for (int i = 0; i < keys.length; i++)
        if (kept[i] == null) edit.remove(keys[i]);
        else edit.putString(keys[i], kept[i]);
      edit.commit();
    }
  }
}
