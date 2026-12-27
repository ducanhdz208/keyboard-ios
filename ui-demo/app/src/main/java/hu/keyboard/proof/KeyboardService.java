// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.SuggestionSpan;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.*;

/** Real IME. External editor text is never retained in the preview buffer or preferences. */
public final class KeyboardService extends InputMethodService implements KeyboardProofView.Output {
  private Frame root;
  private KeyboardProofView keyboard;
  private KeyboardSettings settings;
  private CorrectionManager correction;
  private VietnameseSuggestions vietnamese;
  private TypingModels models;
  private TypingMemory memory;
  private SwipeTyping swiping;
  /** The text that the word of the current swipe follows. */
  private String swipedAfter = "";
  /** The word that the current swipe follows, where that may still change. */
  private CompositionSession.Finished swipedAfterWord;
  /** Whether the strip shows what a swipe looks like so far. What is found out about the word before has to wait. */
  private boolean guessing;
  // What to expect after the previous word, kept for all letters of the next one.
  private NextKeys.Expected expected = NextKeys.Expected.NOTHING;
  private NextKeys expectedBy;
  private String expectedAfter = "";
  private List<String> expectedWords = List.of();
  private CompositionSession composition;
  private boolean sensitive, searching, popupVisible;
  /** Whether the strip has emoji for the words in this field. */
  private boolean offersEmoji;
  /**
   * Whether the phone is locked. Calls, alarms and other apps show text fields over the lock screen, and whoever
   * types there may not be the owner. Such a field gets nothing that was copied or learned.
   */
  private boolean locked;

  /** The field does not hand over its text, so it cannot be asked where the cursor stands. */
  private boolean mute;
  private final EmojiQuery query = new EmojiQuery();
  private SearchField queryLabel;
  private EmojiResults emojiResults;
  /** Counts the searches. */
  private volatile int emojiSearch;
  /** Whether the last search found something for the keys only, "heart", and not for what Telex makes of them. */
  private boolean foundByKeys;
  /** What the last search has found, or null while it is under way. */
  private EmojiCatalog.Found found;
  private final java.util.concurrent.ExecutorService emojiWork =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private CompositionSession.Suggestions shown = CompositionSession.Suggestions.NONE;
  private ClipboardManager clipboard;
  /** The clipboard list, which may still be on its way from its file; null until it is asked for. */
  private CompletableFuture<ClipboardHistory> clips;
  private boolean inputViewActive;
  private long lastSpace;
  private static final long DOUBLE_SPACE_MS = 700;
  private final ClipboardManager.OnPrimaryClipChangedListener clipListener = this::clipChanged;
  private Dictation dictation;
  private OnlineDictation online;
  /** What listens now, or listened last. */
  private Speech speech;
  private final java.util.function.Consumer<Boolean> blurListener =
      enabled -> {
        applyWindowTheme();
        if (root == null || root.getChildCount() == 0) return;
        if (searching) showLetters(false);
        else if (root.getChildAt(0) instanceof ClipboardPanel) showClipboard();
        else if (root.getChildAt(0) instanceof EmbeddedEmojiView) showEmoji();
      };
  // Looked up before each piece of dictation: what it follows, and if it needs a capital.
  private CharSequence dictationBefore = "";
  private boolean dictationCaps;
  /** The same for the last online dictation. */
  private CharSequence dictatedAfter = "";
  private boolean dictatedCaps;
  /** The dictated text that may still change; it is the editor's composing text. */
  private String dictated = "";
  /** What the last online dictation wrote here, for the next one to correct and to add to. */
  private String dictatedLast = "";
  private final Handler mainHandler = new Handler(Looper.getMainLooper());
  private final android.content.SharedPreferences.OnSharedPreferenceChangeListener listener =
      (p, k) -> {
        if ("emoji_recent".equals(k) || "emoji_category".equals(k)) return;
        Runnable apply = () -> applyPreferenceChange(k);
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run();
        else mainHandler.post(apply);
      };

  private void applyPreferenceChange(String key) {
    if (!settings.enabled("dictation", true)
        || !settings.enabled(MicPermissionActivity.CONSENT_KEY, false))
      endDictation();
    if (key == null || "clipboard_suggest".equals(key)) {
      // Turning the history off deletes it rather than only hiding it.
      if (!settings.enabled("clipboard_suggest", true)) clearClipboardHistory();
      clipChanged();
    }
    syncComposition(getCurrentInputEditorInfo());
    // Like the clipboard history: turning learning off deletes what was learned. Last, because
    // closing the open word may still teach something.
    if ("learn_typing".equals(key) && !settings.enabled("learn_typing", true)) memory.clear();
    if (root == null) return;
    applyWindowTheme();
    if (searching) return;
    if (keyboard != null && keyboard.getParent() == root) {
      keyboard.setSuggestionStrip(stripEnabled());
      keyboard.setImeBoardPixels(boardHeight(), compactLandscape());
      keyboard.refreshSettings();
      refreshStrip();
    } else {
      showLetters(false);
    }
  }

  private void syncComposition(EditorInfo info) {
    if (composition == null) return;
    composition.finish();
    composition.reset(correctionAllowed(info));
  }

  @Override
  public void onCreate() {
    super.onCreate();
    settings = new KeyboardSettings(this);
    noteAndroidLanguage();
    models = new TypingModels(this);
    memory = new TypingMemory(this);
    Channel.start(this);
    if (settings.enabled("learn_typing", true)) memory.load();
    else memory.clear(); // It may have been turned off while the keyboard was not running.
    if (settings.enabled("clipboard_suggest", true)) clips();
    else clearClipboardHistory(); // The same.
    correction = new CorrectionManager(this, memory.words, models);
    swiping = new SwipeTyping(models, memory.words);
    // Android starts the keyboard before it is needed, so the words are there for the first swipe.
    prepareSwipes();
    composition =
        new CompositionSession(
            new CompositionSession.Editor() {
              public boolean compose(String value) {
                InputConnection ic = getCurrentInputConnection();
                return ic != null && ic.setComposingText(value, 1);
              }

              @Override
              public boolean composePlain(String value) {
                InputConnection ic = getCurrentInputConnection();
                // A Spannable goes without the underline, as on iOS.
                return ic != null && ic.setComposingText(new SpannableString(value), 1);
              }

              public void commit(String value) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.commitText(value, 1);
              }

              @Override
              public void commit(String value, int... lined) {
                InputConnection ic = getCurrentInputConnection();
                if (ic == null) return;
                SpannableString text = new SpannableString(value);
                if (web(getCurrentInputEditorInfo())) lined = new int[0];
                // As a part of the composition the line goes when the next word is written.
                for (int i = 0; i < lined.length; i += 2)
                  text.setSpan(
                      new SuggestionSpan(
                          KeyboardService.this, null, new String[0], SuggestionSpan.FLAG_AUTO_CORRECTION, null),
                      lined[i],
                      lined[i + 1],
                      Spanned.SPAN_EXCLUSIVE_EXCLUSIVE | Spanned.SPAN_COMPOSING);
                ic.commitText(text, 1);
              }

              public void finish() {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.finishComposingText();
              }

              public String before(int length) {
                InputConnection ic = getCurrentInputConnection();
                CharSequence value = ic == null ? null : ic.getTextBeforeCursor(length, 0);
                return value == null ? "" : value.toString();
              }

              public String after(int length) {
                InputConnection ic = getCurrentInputConnection();
                CharSequence value = ic == null ? null : ic.getTextAfterCursor(length, 0);
                return value == null ? "" : value.toString();
              }

              public boolean deleteAround(int before, int after) {
                InputConnection ic = getCurrentInputConnection();
                return ic != null && ic.deleteSurroundingText(before, after);
              }

              public int cursor() {
                InputConnection ic = getCurrentInputConnection();
                if (ic == null) return -1;
                SurroundingText text = ic.getSurroundingText(0, 0, 0);
                if (text != null && text.getOffset() >= 0) return text.getOffset() + text.getSelectionEnd();
                if (mute) return -1;
                // Web pages and some apps only tell it together with the whole text.
                ExtractedText all = ic.getExtractedText(new ExtractedTextRequest(), 0);
                // Android waits two seconds for a text that is too long to be handed over: not twice.
                mute = all == null;
                return all == null || all.startOffset < 0 || all.selectionEnd < 0
                    ? -1
                    : all.startOffset + all.selectionEnd;
              }

              public boolean deleteBefore(int length) {
                InputConnection ic = getCurrentInputConnection();
                return ic != null && ic.deleteSurroundingText(length, 0);
              }

              public boolean hasSelection() {
                InputConnection ic = getCurrentInputConnection();
                if (ic == null) return false;
                CharSequence selected = ic.getSelectedText(0);
                return selected != null && selected.length() > 0;
              }

              @Override
              public boolean follows(String text) {
                InputConnection ic = getCurrentInputConnection();
                if (ic == null) return false;
                SurroundingText around = ic.getSurroundingText(text.length(), 0, 0);
                // Some editors do not hand over their text: there it is enough that nothing is selected.
                if (around == null) return !hasSelection();
                int start = around.getSelectionStart();
                return start == around.getSelectionEnd()
                    && start <= around.getText().length()
                    && CompositionSession.same(around.getText().subSequence(0, start).toString(), text);
              }

              public void beginBatch() {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.beginBatchEdit();
              }

              public void endBatch() {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.endBatchEdit();
              }
            },
            new CompositionSession.Engine() {
              public void request(
                  String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> callback) {
                request(word, "", previous, x, y, callback);
              }

              @Override
              public EmojiWords.Found emoji(String before, String word) {
                EmojiWords words = offersEmoji ? models.emoji(settings.language()) : null;
                EmojiWords.Found found = words == null ? null : words.find(before, word, settings.text("skin", ""));
                return found == null || EmojiCatalog.draws(KeyboardService.this, found.emoji()) ? found : null;
              }

              public void request(
                  String word,
                  String keys,
                  String previous,
                  int[] x,
                  int[] y,
                  Consumer<CompositionSession.Result> callback) {
                if (keyboard == null) return;
                if (settings.language().equals("vi")) {
                  if (vietnamese == null) vietnamese = new VietnameseSuggestions(models, memory.words);
                  vietnamese.request(
                      word, keys, composition.raw(), composition.before(), composition.last(), composition.marks(),
                      x, y, keyboard.targets(), callback);
                  return;
                }
                correction.request(
                    settings.language(),
                    settings.layout(),
                    keyboard.correctionLayout(),
                    word,
                    composition.before(),
                    previous,
                    composition.last(),
                    x,
                    y,
                    keyboard.targets(),
                    callback);
              }
            });
    composition.setListener(
        value -> {
          if (guessing) return;
          shown = value;
          refreshStrip();
        });
    clipboard = getSystemService(ClipboardManager.class);
    if (clipboard != null) clipboard.addPrimaryClipChangedListener(clipListener);
    Dictation.Listener dictationListener =
            new Dictation.Listener() {
              public void ready() {
                if (keyboard != null && settings.enabled("haptic", false))
                  keyboard.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
              }

              public void status(String value) {
                showDictation(value);
              }

              public void partial(String text) {
                dictated = DictationText.fit(text, dictationBefore, dictationCaps, models.names());
                InputConnection ic = getCurrentInputConnection();
                // A Spannable goes without the underline, as on iOS.
                if (ic != null) ic.setComposingText(new SpannableString(dictated), 1);
              }

              public void piece(String text) {
                InputConnection ic = getCurrentInputConnection();
                String fitted = DictationText.fit(text, dictationBefore, dictationCaps, models.names());
                CharSequence before = dictationBefore;
                boolean capital = dictationCaps;
                // Settled first: from the app's own fields Android 13 reports the new cursor while this
                // still writes, and followDictation would take that for a move by the user.
                dictated = "";
                if (ic != null) ic.commitText(fitted, 1);
                dictationPlace();
                dictatedLast = speech == online ? fitted : "";
                dictatedAfter = before;
                dictatedCaps = capital;
              }

              public void finished(int error) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.finishComposingText();
                dictated = "";
                boolean unreached = speech == online && error < 0;
                if (unreached && goOnByPhone(error)) return;
                showDictation(null);
                updateShift();
                if (error != 0 && !unreached) dictationError(error);
              }
            };
    dictation = new Dictation(this, dictationListener, models.names());
    online = new OnlineDictation(this, dictationListener, models.names());
    speech = dictation;
    settings.prefs.registerOnSharedPreferenceChangeListener(listener);
    WindowManager wm = getSystemService(WindowManager.class);
    if (wm != null) wm.addCrossWindowBlurEnabledListener(getMainExecutor(), blurListener);
  }

  @Override
  public void onDestroy() {
    inputViewActive = false;
    WindowManager wm = getSystemService(WindowManager.class);
    if (wm != null) wm.removeCrossWindowBlurEnabledListener(blurListener);
    if (speech != null) speech.cancel();
    if (clipboard != null) clipboard.removePrimaryClipChangedListener(clipListener);
    settings.prefs.unregisterOnSharedPreferenceChangeListener(listener);
    if (correction != null) correction.close();
    if (swiping != null) swiping.close();
    if (vietnamese != null) vietnamese.close();
    if (models != null) models.close();
    emojiWork.shutdownNow();
    // Android may hold on to this object, which must not keep the words in memory.
    expected = NextKeys.Expected.NOTHING;
    expectedBy = null;
    super.onDestroy(); // Finishes the open word, which may still teach something.
    if (memory != null) {
      memory.save();
      memory.close();
    }
  }

  @Override
  public boolean onEvaluateInputViewShown() {
    super.onEvaluateInputViewShown();
    return true;
  }

  @Override
  public boolean onShowInputRequested(int flags, boolean configChange) {
    super.onShowInputRequested(flags, configChange);
    return true;
  }

  @Override
  public boolean onEvaluateFullscreenMode() {
    return false;
  }

  @Override
  public View onCreateInputView() {
    root = new Frame();
    applyWindowTheme();
    showLetters(true);
    // The emoji panel and its search should not wait for their words, nor the strip for the font.
    emojiWork.execute(
        () -> {
          EmojiCatalog.font(this);
          EmojiCatalog.get(this).prepare(this, settings);
        });
    return root;
  }

  /**
   * Whether the phone has only a line for gestures at its lower edge, under which the keyboard may go on. The room that
   * Android keeps there does not tell: with gestures too, Android 15 keeps as much as buttons take.
   */
  @SuppressLint("DiscouragedApi") // Android has no other way to ask.
  private boolean steeredByGestures() {
    int mode = getResources().getIdentifier("config_navBarInteractionMode", "integer", "android");
    return mode != 0 && getResources().getInteger(mode) == 2;
  }

  /** Holds the page that is shown. On a phone with navigation buttons it stands above them, and its colour goes on below. */
  private final class Frame extends LinearLayout {
    private final android.graphics.Paint foot = new android.graphics.Paint();

    Frame() {
      super(KeyboardService.this);
      setOrientation(VERTICAL);
      setWillNotDraw(false);
    }

    void setFoot(int color) {
      foot.setColor(color);
      invalidate();
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
      // Up to Android 14 the window itself ends above the buttons.
      int bar = android.os.Build.VERSION.SDK_INT < 35 ? 0 : insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
      int buttons = bar > dp(36) && !steeredByGestures() ? bar : 0;
      if (buttons != getPaddingBottom()) setPadding(0, 0, 0, buttons);
      return super.onApplyWindowInsets(insets);
    }

    @Override
    protected void onDraw(android.graphics.Canvas canvas) {
      canvas.drawRect(0, getHeight() - getPaddingBottom(), getWidth(), getHeight(), foot);
    }
  }

  /** Whether letters go into the emoji search. The app then hides its cursor, as the search has one. */
  private void search(boolean value) {
    if (searching == value) return;
    searching = value;
    InputConnection ic = getCurrentInputConnection();
    if (ic != null) ic.setImeConsumesInput(value);
  }

  @Override
  public void onStartInput(EditorInfo info, boolean restarting) {
    KeyboardSettings.refreshPhoneLanguage();
    super.onStartInput(info, restarting);
    swiping.forget();
    guessing = false;
    lastSpace = 0;
    endDictation();
    query.clear();
    searching = false;
    popupVisible = false;
    locked = isLocked();
    mute = false;
    sensitive = isSensitive(info);
    composition.open(correctionAllowed(info));
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting) {
    super.onStartInputView(info, restarting);
    inputViewActive = true;
    searching = false;
    locked = isLocked();
    sensitive = isSensitive(info);
    syncComposition(info);
    applyWindowTheme();
    hideSystemImeBar();
    if (root != null && !(restarting && goOn(info))) showLetters(true);
    clipChanged();
    watchLock();
    // Back from the question about the microphone: go on with what the user wanted.
    if (MicPermissionActivity.justAllowed())
      mainHandler.postDelayed(
          () -> {
            if (inputViewActive && !speech.active()) dictate();
          },
          300);
  }

  /** Leaves the keys as they are where a finger is on them already when an app starts its field anew. */
  private boolean goOn(EditorInfo info) {
    if (keyboard == null
        || keyboard.getParent() != root
        || !keyboard.goOn(
            numpad(info),
            privateEditor(info),
            addressKeys(info),
            EnterKey.label(info, searching),
            EnterKey.primary(info, searching)))
      return false;
    updateShift();
    refreshStrip();
    return true;
  }

  @Override
  public void onWindowShown() {
    super.onWindowShown();
    hideSystemImeBar();
  }

  /**
   * Since Android 15 the phone draws its own back and keyboard-switch buttons over the bottom of the
   * keyboard, exactly where the globe and the microphone sit (iOS has no such buttons). Tapping the
   * microphone switched keyboards. The IME may hide that bar (captionBar insets);
   * holding the emoji key then lists the other keyboards, and the back gesture still closes it.
   */
  private void hideSystemImeBar() {
    if (android.os.Build.VERSION.SDK_INT < 35) return;
    Window window = getWindow() == null ? null : getWindow().getWindow();
    WindowInsetsController controller = window == null ? null : window.getInsetsController();
    if (controller != null) controller.hide(WindowInsets.Type.captionBar());
  }

  @Override
  public void keyboardPicker() {
    endDictation();
    InputMethodManager manager = getSystemService(InputMethodManager.class);
    if (manager != null) manager.showInputMethodPicker();
  }

  private boolean suggestionsEnabled() {
    return settings.enabled("suggestions", true);
  }

  /** The strip holds suggestions and the clipboard button; it goes away only with both off. */
  private boolean stripEnabled() {
    return suggestionsEnabled() || clipboardAllowed();
  }

  private boolean isLocked() {
    KeyguardManager keyguard = getSystemService(KeyguardManager.class);
    return keyguard != null && keyguard.isDeviceLocked();
  }

  /**
   * Looks again every second while a field is open over the lock screen: once the owner unlocks the phone it is an
   * ordinary one, and Android does not always tell.
   */
  private void watchLock() {
    mainHandler.removeCallbacks(lockWatch);
    if (!locked || !inputViewActive) return;
    if (isLocked()) {
      mainHandler.postDelayed(lockWatch, 1000);
      return;
    }
    locked = false;
    syncComposition(getCurrentInputEditorInfo());
    showLetters(true);
  }

  private final Runnable lockWatch = this::watchLock;

  /** A password, or any field over the lock screen: nothing is offered there. */
  private boolean privateEditor(EditorInfo info) {
    return info == null || locked || isSensitive(info);
  }

  /**
   * Whether an app asks not to learn from a field, as private browsing does. Words and emoji are offered there as
   * anywhere else, but nothing that is typed, chosen or copied there is kept, and the clipboard list stays away.
   */
  static boolean forgetful(EditorInfo info) {
    return info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
  }

  private boolean compactLandscape() {
    return KeyboardLayoutMetrics.compactLandscape(getResources());
  }

  private boolean clipboardAllowed() {
    return inputViewActive && !searching && !compactLandscape()
        && !privateEditor(getCurrentInputEditorInfo())
        && !forgetful(getCurrentInputEditorInfo())
        && settings.enabled("clipboard_suggest", true);
  }

  /** @param secret whether the app that copied it marks it as sensitive, as password managers do */
  private record CopiedText(String text, String key, boolean secret) {}

  /**
   * The current clip's text and a key naming this copy: the system's copy timestamp, or a hash when
   * it has none.
   */
  private CopiedText readClipboard() {
    if (clipboard == null) return null;
    try {
      ClipData clip = clipboard.getPrimaryClip();
      if (clip == null || clip.getItemCount() == 0) return null;
      ClipDescription description = clip.getDescription();
      boolean secret =
          description.getExtras() != null
              && description.getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE);
      CharSequence value = clip.getItemAt(0).getText();
      if (value == null) return null;
      long stamp = description.getTimestamp();
      String text = value.toString();
      return new CopiedText(text, stamp > 0 ? "t" + stamp : "h" + text.hashCode(), secret);
    } catch (SecurityException denied) {
      return null;
    }
  }

  private CompletableFuture<ClipboardHistory> clips() {
    if (clips == null) clips = ClipboardFile.read(this);
    // The keystore may have been too busy to open the list.
    else if (clips.isDone() && clips.join().unread())
      ClipboardFile.recover(
          this,
          clips.join(),
          () -> {
            if (inputViewActive && root != null && root.getChildAt(0) instanceof ClipboardPanel) showClipboard();
          });
    return clips;
  }

  private void clearClipboardHistory() {
    if (clips != null && clips.isDone()) clips.join().clear();
    clips = null;
    ClipboardFile.delete(this);
  }

  /**
   * Adds a new copy to the list. Copies made while a private field is being edited are skipped and
   * marked seen, so they are not added later from another field either.
   */
  private void recordClipboard() {
    if (!settings.enabled("clipboard_suggest", true)) return;
    CopiedText copied = readClipboard();
    if (copied == null) return;
    EditorInfo info = getCurrentInputEditorInfo();
    boolean privateField = inputViewActive && (privateEditor(info) || forgetful(info));
    CompletableFuture<ClipboardHistory> list = clips();
    // Right after the start the list may not be there yet, and the keyboard opens without waiting for it.
    if (list.isDone()) keepCopy(copied, privateField, list.join());
    else
      list.thenAcceptAsync(
          history -> {
            if (list == clips) keepCopy(copied, privateField, history); // Else it was deleted meanwhile.
          },
          getMainExecutor());
  }

  private void keepCopy(CopiedText copied, boolean privateField, ClipboardHistory history) {
    if (history.seen(copied.key())) return;
    if (!privateField) history.add(copied.text(), System.currentTimeMillis(), copied.secret());
    ClipboardFile.write(this, history);
  }

  private void clipChanged() {
    recordClipboard();
    refreshStrip();
  }

  private void refreshStrip() {
    if (keyboard == null) return;
    // An empty, non-null value shows the clipboard symbol in the middle of the idle strip.
    String clip = clipboardAllowed() ? "" : null;
    boolean privateField = !inputViewActive || searching || privateEditor(getCurrentInputEditorInfo());
    // With suggestions off the strip stays idle while typing, so the clipboard button never leaves.
    boolean words = !privateField && suggestionsEnabled();
    keyboard.setSuggestionStrip(stripEnabled());
    keyboard.showSuggestions(words ? shown : CompositionSession.Suggestions.NONE, clip);
    applyHeight();
  }

  /** Resizes the window when the strip or the accent popup room appears or goes away. */
  private void applyHeight() {
    if (keyboard == null || keyboard.getParent() != root) return;
    int base = boardHeight();
    android.view.ViewGroup.LayoutParams lp = keyboard.getLayoutParams();
    if (lp.height != base + extraHeight(base)) {
      lp.height = base + extraHeight(base);
      keyboard.setLayoutParams(lp);
    }
  }

  /**
   * The accent popup room above the keys is left out of the content and touch insets, so the app
   * neither jumps when a popup opens nor loses touches there.
   */
  @Override
  public void onComputeInsets(Insets insets) {
    super.onComputeInsets(insets);
    if (keyboard == null || keyboard.getParent() != root || searching) return;
    int board = boardHeight(), above = keyboard.getLayoutParams().height - board;
    int hidden = above - (keyboard.stripVisible() ? Math.round(board * KeyboardProofView.STRIP / boardUnits()) : 0);
    if (hidden <= 0) return;
    insets.contentTopInsets += hidden;
    insets.visibleTopInsets += hidden;
    insets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE;
  }

  private void updateShift() {
    if (keyboard == null || searching) return;
    keyboard.autoShift(capitalsAtCursor());
  }

  private static boolean email(EditorInfo info) {
    if (info == null || (info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT)
      return false;
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    return variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
  }

  private boolean capitalsAtCursor() {
    EditorInfo info = getCurrentInputEditorInfo();
    InputConnection ic = getCurrentInputConnection();
    return !sensitive
        && !email(info)
        && !searching
        && settings.enabled("auto_caps", true)
        && ic != null
        && info != null
        && ic.getCursorCapsMode(info.inputType) != 0;
  }

  @Override
  public void onFinishInputView(boolean finishing) {
    swiping.settle();
    swiping.cancel();
    inputViewActive = false;
    endDictation();
    if (composition != null) composition.done();
    if (memory != null) memory.save();
    search(false);
    query.clear();
    if (keyboard != null) {
      keyboard.setFieldLayout(false, false);
      keyboard.startEditor(false, false, true, "", false);
      keyboard.showSuggestions(CompositionSession.Suggestions.NONE, null);
    }
    super.onFinishInputView(finishing);
  }

  /** Whether Vietnamese Telex should compose in a field with this Android {@code inputType}. */
  static boolean telexAllowed(int inputType, boolean searching) {
    if (searching || isSensitiveInputType(inputType)) return false;
    int cls = inputType & InputType.TYPE_MASK_CLASS;
    // Allow plain text and TYPE_NULL (WebViews, custom editors, chat/game fields that leave
    // inputType at 0 while still showing the QWERTY letter board).
    if (cls != InputType.TYPE_CLASS_TEXT && cls != InputType.TYPE_NULL) return false;
    if (cls == InputType.TYPE_CLASS_TEXT) {
      int variation = inputType & InputType.TYPE_MASK_VARIATION;
      if (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
          || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) return false;
    }
    return true;
  }

  /** Whether words are composed for the strip; autocorrection is a separate opt-in on top. */
  private boolean correctionAllowed(EditorInfo info) {
    boolean telex = settings.language().equals("vi");
    boolean prose = info != null && !searching && !locked && prose(info);
    boolean helped = info == null || helped(info.inputType);
    // Telex composes in more fields than words can be corrected in, such as a terminal.
    composition.setAutocorrect(settings.enabled("autocorrect", true) && (!telex || prose));
    composition.setLearner(prose && !forgetful(info) && settings.enabled("learn_typing", true) ? memory : null);
    composition.setTelex(telex);
    composition.setApostrophes(settings.language().equals("en"));
    composition.setAutoTone(helped && settings.enabled("vi_auto_marks", false));
    composition.setPredictions(helped && suggestionsEnabled());
    offersEmoji = prose && suggestionsEnabled();
    if (offersEmoji) models.emoji(settings.language()); // First, as the words of the language take longer to load.
    if (info == null) return false;
    boolean allowed =
        telex
            ? telexAllowed(info.inputType, searching)
            : prose && (settings.enabled("autocorrect", true) || suggestionsEnabled());
    // Loading takes a moment, so it starts before the first letter.
    if (allowed) models.next(settings.language());
    if (allowed) prepareSwipes();
    return allowed;
  }

  /** Whether a field holds ordinary text: no password, address or code. */
  static boolean prose(EditorInfo info) {
    if (isSensitiveInputType(info.inputType)) return false;
    if ((info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT || !helped(info.inputType)) return false;
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    return variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        && variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
  }

  /**
   * Whether a field takes words and marks that the keyboard comes up with by itself. A web address stays as typed, and
   * so does a field that wants no suggestions; Telex keys still make their letters there.
   */
  static boolean helped(int inputType) {
    if ((inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return true;
    return (inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0
        && (inputType & InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_URI;
  }

  @Override
  public void onUpdateSelection(
      int oldStart, int oldEnd, int newStart, int newEnd, int candidatesStart, int candidatesEnd) {
    super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
    if (speech != null && speech.active()) followDictation(newStart, newEnd, candidatesEnd);
    if (composition != null) composition.selectionChanged(newStart, newEnd, candidatesEnd);
    updateShift();
    refreshStrip();
  }

  @Override
  public void key(String value, int x, int y) {
    endDictation();
    swiping.settle();
    if (searching) {
      text(value);
      return;
    }
    followLanguage();
    if (!value.equals(" ")) lastSpace = 0;
    else if (doubleSpacePeriod()) return;
    composition.type(value, x, y);
  }

  /** Makes sure that words are composed the way of the typing language. */
  private void followLanguage() {
    EditorInfo info = getCurrentInputEditorInfo();
    boolean wantTelex = settings.language().equals("vi");
    if (composition.isTelex() != wantTelex
        || (wantTelex && !composition.isEnabled() && info != null && telexAllowed(info.inputType, false)))
      syncComposition(info);
  }

  // ---- Swipes ----

  /** Loads the words of all typing languages, the current one first. */
  private void prepareSwipes() {
    if (!settings.enabled("swipe", true)) return;
    List<String> languages = new ArrayList<>(settings.languages());
    languages.remove(settings.language());
    languages.add(0, settings.language());
    swiping.prepare(languages);
  }

  /** Words can be swiped wherever words are typed: not in passwords, addresses and the emoji search. */
  static boolean swipeAllowed(EditorInfo info) {
    return info != null
        && telexAllowed(info.inputType, false)
        && ((info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
            || (info.inputType & InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_URI);
  }

  @Override
  public boolean swipes() {
    return !searching
        && !locked // Swipes are read with the learned words too.
        && settings.enabled("swipe", true)
        && swipeAllowed(getCurrentInputEditorInfo())
        && swiping.available(settings.language());
  }

  /** Nothing is written yet, not even the space after an open word: the swipe may still come to nothing. */
  @Override
  public void swipeStarted() {
    endDictation();
    lastSpace = 0;
    swiping.settleBeforeSwipe();
    swiping.cancel();
    followLanguage();
    noteSwipePlace();
  }

  /** Looks at what the word of a swipe comes after. */
  private void noteSwipePlace() {
    swipedAfter = composition.beforeSwipe();
    swipedAfterWord = composition.beforeSwipeWord();
  }

  private SwipeTyping.Board board(float stretch) {
    return new SwipeTyping.Board(keyboard.targets(), stretch, settings.language(), swipedAfter, swipedAfterWord);
  }

  @Override
  public void swipeMoved(SwipePath path, float stretch, boolean capital, boolean capitals) {
    if (keyboard == null) return;
    swiping.guess(
        path,
        board(stretch),
        words -> {
          guessing = true;
          shown =
              CompositionSession.Suggestions.swiping(
                  composition.cased(words, capital || startsSentence(), capitals));
          refreshStrip();
        });
  }

  @Override
  public void swiped(SwipePath path, float stretch, boolean capital, boolean capitals) {
    if (keyboard == null) return;
    // While the word lists load, words may wait in line. What such a word comes after is only there once those before
    // it are written, and whether it begins a sentence too: what Shift shows now is about the first of them.
    boolean waits = swiping.busy();
    swiping.read(
        path,
        () -> {
          // An answer about the open word may have come while the finger moved.
          if (waits || composition.composing()) noteSwipePlace();
          return board(stretch);
        },
        found -> {
          if (found.words().isEmpty()) {
            swipeCancelled();
            updateShift();
            return;
          }
          guessing = false;
          boolean first = (waits ? capitalsAtCursor() : capital) || startsSentence();
          composition.swipe(found.words(), first, capitals, found.back());
        });
  }

  @Override
  public void swipeCancelled() {
    guessing = false;
    swiping.cancel();
    composition.showAgain();
  }

  /**
   * Whether the swiped word starts a sentence once it has got its space: after "Hello." the cursor
   * itself does not stand at the start of one.
   */
  private boolean startsSentence() {
    EditorInfo info = getCurrentInputEditorInfo();
    if (info == null || !settings.enabled("auto_caps", true) || !composition.bringsSpace()) return false;
    return android.text.TextUtils.getCapsMode(swipedAfter, swipedAfter.length(), info.inputType) != 0;
  }

  /** Letters that fit next, for the dynamic key areas; null in passwords, on a locked phone and outside a word. */
  @Override
  public NextKeys.Odds nextLetters() {
    if (sensitive || locked || searching || !settings.enabled("dynamic_targets", true)) return null;
    NextKeys next = models.next(settings.language());
    String typed = composition.typedKeys(), before = composition.before();
    if (next == null || typed == null) return null;
    List<String> words = composition.expected();
    if (next != expectedBy || words != expectedWords || !before.equals(expectedAfter)) {
      expected = next.expect(before, words);
      expectedBy = next;
      expectedWords = words;
      expectedAfter = before;
    }
    return next.after(typed, expected, memory.words.own());
  }

  /** Whether a field is on a web page, which would keep the line under a changed word for good. */
  private static boolean web(EditorInfo info) {
    int text = InputType.TYPE_MASK_CLASS | InputType.TYPE_MASK_VARIATION;
    return info != null
        && (info.inputType & text) == (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT);
  }

  /** Whether sentences are written in a field, rather than an address or the commands of a terminal. */
  static boolean sentences(EditorInfo info) {
    return info != null
        && (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
        && (info.inputType & InputType.TYPE_MASK_VARIATION) != InputType.TYPE_TEXT_VARIATION_URI
        && !email(info);
  }

  /**
   * iOS shortcut: a quick second space right after the first becomes ". ". Whatever comes in between sets
   * {@link #lastSpace} back.
   */
  private boolean doubleSpacePeriod() {
    long now = SystemClock.uptimeMillis(), previous = lastSpace;
    lastSpace = now;
    if (sensitive
        || !sentences(getCurrentInputEditorInfo())
        || !settings.enabled("double_space", true)
        || now - previous > DOUBLE_SPACE_MS) return false;
    InputConnection ic = getCurrentInputConnection();
    CharSequence before = ic == null ? null : ic.getTextBeforeCursor(2, 0);
    if (before == null
        || before.length() < 2
        || before.charAt(1) != ' '
        || !Character.isLetterOrDigit(before.charAt(0))) return false;
    composition.finish();
    ic.deleteSurroundingText(1, 0);
    ic.commitText(". ", 1);
    lastSpace = 0;
    return true;
  }

  static boolean isSensitiveInputType(int inputType) {
    int cls = inputType & InputType.TYPE_MASK_CLASS;
    int variation = inputType & InputType.TYPE_MASK_VARIATION;
    if (cls == InputType.TYPE_CLASS_NUMBER) {
      return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }
    if (cls != InputType.TYPE_CLASS_TEXT) return false;
    return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
        || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
  }

  private boolean isSensitive(EditorInfo info) {
    return info != null && isSensitiveInputType(info.inputType);
  }

  /**
   * Frosted glass: the window blurs only what lies behind its own rounded bounds (FLAG_BLUR_BEHIND
   * would blur the whole app). Off when the system disables cross-window blur, and while an accent
   * popup enlarges a window without a strip, since the room above the board would show as a blurred
   * band. Liquid Glass keeps it on even then: its clear board barely differs from that band, while
   * dropping the blur would flash the whole board opaque for every accent popup.
   */
  private void applyWindowTheme() {
    if (getWindow() == null || getWindow().getWindow() == null) return;
    Window window = getWindow().getWindow();
    WindowManager.LayoutParams attrs = window.getAttributes();
    attrs.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
    attrs.setBlurBehindRadius(0);
    window.setAttributes(attrs);
    WindowManager wm = getSystemService(WindowManager.class);
    boolean blur =
        wm != null
            && wm.isCrossWindowBlurEnabled()
            && (!popupVisible || settings.liquidGlass() || (keyboard != null && keyboard.stripVisible()));
    // Rounded at the top only: extend the RoundRect outline below the bottom edge so Android's
    // cross-window blur clips smoothly to the top corners while staying square at the bottom.
    final int radius =
        KeyboardLayoutMetrics.surfaceRadiusPixels(
            width(), boardHeight(), settings.enabled("number_row", false), compactLandscape());
    window.setBackgroundDrawable(
        new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT) {
          @Override
          public void getOutline(android.graphics.Outline outline) {
            android.graphics.Rect b = getBounds();
            outline.setRoundRect(b.left, b.top, b.right, b.bottom + radius, radius);
          }
        });
    float density = getResources().getDisplayMetrics().density;
    // Liquid Glass blurs a little less so the colours behind the board read through.
    int blurDp = settings.liquidGlass() ? 30 : 36;
    window.setBackgroundBlurRadius(blur ? Math.round(blurDp * density) : 0);
    if (keyboard != null) keyboard.setBlurred(blur);
    boolean dark = isDarkTheme();
    if (root != null)
      root.setFoot(
          KeyboardProofView.footColor(KeyboardProofView.boardTint(dark, blur && settings.liquidGlass(), blur), dark));
  }

  private int width() {
    return getResources().getDisplayMetrics().widthPixels;
  }

  /** Board height in layout units: four rows (compact in phone landscape), or five with the number row. */
  private float boardUnits() {
    return KeyboardProofView.boardUnits(settings, compactLandscape());
  }

  private int boardHeight() {
    return KeyboardLayoutMetrics.boardPixels(
        width(), getResources().getDisplayMetrics().heightPixels, settings, compactLandscape());
  }

  private int emojiHeight() {
    int screenH = getResources().getDisplayMetrics().heightPixels;
    float cap = width() > screenH ? 0.535f : 0.475f;
    return Math.min(Math.round(width() * 1118f / 1179f), Math.round(screenH * cap));
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration newConfig) {
    KeyboardSettings.refreshPhoneLanguage();
    super.onConfigurationChanged(newConfig);
    applyWindowTheme();
    if (root == null || root.getChildCount() == 0) return;
    if (keyboard != null && keyboard.getParent() == root) {
      keyboard.setImeBoardPixels(boardHeight(), compactLandscape());
      memory.attach(keyboard, compactLandscape());
      refreshStrip();
      return;
    }
    View child = root.getChildAt(0);
    android.view.ViewGroup.LayoutParams lp = child.getLayoutParams();
    if (lp == null) return;
    int wanted = lp.height;
    if (child instanceof ClipboardPanel) {
      int board = boardHeight();
      wanted = board + Math.round(board * KeyboardProofView.STRIP / boardUnits());
    } else if (child instanceof EmbeddedEmojiView) {
      wanted = emojiHeight();
    }
    if (lp.height != wanted) {
      lp.height = wanted;
      child.setLayoutParams(lp);
    }
  }

  /**
   * Learns which language Android has on file, to tell a later choice in its list from a repetition. The typing
   * language stays: on the way back from another keyboard Android may well file its default again.
   */
  private void noteAndroidLanguage() {
    InputMethodSubtype subtype = getSystemService(InputMethodManager.class).getCurrentInputMethodSubtype();
    String selected = android.provider.Settings.Secure.getString(
        getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
    // After a quick switch the answer may be about the next keyboard already.
    if (subtype != null && new ComponentName(this, KeyboardService.class).flattenToShortString().equals(selected))
      settings.noteAndroidLanguage(subtype.getLanguageTag());
  }

  @Override
  public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype subtype) {
    super.onCurrentInputMethodSubtypeChanged(subtype);
    if (subtype != null && settings.followAndroid(subtype.getLanguageTag()))
      syncComposition(getCurrentInputEditorInfo());
  }

  private void showLetters(boolean reset) {
    if (root == null) return;
    root.removeAllViews();
    if (searching) {
      boolean dark = isDarkTheme();
      int ink = dark ? Color.WHITE : Color.BLACK;
      final boolean blurred = settings.blurActive();
      final boolean glass = blurred && settings.liquidGlass();
      final int searchTint = KeyboardProofView.boardTint(dark, glass, blurred);
      final LinearLayout row = new LinearLayout(this);
      final android.graphics.Paint glassPaint =
          new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
      LinearLayout panel =
          new LinearLayout(this) {
            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
              super.onDraw(canvas);
              if (getWidth() == 0) return;
              float scale = getWidth() / 1179f;
              canvas.save();
              canvas.scale(scale, scale);
              KeyboardProofView.drawSurface(
                  canvas, 0, getHeight() / scale, searchTint, dark, false, 1f, false);
              canvas.restore();
              if (glass
                  && queryLabel != null
                  && queryLabel.getWidth() > 0
                  && queryLabel.getHeight() > 0) {
                float left = row.getLeft() + queryLabel.getLeft();
                float top = row.getTop() + queryLabel.getTop();
                float r = dp(20);
                glassPaint.setColor(KeyboardProofView.glassFill(dark));
                glassPaint.setXfermode(KeyboardProofView.REPLACE);
                canvas.drawRoundRect(
                    left,
                    top,
                    left + queryLabel.getWidth(),
                    top + queryLabel.getHeight(),
                    r,
                    r,
                    glassPaint);
                glassPaint.setXfermode(null);
              }
            }
          };
      panel.setWillNotDraw(false);
      panel.setOrientation(LinearLayout.VERTICAL);
      panel.setPadding(dp(12), dp(11), dp(12), dp(4));
      row.setGravity(Gravity.CENTER_VERTICAL);
      queryLabel = new SearchField(this, dark);
      queryLabel.setHint(R.string.search_emoji);
      queryLabel.setHintTextColor(dark ? 0xffacacac : 0xff626268);
      queryLabel.setTextColor(ink);
      queryLabel.setTextSize(16);
      queryLabel.setSingleLine();
      queryLabel.setEllipsize(android.text.TextUtils.TruncateAt.START);
      queryLabel.setGravity(Gravity.CENTER_VERTICAL);
      queryLabel.setPadding(dp(14), 0, dp(14), 0);
      queryLabel.setBackground(
          glass
              ? null
              : rounded(
                  dark
                      ? (blurred ? 0xe0444444 : 0xff444444)
                      : (blurred ? 0xf0ffffff : Color.WHITE),
                  20));
      queryLabel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
        if (glass) panel.invalidate();
      });
      queryLabel.setOnClickListener(v -> showEmoji());
      row.addView(queryLabel, new LinearLayout.LayoutParams(0, -1, 1));
      TextView cancel = new TextView(this);
      cancel.setText(R.string.cancel);
      cancel.setTextColor(dark ? 0xff68b3ff : 0xff0063cd);
      cancel.setGravity(Gravity.CENTER);
      cancel.setPadding(dp(10), 0, dp(4), 0);
      cancel.setOnClickListener(v -> { query.clear(); showEmoji(); });
      row.addView(cancel, new LinearLayout.LayoutParams(-2, -1));
      panel.addView(row, new LinearLayout.LayoutParams(-1, dp(40)));
      emojiResults = new EmojiResults(this, ink, settings.language(), this::takeFound);
      panel.addView(emojiResults, new LinearLayout.LayoutParams(-1, dp(52)));
      root.addView(panel);
      updateEmojiResults();
    }
    if (keyboard == null) {
      keyboard = new KeyboardProofView(this);
      keyboard.setOutput(this);
      applyWindowTheme();
    } else if (keyboard.getParent() != null)
      ((android.view.ViewGroup) keyboard.getParent()).removeView(keyboard);
    int height = boardHeight();
    keyboard.setImeBoardPixels(height, compactLandscape());
    memory.attach(keyboard, compactLandscape());
    keyboard.setSuggestionStrip(stripEnabled());
    root.addView(keyboard, new LinearLayout.LayoutParams(-1, height + extraHeight(height)));
    // Height scaling is expressed by the renderer relative to actual width, including landscape.
    if (reset) {
      EditorInfo info = getCurrentInputEditorInfo();
      keyboard.setFieldLayout(addressKeys(info), searching);
      keyboard.startEditor(
          capitalsAtCursor(),
          numpad(info),
          privateEditor(info),
          EnterKey.label(info, searching),
          EnterKey.primary(info, searching));
      refreshStrip();
    }
  }

  private KeyboardLayoutMetrics.NumpadMode numpad(EditorInfo info) {
    return KeyboardLayoutMetrics.numpadMode(info == null ? InputType.TYPE_CLASS_TEXT : info.inputType, searching);
  }

  /** Whether the letters come with the keys of addresses and passwords. */
  private boolean addressKeys(EditorInfo info) {
    if (searching || info == null) return false;
    return email(info)
        || (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT && isSensitive(info);
  }

  /** The strip's height; without a strip, an open accent popup borrows the same room. */
  private int extraHeight(int board) {
    boolean room = popupVisible || (keyboard != null && keyboard.stripVisible());
    return room ? Math.round(board * KeyboardProofView.STRIP / boardUnits()) : 0;
  }

  @Override
  public void text(String value) {
    endDictation();
    lastSpace = 0;
    if (searching) {
      query.type(value, settings.language().equals("vi"));
      updateEmojiResults();
      return;
    }
    composition.finish();
    InputConnection ic = getCurrentInputConnection();
    if (ic != null) ic.commitText(value, 1);
  }

  @Override
  public void backspace() {
    if (!searching) composition.backspace();
  }

  @Override
  public void delete() {
    endDictation();
    lastSpace = 0;
    swiping.settle();
    if (searching) {
      query.delete(foundByKeys);
      updateEmojiResults();
      return;
    }
    InputConnection ic = getCurrentInputConnection();
    if (ic == null) return;
    CharSequence selected = ic.getSelectedText(0);
    if (selected != null && selected.length() > 0) {
      composition.finish();
      ic.commitText("", 1);
      return;
    }
    if (!sensitive && composition.delete()) return;
    if (sensitive) {
      ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
      ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL));
      return;
    }
    CharSequence before = ic.getTextBeforeCursor(512, 0);
    if (before == null || before.length() == 0) {
      ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
      ic.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL));
      return;
    }
    String value = before.toString();
    String shortened = removeLast(value);
    ic.deleteSurroundingText(value.length() - shortened.length(), 0);
  }

  @Override
  public void deleteWord() {
    endDictation();
    lastSpace = 0;
    swiping.settle();
    InputConnection ic = getCurrentInputConnection();
    if (searching || ic == null) {
      delete();
      return;
    }
    composition.finish();
    CharSequence selected = ic.getSelectedText(0);
    CharSequence before = ic.getTextBeforeCursor(64, 0);
    if ((selected != null && selected.length() > 0) || before == null || before.length() == 0) {
      delete();
      return;
    }
    String value = before.toString();
    int end = value.length();
    while (end > 0 && Character.isWhitespace(value.charAt(end - 1))) end--;
    int start = end;
    while (start > 0 && Character.isLetterOrDigit(value.codePointBefore(start)))
      start = value.offsetByCodePoints(start, -1);
    if (start == end) start = removeLast(value.substring(0, end)).length();
    ic.deleteSurroundingText(value.length() - start, 0);
  }

  @Override
  public void shiftCheck() {
    updateShift();
  }

  @Override
  public void pick(String value) {
    endDictation();
    lastSpace = 0;
    swiping.settle();
    if (searching) return;
    if (value != null) {
      if (!composition.pick(value)) composition.pickPrediction(value);
      return;
    }
    locked = isLocked();
    if (clipboardAllowed()) showClipboard();
  }

  @Override
  public void pickEmoji() {
    endDictation();
    lastSpace = 0;
    swiping.settle();
    String emoji = searching ? null : composition.pickEmoji();
    if (emoji != null) rememberEmoji(emoji);
  }

  /** The clipboard list in place of the keys, as tall as the keys and strip so nothing jumps. */
  private void showClipboard() {
    if (root == null) return;
    CompletableFuture<ClipboardHistory> list = clips();
    if (list.isDone()) {
      showClipboard(list.join());
      return;
    }
    // Right after the start the list is still on its way from its file. The keys go on meanwhile.
    list.thenAcceptAsync(
        history -> {
          boolean there = root.getChildAt(0) instanceof ClipboardPanel || keyboard.getParent() == root;
          if (list == clips && there && clipboardAllowed()) showClipboard(history);
        },
        getMainExecutor());
  }

  private void showClipboard(ClipboardHistory history) {
    composition.finish();
    if (popupVisible) {
      popupVisible = false;
      applyWindowTheme();
    }
    int board = boardHeight();
    int height = board + Math.round(board * KeyboardProofView.STRIP / boardUnits());
    root.removeAllViews();
    boolean blurred = settings.blurActive();
    ClipboardPanel panel =
        new ClipboardPanel(
            this,
            isDarkTheme(),
            blurred && settings.liquidGlass(),
            blurred,
            history,
            new ClipboardPanel.Actions() {
              @Override
              public void paste(String text) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.commitText(text, 1);
                showLetters(true);
              }

              @Override
              public void changed() {
                ClipboardFile.write(KeyboardService.this, history);
              }

              @Override
              public void letters() {
                showLetters(true);
              }
            });
    root.addView(panel, new LinearLayout.LayoutParams(-1, height));
  }

  private boolean isDarkTheme() {
    String theme = settings.text("theme", "system");
    return theme.equals("dark")
        || (theme.equals("system") && (getResources().getConfiguration().uiMode & 48) == 32);
  }

  /** What a reader takes for one character, such as an emoji of several signs. */
  private static final Pattern CHARACTER = Pattern.compile("\\X");

  /** The text without its last character. */
  static String removeLast(String value) {
    Matcher matcher = CHARACTER.matcher(value);
    int start = 0;
    while (matcher.find()) start = matcher.start();
    return value.substring(0, start);
  }

  @Override
  public void enter() {
    endDictation();
    lastSpace = 0;
    swiping.settle();
    if (searching) {
      showEmoji();
      return;
    }
    composition.enter();
    InputConnection ic = getCurrentInputConnection();
    EditorInfo info = getCurrentInputEditorInfo();
    if (ic == null || info == null) return;
    if (EnterKey.acts(info)) ic.performEditorAction(EnterKey.action(info));
    else ic.commitText("\n", 1);
  }

  @Override
  public void emoji() {
    endDictation();
    swiping.settle();
    if (sensitive || locked) return;
    composition.finish();
    query.clear();
    showEmoji();
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private android.graphics.drawable.GradientDrawable rounded(int color, int radius) {
    var shape = new android.graphics.drawable.GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius(dp(radius));
    return shape;
  }

  /** Searches on a thread of its own, so that neither a key nor the panel waits for it. Only the last search counts. */
  private void findEmoji(Consumer<EmojiCatalog.Found> taker) {
    String text = query.text(), typed = query.typed();
    int search = ++emojiSearch;
    found = null;
    emojiWork.execute(
        () -> {
          if (search != emojiSearch) return;
          EmojiCatalog.Found result = EmojiCatalog.get(this).find(this, settings, text, typed);
          mainHandler.post(
              () -> {
                if (search != emojiSearch) return;
                found = result;
                foundByKeys = !result.text().equals(text);
                taker.accept(result);
              });
        });
  }

  /** What the search field shows: the words as Telex writes them, or as typed where only those find something. */
  private String shownQuery() {
    return foundByKeys ? query.typed() : query.text();
  }

  private void updateEmojiResults() {
    if (emojiResults == null) return;
    if (query.text().isEmpty()) foundByKeys = false;
    queryLabel.setText(shownQuery());
    findEmoji(
        result -> {
          if (!searching) return;
          queryLabel.setText(result.text());
          emojiResults.show(result.emoji());
        });
  }

  /** An emoji that a search found goes into the app's field, and the letters come back. */
  private void takeFound(EmojiCatalog.Entry entry) {
    InputConnection ic = getCurrentInputConnection();
    if (ic != null) ic.commitText(entry.emoji, 1);
    rememberEmoji(entry.emoji);
    query.clear();
    search(false);
    composition.reset(correctionAllowed(getCurrentInputEditorInfo()));
    showLetters(true);
  }

  /** Puts an emoji among the recent ones. Its catalog may still be loading, which nobody should wait for. */
  private void rememberEmoji(String emoji) {
    if (!forgetful(getCurrentInputEditorInfo()))
      emojiWork.execute(() -> EmojiCatalog.get(this).remember(settings, emoji));
  }

  private void showEmoji() {
    search(false);
    if (popupVisible) {
      popupVisible = false;
      applyWindowTheme();
    }
    root.removeAllViews();
    boolean blank = query.text().isBlank();
    EmbeddedEmojiView panel =
        new EmbeddedEmojiView(
            this,
            settings,
            blank ? "" : shownQuery(),
            query::clear,
            value -> {
              InputConnection ic = getCurrentInputConnection();
              if (ic != null) ic.commitText(value, 1);
              rememberEmoji(value);
              if (settings.enabled("emoji_return", false)) {
                query.clear();
                search(false);
                syncComposition(getCurrentInputEditorInfo());
                showLetters(true);
              }
            },
            this::delete,
            () -> {
              query.clear();
              search(false);
              composition.reset(correctionAllowed(getCurrentInputEditorInfo()));
              showLetters(true);
            },
            () -> {
              composition.finish();
              composition.reset(false);
              search(true);
              showLetters(true);
            },
            () -> {
              query.clear();
              composition.reset(correctionAllowed(getCurrentInputEditorInfo()));
              showLetters(true);
              dictate();
            },
            () -> {
              query.clear();
              search(false);
              next();
            },
            this::keyboardPicker);
    root.addView(panel, new LinearLayout.LayoutParams(-1, emojiHeight()));
    if (blank) return;
    // Mostly the last key has found it all already.
    if (found != null) panel.show(found);
    else findEmoji(panel::show);
  }

  @Override
  public void dictate() {
    lastSpace = 0;
    swiping.settle();
    if (speech.active()) {
      speech.stop();
      return;
    }
    if (sensitive || locked || searching) {
      Toast.makeText(this, getString(R.string.no_dictation_field), Toast.LENGTH_SHORT).show();
      return;
    }
    if (!settings.enabled("dictation", true)) {
      Toast.makeText(this, getString(R.string.dictation_disabled), Toast.LENGTH_SHORT)
          .show();
      return;
    }
    if (!mayListen()) {
      askMicrophone();
      return;
    }
    String key = Secret.GOOGLE.read(this);
    if (key.isEmpty() && !settings.enabled("online_asked", false)) {
      // Once; whoever has no key then dictates with the phone's recognizer.
      settings.prefs.edit().putBoolean("online_asked", true).apply();
      Toast.makeText(this, R.string.online_no_key, Toast.LENGTH_LONG).show();
      startActivity(
          new Intent(this, SettingsActivity.class)
              .putExtra(SettingsActivity.SCREEN, "dictation")
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
      return;
    }
    composition.finish();
    dictationPlace();
    if (key.isEmpty()) dictateByPhone(List.of());
    else {
      speech = online;
      boolean correct = settings.enabled(OnlineDictation.CORRECT, true);
      boolean goOn = correct && dictateOn();
      dictatedLast = "";
      online.start(key, spokenLanguages(), correct, goOn);
    }
  }

  /**
   * Takes up the text of the last dictation if it still stands right before the cursor, so that
   * "Jimmy, not Gemini" can correct it after the microphone was off.
   */
  private boolean dictateOn() {
    InputConnection ic = getCurrentInputConnection();
    int length = dictatedLast.length();
    if (ic == null || length == 0 || !online.canGoOn()) return false;
    CharSequence before = ic.getTextBeforeCursor(length + 1, 0);
    if (before == null) return false;
    // A space typed after it does not matter.
    if (before.toString().equals(dictatedLast + " ")) length++;
    else if (!before.toString().endsWith(dictatedLast)) return false;
    ExtractedText all = ic.getExtractedText(new ExtractedTextRequest(), 0);
    if (all == null || all.selectionStart != all.selectionEnd) return false;
    int end = all.startOffset + all.selectionEnd;
    if (end < length || !ic.setComposingRegion(end - length, end)) return false;
    dictated = dictatedLast;
    dictationBefore = dictatedAfter;
    dictationCaps = dictatedCaps;
    ic.setComposingText(new SpannableString(dictated), 1); // Without the underline.
    return true;
  }

  /**
   * The better model cannot be reached, so the phone's recognizer goes on at once. If the user has stopped already, it
   * only gets what was said until then: the microphone must not come back on by itself.
   *
   * @return whether dictation goes on
   */
  private boolean goOnByPhone(int error) {
    List<byte[]> unheard = online.unheard();
    boolean stopped = online.stopped(), goesOn = !stopped || dictation.read(settings.current().speech(), unheard);
    onlineError(error, goesOn);
    if (!stopped) dictateByPhone(unheard);
    else if (goesOn) speech = dictation;
    return goesOn;
  }

  private void dictateByPhone(List<byte[]> before) {
    speech = dictation;
    if (Dictation.needsSetup(this)) {
      showDictation(null);
      Toast.makeText(this, R.string.recognizer_setup, Toast.LENGTH_LONG).show();
      Dictation.openSettings(this);
    } else if (!dictation.start(settings.current().speech(), before)) {
      showDictation(null);
      Toast.makeText(this, getString(R.string.recognizer_missing), Toast.LENGTH_LONG).show();
    }
  }

  /** The typing languages, the current one first: people mix them within a sentence. */
  private List<String> spokenLanguages() {
    List<String> result = new ArrayList<>(List.of(settings.current().speech()));
    for (String code : settings.languages()) {
      String speech = Languages.get(code).speech();
      if (!result.contains(speech)) result.add(speech);
    }
    return result;
  }

  /** @param byPhone whether the phone's recognizer takes over */
  private void onlineError(int error, boolean byPhone) {
    int message =
        switch (error) {
          case OnlineDictation.KEY_REFUSED -> R.string.online_key_refused;
          case OnlineDictation.LIMIT_REACHED -> R.string.online_limit;
          case OnlineDictation.NO_CONNECTION -> R.string.online_no_connection;
          case OnlineDictation.BUSY -> R.string.online_busy;
          default -> 0;
        };
    if (message == 0) return;
    String text = getString(message);
    if (byPhone) text += " " + getString(R.string.online_by_phone);
    Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
  }

  /** Looks at the text before the cursor, where the next piece of dictation goes. */
  private void dictationPlace() {
    InputConnection ic = getCurrentInputConnection();
    CharSequence before = ic == null ? null : ic.getTextBeforeCursor(40, 0);
    dictationBefore = before == null ? "" : before;
    dictationCaps = capitalsAtCursor();
    dictated = "";
  }

  /** Sending the message or moving the cursor away ends dictation; its text stays as it is. */
  private void followDictation(int start, int end, int candidatesEnd) {
    if (dictated.isEmpty()) {
      dictationPlace();
      return;
    }
    boolean left = start != end || (candidatesEnd >= 0 && end != candidatesEnd);
    if (!left && candidatesEnd < 0) {
      // Either the text is gone, or this is a late report from before it was there.
      InputConnection ic = getCurrentInputConnection();
      CharSequence before = ic == null ? null : ic.getTextBeforeCursor(dictated.length(), 0);
      left = before != null && !dictated.contentEquals(before);
    }
    if (left) endDictation();
  }

  /** Whether the user has agreed to dictation and Android lets the keyboard use the microphone. */
  private boolean mayListen() {
    return settings.enabled(MicPermissionActivity.CONSENT_KEY, false)
        && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
  }

  private void askMicrophone() {
    startActivity(
        new Intent(this, MicPermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  /** Typing, leaving the field or closing the keyboard keeps what was heard so far. */
  private void endDictation() {
    if (speech == null || !speech.active()) return;
    speech.cancel();
    InputConnection ic = getCurrentInputConnection();
    if (ic != null) ic.finishComposingText();
    dictated = dictatedLast = "";
    showDictation(null);
  }

  private void showDictation(String status) {
    if (keyboard == null) return;
    keyboard.setDictation(status);
    applyHeight();
  }

  private void dictationError(int error) {
    String message;
    switch (error) {
      case SpeechRecognizer.ERROR_NO_MATCH:
      case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
        message = getString(R.string.nothing_heard);
        break;
      case SpeechRecognizer.ERROR_NETWORK:
      case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
      case SpeechRecognizer.ERROR_SERVER:
      case SpeechRecognizer.ERROR_SERVER_DISCONNECTED:
        message = getString(R.string.recognizer_connection);
        break;
      case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
        if (!mayListen()) {
          askMicrophone();
          return;
        }
        // It is the recognizer that may not listen. Asked again, the keyboard would only begin anew, on and on.
        message = getString(R.string.speech_error, error);
        break;
      case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
        message = getString(R.string.recognizer_busy);
        break;
      case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
      case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
        message = getString(R.string.speech_language_unavailable);
        break;
      default:
        message = getString(R.string.speech_error, error);
    }
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
  }

  @Override
  public void settings() {
    Intent i = new Intent(this, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(i);
  }

  @Override
  public void next() {
    endDictation(); // It listens for the language of before.
    swiping.settle();
    List<String> enabled = settings.languages();
    if (enabled.size() == 1) {
      switchToNextInputMethod(false);
      return;
    }
    String language = enabled.get((enabled.indexOf(settings.language()) + 1) % enabled.size());
    settings.setLanguage(language);
    syncComposition(getCurrentInputEditorInfo());
    // iOS names the new language inside the space bar instead of a separate notice.
    if (keyboard != null) keyboard.showLanguage(Languages.get(language).name());
  }

  @Override
  public void popup(boolean shown) {
    popupVisible = shown;
    applyWindowTheme();
    if (keyboard != null && keyboard.getParent() == root) {
      applyHeight();
    }
  }

  @Override
  public void cursor(int columns, int rows) {
    endDictation();
    lastSpace = 0;
    swiping.settle();
    if (searching || getCurrentInputConnection() == null) return;
    composition.finish();
    for (int i = textWithin(columns); i > 0; i--)
      sendDownUpKeyEvents(columns > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
    if (rows != 0 && multiline(getCurrentInputEditorInfo()) && textWithin(rows) > 0)
      sendDownUpKeyEvents(rows > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
  }

  /**
   * How many of these steps the text after (or, when negative, before) the cursor allows. An arrow
   * key with nothing left to cross would move the focus out of the field instead.
   */
  private int textWithin(int steps) {
    if (steps == 0) return 0;
    int most = Math.abs(steps);
    InputConnection ic = getCurrentInputConnection();
    CharSequence text =
        steps > 0 ? ic.getTextAfterCursor(most * 16, 0) : ic.getTextBeforeCursor(most * 16, 0);
    if (text == null) return most; // The editor does not tell; let it decide.
    Matcher characters = CHARACTER.matcher(text);
    int count = 0;
    while (count < most && characters.find()) count++;
    return count;
  }

  private static boolean multiline(EditorInfo info) {
    return info != null
        && (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
        && (info.inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
  }
}
