// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.keyboard.KeyboardLayoutMetrics;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import hu.keyboard.proof.typing.TypingModels;

/**
 * Takes all pictures of README.md from one build, for {@code tools/readme_pictures.sh}. Ordinary test runs
 * skip it.
 */
@RunWith(AndroidJUnit4.class)
public final class ReadmePictures {
  private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  private final Context context = instrumentation.getTargetContext();
  private final UiAutomation automation = instrumentation.getUiAutomation();
  private EditText field;
  /** The letter keys' names and places, in the units of the layout. */
  private JSONArray keys;

  @Test
  public void takeThemAll() throws Exception {
    assumeTrue(
        "Only on request", "true".equals(InstrumentationRegistry.getArguments().getString("readmePictures")));
    assumeTrue("Not on a phone", Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish"));
    try (InputStream in = context.getAssets().open("geometry.json")) {
      keys =
          new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8))
              .getJSONObject("states").getJSONArray("letters");
    }
    var info = automation.getServiceInfo();
    info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
    automation.setServiceInfo(info);
    automation.grantRuntimePermission(context.getPackageName(), android.Manifest.permission.RECORD_AUDIO);
    shell("settings put secure spell_checker_enabled 0");
    String keyboard = new ComponentName(context, KeyboardService.class).flattenToShortString();
    shell("ime enable " + keyboard);
    // Starting this run has ended the keyboard, and Android only starts it again when it is chosen anew.
    for (String other : shell("ime list -s").split("\\s+"))
      if (!other.isEmpty() && !other.equals(keyboard)) shell("ime set " + other);
    shell("ime set " + keyboard);
    statusBar();
    // The keyboard shares its words with this, so they are there once this has them.
    try (TypingModels words = new TypingModels(context)) {
      assertNotNull(words.swipes("vi"));
      take();
    }
    shell("am broadcast -a com.android.systemui.demo -e command exit");
  }

  private void take() throws Exception {
    open("vi", false, false);
    write("Hôm nay trời ", "khpng");
    take("keyboard-light", true);
    open("vi", false, false);
    PointF emoji = place(221.5f, 2280);
    tap(emoji);
    SystemClock.sleep(1500);
    take("emoji", false);

    open("en", true, false);
    write("See you at the ", "beac");
    take("keyboard-dark", true);
    PointF space = place(589, 2280);
    long down = touch(0, MotionEvent.ACTION_DOWN, space);
    SystemClock.sleep(1500);
    take("trackpad", false);
    touch(down, MotionEvent.ACTION_UP, space);
    open("en", true, true);
    write("", "ther");
    take("key-areas", false);

    open("vi", true, false);
    write("", "t");
    PointF e = key('e');
    down = touch(0, MotionEvent.ACTION_DOWN, e);
    SystemClock.sleep(1200);
    take("accents", false);
    touch(down, MotionEvent.ACTION_UP, e);
    open("vi", true, false);
    down = swipe("chafo");
    take("swipe", false);
    // Android refuses every later touch while a finger is still down.
    touch(down, MotionEvent.ACTION_UP, key('o'));

    shell("cmd uimode night no");
    instrumentation.startActivitySync(
        new Intent(context, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    SystemClock.sleep(2500);
    take("settings-light", true);
  }

  /** The clock at 9:41, a full battery, Wi-Fi and nothing else. */
  private void statusBar() throws IOException {
    shell("settings put global sysui_demo_allowed 1");
    for (String command :
        new String[] {
          "exit", "enter", "clock -e hhmm 0941", "battery -e level 100 -e plugged false",
          "notifications -e visible false", "network -e wifi show -e level 4 -e fully true"
        }) shell("am broadcast -a com.android.systemui.demo -e command " + command);
  }

  /** The app's page to try the keyboard on, in Liquid Glass, with an empty field. */
  private void open(String language, boolean dark, boolean areas) throws Exception {
    shell("cmd uimode night " + (dark ? "yes" : "no"));
    SharedPreferences prefs = new KeyboardSettings(context).prefs;
    prefs.edit().clear().putBoolean("height_v2", true).putString("languages", "en,vi").putString("language", language)
        .putString("style", "glass").putBoolean("learn_typing", false).putBoolean("show_targets", areas)
        .putBoolean("update_auto", false).commit();
    TypingActivity page =
        (TypingActivity)
            instrumentation.startActivitySync(
                new Intent(context, TypingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    field = page.findViewById(R.id.test_message);
    // Asked for too early, the keyboard does not come; and it has come once it no longer moves.
    InputMethodManager manager = context.getSystemService(InputMethodManager.class);
    Rect before = null;
    long steady = SystemClock.uptimeMillis(), deadline = steady + 20000;
    while (before == null || SystemClock.uptimeMillis() - steady < 1200) {
      assertTrue("The keyboard does not show", SystemClock.uptimeMillis() < deadline);
      instrumentation.runOnMainSync(
          () -> {
            field.requestFocus();
            if (field.hasWindowFocus() && manager.isActive(field)) manager.showSoftInput(field, 0);
          });
      SystemClock.sleep(150);
      Rect now = board();
      if (now == null || !now.equals(before)) steady = SystemClock.uptimeMillis();
      before = now;
    }
    // Choosing the keyboard may have set the phone's language.
    prefs.edit().putString("language", language).commit();
    SystemClock.sleep(800);
  }

  /** Where the keyboard is on the screen; null if it is not there. */
  private Rect board() {
    AccessibilityNodeInfo view = node(context.getString(R.string.keyboard_description));
    if (view == null) return null;
    Rect board = new Rect();
    view.getBoundsInScreen(board);
    return board.isEmpty() || board.bottom > context.getResources().getDisplayMetrics().heightPixels + 1 || !view.isVisibleToUser()
        ? null : board;
  }

  /** Puts a text into the field and types on. */
  private void write(String before, String letters) throws Exception {
    instrumentation.runOnMainSync(
        () -> {
          field.setText(before);
          field.setSelection(before.length());
        });
    SystemClock.sleep(500);
    for (char letter : letters.toCharArray()) {
      tap(key(letter));
      SystemClock.sleep(200);
    }
    SystemClock.sleep(1000);
  }

  private AccessibilityNodeInfo node(String text) {
    for (AccessibilityWindowInfo window : automation.getWindows())
      if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
        AccessibilityNodeInfo found = node(window.getRoot(), text);
        if (found != null) return found;
      }
    return null;
  }

  private static AccessibilityNodeInfo node(AccessibilityNodeInfo node, String text) {
    if (node == null || text.contentEquals(String.valueOf(node.getContentDescription())) || text.contentEquals(String.valueOf(node.getText())))
      return node;
    for (int i = 0; i < node.getChildCount(); i++) {
      AccessibilityNodeInfo found = node(node.getChild(i), text);
      if (found != null) return found;
    }
    return null;
  }

  /** A place of the layout on the screen; the board is anchored to the lower edge of its view. */
  private PointF place(float x, float y) {
    Rect board = board();
    assertNotNull("No keyboard", board);
    KeyboardSettings settings = new KeyboardSettings(context);
    float unit =
        KeyboardLayoutMetrics.boardPixels(
                board.width(), context.getResources().getDisplayMetrics().heightPixels, settings, false)
            / KeyboardProofView.boardUnits(settings, false);
    return new PointF(
        board.left + x * board.width() / 1179f, board.bottom - (KeyboardProofView.boardBottom(false) - y) * unit);
  }

  private PointF key(char letter) throws Exception {
    // The generated rows have Y and Z where a Hungarian keyboard has them.
    String name = letter == 'y' ? "Z" : letter == 'z' ? "Y" : String.valueOf(Character.toUpperCase(letter));
    for (int i = 0; i < keys.length(); i++) {
      JSONObject key = keys.getJSONObject(i);
      if (!key.getString("label").equals(name)) continue;
      JSONArray r = key.getJSONArray("rect");
      return place((float) (r.getDouble(0) + r.getDouble(2)) / 2, (float) (r.getDouble(1) + r.getDouble(3)) / 2);
    }
    throw new AssertionError("No key " + letter);
  }

  private void tap(PointF at) {
    long down = touch(0, MotionEvent.ACTION_DOWN, at);
    SystemClock.sleep(30);
    touch(down, MotionEvent.ACTION_UP, at);
  }

  /** @param down when the finger came down, or 0 if it does so now */
  private long touch(long down, int action, PointF at) {
    long now = SystemClock.uptimeMillis();
    if (down == 0) down = now;
    MotionEvent event = MotionEvent.obtain(down, now, action, at.x, at.y, 0);
    event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
    assertTrue("Touch rejected", automation.injectInputEvent(event, true));
    event.recycle();
    return down;
  }

  /** Slides over these keys as a thumb does, each stroke setting in before the last has ended, and stays down. */
  private long swipe(String letters) throws Exception {
    int n = letters.length() - 1;
    PointF[] at = new PointF[n + 1];
    for (int i = 0; i <= n; i++) at[i] = key(letters.charAt(i));
    double[] start = new double[n], length = new double[n];
    double end = 0;
    for (int i = 0; i < n; i++) {
      length[i] = 110 + 62 * Math.sqrt(Math.hypot(at[i + 1].x - at[i].x, at[i + 1].y - at[i].y) / 106);
      if (i > 0) end -= 0.34 * Math.min(length[i - 1], length[i]);
      start[i] = end;
      end += length[i];
    }
    long down = touch(0, MotionEvent.ACTION_DOWN, at[0]);
    for (long now = 0; now < end + 60; now = SystemClock.uptimeMillis() - down) {
      PointF finger = new PointF(at[0].x, at[0].y);
      for (int i = 0; i < n; i++) {
        double t = Math.max(0, Math.min(1, (now - start[i]) / length[i])), part = t * t * t * (10 - 15 * t + 6 * t * t);
        finger.offset((float) part * (at[i + 1].x - at[i].x), (float) part * (at[i + 1].y - at[i].y));
      }
      touch(down, MotionEvent.ACTION_MOVE, finger);
    }
    return down;
  }

  /** Saves the screen, or only the keyboard with a little of the page above it, with round corners. */
  private void take(String name, boolean whole) throws IOException {
    Bitmap screen = automation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false);
    int width = whole ? 540 : 720, height = whole ? 1200 : 713, radius = whole ? 48 : 40;
    float scale = width / (float) screen.getWidth();
    Bitmap picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    BitmapShader shader = new BitmapShader(screen, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
    shader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
    Matrix lower = new Matrix();
    lower.setScale(scale, scale);
    lower.postTranslate(0, height - screen.getHeight() * scale);
    shader.setLocalMatrix(lower);
    paint.setShader(shader);
    new Canvas(picture).drawRoundRect(0, 0, width, height, radius, radius, paint);
    try (OutputStream out = new FileOutputStream(new File(context.getExternalFilesDir("readme"), name + ".png"))) {
      picture.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
  }

  private String shell(String command) throws IOException {
    try (InputStream out = new ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))) {
      return new String(out.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
