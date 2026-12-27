// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.Rect;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.accessibility.*;
import android.view.inputmethod.*;
import android.widget.EditText;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;

/** Exercises the actual IME/editor connection; requires opt-in and refuses physical devices. */
@RunWith(AndroidJUnit4.class)
public final class ImeCompatibilityTest {
  private Instrumentation instrumentation;
  private Context context;
  private TypingActivity activity;
  private String originalIme, component, originalErrorDialogs;
  private boolean originallyEnabled;
  private SharedPreferences prefs;
  private Map<String, ?> originalPrefs;
  private JSONArray letterKeys, numpadKeys;

  @Before
  public void start() throws Exception {
    assumeTrue("IME switching must be explicitly enabled for a disposable emulator",
        "true".equals(InstrumentationRegistry.getArguments().getString("allowImeSwitch")));
    assumeTrue("Refusing to change a physical device keyboard",
        Build.HARDWARE.equals("ranchu") || Build.HARDWARE.equals("goldfish"));
    instrumentation = InstrumentationRegistry.getInstrumentation();
    context = instrumentation.getTargetContext();
    var automation = instrumentation.getUiAutomation();
    var info = automation.getServiceInfo();
    info.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
    automation.setServiceInfo(info);
    component = new ComponentName(context, KeyboardService.class).flattenToShortString();
    originalIme = shell("settings get secure default_input_method").trim();
    originallyEnabled = shell("settings get secure enabled_input_methods").contains(component);
    // Slow CI emulators show system "isn't responding" dialogs (Pixel Launcher) that take the
    // window and keyboard focus mid-test. This disposable emulator hides them while we run.
    originalErrorDialogs = shell("settings get global hide_error_dialogs").trim();
    shell("settings put global hide_error_dialogs 1");
    prefs = new KeyboardSettings(context).prefs;
    originalPrefs = new HashMap<>(prefs.getAll());
    prefs.edit().clear().putString("language", "en").putString("layout_en", "QWERTY")
        .putBoolean("autocorrect", false).putBoolean("suggestions", false)
        .putBoolean("clipboard_suggest", false)
        .putBoolean("auto_caps", false).putBoolean("double_space", false)
        .putBoolean("key_preview", false).commit();
    try (var input = context.getAssets().open("geometry.json")) {
      JSONObject states = new JSONObject(new String(input.readAllBytes(), StandardCharsets.UTF_8))
          .getJSONObject("states");
      letterKeys = states.getJSONArray("letters");
      numpadKeys = states.getJSONArray("numpad");
    }
    activity = (TypingActivity) instrumentation.startActivitySync(
        new Intent(context, TypingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    String enabled = shell("ime enable " + quote(component));
    String selected = shell("ime set " + quote(component));
    long deadline = SystemClock.uptimeMillis() + 5000;
    String current;
    do {
      current = shell("settings get secure default_input_method").trim();
      if (component.equals(current)) break;
      SystemClock.sleep(50);
    } while (SystemClock.uptimeMillis() < deadline);
    assertEquals("Enable: " + enabled + "; select: " + selected, component, current);
  }

  @After
  public void restore() throws Exception {
    if (instrumentation == null) return;
    if (activity != null) instrumentation.runOnMainSync(activity::finish);
    try {
      if (originalIme != null && !originalIme.isEmpty() && !originalIme.equals("null"))
        shell("ime set " + quote(originalIme));
      if (!originallyEnabled && component != null) shell("ime disable " + quote(component));
      if (originalErrorDialogs != null) {
        if (originalErrorDialogs.equals("null") || originalErrorDialogs.isEmpty())
          shell("settings delete global hide_error_dialogs");
        else if (originalErrorDialogs.matches("[0-9]+"))
          shell("settings put global hide_error_dialogs " + originalErrorDialogs);
      }
    } finally {
      if (prefs != null && originalPrefs != null) {
        SharedPreferences.Editor edit = prefs.edit().clear();
        for (var entry : originalPrefs.entrySet()) {
          Object value = entry.getValue();
          if (value instanceof String) edit.putString(entry.getKey(), (String) value);
          else if (value instanceof Boolean) edit.putBoolean(entry.getKey(), (Boolean) value);
          else if (value instanceof Integer) edit.putInt(entry.getKey(), (Integer) value);
          else if (value instanceof Long) edit.putLong(entry.getKey(), (Long) value);
          else if (value instanceof Float) edit.putFloat(entry.getKey(), (Float) value);
          else if (value instanceof Set) edit.putStringSet(entry.getKey(), (Set<String>) value);
        }
        edit.commit();
      }
    }
  }

  // UiAutomation executes argv directly, without a shell interpreting quote characters.
  private static String quote(String value) {
    if (!value.matches("[A-Za-z0-9_.$/]+")) throw new IllegalArgumentException("Invalid component");
    return value;
  }

  private String shell(String command) throws IOException {
    try (var input = new ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.getUiAutomation().executeShellCommand(command))) {
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private EditText find(View view, String description) {
    if (view instanceof EditText && description.contentEquals(view.getContentDescription()))
      return (EditText) view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        EditText found = find(group.getChildAt(i), description);
        if (found != null) return found;
      }
    }
    return null;
  }

  private EditText focus(int id) {
    AtomicReference<EditText> result = new AtomicReference<>();
    instrumentation.runOnMainSync(() -> {
      EditText field = activity.findViewById(id);
      assertNotNull("Missing editor " + id, field);
      field.requestFocus();
      result.set(field);
    });
    // Android 14 may deliver focus before this editor is served by the input method.
    // A premature showSoftInput is ignored, so wait for the real window/editor connection.
    instrumentation.waitForIdleSync();
    AtomicBoolean served = new AtomicBoolean();
    long serveStart = SystemClock.uptimeMillis(), serveDeadline = serveStart + 10000;
    long nextDialogCheck = serveStart + 2000;
    do {
      instrumentation.runOnMainSync(() -> {
        EditText field = result.get();
        InputMethodManager manager = context.getSystemService(InputMethodManager.class);
        boolean ready = field.hasWindowFocus() && field.hasFocus() && manager.isActive(field);
        served.set(ready);
        if (ready) manager.showSoftInput(field, 0);
      });
      if (served.get()) break;
      // Walking every window's tree is heavy on slow emulators: only after 2 s, twice a second.
      if (SystemClock.uptimeMillis() >= nextDialogCheck) {
        dismissNotRespondingDialogs();
        nextDialogCheck = SystemClock.uptimeMillis() + 500;
      }
      SystemClock.sleep(30);
    } while (SystemClock.uptimeMillis() < serveDeadline);
    if (!served.get()) {
      AtomicReference<String> state = new AtomicReference<>();
      instrumentation.runOnMainSync(() -> {
        EditText field = result.get();
        state.set("windowFocus=" + field.hasWindowFocus() + ", editorFocus=" + field.hasFocus()
            + ", active=" + context.getSystemService(InputMethodManager.class).isActive(field));
      });
      System.out.println("Editor connection timeout: " + state.get());
      printScreen("editor-connect-failed");
      fail("Editor did not connect to the input method: " + state.get());
    }
    waitForSteadyKeyboard();
    return result.get();
  }

  /**
   * The window can be accessible while the IME/scroll animation is still moving it (also after
   * switching to emoji search on a tablet). Send touches only after the on-screen bounds have
   * remained stable.
   */
  private void waitForSteadyKeyboard() {
    Rect previous = keyboardBounds();
    long stableSince = SystemClock.uptimeMillis();
    long deadline = stableSince + 6000;
    while (SystemClock.uptimeMillis() < deadline) {
      SystemClock.sleep(50);
      Rect current = keyboardBounds();
      if (!current.equals(previous)) {
        previous = current;
        stableSince = SystemClock.uptimeMillis();
      }
      if (SystemClock.uptimeMillis() - stableSince >= 350) return;
    }
    fail("IME bounds did not settle before typing");
  }

  /**
   * CI emulators sometimes show a system "Pixel Launcher isn't responding" dialog, which takes
   * the window focus from the test editor. Answer it with Wait, as a person would; it belongs
   * to the system, never to this keyboard.
   */
  private void dismissNotRespondingDialogs() {
    for (AccessibilityWindowInfo window : instrumentation.getUiAutomation().getWindows()) {
      AccessibilityNodeInfo root = window.getRoot();
      if (root == null || context.getPackageName().contentEquals(String.valueOf(root.getPackageName())))
        continue;
      for (AccessibilityNodeInfo wait : root.findAccessibilityNodeInfosByViewId("android:id/aerr_wait")) {
        System.out.println("Dismissing a system not-responding dialog: " + root.getPackageName());
        wait.performAction(AccessibilityNodeInfo.ACTION_CLICK);
      }
    }
  }

  private static void collectTexts(AccessibilityNodeInfo node, StringBuilder out) {
    if (node == null || out.length() > 600) return;
    CharSequence text = node.getText();
    if (text != null && text.length() > 0) out.append('[').append(text).append(']');
    for (int i = 0; i < node.getChildCount(); i++) collectTexts(node.getChild(i), out);
  }

  private AccessibilityNodeInfo findNode(AccessibilityNodeInfo node, String text) {
    if (node == null) return null;
    if (text.equals(String.valueOf(node.getContentDescription())) || text.equals(String.valueOf(node.getText()))) return node;
    for (int i = 0; i < node.getChildCount(); i++) {
      AccessibilityNodeInfo found = findNode(node.getChild(i), text);
      if (found != null) return found;
    }
    return null;
  }

  private AccessibilityNodeInfo imeNode(String text) {
    return node(AccessibilityWindowInfo.TYPE_INPUT_METHOD, "IME", text);
  }

  private AccessibilityNodeInfo appNode(String text) {
    return node(AccessibilityWindowInfo.TYPE_APPLICATION, "Application", text);
  }

  private AccessibilityNodeInfo node(int type, String owner, String text) {
    long start = SystemClock.uptimeMillis(), renew = start + 2000;
    do {
      for (AccessibilityWindowInfo window : instrumentation.getUiAutomation().getWindows()) {
        if (window.getType() != type) continue;
        AccessibilityNodeInfo node = findNode(window.getRoot(), text);
        if (node != null) return node;
      }
      if (Build.VERSION.SDK_INT >= 34 && SystemClock.uptimeMillis() >= renew) {
        // What a test knows of the windows is a copy, which may have missed the last change.
        instrumentation.getUiAutomation().clearCache();
        renew += 2000;
      }
      SystemClock.sleep(50);
    } while (SystemClock.uptimeMillis() < start + 8000);
    printScreen("node-not-found");
    throw new AssertionError(owner + " node not found: " + text);
  }

  /** For the report of a test that fails: what is on the screen, and what Android thinks is there. */
  private void printScreen(String name) {
    System.out.println("Windows of the test: " + instrumentation.getUiAutomation().getWindows());
    try {
      System.out.println(shell("dumpsys input_method"));
      System.out.println(shell("dumpsys window windows"));
      shell("mkdir -p /sdcard/Download/ime-compat");
      shell("screencap -p /sdcard/Download/ime-compat/" + name + ".png");
    } catch (IOException failed) {
      System.out.println("Could not capture diagnostics: " + failed);
    }
  }

  private Rect keyboardBounds() {
    Rect rect = new Rect();
    imeNode(context.getString(R.string.keyboard_description)).getBoundsInScreen(rect);
    assertTrue("Keyboard width", rect.width() > 0);
    assertTrue("Keyboard height", rect.height() > 0);
    return rect;
  }

  /** The board is anchored to the view's bottom edge; the strip above it is part of the view. */
  private float designToScreenY(Rect rect, float designY) {
    KeyboardSettings settings = new KeyboardSettings(context);
    float scale = rect.width() / 1179f;
    boolean landscape = KeyboardLayoutMetrics.compactLandscape(context.getResources());
    float units = KeyboardProofView.boardUnits(settings, landscape);
    int boardPixels =
        KeyboardLayoutMetrics.boardPixels(
            rect.width(),
            context.getResources().getDisplayMetrics().heightPixels,
            settings,
            landscape);
    float boardScale = boardPixels / (units * scale);
    return rect.bottom - (KeyboardProofView.boardBottom(landscape) - designY) * scale * boardScale;
  }

  private void tap(float designX, float designY) {
    Rect rect = keyboardBounds();
    float x = rect.left + designX * rect.width() / 1179f;
    float y = designToScreenY(rect, designY);
    long down = SystemClock.uptimeMillis();
    // Keep the release timestamp 20 ms after down: sync injection on a slow emulator can block
    // past the hold threshold, which would otherwise synthesize a long press instead of a tap.
    MotionEvent press = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0);
    MotionEvent release = MotionEvent.obtain(down, down + 20, MotionEvent.ACTION_UP, x, y, 0);
    for (MotionEvent event : new MotionEvent[] {press, release}) {
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      assertTrue("Touch injection rejected", instrumentation.getUiAutomation().injectInputEvent(event, true));
      event.recycle();
      if (event == press) SystemClock.sleep(20);
    }
    instrumentation.waitForIdleSync();
  }

  /** Holds the space bar, then drags by these characters and lines and lets go. */
  private void holdSpaceAndDrag(float columns, float rows) {
    Rect rect = keyboardBounds();
    float dp = context.getResources().getDisplayMetrics().density;
    float dx = columns * KeyboardProofView.PAD_COLUMN * dp, dy = rows * KeyboardProofView.PAD_ROW * dp;
    float x = rect.left + 589f * rect.width() / 1179f, y = designToScreenY(rect, 2280f);
    long down = SystemClock.uptimeMillis();
    int steps = 12;
    for (int i = 0; i <= steps + 1; i++) {
      int action = i == 0 ? MotionEvent.ACTION_DOWN : i > steps ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
      float part = Math.min(i, steps) / (float) steps;
      MotionEvent event = MotionEvent.obtain(
          down, SystemClock.uptimeMillis(), action, x + dx * part, y + dy * part, 0);
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      assertTrue("Touch injection rejected", instrumentation.getUiAutomation().injectInputEvent(event, true));
      event.recycle();
      SystemClock.sleep(i == 0 ? 800 : 20);
    }
    instrumentation.waitForIdleSync();
  }

  private void expectCursor(EditText field, int expected) {
    AtomicReference<Integer> actual = new AtomicReference<>();
    long deadline = SystemClock.uptimeMillis() + 2000;
    do {
      instrumentation.runOnMainSync(() -> actual.set(field.getSelectionStart()));
      if (actual.get() == expected) return;
      SystemClock.sleep(30);
    } while (SystemClock.uptimeMillis() < deadline);
    assertEquals(expected, (int) actual.get());
  }

  @Test
  public void heldSpaceMovesTheCursorAndNeverLeavesTheField() {
    EditText field = focus(R.id.test_message);
    String language = new KeyboardSettings(context).language();
    instrumentation.runOnMainSync(() -> {
      field.setText("one two\none ten");
      field.setSelection(field.length());
    });
    holdSpaceAndDrag(0, 0);
    expectCursor(field, 15);
    holdSpaceAndDrag(-3.3f, 0);
    expectCursor(field, 12);
    holdSpaceAndDrag(0, -1.2f);
    expectCursor(field, 4);
    // Far past both ends: the cursor stops there and the field keeps the focus.
    holdSpaceAndDrag(-18, 0);
    expectCursor(field, 0);
    holdSpaceAndDrag(0, -6);
    expectCursor(field, 0);
    holdSpaceAndDrag(18, 0);
    expectCursor(field, 15);
    instrumentation.runOnMainSync(() -> assertTrue("Focus left the field", field.isFocused()));
    expect(field, "one two\none ten");
    assertEquals(language, new KeyboardSettings(context).language());
  }

  private void tapGlobe() {
    tap(130f, 2440f);
  }

  private void screenshot(String name) throws IOException {
    shell("mkdir -p /sdcard/Download/ime-compat");
    shell("screencap -p /sdcard/Download/ime-compat/" + name + ".png");
    System.out.println("IME diagnostics " + name + ": " + keyboardBounds()
        + "; windows=" + instrumentation.getUiAutomation().getWindows());
  }

  private void key(String label, boolean numpad) throws Exception {
    if (!numpad) {
      if (label.equals("Y")) label = "Z";
      else if (label.equals("Z")) label = "Y";
    }
    JSONArray keys = numpad ? numpadKeys : letterKeys;
    for (int i = 0; i < keys.length(); i++) {
      JSONObject key = keys.getJSONObject(i);
      if (!key.getString("label").equals(label)) continue;
      JSONArray r = key.getJSONArray("rect");
      tap((float) (r.getDouble(0) + r.getDouble(2)) / 2,
          (float) (r.getDouble(1) + r.getDouble(3)) / 2);
      return;
    }
    throw new AssertionError("Unknown key " + label);
  }

  private void expect(EditText field, String expected) {
    AtomicReference<String> actual = new AtomicReference<>();
    long deadline = SystemClock.uptimeMillis() + 3000;
    do {
      instrumentation.runOnMainSync(() -> actual.set(field.getText().toString()));
      if (expected.equals(actual.get())) return;
      SystemClock.sleep(30);
    } while (SystemClock.uptimeMillis() < deadline);
    assertEquals(expected, actual.get());
  }

  @Test
  public void globeCyclesAllLanguagesAndPreservesPerLanguageLayouts() {
    EditText field = focus(R.id.test_message);
    KeyboardSettings settings = new KeyboardSettings(context);
    instrumentation.runOnMainSync(() -> {
      settings.prefs.edit().putString("language", "en")
          .putString("layout_hu", "QWERTY").putString("layout_fr", "AZERTY").commit();
      java.util.List<String> codes = new java.util.ArrayList<>();
      for (Languages.Language language : Languages.ALL) codes.add(language.code());
      settings.setLanguages(codes);
    });
    instrumentation.waitForIdleSync();
    int start = Languages.ALL.indexOf(Languages.get("en"));
    for (int i = 1; i <= Languages.ALL.size(); i++) {
      focus(R.id.test_message);
      tapGlobe();
      String expected = Languages.ALL.get((start + i) % Languages.ALL.size()).code();
      long deadline = SystemClock.uptimeMillis() + 2000;
      while (!expected.equals(settings.language()) && SystemClock.uptimeMillis() < deadline)
        SystemClock.sleep(20);
      assertEquals(expected, settings.language());
    }
    expect(field, "");
  }

  /** The middle of the strip's cells, from left to right. */
  private void tapStrip(int cell) {
    tap(196.5f + 393 * cell, stripY());
  }

  private float stripY() {
    return KeyboardProofView.boardBottom(false)
        - KeyboardProofView.boardUnits(new KeyboardSettings(context), false)
        - KeyboardProofView.STRIP / 2;
  }

  /** Browsers ask for this in private windows: words, emoji and the microphone work, but nothing is kept. */
  @Test
  public void aFieldThatAsksNotToLearnKeepsItsSuggestionsAndForgets() throws Exception {
    EditText message = focus(R.id.test_message);
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    AtomicReference<ClipData> previous = new AtomicReference<>();
    instrumentation.runOnMainSync(() -> previous.set(clipboard.getPrimaryClip()));
    prefs.edit().putBoolean("suggestions", true).putBoolean("clipboard_suggest", true).putBoolean("autocorrect", true)
        .commit();
    try {
      focus(R.id.test_message);
      int offeredHeight = keyboardBounds().height();
      focus(R.id.test_password);
      assertTrue("Passwords have no strip", offeredHeight > keyboardBounds().height());
      instrumentation.runOnMainSync(() -> message.setImeOptions(message.getImeOptions()
          | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
      focus(R.id.test_message);
      assertEquals("The strip is there", offeredHeight, keyboardBounds().height());
      instrumentation.runOnMainSync(
          () -> clipboard.setPrimaryClip(ClipData.newPlainText("synthetic test", "SYNTHETIC_PRIVATE")));
      SystemClock.sleep(300);
      tapStrip(1); // Where the clipboard list opens in other fields.
      SystemClock.sleep(300);
      keyboardBounds();
      typeUntil(message, "teh ", "the ");
      screenshot("no-learning-field");
      type("zorblax zorblax zorblax ");
      expect(message, "the zorblax zorblax zorblax ");
      key("emoji", false);
      assertTrue(imeNode("😀").performAction(AccessibilityNodeInfo.ACTION_CLICK));
      expect(message, "the zorblax zorblax zorblax 😀");
      focus(R.id.test_search);
      SystemClock.sleep(300);
      assertEquals("No recent emoji", "", prefs.getString("emoji_recent", ""));
      assertFalse("No copy", ClipboardFile.read(context).join().items().stream()
          .anyMatch(item -> item.text().equals("SYNTHETIC_PRIVATE")));
      File learned = new File(context.getNoBackupFilesDir(), "learned_words.txt");
      if (learned.exists())
        assertFalse("No word", new String(java.nio.file.Files.readAllBytes(learned.toPath()), StandardCharsets.UTF_8)
            .contains("zorblax"));
    } finally {
      prefs.edit().putBoolean("clipboard_suggest", false).commit();
      instrumentation.runOnMainSync(() -> {
        if (previous.get() == null) clipboard.clearPrimaryClip();
        else clipboard.setPrimaryClip(previous.get());
      });
    }
  }

  /** Authenticators and password managers mark what they copy as sensitive. Other apps do not. */
  @Test
  public void aCopiedPasswordIsInTheListButNotReadableInItsFile() throws Exception {
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    AtomicReference<ClipData> previous = new AtomicReference<>();
    String password = "SYNTHETIC_PASSWORD", unmarked = "SYNTHETIC_UNMARKED";
    prefs.edit().putBoolean("clipboard_suggest", true).commit();
    try {
      EditText field = focus(R.id.test_message);
      instrumentation.runOnMainSync(() -> {
        previous.set(clipboard.getPrimaryClip());
        clipboard.setPrimaryClip(ClipData.newPlainText("synthetic test", unmarked));
      });
      SystemClock.sleep(300);
      instrumentation.runOnMainSync(() -> {
        ClipData copied = ClipData.newPlainText("synthetic test", password);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        copied.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(copied);
      });
      SystemClock.sleep(300);
      tapStrip(1);
      AccessibilityNodeInfo item = imeNode(password);
      imeNode(unmarked);
      List<ClipboardHistory.Item> saved = ClipboardFile.read(context).join().items(); // After all that is to be written.
      assertEquals(List.of(password, unmarked), List.of(saved.get(0).text(), saved.get(1).text()));
      String file = new String(
          java.nio.file.Files.readAllBytes(ClipboardFile.of(context).toPath()), StandardCharsets.UTF_8);
      assertTrue(file, file.startsWith("clipboard-sealed\nv1:"));
      assertFalse(file, file.contains("SYNTHETIC"));
      assertTrue(item.performAction(AccessibilityNodeInfo.ACTION_CLICK));
      expect(field, password);
    } finally {
      prefs.edit().putBoolean("clipboard_suggest", false).commit(); // Which deletes the list.
      instrumentation.runOnMainSync(() -> {
        if (previous.get() == null) clipboard.clearPrimaryClip();
        else clipboard.setPrimaryClip(previous.get());
      });
    }
  }

  /** Calls, alarms and other apps show text fields over the lock screen, where the phone may be in other hands. */
  @Test
  public void aLockedPhoneOffersNothingThatWasCopiedOrLearned() throws Exception {
    var keyguard = context.getSystemService(android.app.KeyguardManager.class);
    prefs.edit().putBoolean("suggestions", true).putBoolean("clipboard_suggest", true).commit();
    instrumentation.runOnMainSync(() -> activity.setShowWhenLocked(true));
    focus(R.id.test_password);
    int bare = keyboardBounds().height();
    EditText message = focus(R.id.test_message);
    assertTrue("Positive control: an unlocked phone shows the strip", keyboardBounds().height() > bare);
    try {
      shell("locksettings set-pin 1357");
      shell("input keyevent KEYCODE_SLEEP");
      await("the lock", keyguard::isDeviceLocked);
      shell("input keyevent KEYCODE_WAKEUP");
      focus(R.id.test_message);
      assertTrue(keyguard.isDeviceLocked());
      screenshot("locked-phone");
      assertEquals("A locked phone hides suggestions and the clipboard", bare, keyboardBounds().height());
      key("A", false);
      expect(message, "a");
      // The owner enters the PIN, and everything is there again.
      for (int i = 0; i < 4 && keyguard.isDeviceLocked(); i++) {
        shell("wm dismiss-keyguard");
        SystemClock.sleep(1200);
        shell("input text 1357");
        shell("input keyevent KEYCODE_ENTER");
        SystemClock.sleep(1200);
      }
      assertFalse("The PIN did not unlock the phone", keyguard.isDeviceLocked());
      focus(R.id.test_message);
      await("the strip", () -> keyboardBounds().height() > bare);
    } finally {
      shell("locksettings clear --old 1357");
      shell("wm dismiss-keyguard");
    }
  }

  private static void await(String what, java.util.function.BooleanSupplier done) {
    long deadline = SystemClock.uptimeMillis() + 10000;
    while (!done.getAsBoolean()) {
      assertTrue("Timed out: " + what, SystemClock.uptimeMillis() < deadline);
      SystemClock.sleep(50);
    }
  }

  @Test
  public void decliningSpeechApprovalKeepsTypingLocal() throws Exception {
    EditText field = focus(R.id.test_message);
    int microphoneBefore = context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO);
    tap(1072, 2436);
    appNode(context.getString(R.string.speech_consent_title));
    assertTrue(String.valueOf(appNode(context.getString(R.string.speech_consent_message)).getText())
        .contains("sends your voice and the dictated text to Google"));
    assertTrue(appNode(context.getString(R.string.speech_consent_decline))
        .performAction(AccessibilityNodeInfo.ACTION_CLICK));
    instrumentation.waitForIdleSync();
    assertFalse(new KeyboardSettings(context).enabled(MicPermissionActivity.CONSENT_KEY, false));
    assertEquals(microphoneBefore, context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO));
    focus(R.id.test_message);
    key("A", false);
    expect(field, "a");
  }

  @Test
  public void stripKeepsItsRoomForTheWholeField() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("clipboard_suggest", false).commit();
    focus(R.id.test_password);
    int sensitive = keyboardBounds().height();
    EditText field = focus(R.id.test_message);
    int base = keyboardBounds().height();
    assertTrue("A normal field reserves the strip before typing", base > sensitive);
    key("H", false);
    expect(field, "h");
    assertEquals(base, keyboardBounds().height());
    key("space", false);
    expect(field, "h ");
    SystemClock.sleep(2300);
    assertEquals(base, keyboardBounds().height());
    instrumentation.runOnMainSync(() -> field.getText().clear());
    instrumentation.waitForIdleSync();
    SystemClock.sleep(300);
    assertEquals(base, keyboardBounds().height());
  }

  @Test
  public void clipboardButtonStaysWhenSuggestionsAreOff() throws Exception {
    focus(R.id.test_message);
    int bare = keyboardBounds().height();
    prefs.edit().putBoolean("clipboard_suggest", true).commit();
    EditText field = focus(R.id.test_message);
    int strip = keyboardBounds().height();
    assertTrue("The clipboard alone keeps the strip", strip > bare);
    for (char ch : "HELLO".toCharArray()) key(String.valueOf(ch), false);
    expect(field, "hello");
    assertEquals("Typing must not hide the clipboard strip", strip, keyboardBounds().height());
    screenshot("clipboard-only-strip");
    tap(589, KeyboardProofView.boardBottom(false)
        - KeyboardProofView.boardUnits(new KeyboardSettings(context), false)
        - KeyboardProofView.STRIP / 2);
    imeNode(context.getString(R.string.clipboard_title));
    expect(field, "hello");
  }

  @Test
  public void literalTypingDeleteAndSelectionReplacement() throws Exception {
    EditText field = focus(R.id.test_message);
    for (char ch : "HELLO".toCharArray()) key(String.valueOf(ch), false);
    key("space", false);
    expect(field, "hello ");
    key("delete", false);
    expect(field, "hello");
    instrumentation.runOnMainSync(() -> field.setSelection(1, 4));
    key("A", false);
    expect(field, "hao");
  }

  @Test
  public void numericSearchActionAndEmojiInsertion() throws Exception {
    EditText numeric = focus(R.id.test_number);
    key("1", true); key("2", true); key("3", true); key(".", true); key("0", true); key("delete", true);
    expect(numeric, "123.");
    EditText search = focus(R.id.test_search);
    AtomicBoolean submitted = new AtomicBoolean();
    instrumentation.runOnMainSync(() -> search.setOnEditorActionListener((view, action, event) -> {
      submitted.set(action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
      return true;
    }));
    key("return", false);
    long deadline = SystemClock.uptimeMillis() + 3000;
    while (!submitted.get() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(30);
    assertTrue("Search editor action was not delivered", submitted.get());
    EditText message = focus(R.id.test_message);
    key("emoji", false);
    AccessibilityNodeInfo emoji = imeNode("😀");
    assertTrue(emoji.performAction(AccessibilityNodeInfo.ACTION_CLICK));
    expect(message, "😀");
  }

  private void openEmojiSearch() throws Exception {
    key("emoji", false);
    assertTrue(imeNode(context.getString(R.string.search_emoji))
        .performAction(AccessibilityNodeInfo.ACTION_CLICK));
    instrumentation.waitForIdleSync();
    imeNode(context.getString(R.string.keyboard_description));
    waitForSteadyKeyboard();
  }

  /**
   * Waits until the emoji search shows what it finds for these keys. Until then the row still has the emoji of fewer
   * letters, and a tap on one may get the next one that comes into its place.
   */
  private boolean searchShows(String keys) {
    KeyboardSettings settings = new KeyboardSettings(context);
    EmojiQuery query = new EmojiQuery();
    for (char key : keys.toCharArray()) query.type(String.valueOf(key), settings.language().equals("vi"));
    EmojiCatalog.Found found = EmojiCatalog.get(context).find(context, settings, query.text(), query.typed());
    StringBuilder wanted = new StringBuilder("[" + found.text() + "][" + context.getString(R.string.cancel) + "]");
    for (EmojiCatalog.Entry entry : found.emoji().subList(0, Math.min(5, found.emoji().size())))
      wanted.append('[').append(entry.emoji).append(']');
    long deadline = SystemClock.uptimeMillis() + 10000;
    StringBuilder shown = new StringBuilder();
    do {
      shown.setLength(0);
      for (AccessibilityWindowInfo window : instrumentation.getUiAutomation().getWindows())
        if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) collectTexts(window.getRoot(), shown);
      if (shown.indexOf(wanted.toString()) >= 0) return true;
      SystemClock.sleep(50);
    } while (SystemClock.uptimeMillis() < deadline);
    System.out.println("The emoji search shows " + shown + " and not " + wanted);
    return false;
  }

  /** Searches for an emoji. A busy emulator may miss a letter, so there is a second try. */
  private void searchEmoji(String keys) throws Exception {
    type(keys);
    if (searchShows(keys)) return;
    screenshot("emoji-search-failed");
    for (int i = 0; i < keys.length(); i++) key("delete", false);
    type(keys);
    assertTrue("Nothing found for " + keys, searchShows(keys));
  }

  @Test
  public void emojiSearchShowsMatchingResultsAndInsertsSelection() throws Exception {
    EditText message = focus(R.id.test_message);
    openEmojiSearch();
    searchEmoji("heart");
    assertTrue(imeNode("❤️").performAction(AccessibilityNodeInfo.ACTION_CLICK));
    expect(message, "❤️");
  }

  @Test
  public void lateDeliveredGlobeTapSwitchesLanguageNotTheKeyboardPicker() throws Exception {
    KeyboardSettings settings = new KeyboardSettings(context);
    String previousLanguage = settings.language(), previousCycle = prefs.getString("languages", "");
    settings.setLanguages(List.of("en", "vi"));
    settings.setLanguage("en");
    try {
      focus(R.id.test_message);
      Rect rect = keyboardBounds();
      float x = rect.left + 127.5f * rect.width() / 1179f;
      float y = designToScreenY(rect, 2436f);
      long down = SystemClock.uptimeMillis();
      // A 30 ms tap whose release reaches the keyboard 700 ms late, as on a busy device.
      MotionEvent press = MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0);
      MotionEvent release = MotionEvent.obtain(down, down + 30, MotionEvent.ACTION_UP, x, y, 0);
      for (MotionEvent event : new MotionEvent[] {press, release}) {
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        if (event == release) SystemClock.sleep(700);
        assertTrue("Touch injection rejected", instrumentation.getUiAutomation().injectInputEvent(event, true));
        event.recycle();
      }
      instrumentation.waitForIdleSync();
      assertEquals("vi", new KeyboardSettings(context).language());
      AtomicBoolean focused = new AtomicBoolean();
      instrumentation.runOnMainSync(() -> focused.set(activity.hasWindowFocus()));
      assertTrue("A keyboard picker took the window focus", focused.get());
    } finally {
      prefs.edit().putString("languages", previousCycle).putString("language", previousLanguage).commit();
    }
  }

  @Test
  public void emojiStripScrollsBothWaysWithoutInserting() throws Exception {
    EditText message = focus(R.id.test_message);
    key("emoji", false);
    assertTrue(imeNode(context.getString(R.string.emoji_people))
        .performAction(AccessibilityNodeInfo.ACTION_CLICK));
    Rect first = new Rect();
    imeNode("😀").getBoundsInScreen(first);
    // One strip for every category: a swipe glides past the first faces without paging.
    swipeEmoji(first.centerY(), true);
    imeNodeGone("😀");
    swipeEmoji(first.centerY(), false);
    swipeEmoji(first.centerY(), false);
    assertNotNull(imeNode("😀"));
    expect(message, "");
  }

  /** Swipes over the middles of these letter keys, about as fast as a practised thumb. */
  private void swipe(String keys) throws Exception {
    swipe(keys, 0);
  }

  /** @param low how far below the middle of the first key the finger comes down, in units of the layout */
  private void swipe(String keys, float low) throws Exception {
    swipe(keys, low, () -> {});
  }

  /** @param halfway what happens while the finger is on its way */
  private void swipe(String keys, float low, Runnable halfway) throws Exception {
    float[] x = new float[keys.length()], y = new float[keys.length()];
    Rect rect = keyboardBounds();
    for (int i = 0; i < keys.length(); i++) {
      // The generated rows have Y and Z where a Hungarian keyboard has them.
      char c = keys.charAt(i);
      String label = c == 'y' ? "Z" : c == 'z' ? "Y" : String.valueOf(Character.toUpperCase(c));
      for (int k = 0; k < letterKeys.length(); k++) {
        JSONObject key = letterKeys.getJSONObject(k);
        if (!key.getString("label").equals(label)) continue;
        JSONArray r = key.getJSONArray("rect");
        x[i] = rect.left + (float) (r.getDouble(0) + r.getDouble(2)) / 2 * rect.width() / 1179f;
        y[i] = designToScreenY(rect, (float) (r.getDouble(1) + r.getDouble(3)) / 2 + (i == 0 ? low : 0));
      }
    }
    long down = SystemClock.uptimeMillis();
    int steps = 14 * (keys.length() - 1);
    for (int i = 0; i <= steps + 1; i++) {
      int action = i == 0 ? MotionEvent.ACTION_DOWN : i > steps ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
      float at = Math.min(i, steps) / 14f;
      int from = Math.min((int) at, keys.length() - 2);
      // Slow at the keys, fast between them.
      float part = (1 - (float) Math.cos(Math.PI * (at - from))) / 2;
      // The time in the events is the swipe's own, however late a busy emulator delivers them.
      MotionEvent event = MotionEvent.obtain(down, down + 10L * i, action,
          x[from] + (x[from + 1] - x[from]) * part, y[from] + (y[from + 1] - y[from]) * part, 0);
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      assertTrue("Touch injection rejected", instrumentation.getUiAutomation().injectInputEvent(event, true));
      event.recycle();
      if (i == steps / 2) halfway.run();
      SystemClock.sleep(Math.max(0, down + 10L * i - SystemClock.uptimeMillis()));
    }
    instrumentation.waitForIdleSync();
  }

  /** @param points the place of each finger, x and y */
  private void send(long down, int action, int[] fingers, float... points) {
    var properties = new MotionEvent.PointerProperties[fingers.length];
    var coords = new MotionEvent.PointerCoords[fingers.length];
    for (int i = 0; i < fingers.length; i++) {
      properties[i] = new MotionEvent.PointerProperties();
      properties[i].id = fingers[i];
      properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
      coords[i] = new MotionEvent.PointerCoords();
      coords[i].x = points[2 * i];
      coords[i].y = points[2 * i + 1];
      coords[i].pressure = coords[i].size = 1;
    }
    MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, fingers.length, properties, coords,
        0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    assertTrue("Touch injection rejected", instrumentation.getUiAutomation().injectInputEvent(event, true));
    event.recycle();
  }

  private float[] middle(String label) throws Exception {
    for (int i = 0; i < letterKeys.length(); i++) {
      if (!letterKeys.getJSONObject(i).getString("label").equals(label)) continue;
      JSONArray r = letterKeys.getJSONObject(i).getJSONArray("rect");
      return new float[] {(float) (r.getDouble(0) + r.getDouble(2)) / 2, (float) (r.getDouble(1) + r.getDouble(3)) / 2};
    }
    throw new AssertionError("Unknown key " + label);
  }

  /** Two thumbs in fast typing: the second one is down before the first is let go of. Places are in the layout. */
  private void overlap(float[] first, float[] second) {
    Rect rect = keyboardBounds();
    float unit = rect.width() / 1179f;
    float ax = rect.left + first[0] * unit, ay = designToScreenY(rect, first[1]);
    float bx = rect.left + second[0] * unit, by = designToScreenY(rect, second[1]);
    int up = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
    long down = SystemClock.uptimeMillis();
    send(down, MotionEvent.ACTION_DOWN, new int[] {0}, ax, ay);
    SystemClock.sleep(30);
    send(down, MotionEvent.ACTION_POINTER_DOWN | up, new int[] {0, 1}, ax, ay, bx, by);
    SystemClock.sleep(30);
    send(down, MotionEvent.ACTION_POINTER_UP, new int[] {0, 1}, ax, ay, bx, by);
    SystemClock.sleep(30);
    send(down, MotionEvent.ACTION_UP, new int[] {1}, bx, by);
    instrumentation.waitForIdleSync();
  }

  /** Types keys anew until they give this text: the words of a language load with the first field. */
  private void typeUntil(EditText field, String keys, String wanted) throws Exception {
    for (int i = 0; i < 40 && !wanted.contentEquals(field.getText()); i++) {
      if (i > 0) SystemClock.sleep(500);
      write(field, "");
      type(keys.stripTrailing());
      SystemClock.sleep(300);
      if (keys.endsWith(" ")) type(" ");
      SystemClock.sleep(200);
    }
    expect(field, wanted);
  }

  @Test
  public void fastThumbsLoseNeitherTheCapitalNorTheSuggestion() throws Exception {
    prefs.edit().putBoolean("auto_caps", true).putBoolean("suggestions", true).putBoolean("autocorrect", true)
        .putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    write(field, "Hi.");
    overlap(middle("space"), middle("A"));
    expect(field, "Hi. A");
    write(field, "Hi");
    overlap(middle("space"), middle("A"));
    expect(field, "Hi a");
    // Shift under one thumb counts for the letter under the other.
    write(field, "hi ");
    overlap(middle("shift"), middle("A"));
    expect(field, "hi A");
    // And for a sentence that is to begin in small letters.
    write(field, "Hi. ");
    overlap(middle("shift"), middle("A"));
    expect(field, "Hi. a");
    // A space ends it, as it does without haste.
    write(field, "hi");
    key("shift", false);
    overlap(middle("space"), middle("A"));
    expect(field, "hi a");

    prefs.edit().putBoolean("auto_caps", false).commit();
    typeUntil(field, "teh ", "the ");
    write(field, "");
    type("teh");
    SystemClock.sleep(400);
    overlap(new float[] {589.5f, stripY()}, middle("A"));
    expect(field, "the a");
  }

  @Test
  public void returnOnTheNumberPageBringsACapitalWithTheLetters() throws Exception {
    JSONArray numbers =
        new JSONObject(new String(context.getAssets().open("geometry.json").readAllBytes(), StandardCharsets.UTF_8))
            .getJSONObject("states").getJSONArray("numbers");
    prefs.edit().putBoolean("auto_caps", true).commit();
    EditText field = focus(R.id.test_message);
    write(field, "Hi");
    key("123", false);
    key(numbers, "1");
    key(numbers, "return");
    key(numbers, "ABC");
    key("A", false);
    expect(field, "Hi1\nA");
    key("123", false);
    key(numbers, "2");
    key(numbers, "ABC");
    key("B", false);
    expect(field, "Hi1\nA2b");
  }

  /** Only the navigation buttons of a phone keep the keyboard away from the lower edge of the screen. */
  @Test
  public void nothingButButtonsLiesBelowTheKeyboard() {
    assumeTrue("Up to Android 14 the window itself ends higher", Build.VERSION.SDK_INT >= 35);
    focus(R.id.test_message);
    WindowMetrics screen = context.getSystemService(WindowManager.class).getMaximumWindowMetrics();
    int mode = context.getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
    boolean gestures = context.getResources().getInteger(mode) == 2;
    int buttons = gestures
        ? 0
        : screen.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
    assertEquals(screen.getBounds().bottom - buttons, keyboardBounds().bottom);
  }

  @Test
  public void theSearchKeyShowsAMagnifyingGlass() throws Exception {
    focus(R.id.test_search);
    expectMagnifyingGlass();
    focus(R.id.test_message);
    openEmojiSearch();
    expectMagnifyingGlass();
  }

  /** On the return key: a ring with a handle to its lower right, white on blue. A word is wider than it is tall. */
  private void expectMagnifyingGlass() throws Exception {
    Rect rect = keyboardBounds();
    float unit = rect.width() / 1179f;
    float[] key = middle("return");
    float half = designToScreenY(rect, key[1] + 50) - designToScreenY(rect, key[1]); // Inside the key at any height.
    int x = Math.round(rect.left + key[0] * unit), y = Math.round(designToScreenY(rect, key[1]));
    android.graphics.Bitmap screen = instrumentation.getUiAutomation().takeScreenshot();
    int left = Integer.MAX_VALUE, top = left, right = 0, bottom = 0;
    for (int py = Math.round(y - half); py <= y + half; py++)
      for (int px = Math.round(x - 110 * unit); px <= x + 110 * unit; px++)
        if (white(screen, px, py)) {
          left = Math.min(left, px);
          top = Math.min(top, py);
          right = Math.max(right, px);
          bottom = Math.max(bottom, py);
        }
    float width = right - left, height = bottom - top;
    assertTrue("Something white", height > half / 2);
    assertEquals("As wide as tall", 1, width / height, 0.1);
    assertFalse("The ring is open", white(screen, left + width * 0.39f, top + height * 0.39f));
    assertTrue("The handle", white(screen, right - width * 0.06f, bottom - height * 0.06f));
    assertFalse(white(screen, right - width * 0.06f, top + height * 0.06f));
    assertFalse(white(screen, left + width * 0.06f, bottom - height * 0.06f));
  }

  private static boolean white(android.graphics.Bitmap picture, float x, float y) {
    int color = picture.getPixel(Math.round(x), Math.round(y));
    return android.graphics.Color.red(color) > 170 && android.graphics.Color.green(color) > 200;
  }

  /** An app may give the return key a label and an action of its own. */
  @Test
  public void theReturnKeyAsksForTheActionOfTheApp() throws Exception {
    EditText search = activity.findViewById(R.id.test_search);
    AtomicInteger asked = new AtomicInteger(-1);
    instrumentation.runOnMainSync(() -> {
      search.setImeActionLabel("Post", 4242);
      search.setOnEditorActionListener((view, action, event) -> {
        asked.set(action);
        return true;
      });
    });
    focus(R.id.test_search);
    screenshot("return-label");
    key("return", false);
    await("the action", () -> asked.get() >= 0);
    assertEquals(4242, asked.get());
  }

  /** The end of ❤️ is a sign of its own, which once was taken for a letter and ended the keyboard. */
  @Test
  public void aWordMayStartRightAfterAnEmoji() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focusInVietnamese();
    typeUntil(field, "khoong ", "không ");
    write(field, "❤️");
    type("khoong");
    SystemClock.sleep(500);
    expect(field, "❤️không");
  }

  @Test
  public void theStripOffersAnEmojiForTheWord() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("learn_typing", false).putString("skin", "🏼").commit();
    EditText field = focusInVietnamese();
    typeUntil(field, "khoong ", "không ");
    write(field, "anh ");
    type("tim");
    SystemClock.sleep(400);
    screenshot("emoji-suggestion");
    tapStrip(2);
    expect(field, "anh ❤️ ");
    type("tim ");
    SystemClock.sleep(400);
    screenshot("emoji-after-the-word");
    tapStrip(2);
    expect(field, "anh ❤️ tim ❤️ ");
    write(field, "");
    type("traf suwxa");
    SystemClock.sleep(400);
    tapStrip(2);
    expect(field, "🧋 ");
    type("toots"); // tốt
    SystemClock.sleep(400);
    tapStrip(2);
    expect(field, "🧋 👍🏼 ");
    await("the recent emoji", () -> prefs.getString("emoji_recent", "").equals("👍🏼|🧋|❤️"));
  }

  @Test
  public void swipedEnglishWordsGetTheirSpacesAndGoWithOneBackspace() throws Exception {
    EditText field = focus(R.id.test_message);
    swipe("hello");
    for (int i = 0; i < 100 && field.length() == 0; i++) SystemClock.sleep(100);
    expect(field, "hello");
    swipe("world");
    expect(field, "hello world");
    key("delete", false);
    expect(field, "hello");
    swipe("keyboard");
    expect(field, "hello keyboard");
    // A letter that is only tapped starts the next word.
    key("A", false);
    expect(field, "hello keyboard a");
  }

  /**
   * Opens the message field and only then chooses Vietnamese: Android may still tell a keyboard that was
   * just selected to be in English, which undoes a choice made before the keyboard is up.
   */
  private EditText focusInVietnamese() {
    EditText field = focus(R.id.test_message);
    prefs.edit().putString("languages", "en,vi").putString("language", "vi").commit();
    instrumentation.waitForIdleSync();
    return field;
  }

  @Test
  public void aVisitToAnotherKeyboardKeepsTheLanguage() throws Exception {
    String other = java.util.Arrays.stream(shell("ime list -s").split("\\s+"))
        .filter(ime -> ime.contains("LatinIME")).findFirst().orElse(null);
    org.junit.Assume.assumeNotNull(other);
    focusInVietnamese();
    // Android files its own language on the way back, but tells the keyboard only some of the time.
    for (int i = 0; i < 6; i++) {
      shell("ime set " + quote(other));
      SystemClock.sleep(300);
      shell("ime set " + quote(component));
      SystemClock.sleep(600);
      assertEquals("After visit " + (i + 1), "vi", prefs.getString("language", null));
    }
  }

  @Test
  public void swipedVietnameseNeedsOnlyTheToneKeys() throws Exception {
    EditText field = focusInVietnamese();
    swipe("chaof");
    // The first word waits for the word lists, which a slow emulator loads for some seconds.
    for (int i = 0; i < 100 && field.length() == 0; i++) SystemClock.sleep(100);
    expect(field, "chào");
    swipe("khong");
    expect(field, "chào không");
    swipe("duocj");
    expect(field, "chào không được");
    swipe("vcl");
    expect(field, "chào không được vcl");
    key("space", false);
    expect(field, "chào không được vcl ");
  }

  @Test
  public void aSwipeMayBeginAtTheEdgeOfTheKeysBelow() throws Exception {
    EditText field = focusInVietnamese();
    swipe("mof", 100); // On the return key.
    for (int i = 0; i < 100 && field.length() == 0; i++) SystemClock.sleep(100);
    expect(field, "mò");
    swipe("vaayj", 100); // On the space bar.
    expect(field, "mò vậy");
    key("return", false);
    expect(field, "mò vậy\n");
  }

  /** The last word is finished while the keyboard already shuts down, and what it teaches still has to be kept. */
  @Test
  public void leavingForAnotherKeyboardInTheMiddleOfANewWordIsFine() throws Exception {
    String other = java.util.Arrays.stream(shell("ime list -s").split("\\s+"))
        .filter(ime -> ime.contains("LatinIME")).findFirst().orElse(null);
    org.junit.Assume.assumeNotNull(other);
    for (int i = 0; i < 3; i++) {
      EditText field = focusInVietnamese();
      write(field, "");
      type("zorblax");
      shell("ime set " + quote(other));
      SystemClock.sleep(700);
      shell("ime set " + quote(component));
      SystemClock.sleep(700);
    }
    EditText field = focus(R.id.test_message);
    write(field, "");
    type("a");
    expect(field, "a");
  }

  /** A field that knows when the keyboard has started anew in it: it asks for the capitals at the cursor then. */
  private static final class AppField extends EditText {
    private final AtomicInteger asked = new AtomicInteger();

    AppField(Context context) {
      super(context);
      setId(View.generateViewId());
      setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo info) {
      return new InputConnectionWrapper(super.onCreateInputConnection(info), false) {
        @Override
        public int getCursorCapsMode(int modes) {
          asked.incrementAndGet();
          return super.getCursorCapsMode(modes);
        }
      };
    }
  }

  /** The app writes something else into its field, and the keyboard has heard of it. */
  private void rewrite(AppField field, String text) {
    AtomicInteger before = new AtomicInteger();
    instrumentation.runOnMainSync(() -> {
      before.set(field.asked.get());
      field.setText(text);
      field.setSelection(field.length());
    });
    await("the keyboard in the new text", () -> field.asked.get() > before.get());
    instrumentation.waitForIdleSync();
  }

  private AppField appField() {
    AtomicReference<AppField> made = new AtomicReference<>();
    instrumentation.runOnMainSync(() -> {
      made.set(new AppField(activity));
      activity.setContentView(made.get());
    });
    focus(made.get().getId());
    return made.get();
  }

  /** Holds a key down while something else happens, and lets go of it so far to the right. */
  private void holding(String label, float slide, Runnable meanwhile) throws Exception {
    Rect rect = keyboardBounds();
    float[] key = middle(label);
    float x = rect.left + key[0] * rect.width() / 1179f, y = designToScreenY(rect, key[1]);
    long down = SystemClock.uptimeMillis();
    send(down, MotionEvent.ACTION_DOWN, new int[] {0}, x, y);
    meanwhile.run();
    x += slide * rect.width() / 1179f;
    if (slide != 0) send(down, MotionEvent.ACTION_MOVE, new int[] {0}, x, y);
    send(down, MotionEvent.ACTION_UP, new int[] {0}, x, y);
    instrumentation.waitForIdleSync();
  }

  /**
   * A chat empties its field once a message is sent, and other apps put what is typed into a form of their own. Whoever
   * types fast has the next key down by then.
   */
  @Test
  public void aFingerGoesOnWhileTheAppChangesItsText() throws Exception {
    prefs.edit().putBoolean("auto_caps", true).commit();
    AppField field = appField();
    type("ok");
    expect(field, "Ok");
    holding("B", 0, () -> rewrite(field, ""));
    expect(field, "B");
    type("c");
    expect(field, "Bc");
    // The accents that a held key has opened stay open too.
    holding("E", 120, () -> {
      SystemClock.sleep(700);
      rewrite(field, "caf");
    });
    assertTrue(field.getText().toString(), field.getText().toString().matches("caf[èéêëēėę]"));
    // And Backspace goes on until it is let go of.
    String another = "one two three four five six seven";
    rewrite(field, "eight nine ten eleven twelve");
    holding("delete", 0, () -> {
      SystemClock.sleep(500);
      rewrite(field, another);
      await("more to go", () -> field.length() < another.length() - 4);
    });
  }

  @Test
  public void aSwipeGoesOnWhileTheAppChangesItsText() throws Exception {
    prefs.edit().putBoolean("auto_caps", true).putBoolean("learn_typing", false).commit();
    AppField field = appField();
    swipe("hello"); // The words may still be loading.
    for (int i = 0; i < 100 && field.length() == 0; i++) SystemClock.sleep(100);
    expect(field, "Hello");
    swipe("keyboard", 0, () -> rewrite(field, ""));
    expect(field, "Keyboard");
    swipe("hello", 0, () -> rewrite(field, "Well"));
    expect(field, "Well hello");
  }

  /** The top edge of the space bar, straight below N. */
  private static final float N = 821, EDGE = 2206;

  private void type(String keys) throws Exception {
    for (char key : keys.toCharArray()) key(key == ' ' ? "space" : String.valueOf(Character.toUpperCase(key)), false);
  }

  @Test
  public void theEdgeOfTheSpaceBarGoesOnWithAWordThatIsNotOver() throws Exception {
    EditText field = focusInVietnamese();
    // Until the word lists are there, which takes a slow emulator some seconds, only the place of a tap counts.
    for (int i = 0; i < 40 && !"khôn".contentEquals(field.getText()); i++) {
      if (i > 0) SystemClock.sleep(500);
      instrumentation.runOnMainSync(() -> field.setText(""));
      type("khoo");
      tap(N, EDGE);
    }
    expect(field, "khôn");
    type("g ddi");
    tap(N, EDGE); // After a word that may well be over it is a space.
    expect(field, "không đi ");
    type("khoo");
    hold(N, EDGE); // Who holds the space bar moves the cursor, also there.
    expect(field, "không đi khô");
  }

  private void hold(float designX, float designY) {
    Rect rect = keyboardBounds();
    float x = rect.left + designX * rect.width() / 1179f, y = designToScreenY(rect, designY);
    long down = SystemClock.uptimeMillis();
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      assertTrue("Touch injection rejected", instrumentation.getUiAutomation().injectInputEvent(event, true));
      event.recycle();
      SystemClock.sleep(action == MotionEvent.ACTION_DOWN ? 800 : 50);
    }
    instrumentation.waitForIdleSync();
  }

  /** A key of another page than the letters. */
  private void key(JSONArray keys, String label) throws Exception {
    for (int i = 0; i < keys.length(); i++) {
      JSONArray r = keys.getJSONObject(i).getJSONArray("rect");
      if (!keys.getJSONObject(i).getString("label").equals(label)) continue;
      tap((float) (r.getDouble(0) + r.getDouble(2)) / 2, (float) (r.getDouble(1) + r.getDouble(3)) / 2);
      return;
    }
    throw new AssertionError("Unknown key " + label);
  }

  @Test
  public void anApostropheBringsTheLettersBack() throws Exception {
    JSONArray numbers =
        new JSONObject(new String(context.getAssets().open("geometry.json").readAllBytes(), StandardCharsets.UTF_8))
            .getJSONObject("states")
            .getJSONArray("numbers");
    EditText field = focus(R.id.test_message);
    type("don");
    key("123", false);
    key(numbers, "\u2019");
    type("t");
    expect(field, "don\u2019t");
  }

  /** The field keeps its text and its cursor, so nothing else would turn Shift off again. */
  @Test
  public void aSearchDoesNotTurnShiftOn() throws Exception {
    EditText field = focus(R.id.test_search);
    type("a");
    key("return", false);
    SystemClock.sleep(200);
    type("b");
    expect(field, "ab");
  }

  @Test
  public void theDeleteKeyOfTheEmojiPanelGoesOnWhileItIsHeld() throws Exception {
    EditText field = focus(R.id.test_message);
    type("abcdefghijklmn");
    expect(field, "abcdefghijklmn");
    key("emoji", false);
    imeNode(context.getString(R.string.search_emoji)); // Until then the letters have a delete key of their own.
    SystemClock.sleep(400);
    Rect delete = new Rect();
    imeNode(context.getString(R.string.delete)).getBoundsInScreen(delete);
    long down = SystemClock.uptimeMillis();
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event =
          MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, delete.exactCenterX(), delete.exactCenterY(), 0);
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      assertTrue(instrumentation.getUiAutomation().injectInputEvent(event, true));
      event.recycle();
      if (action == MotionEvent.ACTION_DOWN) SystemClock.sleep(1000);
    }
    instrumentation.waitForIdleSync();
    int left = field.length();
    assertTrue("Only " + (14 - left) + " letters went", left < 11);
    SystemClock.sleep(300);
    assertEquals("It stops with the finger", left, field.length());
  }

  private static int lines(EditText field) {
    return field.getText().getSpans(0, field.length(), android.text.style.SuggestionSpan.class).length;
  }

  @Test
  public void aChangedWordHasALineAndComesBackAtATouch() throws Exception {
    // What is taken back would be learned, and never changed again in the next run.
    prefs.edit().putBoolean("autocorrect", true).putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    for (int i = 0; i < 40 && !"the ".contentEquals(field.getText()); i++) {
      if (i > 0) SystemClock.sleep(500);
      instrumentation.runOnMainSync(() -> field.setText(""));
      type("teh");
      SystemClock.sleep(300);
      type(" ");
      SystemClock.sleep(200);
    }
    expect(field, "the ");
    instrumentation.runOnMainSync(() -> assertEquals("The changed word has a line", 1, lines(field)));
    type("cat ");
    expect(field, "the cat ");
    instrumentation.runOnMainSync(() -> assertEquals("Until the next word", 0, lines(field)));
    instrumentation.runOnMainSync(() -> field.setSelection(2));
    SystemClock.sleep(500);
    screenshot("changed-word-touched");
    tap(196, KeyboardProofView.boardBottom(false)
        - KeyboardProofView.boardUnits(new KeyboardSettings(context), false)
        - KeyboardProofView.STRIP / 2);
    expect(field, "teh cat ");
  }

  /** Only the next word tells which one was meant; Backspace takes that back. */
  @Test
  public void theNextWordCorrectsTheOneBefore() throws Exception {
    // What is taken back would be learned, and never changed again in the next run.
    prefs.edit().putBoolean("autocorrect", true).putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    // The words of the language load with the first field; until then nothing is corrected.
    long deadline = SystemClock.uptimeMillis() + 20000;
    String typed;
    do {
      instrumentation.runOnMainSync(() -> field.setText(""));
      SystemClock.sleep(500);
      for (char ch : "THEIR".toCharArray()) key(String.valueOf(ch), false);
      key("space", false);
      SystemClock.sleep(100);
      for (char ch : "IS".toCharArray()) key(String.valueOf(ch), false);
      SystemClock.sleep(300);
      key("space", false);
      SystemClock.sleep(200);
      AtomicReference<String> now = new AtomicReference<>();
      instrumentation.runOnMainSync(() -> now.set(field.getText().toString()));
      typed = now.get();
    } while (typed.equals("their is ") && SystemClock.uptimeMillis() < deadline);
    assertEquals("there is ", typed);
    key("delete", false);
    expect(field, "their is");
    key("space", false);
    expect(field, "their is ");
    key("A", false);
    expect(field, "their is a");
  }

  /** The cursor blinks where the letters go: in the search, and in the app's field again afterwards. */
  @Test
  public void theCursorMovesIntoTheEmojiSearch() throws Exception {
    EditText message = focusInVietnamese();
    AtomicBoolean visible = new AtomicBoolean();
    instrumentation.runOnMainSync(() -> visible.set(message.isCursorVisible()));
    assertTrue(visible.get());
    key("emoji", false);
    imeNode(context.getString(R.string.search_emoji)).performAction(AccessibilityNodeInfo.ACTION_CLICK);
    SystemClock.sleep(400);
    instrumentation.runOnMainSync(() -> visible.set(message.isCursorVisible()));
    assertFalse("The app's cursor is hidden while its field gets nothing", visible.get());
    type("vui");
    screenshot("emoji-search-cursor");
    imeNode(context.getString(R.string.cancel)).performAction(AccessibilityNodeInfo.ACTION_CLICK);
    SystemClock.sleep(400);
    instrumentation.runOnMainSync(() -> visible.set(message.isCursorVisible()));
    assertTrue("And comes back", visible.get());

    imeNode(context.getString(R.string.search_emoji)).performAction(AccessibilityNodeInfo.ACTION_CLICK);
    SystemClock.sleep(400);
    focus(R.id.test_search); // Straight from the search into another field, and back.
    focus(R.id.test_message);
    instrumentation.runOnMainSync(() -> visible.set(message.isCursorVisible()));
    assertTrue("Also when the search was left for another field", visible.get());
  }

  @Test
  public void emojiSearchKnowsVietnamese() throws Exception {
    EditText message = focusInVietnamese();
    openEmojiSearch();
    searchEmoji("cuwowif");
    imeNode("cười");
    AccessibilityNodeInfo laughing = imeNode("😂");
    screenshot("emoji-search-vietnamese");
    assertTrue(laughing.performAction(AccessibilityNodeInfo.ACTION_CLICK));
    expect(message, "😂");
  }

  @Test
  public void passwordsAndTheSwitchKeepSwipesOut() throws Exception {
    // None of these keys has accents, which a busy emulator would take a slow finger to ask for.
    EditText password = focus(R.id.test_password);
    swipe("dfgh");
    expect(password, "h");
    prefs.edit().putBoolean("swipe", false).commit();
    EditText field = focus(R.id.test_message);
    swipe("dfgh");
    expect(field, "h");
  }

  private void imeNodeGone(String text) {
    long deadline = SystemClock.uptimeMillis() + 4000;
    do {
      boolean found = false;
      for (AccessibilityWindowInfo window : instrumentation.getUiAutomation().getWindows())
        if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD
            && findNode(window.getRoot(), text) != null) found = true;
      if (!found) return;
      SystemClock.sleep(50);
    } while (SystemClock.uptimeMillis() < deadline);
    throw new AssertionError("IME node still shown: " + text);
  }

  private void swipeEmoji(float y, boolean left) {
    float width = context.getResources().getDisplayMetrics().widthPixels;
    long down = SystemClock.uptimeMillis();
    for (int i = 0; i <= 12; i++) {
      float progress = i / 12f;
      float x = width * (left ? .8f - .6f * progress : .2f + .6f * progress);
      int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 12 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
      MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
      event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
      assertTrue(instrumentation.getUiAutomation().injectInputEvent(event, true));
      event.recycle();
      SystemClock.sleep(15);
    }
    instrumentation.waitForIdleSync();
  }

  @Test
  public void heartCategoryStartsWithHearts() throws Exception {
    focus(R.id.test_message);
    key("emoji", false);
    assertTrue(imeNode(context.getString(R.string.emoji_symbols))
        .performAction(AccessibilityNodeInfo.ACTION_CLICK));
    assertNotNull(imeNode("💘"));
    assertNotNull(imeNode("❤️"));
  }

  /** The recognizer fails once, hears a sentence and then nothing: see the fixture's sessions. */
  @Test
  public void dictationStreamsIntoTheEditorBeforeFinalResultWithoutDuplicatingText() throws Exception {
    withSyntheticSpeech(() -> {
      EditText field = focus(R.id.test_message);
      tap(1072, 2436);
      expect(field, "próba");
      assertEquals("Partial recognition must already be composing in the real editor", 0,
          composingStart(field));
      sendSpeechEnd();
      expect(field, "próba beszéd");
      assertEquals("Final result must commit the existing composition", -1, composingStart(field));
      // The silence that follows ends dictation, so the next tap starts a new one. If it had not,
      // the tap would only stop the first. Slow emulators need their time for it.
      SystemClock.sleep(1800);
      expect(field, "próba beszéd");
      tap(1072, 2436);
      expect(field, "próba beszéd próba");
    });
  }

  /** The way home starts at the bottom edge, where the microphone is, and Android then takes the touch away. */
  @Test
  public void aSwipeFromTheMicrophoneDoesNotListen() throws Exception {
    withSyntheticSpeech(() -> {
      EditText field = focus(R.id.test_message);
      Rect rect = keyboardBounds();
      // Downwards, as with a finger that goes up Android really goes home, and the keyboard with it.
      float x = rect.left + 1072f * rect.width() / 1179f, y = designToScreenY(rect, 2396f), far = (rect.bottom - y) * 0.8f;
      for (int last : new int[] {MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP}) {
        long down = SystemClock.uptimeMillis();
        send(down, MotionEvent.ACTION_DOWN, new int[] {0}, x, y);
        SystemClock.sleep(200); // Long enough for a recognizer to say something.
        for (int i = 1; i <= 5; i++) send(down, MotionEvent.ACTION_MOVE, new int[] {0}, x, y + far * i / 5);
        send(down, last, new int[] {0}, x, y + far);
        SystemClock.sleep(700);
        expect(field, "");
      }
      tap(1072, 2436); // A tap still does.
      expect(field, "próba");
    });
  }

  @Test
  public void sendingOrMovingTheCursorEndsDictation() throws Exception {
    withSyntheticSpeech(() -> {
      EditText field = focus(R.id.test_message);
      tap(1072, 2436);
      expect(field, "próba");
      // An app takes the text when its own Send button is tapped and empties the field.
      instrumentation.runOnMainSync(() -> field.setText(""));
      SystemClock.sleep(400);
      sendSpeechEnd();
      SystemClock.sleep(400);
      expect(field, "");
    });
    withSyntheticSpeech(() -> {
      EditText field = focus(R.id.test_message);
      tap(1072, 2436);
      expect(field, "próba");
      instrumentation.runOnMainSync(() -> field.setSelection(2));
      SystemClock.sleep(400);
      sendSpeechEnd();
      SystemClock.sleep(400);
      expect(field, "próba");
    });
  }

  private interface Check {
    void run() throws Exception;
  }

  private void withSyntheticSpeech(Check check) throws Exception {
    String previousEngine = shell("settings get secure voice_recognition_service").trim();
    String testPackage = instrumentation.getContext().getPackageName();
    String engine = new ComponentName(testPackage, SyntheticRecognitionService.class.getName())
        .flattenToShortString();
    String key = Secret.GOOGLE.read(context);
    try {
      Secret.GOOGLE.forget(context);
      shell("settings put secure voice_recognition_service " + quote(engine));
      // After the fixture was stopped Android may go back to a recognizer of its own a moment later.
      long deadline = SystemClock.uptimeMillis() + 5000;
      for (int kept = 0; kept < 8 && SystemClock.uptimeMillis() < deadline; kept++, SystemClock.sleep(100))
        if (!engine.equals(shell("settings get secure voice_recognition_service").trim())) {
          shell("settings put secure voice_recognition_service " + quote(engine));
          kept = 0;
        }
      instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(),
          android.Manifest.permission.RECORD_AUDIO);
      instrumentation.getUiAutomation().grantRuntimePermission(testPackage,
          android.Manifest.permission.RECORD_AUDIO);
      // Without a key for the online model, dictation is the phone's own.
      prefs.edit().putBoolean(MicPermissionActivity.CONSENT_KEY, true).putBoolean("online_asked", true).commit();
      check.run();
    } finally {
      if (!key.isEmpty()) Secret.GOOGLE.save(context, key);
      // The fixture runs in a process of its own, which starts its sessions anew.
      shell("am force-stop " + testPackage);
      if (previousEngine.isEmpty() || previousEngine.equals("null"))
        shell("settings delete secure voice_recognition_service");
      else shell("settings put secure voice_recognition_service " + quote(previousEngine));
      // Revoking a runtime permission would kill this instrumentation process.
      // The disposable test target is uninstalled by the connected-test runner.
    }
  }

  private void sendSpeechEnd() {
    context.sendBroadcast(new Intent(SyntheticRecognitionService.FINISH)
        .setPackage(instrumentation.getContext().getPackageName()));
  }

  private int composingStart(EditText field) {
    AtomicInteger composing = new AtomicInteger(-1);
    instrumentation.runOnMainSync(() -> composing.set(
        android.view.inputmethod.BaseInputConnection.getComposingSpanStart(field.getText())));
    return composing.get();
  }

  @Test
  public void passwordStaysLiteralAndDoesNotOpenSpeechConsent() throws Exception {
    prefs.edit().putBoolean("autocorrect", true).putBoolean("suggestions", true).commit();
    EditText field = focus(R.id.test_password);
    for (char ch : "HOGZ".toCharArray()) key(String.valueOf(ch), false);
    key("space", false);
    expect(field, "hogz ");
    screenshot("password-before-mic");
    tap(1072, 2436);
    instrumentation.getUiAutomation().waitForIdle(200, 3000);
    assertFalse(new KeyboardSettings(context).enabled(MicPermissionActivity.CONSENT_KEY, false));
    for (AccessibilityWindowInfo window : instrumentation.getUiAutomation().getWindows())
      if (window.getType() == AccessibilityWindowInfo.TYPE_APPLICATION)
        assertNull("Password field opened external speech approval",
            findNode(window.getRoot(), context.getString(R.string.speech_consent_title)));
    screenshot("password-after-mic");
    expect(field, "hogz ");
    keyboardBounds();
  }

  private void write(EditText field, String text) {
    instrumentation.runOnMainSync(
        () -> {
          field.setText(text);
          field.setSelection(field.length());
        });
    SystemClock.sleep(300);
  }

  @Test
  public void marksThatStandThereAlreadyStay() throws Exception {
    EditText field = focusInVietnamese();
    write(field, "HàNội");
    type("b");
    expect(field, "HàNộib");
    write(field, "hòa");
    type("n");
    expect(field, "hoàn");
  }

  /** An address and a field without suggestions keep what was typed; Telex goes on there. */
  @Test
  public void addressesGetNoMarksOfTheirOwn() throws Exception {
    prefs.edit().putBoolean("vi_auto_marks", true).putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    int text = android.text.InputType.TYPE_CLASS_TEXT;
    int[] types = {text, text | android.text.InputType.TYPE_TEXT_VARIATION_URI, text | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, text};
    for (int i = 0; i < types.length; i++) {
      int type = types[i];
      // The last one is private, as in a browser that keeps no history. Marks are wanted there too.
      int options = i == 3 ? android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING : 0;
      instrumentation.runOnMainSync(
          () -> {
            EditText field = activity.findViewById(R.id.test_message);
            field.setImeOptions(options);
            field.setInputType(type);
          });
      EditText field = focusInVietnamese();
      boolean plain = i == 1 || i == 2;
      String expected = plain ? "toi di hoc " : "tôi đi học ";
      // The words load with the first field; until then nothing gets marks anywhere.
      for (int again = 0; again < (plain ? 1 : 40) && !expected.contentEquals(field.getText()); again++) {
        if (again > 0) SystemClock.sleep(500);
        write(field, "");
        for (String word : "toi di hoc".split(" ")) {
          type(word);
          SystemClock.sleep(400);
          type(" ");
        }
        SystemClock.sleep(200);
      }
      expect(field, expected);
      type("chaof");
      expect(field, expected + "chào");
    }
  }

  /** "the cat teh": only the last word was changed, so touching the first offers nothing. */
  @Test
  public void theSameWordElsewhereOffersNothing() throws Exception {
    prefs.edit().putBoolean("autocorrect", true).putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    for (int i = 0; i < 40 && !"the cat the ".contentEquals(field.getText()); i++) {
      if (i > 0) SystemClock.sleep(500);
      write(field, "");
      type("the cat teh");
      SystemClock.sleep(300);
      type(" ");
      SystemClock.sleep(200);
    }
    expect(field, "the cat the ");
    float strip = KeyboardProofView.boardBottom(false)
        - KeyboardProofView.boardUnits(new KeyboardSettings(context), false)
        - KeyboardProofView.STRIP / 2;
    instrumentation.runOnMainSync(() -> field.setSelection(2));
    SystemClock.sleep(500);
    tap(196, strip);
    SystemClock.sleep(300);
    expect(field, "the cat the ");
    instrumentation.runOnMainSync(() -> field.setSelection(10));
    SystemClock.sleep(500);
    tap(196, strip);
    expect(field, "the cat teh ");
  }

  /** Telex makes "heát" of "hearts", so the keys have to come back one by one as well. */
  @Test
  public void emojiSearchTakesALetterBack() throws Exception {
    EditText message = focusInVietnamese();
    openEmojiSearch();
    searchEmoji("hearts");
    imeNode("hearts");
    key("delete", false);
    imeNode("heart");
    assertTrue(searchShows("heart"));
    assertTrue(imeNode("❤️").performAction(AccessibilityNodeInfo.ACTION_CLICK));
    expect(message, "❤️");
  }

  /** The keyboard has all it needs, and only the recognizer may not listen. Asking for it anew once went on for ever. */
  @Test
  public void aRecognizerThatMayNotListenIsNotAskedAgainAndAgain() throws Exception {
    // The recognizers that came with the emulator would step in.
    String[] others = {"com.google.android.as", "com.google.android.tts"};
    var asked = new Instrumentation.ActivityMonitor(MicPermissionActivity.class.getName(), null, false);
    try {
      for (String other : others) shell("pm disable-user --user 0 " + quote(other));
      withSyntheticSpeech(() -> {
        shell("settings put global " + quote(SyntheticRecognitionService.REFUSES) + " 1");
        instrumentation.addMonitor(asked);
        EditText field = focus(R.id.test_message);
        tap(1072, 2436);
        SystemClock.sleep(3000);
        assertEquals("The question about the microphone came up", 0, asked.getHits());
        type("ok");
        expect(field, "ok");
        shell("settings put global " + quote(SyntheticRecognitionService.REFUSES) + " 0");
        tap(1072, 2436);
        expect(field, "ok próba");
      });
    } finally {
      instrumentation.removeMonitor(asked);
      shell("settings delete global " + quote(SyntheticRecognitionService.REFUSES));
      for (String other : others) shell("pm enable --user 0 " + quote(other));
    }
  }

  /** android:imeOptions="actionSearch" with a label of the app's, but no number for it. */
  @Test
  public void aLabelAloneKeepsTheActionOfTheField() throws Exception {
    EditText search = activity.findViewById(R.id.test_search);
    AtomicInteger asked = new AtomicInteger(-1);
    instrumentation.runOnMainSync(() -> {
      search.setImeActionLabel("Post", 0);
      search.setOnEditorActionListener((view, action, event) -> {
        asked.set(action);
        return true;
      });
    });
    focus(R.id.test_search);
    key("return", false);
    await("the action", () -> asked.get() >= 0);
    assertEquals(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH, asked.get());
  }

  /** A finger on its way over the letters, which Android then takes for something of its own. */
  private void beginSwipe(int last) throws Exception {
    Rect rect = keyboardBounds();
    float[] from = middle("S"), to = middle("K");
    float unit = rect.width() / 1179f, y = designToScreenY(rect, from[1]);
    long down = SystemClock.uptimeMillis();
    send(down, MotionEvent.ACTION_DOWN, new int[] {0}, rect.left + from[0] * unit, y);
    for (int i = 1; i <= 12; i++) {
      send(down, MotionEvent.ACTION_MOVE, new int[] {0}, rect.left + (from[0] + (to[0] - from[0]) * i / 12) * unit, y);
      SystemClock.sleep(15);
    }
    send(down, last, new int[] {0}, rect.left + to[0] * unit, y);
    instrumentation.waitForIdleSync();
  }

  @Test
  public void aSwipeThatIsTakenAwayWritesNothingAtAll() throws Exception {
    prefs.edit().putBoolean("autocorrect", true).putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focus(R.id.test_message);
    typeUntil(field, "teh ", "the "); // The words are there, so the open one below would be corrected.
    write(field, "");
    type("teh");
    SystemClock.sleep(400);
    assertEquals("The word is open", 0, composingStart(field));
    beginSwipe(MotionEvent.ACTION_CANCEL);
    SystemClock.sleep(400);
    expect(field, "teh");
    assertEquals("And stays so", 0, composingStart(field));
    type("m");
    expect(field, "tehm");
    write(field, "");
    type("teh");
    SystemClock.sleep(400);
    swipe("cat");
    expect(field, "the cat");
  }

  /** As fast as the emulator takes them: all of it has to be over in less time than a double space may take. */
  private void tapQuickly(String... labels) throws Exception {
    Rect rect = keyboardBounds();
    float unit = rect.width() / 1179f;
    List<float[]> places = new ArrayList<>();
    for (String label : labels) {
      float[] middle = middle(label);
      places.add(new float[] {rect.left + middle[0] * unit, designToScreenY(rect, middle[1])});
    }
    for (float[] place : places) {
      long down = SystemClock.uptimeMillis();
      send(down, MotionEvent.ACTION_DOWN, new int[] {0}, place);
      send(down, MotionEvent.ACTION_UP, new int[] {0}, place);
    }
    instrumentation.waitForIdleSync();
  }

  @Test
  public void onlyTwoSpacesInARowMakeAPeriod() throws Exception {
    prefs.edit().putBoolean("double_space", true).commit();
    EditText field = focus(R.id.test_message);
    write(field, "hi");
    boolean quick = false;
    for (int i = 0; i < 5 && !quick; i++) {
      write(field, "hi");
      tapQuickly("space", "space");
      SystemClock.sleep(200);
      quick = "hi. ".contentEquals(field.getText());
    }
    assumeTrue("This emulator is too slow for a double space", quick);
    write(field, "hi");
    tapQuickly("space", "A", "delete", "space");
    expect(field, "hi  ");
    write(field, "hi");
    tapQuickly("space", "delete", "space");
    expect(field, "hi ");
    write(field, "hi");
    tapQuickly("space", "return", "space");
    SystemClock.sleep(200);
    assertFalse(field.getText().toString(), field.getText().toString().contains("."));
    write(field, "hi");
    tapQuickly("space", "space");
    expect(field, "hi. ");
  }

  /** A category takes the place of the search. The next one begins with an empty field. */
  @Test
  public void aCategoryEndsTheEmojiSearch() throws Exception {
    EditText message = focus(R.id.test_message);
    openEmojiSearch();
    searchEmoji("heart");
    key("return", false);
    imeNode(context.getString(R.string.emoji_food));
    assertNotNull("The panel shows what was found", imeNode("❤️"));
    imeNode("heart");
    shell("screencap -p /sdcard/Download/ime-compat/emoji-search-in-the-panel.png");
    assertTrue(imeNode(context.getString(R.string.emoji_food)).performAction(AccessibilityNodeInfo.ACTION_CLICK));
    imeNodeGone("heart");
    assertTrue(imeNode(context.getString(R.string.search_emoji)).performAction(AccessibilityNodeInfo.ACTION_CLICK));
    imeNode(context.getString(R.string.keyboard_description));
    waitForSteadyKeyboard();
    imeNodeGone("heart");
    searchEmoji("dog");
    assertTrue(imeNode("🐶").performAction(AccessibilityNodeInfo.ACTION_CLICK));
    expect(message, "🐶");
  }

  /** The globe goes to another language, and what listens would go on in the last one. */
  @Test
  public void theGlobeEndsDictation() throws Exception {
    withSyntheticSpeech(() -> {
      prefs.edit().putString("languages", "en,vi").commit();
      EditText field = focus(R.id.test_message);
      tap(1072, 2436);
      expect(field, "próba");
      assertEquals(0, composingStart(field));
      tapGlobe();
      await("the text is written", () -> composingStart(field) == -1);
      sendSpeechEnd();
      SystemClock.sleep(400);
      expect(field, "próba");
    });
  }
}
