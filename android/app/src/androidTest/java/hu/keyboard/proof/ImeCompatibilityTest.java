// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.Rect;
import android.text.InputType;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import android.view.inputmethod.*;
import android.widget.EditText;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import hu.keyboard.proof.clipboard.ClipboardFile;
import hu.keyboard.proof.clipboard.ClipboardHistory;
import hu.keyboard.proof.emoji.EmojiCatalog;
import hu.keyboard.proof.emoji.EmojiQuery;
import hu.keyboard.proof.keyboard.KeyboardProofView;

@RunWith(AndroidJUnit4.class)
public class ImeCompatibilityTest extends ImeFixture {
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
      inject(event);
      SystemClock.sleep(i == 0 ? 800 : 20);
    }
    instrumentation.waitForIdleSync();
  }

  private void expectCursor(EditText field, int expected) {
    await("cursor at " + expected, () -> onUi(field::getSelectionStart) == expected);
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

  @Test
  public void globeRestoresTheEnglishLayoutAfterVietnamese() {
    EditText field = focus(R.id.test_message);
    var options = new KeyboardSettings(context);
    options.setLanguages(List.of("en", "vi"));
    options.setLanguage("en");
    prefs.edit().putString("layout_en", "AZERTY").commit();
    instrumentation.waitForIdleSync();
    for (String language : List.of("vi", "en")) {
      tapGlobe();
      await("language " + language, () -> options.language().equals(language));
      assertEquals("en".equals(language) ? "AZERTY" : "QWERTY", options.layout());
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

  private void restoreClipboard(ClipboardManager clipboard, ClipData previous) {
    prefs.edit().putBoolean("clipboard_suggest", false).commit();
    copy(clipboard, previous);
  }

  /**
   * Copies, or clears the clipboard for null. Asks again while Android 13 refuses: now and then its clipboard looks up a
   * setting of its own in the name of the app that copies.
   */
  private void copy(ClipboardManager clipboard, ClipData clip) {
    await("the clipboard", () -> onUi(() -> {
      try {
        if (clip != null) clipboard.setPrimaryClip(clip);
        else clipboard.clearPrimaryClip();
        return true;
      } catch (SecurityException refused) {
        if (!String.valueOf(refused.getMessage()).startsWith("Package android does not belong")) throw refused;
        return false;
      }
    }));
  }

  /** Browsers ask for this in private windows. */
  @Test
  public void aFieldThatAsksNotToLearnKeepsItsSuggestionsAndForgets() throws Exception {
    EditText message = focus(R.id.test_message);
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    ClipData previous = onUi(clipboard::getPrimaryClip);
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
      copy(clipboard, "SYNTHETIC_PRIVATE");
      tapStrip(1); // Where the clipboard list opens in other fields.
      SystemClock.sleep(300);
      assertEquals(offeredHeight, keyboardBounds().height());
      typeUntil(message, "teh ", "the ");
      type("zorblax zorblax zorblax ");
      expect(message, "the zorblax zorblax zorblax ");
      key("emoji", false);
      assertTrue(imeNode("😀").performAction(AccessibilityNodeInfo.ACTION_CLICK));
      expect(message, "the zorblax zorblax zorblax 😀");
      click(imeNode(context.getString(R.string.emoji_food)));
      SystemClock.sleep(300);
      assertFalse("Nor what was looked at", prefs.contains("emoji_category"));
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
      restoreClipboard(clipboard, previous);
    }
  }

  /** Authenticators and password managers mark what they copy as sensitive. Other apps do not. */
  @Test
  public void aCopiedPasswordIsInTheListButNotReadableInItsFile() throws Exception {
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    EditText field = focus(R.id.test_message);
    ClipData previous = onUi(clipboard::getPrimaryClip);
    String password = "SYNTHETIC_PASSWORD", unmarked = "SYNTHETIC_UNMARKED";
    prefs.edit().putBoolean("clipboard_suggest", true).commit();
    try {
      focus(R.id.test_message);
      copy(clipboard, unmarked);
      ClipData copied = ClipData.newPlainText("synthetic test", password);
      PersistableBundle extras = new PersistableBundle();
      extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
      copied.getDescription().setExtras(extras);
      copy(clipboard, copied);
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
      restoreClipboard(clipboard, previous);
    }
  }

  /** Locks the phone with a PIN for the first part, over which this screen still shows, and unlocks it for the second. */
  private void whileLocked(Check locked, Check unlocked) throws Exception {
    var keyguard = context.getSystemService(android.app.KeyguardManager.class);
    instrumentation.runOnMainSync(() -> activity.setShowWhenLocked(true));
    try {
      shell("locksettings set-pin 1357");
      shell("input keyevent KEYCODE_SLEEP");
      await("the lock", keyguard::isDeviceLocked);
      shell("input keyevent KEYCODE_WAKEUP");
      locked.run();
      assertTrue(keyguard.isDeviceLocked());
      // The owner enters the PIN, and everything is there again.
      for (int i = 0; i < 4 && keyguard.isDeviceLocked(); i++) {
        shell("wm dismiss-keyguard");
        SystemClock.sleep(1200);
        shell("input text 1357");
        shell("input keyevent KEYCODE_ENTER");
        SystemClock.sleep(1200);
      }
      assertFalse("The PIN did not unlock the phone", keyguard.isDeviceLocked());
      unlocked.run();
    } finally {
      shell("locksettings clear --old 1357");
      shell("wm dismiss-keyguard");
    }
  }

  /** Calls, alarms and other apps show text fields over the lock screen, where the phone may be in other hands. */
  @Test
  public void aLockedPhoneOffersNothingThatWasCopiedOrLearned() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("clipboard_suggest", true).commit();
    focus(R.id.test_password);
    int bare = keyboardBounds().height();
    EditText message = focus(R.id.test_message);
    assertTrue("Positive control: an unlocked phone shows the strip", keyboardBounds().height() > bare);
    whileLocked(
        () -> {
          focus(R.id.test_message);
          assertEquals("A locked phone hides suggestions and the clipboard", bare, keyboardBounds().height());
          type("a");
          expect(message, "a");
        },
        () -> {
          focus(R.id.test_message);
          await("the strip", () -> keyboardBounds().height() > bare);
        });
  }

  /** Telex goes on there, but which marks a word gets by itself is up to what the keyboard knows of its owner. */
  @Test
  public void aLockedPhoneAddsNoMarksByItself() throws Exception {
    prefs.edit().putBoolean("vi_auto_marks", true).putBoolean("suggestions", true).putBoolean("learn_typing", false).commit();
    EditText field = focusInVietnamese();
    typeUntil(field, "hom ", "hôm ");
    whileLocked(
        () -> {
          focus(R.id.test_message);
          write(field, "");
          type("hom");
          SystemClock.sleep(500);
          type(" ");
          SystemClock.sleep(500);
          type("chaof ");
          expect(field, "hom chào ");
        },
        () -> {
          focus(R.id.test_message);
          typeUntil(field, "hom ", "hôm ");
        });
  }

  private void copy(ClipboardManager clipboard, String text) {
    copy(clipboard, ClipData.newPlainText("synthetic test", text));
    SystemClock.sleep(300);
  }

  /** What the clipboard list has in its file, once all is written. */
  private List<String> kept() {
    return ClipboardFile.read(context).join().items().stream()
        .map(ClipboardHistory.Item::text).collect(java.util.stream.Collectors.toList());
  }

  /** Takes the keyboard off the screen. The field is still the one that is typed into. */
  private void hideKeyboard(EditText field) {
    instrumentation.runOnMainSync(() -> activity.getSystemService(InputMethodManager.class)
        .hideSoftInputFromWindow(field.getWindowToken(), 0));
    imeNodeGone(context.getString(R.string.keyboard_description));
    SystemClock.sleep(200);
  }

  /** What is copied is read while the keyboard is hidden, too. That it is hidden makes a password no ordinary text. */
  @Test
  public void aHiddenKeyboardKeepsNoCopyFromAPrivateField() throws Exception {
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    ClipData previous = onUi(clipboard::getPrimaryClip);
    prefs.edit().putBoolean("clipboard_suggest", true).commit();
    try {
      EditText message = focus(R.id.test_message);
      hideKeyboard(message);
      copy(clipboard, "SYNTHETIC_ORDINARY");
      assertTrue("Positive control: " + kept(), kept().contains("SYNTHETIC_ORDINARY"));
      hideKeyboard(focus(R.id.test_password));
      copy(clipboard, "SYNTHETIC_PASSWORD");
      assertFalse("From a password", kept().contains("SYNTHETIC_PASSWORD"));
      focus(R.id.test_search);
      SystemClock.sleep(300);
      assertFalse("Not from the next field either", kept().contains("SYNTHETIC_PASSWORD"));
      instrumentation.runOnMainSync(() -> message.setImeOptions(message.getImeOptions()
          | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
      hideKeyboard(focus(R.id.test_message));
      copy(clipboard, "SYNTHETIC_PRIVATE");
      focus(R.id.test_search);
      SystemClock.sleep(300);
      assertFalse("From a private window", kept().contains("SYNTHETIC_PRIVATE"));
      // The password says nothing about another app, even if that has no field at all.
      hideKeyboard(focus(R.id.test_password));
      shell("input keyevent KEYCODE_HOME");
      await("another app", () -> !onUi(activity::hasWindowFocus));
      SystemClock.sleep(1500);
      copy(clipboard, "SYNTHETIC_ELSEWHERE");
      assertTrue("Copied in another app", kept().contains("SYNTHETIC_ELSEWHERE"));
    } finally {
      restoreClipboard(clipboard, previous);
    }
  }

  /** The menu in which a private window offers to copy a link is a window of its own, and does not say that it is private. */
  @Test
  public void aMenuOfAPrivateWindowIsPrivateToo() throws Exception {
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    ClipData previous = onUi(clipboard::getPrimaryClip);
    prefs.edit().putBoolean("clipboard_suggest", true).commit();
    try {
      EditText message = activity.findViewById(R.id.test_message);
      instrumentation.runOnMainSync(() -> message.setImeOptions(message.getImeOptions()
          | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
      hideKeyboard(focus(R.id.test_message));
      // Not an AlertDialog, which keeps the keyboard out of it as long as it has no field.
      android.app.Dialog menu = onUi(() -> {
        android.app.Dialog plain = new android.app.Dialog(activity);
        android.widget.Button copy = new android.widget.Button(activity);
        copy.setText("Copy");
        plain.setContentView(copy);
        plain.show();
        return plain;
      });
      await("the menu", () -> onUi(() -> menu.getWindow().getDecorView().hasWindowFocus()));
      SystemClock.sleep(700);
      copy(clipboard, "SYNTHETIC_LINK");
      instrumentation.runOnMainSync(menu::dismiss);
      assertFalse(kept().contains("SYNTHETIC_LINK"));
      // An ordinary field of the same app ends it, and so does another app.
      hideKeyboard(focus(R.id.test_search));
      copy(clipboard, "SYNTHETIC_ORDINARY");
      assertTrue("After another field: " + kept(), kept().contains("SYNTHETIC_ORDINARY"));
      hideKeyboard(focus(R.id.test_message));
      shell("input keyevent KEYCODE_HOME");
      await("another app", () -> !onUi(activity::hasWindowFocus));
      SystemClock.sleep(1500);
      copy(clipboard, "SYNTHETIC_ELSEWHERE");
      assertTrue("In another app: " + kept(), kept().contains("SYNTHETIC_ELSEWHERE"));
      assertFalse("Nor later on", kept().contains("SYNTHETIC_LINK"));
    } finally {
      restoreClipboard(clipboard, previous);
    }
  }

  /** Whoever copies something over the lock screen may not be the owner. It does not turn up later on. */
  @Test
  public void whatIsCopiedOnALockedPhoneIsNotKept() throws Exception {
    ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
    ClipData previous = onUi(clipboard::getPrimaryClip);
    prefs.edit().putBoolean("clipboard_suggest", true).commit();
    try {
      hideKeyboard(focus(R.id.test_message));
      copy(clipboard, "SYNTHETIC_BEFORE");
      whileLocked(
          () -> copy(clipboard, "SYNTHETIC_LOCKED"),
          () -> {
            focus(R.id.test_message);
            SystemClock.sleep(300);
            assertFalse("Copied over the lock screen", kept().contains("SYNTHETIC_LOCKED"));
            assertTrue("The list itself is as it was", kept().contains("SYNTHETIC_BEFORE"));
            copy(clipboard, "SYNTHETIC_AFTER");
            assertTrue("The owner copies again", kept().contains("SYNTHETIC_AFTER"));
          });
    } finally {
      restoreClipboard(clipboard, previous);
    }
  }

  /** Nothing is learned from addresses and where an app wants no suggestions, and an emoji is no exception. */
  @Test
  public void anEmojiFromAnAddressIsNoRecentOne() throws Exception {
    int text = InputType.TYPE_CLASS_TEXT;
    int[] types = {text | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, text | InputType.TYPE_TEXT_VARIATION_URI,
        text | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, text};
    for (int type : types) {
      focus(R.id.test_search);
      EditText field = onUi(() -> {
        EditText message = activity.findViewById(R.id.test_message);
        message.setText("");
        message.setInputType(type);
        return message;
      });
      focus(R.id.test_message);
      key("emoji", false);
      click(imeNode("😀"));
      expect(field, "😀");
      SystemClock.sleep(300);
      assertEquals(Integer.toHexString(type), type == text ? "😀" : "", prefs.getString("emoji_recent", ""));
    }
  }

  /** Two thumbs in haste: Backspace is down before the other one has left the emoji key, and with it go the keys. */
  @Test
  public void backspaceDoesNotGoOnBehindTheEmoji() throws Exception {
    EditText field = focus(R.id.test_message);
    String text = "one two three four five six seven";
    write(field, text);
    overlap(middle("emoji"), middle("delete"));
    imeNode(context.getString(R.string.search_emoji));
    SystemClock.sleep(1500);
    expect(field, text);
  }

  private void microphone() {
    tap(1072, 2436);
  }

  @Test
  public void decliningDictationLeavesPermissionAndTypingAlone() throws Exception {
    EditText field = focus(R.id.test_message);
    String permission = android.Manifest.permission.RECORD_AUDIO;
    int before = context.checkSelfPermission(permission);
    microphone();
    appNode(R.string.speech_consent_title);
    var disclosure = appNode(R.string.speech_consent_message);
    assertTrue(disclosure.getText().toString().contains("sends your voice and the dictated text to Google"));
    click(appNode(R.string.speech_consent_decline));
    instrumentation.waitForIdleSync();
    assertFalse(prefs.getBoolean(MicPermissionActivity.CONSENT_KEY, false));
    assertEquals(before, context.checkSelfPermission(permission));
    focus(R.id.test_message);
    type("a");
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
    type("h");
    expect(field, "h");
    assertEquals(base, keyboardBounds().height());
    type(" ");
    expect(field, "h ");
    SystemClock.sleep(2300);
    assertEquals(base, keyboardBounds().height());
    write(field, "");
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
    type("hello");
    expect(field, "hello");
    assertEquals("Typing must not hide the clipboard strip", strip, keyboardBounds().height());
    tap(589, KeyboardProofView.boardBottom(false)
        - KeyboardProofView.boardUnits(new KeyboardSettings(context), false)
        - KeyboardProofView.STRIP / 2);
    imeNode(context.getString(R.string.clipboard_title));
    expect(field, "hello");
  }

  @Test
  public void typingReplacesOnlyTheSelectedRange() throws Exception {
    EditText field = focus(R.id.test_message);
    type("hello ");
    expect(field, "hello ");
    key("delete", false);
    expect(field, "hello");
    instrumentation.runOnMainSync(() -> field.setSelection(1, 4));
    type("a");
    expect(field, "hao");
  }

  @Test
  public void changingFieldSwitchesBetweenNumpadSearchAndEmoji() throws Exception {
    EditText numeric = focus(R.id.test_number);
    key("1", true); key("2", true); key("3", true); key(".", true); key("0", true); key("delete", true);
    expect(numeric, "123.");
    EditText search = focus(R.id.test_search);
    AtomicInteger action = new AtomicInteger();
    instrumentation.runOnMainSync(() -> search.setOnEditorActionListener((view, id, event) -> {
      action.set(id);
      return true;
    }));
    key("return", false);
    await("search action", () -> action.get() == EditorInfo.IME_ACTION_SEARCH);
    EditText message = focus(R.id.test_message);
    key("emoji", false);
    click(imeNode("😀"));
    expect(message, "😀");
  }

  private void openEmojiSearch() throws Exception {
    key("emoji", false);
    click(imeNode(context.getString(R.string.search_emoji)));
    waitForSteadyKeyboard();
  }

  /**
   * Waits until the emoji search shows what it finds for these keys. Until then the row still has the emoji of fewer
   * letters, and a tap on one may get the next one that comes into its place.
   */
  private boolean searchShows(String keys) {
    var settings = new KeyboardSettings(context);
    EmojiQuery query = new EmojiQuery();
    for (char key : keys.toCharArray()) query.type(String.valueOf(key), settings.language().equals("vi"));
    EmojiCatalog.Found found = EmojiCatalog.get(context).find(context, settings, query.text(), query.typed());
    StringBuilder wanted = new StringBuilder("[" + found.text() + "][" + context.getString(R.string.cancel) + "]");
    for (EmojiCatalog.Entry entry : found.emoji().subList(0, Math.min(5, found.emoji().size())))
      wanted.append('[').append(entry.emoji).append(']');
    long deadline = SystemClock.uptimeMillis() + 10000;
    String shown;
    do {
      shown = imeLabels();
      if (shown.contains(wanted)) return true;
      SystemClock.sleep(40);
    } while (SystemClock.uptimeMillis() < deadline);
    System.out.println("Expected " + wanted + " in " + shown);
    return false;
  }

  /** Searches for an emoji. A busy emulator may miss a letter, so there is a second try. */
  private void searchEmoji(String keys) throws Exception {
    type(keys);
    if (searchShows(keys)) return;
    instrumentation.waitForIdleSync();
    for (int i = 0; i < keys.length(); i++) key("delete", false);
    type(keys);
    assertTrue("Nothing found for " + keys, searchShows(keys));
  }

  @Test
  public void choosingAHeartReplacesTheSearchWithOneEmoji() throws Exception {
    EditText field = focus(R.id.test_message);
    openEmojiSearch();
    searchEmoji("heart");
    assertTrue(imeNode("❤️").performAction(AccessibilityNodeInfo.ACTION_CLICK));
    expect(field, "❤️");
  }

  @Test
  public void lateDeliveredGlobeTapSwitchesLanguageNotTheKeyboardPicker() throws Exception {
    var settings = new KeyboardSettings(context);
    String previousLanguage = settings.language(), previousCycle = prefs.getString("languages", "");
    settings.setLanguages(List.of("en", "vi"));
    settings.setLanguage("en");
    try {
      EditText field = focus(R.id.test_message);
      press(127.5f, 2436, 30, 700);
      await("Vietnamese", () -> "vi".equals(settings.language()));
      assertTrue("The keyboard picker took focus", onUi(field::hasWindowFocus));
      expect(field, "");
    } finally {
      prefs.edit().putString("languages", previousCycle).putString("language", previousLanguage).commit();
    }
  }

  @Test
  public void emojiStripScrollsBothWaysWithoutInserting() throws Exception {
    EditText field = focus(R.id.test_message);
    key("emoji", false);
    click(imeNode(context.getString(R.string.emoji_people)));
    Rect first = placeOf("😀");
    // One strip for every category: a swipe glides past the first faces without paging.
    swipeEmoji(first.centerY(), true);
    imeNodeGone("😀");
    for (int attempt = 0; attempt < 2; attempt++) swipeEmoji(first.centerY(), false);
    assertNotNull(imeNode("😀"));
    expect(field, "");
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
    for (int i = 0; i < keys.length(); ++i) {
      float[] point = middle(String.valueOf(Character.toUpperCase(keys.charAt(i))));
      x[i] = rect.left + point[0] * rect.width() / 1179f;
      y[i] = designToScreenY(rect, point[1] + (i == 0 ? low : 0));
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
      inject(event);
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
    inject(event);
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
    type("a");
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
    long deadline = SystemClock.uptimeMillis() + 3000;
    AssertionError last = null;
    do {
      android.graphics.Bitmap screen = null;
      try {
        Rect rect = keyboardBounds();
        float unit = rect.width() / 1179f;
        float[] key = middle("return");
        float half = designToScreenY(rect, key[1] + 50) - designToScreenY(rect, key[1]); // Inside the key at any height.
        int x = Math.round(rect.left + key[0] * unit), y = Math.round(designToScreenY(rect, key[1]));
        screen = instrumentation.getUiAutomation().takeScreenshot();
        if (screen == null) throw new AssertionError("Null screenshot");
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
        return;
      } catch (AssertionError failure) {
        last = failure;
        SystemClock.sleep(100);
      } finally {
        if (screen != null) screen.recycle();
      }
    } while (SystemClock.uptimeMillis() < deadline);
    throw last;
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
    tapStrip(2);
    expect(field, "anh ❤️ ");
    type("tim ");
    SystemClock.sleep(400);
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
    type("a");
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
      shell("ime set " + argument(other));
      SystemClock.sleep(300);
      shell("ime set " + argument(component));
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
    type(" ");
    expect(field, "chào không được vcl ");
  }

  /** The globe comes to Chinese with Shift on, as at the start of any text, and pinyin has no capitals. */
  @Test
  public void chineseTakesTapsAndSwipesRightAfterTheGlobe() throws Exception {
    EditText field = focus(R.id.test_message);
    prefs.edit().putString("languages", "en,zh").putString("language", "en").commit();
    waitForSteadyKeyboard();
    tapGlobe();
    await("Chinese", () -> "zh".equals(prefs.getString("language", "")));
    waitForSteadyKeyboard();
    type("ni");
    expect(field, "ni");
    swipe("hao");
    for (int i = 0; i < 100 && field.length() < 6; i++) SystemClock.sleep(100); // The words may still be loading.
    expect(field, "ni hao");
    type(" ");
    expect(field, "你好");
  }

  /** Search boxes of web pages and some chats want no suggestions, but without its strip there is no Chinese. */
  @Test
  public void chineseGoesOnWhereAnAppWantsNoSuggestions() throws Exception {
    prefs.edit().putString("languages", "en,zh").putString("language", "zh").commit();
    EditText field = focusWithoutSuggestions();
    swipe("nihao");
    for (int i = 0; i < 100 && field.length() < 6; i++) SystemClock.sleep(100); // The words may still be loading.
    expect(field, "ni hao");
    type(" ");
    expect(field, "你好");
  }

  private EditText focusWithoutSuggestions() {
    instrumentation.runOnMainSync(
        () ->
            ((EditText) activity.findViewById(R.id.test_message))
                .setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
    EditText field = focus(R.id.test_message);
    waitForSteadyKeyboard();
    return field;
  }

  /** The tests have suggestions and corrections off, which is no reason for plain key areas. */
  @Test
  public void keysGrowInEveryLanguageAlsoWithoutSuggestions() throws Exception {
    for (String[] word : new String[][] {{"en", "questio"}, {"es", "cuestio"}, {"zh", "zho"}}) {
      prefs.edit().putString("languages", "en,es,zh").putString("language", word[0]).commit();
      EditText field = focusWithoutSuggestions();
      String wanted = word[1] + "n";
      // Until the word lists are there, only the place of a tap counts.
      for (int i = 0; i < 40 && !wanted.equals(letters(field)); i++) {
        if (i > 0) SystemClock.sleep(500);
        write(field, "");
        type(word[1]);
        tap(N, EDGE);
        SystemClock.sleep(200);
      }
      assertEquals(word[0], wanted, letters(field));
      write(field, "");
    }
  }

  private String letters(EditText field) {
    return onUi(() -> field.getText().toString()).replace(" ", "");
  }

  private EditText focusInVni() {
    EditText field = focusInVietnamese();
    assertTrue(prefs.edit().putString(KeyboardSettings.VI_INPUT, "vni").commit());
    waitForSteadyKeyboard();
    return field;
  }

  @Test
  public void vniAddsItsNumberRowOnlyWhileTypingVietnamese() throws Exception {
    EditText field = focusInVni();
    int withNumbers = keyboardBounds().height();
    type("tie6ng1");
    expect(field, "tiếng");
    type(" ");
    tapGlobe();
    await("English", () -> "en".equals(prefs.getString("language", "")));
    waitForSteadyKeyboard();
    int withoutNumbers = keyboardBounds().height();
    assertTrue("English hides the number row", withoutNumbers < withNumbers);
    tapGlobe();
    await("Vietnamese", () -> "vi".equals(prefs.getString("language", "")));
    waitForSteadyKeyboard();
    assertTrue("Vietnamese restores the number row", keyboardBounds().height() > withoutNumbers);
    type("chao2");
    expect(field, "tiếng chào");
  }

  @Test
  public void vniDigitsWorkInEmojiSearch() throws Exception {
    EditText field = focusInVni();
    openEmojiSearch();
    type("cuo7i2");
    imeNode("cười");
    click(imeNode("😂"));
    expect(field, "😂");
  }

  @Test
  public void vniDigitsCanRetoneASwipedWord() throws Exception {
    EditText field = focusInVni();
    swipe("chao");
    await("the swiped word", () -> onUi(field::length) > 0);
    type("2");
    expect(field, "chào");
    type("5");
    expect(field, "chạo");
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
    for (int turn = 0; turn < 3; ++turn) {
      EditText field = focusInVietnamese();
      write(field, "");
      type("zorblax");
      shell("ime set " + argument(other));
      SystemClock.sleep(700);
      shell("ime set " + argument(component));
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
    for (char key : keys.toCharArray()) {
      if (key >= '0' && key <= '9') numberRowKey(key);
      else key(key == ' ' ? "space" : String.valueOf(Character.toUpperCase(key)), false);
    }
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
    press(designX, designY, 800, 0);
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
    Rect delete = placeOf(context.getString(R.string.delete));
    long down = SystemClock.uptimeMillis();
    for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event =
          MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, delete.exactCenterX(), delete.exactCenterY(), 0);
      inject(event);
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
      type(" ");
      SystemClock.sleep(100);
      for (char ch : "IS".toCharArray()) key(String.valueOf(ch), false);
      SystemClock.sleep(300);
      type(" ");
      SystemClock.sleep(200);
      AtomicReference<String> now = new AtomicReference<>();
      instrumentation.runOnMainSync(() -> now.set(field.getText().toString()));
      typed = now.get();
    } while (typed.equals("their is ") && SystemClock.uptimeMillis() < deadline);
    assertEquals("there is ", typed);
    key("delete", false);
    expect(field, "their is");
    type(" ");
    expect(field, "their is ");
    type("a");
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
    await("dismissal of " + text, () -> visible(AccessibilityWindowInfo.TYPE_INPUT_METHOD, text) == null);
  }

  private void swipeEmoji(int y, boolean left) {
    int width = context.getResources().getDisplayMetrics().widthPixels;
    float start = width * (left ? .8f : .2f), delta = width - 2 * start;
    long down = SystemClock.uptimeMillis();
    for (int frame = 0; frame <= 12; ++frame) {
      int action = frame == 0 ? MotionEvent.ACTION_DOWN : frame == 12 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
      inject(MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, start + delta * frame / 12, y, 0));
      SystemClock.sleep(15);
    }
    instrumentation.waitForIdleSync();
  }

  @Test
  public void symbolsOpenAtTheHeartGroup() throws Exception {
    focus(R.id.test_message);
    key("emoji", false);
    click(imeNode(context.getString(R.string.emoji_symbols)));
    imeNode("💘");
    imeNode("❤️");
    assertEquals("It opens there again", 7, prefs.getInt("emoji_category", -1));
  }

  /** The recognizer fails once, hears a sentence and then nothing: see the fixture's sessions. */
  @Test
  public void finalTranscriptReplacesTheComposingPartial() throws Exception {
    withSyntheticSpeech(() -> {
      EditText field = focus(R.id.test_message);
      microphone();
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
      microphone();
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
      microphone();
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
      microphone();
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
    String original = secure("voice_recognition_service");
    String testPackage = instrumentation.getContext().getPackageName();
    String engine = new ComponentName(testPackage, SyntheticRecognitionService.class.getName()).flattenToShortString();
    String useFixture = "settings put secure voice_recognition_service " + argument(engine);
    String key = Secret.GOOGLE.read(context);
    try {
      Secret.GOOGLE.forget(context);
      shell(useFixture);
      // After the fixture was stopped Android may go back to a recognizer of its own a moment later.
      long deadline = SystemClock.uptimeMillis() + 5000;
      for (int kept = 0; kept < 8 && SystemClock.uptimeMillis() < deadline; kept++, SystemClock.sleep(100))
        if (!engine.equals(shell("settings get secure voice_recognition_service").trim())) {
          shell(useFixture);
          kept = 0;
        }
      assertEquals(engine, secure("voice_recognition_service"));
      for (String client : List.of(context.getPackageName(), testPackage)) {
        instrumentation.getUiAutomation().grantRuntimePermission(client, android.Manifest.permission.RECORD_AUDIO);
      }
      // Without a key for the online model, dictation is the phone's own.
      prefs.edit().putBoolean(MicPermissionActivity.CONSENT_KEY, true).putBoolean("online_asked", true).commit();
      check.run();
    } finally {
      if (!key.isEmpty()) Secret.GOOGLE.save(context, key);
      // The fixture runs in a process of its own, which starts its sessions anew.
      shell("am force-stop " + testPackage);
      shell(original.isEmpty() || original.equals("null") ? "settings delete secure voice_recognition_service"
          : "settings put secure voice_recognition_service " + argument(original));
    }
  }

  private void sendSpeechEnd() {
    context.sendBroadcast(new Intent(SyntheticRecognitionService.FINISH)
        .setPackage(instrumentation.getContext().getPackageName()));
  }

  private int composingStart(EditText field) {
    return onUi(() -> BaseInputConnection.getComposingSpanStart(field.getText()));
  }

  @Test
  public void passwordRejectsCorrectionsAndTheMicrophone() throws Exception {
    prefs.edit().putBoolean("suggestions", true).putBoolean("autocorrect", true).commit();
    EditText password = focus(R.id.test_password);
    type("hogz ");
    expect(password, "hogz ");
    microphone();
    instrumentation.getUiAutomation().waitForIdle(200, 3000);
    assertFalse(prefs.getBoolean(MicPermissionActivity.CONSENT_KEY, false));
    assertNull(visible(AccessibilityWindowInfo.TYPE_APPLICATION, context.getString(R.string.speech_consent_title)));
    expect(password, "hogz ");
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
      for (String other : others) shell("pm disable-user --user 0 " + argument(other));
      withSyntheticSpeech(() -> {
        shell("settings put global " + argument(SyntheticRecognitionService.REFUSES) + " 1");
        instrumentation.addMonitor(asked);
        EditText field = focus(R.id.test_message);
        microphone();
        SystemClock.sleep(3000);
        assertEquals("The question about the microphone came up", 0, asked.getHits());
        type("ok");
        expect(field, "ok");
        shell("settings put global " + argument(SyntheticRecognitionService.REFUSES) + " 0");
        microphone();
        expect(field, "ok próba");
      });
    } finally {
      instrumentation.removeMonitor(asked);
      shell("settings delete global " + argument(SyntheticRecognitionService.REFUSES));
      for (String other : others) shell("pm enable --user 0 " + argument(other));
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
    assertTrue(imeNode(context.getString(R.string.emoji_food)).performAction(AccessibilityNodeInfo.ACTION_CLICK));
    imeNodeGone("heart");
    assertTrue(imeNode(context.getString(R.string.search_emoji)).performAction(AccessibilityNodeInfo.ACTION_CLICK));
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
      microphone();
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
