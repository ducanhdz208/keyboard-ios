// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.*;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.*;
import org.json.*;
import org.junit.After;
import org.junit.Before;
import hu.keyboard.proof.keyboard.KeyboardLayoutMetrics;
import hu.keyboard.proof.keyboard.KeyboardProofView;

/** Owns the temporary IME switch, test activity and editor connection on a disposable emulator. */
public abstract class ImeFixture {
  final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  final Context context = instrumentation.getTargetContext();
  final String component = new ComponentName(context, KeyboardService.class).flattenToShortString();
  private UiAutomation ui;
  private int previousFlags;
  private String previousIme, dialogs;
  private boolean enabled;
  private Map<String, ?> saved;
  private JSONArray letters, digits, numberRow;
  SharedPreferences prefs;
  TypingActivity activity;

  @Before
  public final void connect() throws Exception {
    Bundle options = InstrumentationRegistry.getArguments();
    assumeTrue("Requires allowImeSwitch on a disposable emulator",
        "true".equals(options.getString("allowImeSwitch")) && Set.of("goldfish", "ranchu").contains(Build.HARDWARE));
    ui = instrumentation.getUiAutomation();
    var info = ui.getServiceInfo();
    previousFlags = info.flags;
    info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
    ui.setServiceInfo(info);
    previousIme = secure("default_input_method");
    enabled = Arrays.stream(secure("enabled_input_methods").split(":"))
        .anyMatch(entry -> entry.split(";", 2)[0].equals(component));
    dialogs = shell("settings get global hide_error_dialogs");
    shell("settings put global hide_error_dialogs 1");
    prefs = new KeyboardSettings(context).prefs;
    saved = prefs.getAll();
    var optionsForTest = prefs.edit().clear().putString("language", "en").putString("layout_en", "QWERTY");
    for (String option : List.of("auto_caps", "autocorrect", "suggestions", "clipboard_suggest", "double_space", "key_preview"))
      optionsForTest.putBoolean(option, false);
    assertTrue(optionsForTest.commit());

    JSONObject geometry;
    try (var stream = context.getAssets().open("geometry.json")) {
      geometry = new JSONObject(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
    }
    JSONObject pages = geometry.getJSONObject("states");
    letters = pages.getJSONArray("letters");
    digits = pages.getJSONArray("numpad");
    numberRow = geometry.getJSONArray("numberRow");
    Intent screen = new Intent(context, TypingActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    activity = (TypingActivity) instrumentation.startActivitySync(screen);
    String enable = shell("ime enable " + argument(component));
    String select = shell("ime set " + argument(component));
    await("IME selection (" + enable + ", " + select + ")", () -> component.equals(secure("default_input_method")));
  }

  @After
  public final void disconnect() {
    if (ui == null) return; // A skipped test never changes any state.
    try {
      if (activity != null) instrumentation.runOnMainSync(activity::finish);
      if (previousIme != null && !previousIme.isEmpty() && !"null".equals(previousIme))
        shell("ime set " + argument(previousIme));
      if (activity != null && !enabled) shell("ime disable " + argument(component));
    } finally {
      if (dialogs != null) {
        shell(dialogs.matches("[0-9]+") ? "settings put global hide_error_dialogs " + dialogs
                                         : "settings delete global hide_error_dialogs");
      }
      var info = ui.getServiceInfo();
      info.flags = previousFlags;
      ui.setServiceInfo(info);
      if (saved != null) {
        var restore = prefs.edit().clear();
        saved.forEach((name, value) -> {
          if (value instanceof Boolean b) restore.putBoolean(name, b);
          else if (value instanceof String s) restore.putString(name, s);
          else if (value instanceof Integer i) restore.putInt(name, i);
          else if (value instanceof Float f) restore.putFloat(name, f);
          else if (value instanceof Long l) restore.putLong(name, l);
          else if (value instanceof Set<?> set) {
            Set<String> strings = new HashSet<>();
            for (Object item : set) strings.add((String) item);
            restore.putStringSet(name, strings);
          } else throw new AssertionError("Unexpected preference " + name);
        });
        assertTrue(restore.commit());
      }
    }
  }

  final String secure(String name) {
    return shell("settings get secure " + argument(name));
  }

  static String argument(String name) {
    if (!name.matches("[a-zA-Z0-9_./$]+")) throw new IllegalArgumentException("Unexpected shell argument");
    return name; // UiAutomation passes arguments directly, including any quote marks.
  }

  final String shell(String command) {
    try (var input = new ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command))) {
      return new String(input.readAllBytes(), StandardCharsets.UTF_8).trim();
    } catch (IOException error) {
      throw new AssertionError("Emulator command failed", error);
    }
  }

  static void await(String what, BooleanSupplier ready) {
    long limit = SystemClock.uptimeMillis() + 10_000;
    while (!ready.getAsBoolean()) {
      if (SystemClock.uptimeMillis() >= limit) fail("Still waiting for " + what);
      SystemClock.sleep(40);
    }
  }

  final <T> T onUi(Supplier<T> read) {
    AtomicReference<T> result = new AtomicReference<>();
    instrumentation.runOnMainSync(() -> result.set(read.get()));
    return result.get();
  }

  final EditText focus(int id) {
    EditText target = onUi(() -> {
      EditText box = activity.requireViewById(id);
      box.requestFocus();
      return box;
    });
    var keyboard = activity.getSystemService(InputMethodManager.class);
    await("connection to " + id, () -> {
      boolean active = onUi(() -> {
        if (!target.hasWindowFocus() || !target.isFocused()) return false;
        keyboard.showSoftInput(target, 0);
        return keyboard.isActive(target);
      });
      if (!active) {
        for (var window : ui.getWindows()) {
          var root = window.getRoot();
          if (root == null || !"android".contentEquals(Objects.toString(root.getPackageName(), ""))) continue;
          for (var button : root.findAccessibilityNodeInfosByViewId("android:id/aerr_wait")) click(button);
        }
      }
      return active;
    });
    waitForSteadyKeyboard();
    return target;
  }

  final void waitForSteadyKeyboard() {
    // The IME window can still be growing after the first input connection.
    Rect initial = keyboardBounds();
    long limit = SystemClock.uptimeMillis() + 6000, since = SystemClock.uptimeMillis();
    while (SystemClock.uptimeMillis() < limit) {
      SystemClock.sleep(60);
      Rect next = keyboardBounds();
      if (!initial.equals(next)) {
        since = SystemClock.uptimeMillis();
        initial = next;
      } else if (SystemClock.uptimeMillis() - since >= 350) return;
    }
    fail("Moving keyboard window " + initial);
  }

  private static boolean visit(AccessibilityNodeInfo node, Predicate<AccessibilityNodeInfo> action) {
    if (node == null) return false;
    if (action.test(node)) return true;
    for (int index = 0; index < node.getChildCount(); ++index)
      if (visit(node.getChild(index), action)) return true;
    return false;
  }

  final String imeLabels() {
    StringBuilder result = new StringBuilder();
    for (var window : ui.getWindows()) {
      if (window.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
      visit(window.getRoot(), node -> {
        CharSequence label = node.getText() != null ? node.getText() : node.getContentDescription();
        if (label != null) result.append('[').append(label).append(']');
        return result.length() > 600;
      });
    }
    return result.toString();
  }

  final AccessibilityNodeInfo visible(int type, String label) {
    for (var window : ui.getWindows()) {
      if (type != window.getType()) continue;
      AtomicReference<AccessibilityNodeInfo> match = new AtomicReference<>();
      if (visit(window.getRoot(), node -> {
        if (!label.equals(Objects.toString(node.getContentDescription(), null))
            && !label.equals(Objects.toString(node.getText(), null))) return false;
        match.set(node);
        return true;
      })) return match.get();
    }
    return null;
  }

  private AccessibilityNodeInfo requireNode(int type, String label) {
    long start = SystemClock.uptimeMillis(), refresh = start + 2000;
    while (SystemClock.uptimeMillis() - start < 8000) {
      AccessibilityNodeInfo match = visible(type, label);
      if (match != null) return match;
      if (SystemClock.uptimeMillis() >= refresh) {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        else ui.setServiceInfo(ui.getServiceInfo()); // Android 13 forgets the windows it knew with this.
        refresh += 2000;
      }
      SystemClock.sleep(40);
    }
    throw new AssertionError("Missing " + label + " in " + ui.getWindows());
  }

  final AccessibilityNodeInfo imeNode(String label) {
    return requireNode(AccessibilityWindowInfo.TYPE_INPUT_METHOD, label);
  }

  final AccessibilityNodeInfo appNode(int id) {
    return requireNode(AccessibilityWindowInfo.TYPE_APPLICATION, context.getString(id));
  }

  static void click(AccessibilityNodeInfo node) {
    assertTrue("Accessibility click", node.performAction(AccessibilityNodeInfo.ACTION_CLICK));
  }

  /** Where it is on the screen. A slow device may go on telling where it was before it moved, unless it is asked anew. */
  final Rect placeOf(String label) {
    Rect place = new Rect();
    await("the place of " + label, () -> {
      AccessibilityNodeInfo node = imeNode(label);
      if (!node.refresh()) return false;
      node.getBoundsInScreen(place);
      return true;
    });
    return place;
  }

  final Rect keyboardBounds() {
    Rect bounds = placeOf(context.getString(R.string.keyboard_description));
    bounds.inset(KeyboardLayoutMetrics.landscapeSidePadding(context.getResources(), 0), 0);
    assertFalse("Empty IME window", bounds.isEmpty());
    return bounds;
  }

  final float designToScreenY(Rect rect, float designY) {
    var resources = context.getResources();
    KeyboardSettings settings = new KeyboardSettings(context);
    boolean compact = KeyboardLayoutMetrics.compactLandscape(resources);
    var display = resources.getDisplayMetrics();
    int height = KeyboardLayoutMetrics.boardPixels(display.widthPixels, display.heightPixels, settings, compact);
    float fromBottom = KeyboardProofView.boardBottom(compact) - designY;
    return rect.bottom - fromBottom * height / KeyboardProofView.boardUnits(settings, compact);
  }

  final void inject(MotionEvent event) {
    MotionEvent copy = null;
    try {
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      boolean ok = ui.injectInputEvent(event, true);
      if (!ok) {
        SystemClock.sleep(50);
        copy = MotionEvent.obtain(event);
        ok = ui.injectInputEvent(copy, true);
      }
      assertTrue("Emulator rejected event " + event.getActionMasked(), ok);
    } finally {
      if (copy != null) copy.recycle();
      event.recycle();
    }
  }

  final void tap(float x, float y) {
    press(x, y, 20, 0);
  }

  final void press(float designX, float designY, int duration, int delay) {
    Rect bounds = keyboardBounds();
    float x = bounds.left + designX * bounds.width() / 1179f;
    float y = designToScreenY(bounds, designY);
    long time = SystemClock.uptimeMillis();
    // A delayed tap must still have the timestamps of a tap.
    SystemClock.sleep(delay);
    inject(MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0));
    SystemClock.sleep(duration);
    inject(MotionEvent.obtain(time, time + duration, MotionEvent.ACTION_UP, x, y, 0));
    instrumentation.waitForIdleSync();
  }

  private static float[] center(JSONArray keys, String name) throws JSONException {
    for (int index = keys.length(); index > 0; ) {
      JSONObject entry = keys.getJSONObject(--index);
      if (!name.equals(entry.getString("label"))) continue;
      JSONArray edges = entry.getJSONArray("rect");
      return new float[] {(float) (edges.getDouble(0) + edges.getDouble(2)) * .5f,
          (float) (edges.getDouble(1) + edges.getDouble(3)) * .5f};
    }
    throw new AssertionError("Missing key " + name);
  }

  final float[] middle(String label) throws JSONException {
    // The geometry file uses QWERTZ, while these typing tests use QWERTY.
    return center(letters, switch (label) {
      case "Y" -> "Z";
      case "Z" -> "Y";
      default -> label;
    });
  }

  final void key(JSONArray page, String label) throws JSONException {
    float[] point = center(page, label);
    tap(point[0], point[1]);
  }

  final void key(String label, boolean numpad) throws JSONException {
    float[] point = numpad ? center(digits, label) : middle(label);
    tap(point[0], point[1]);
  }

  final void numberRowKey(char digit) throws JSONException {
    key(numberRow, String.valueOf(digit));
  }

  final void expect(EditText field, String wanted) {
    long deadline = SystemClock.uptimeMillis() + 3000;
    String value;
    while (!(value = onUi(() -> field.getText().toString())).equals(wanted)) {
      if (SystemClock.uptimeMillis() >= deadline) assertEquals(wanted, value);
      SystemClock.sleep(30);
    }
  }
}
