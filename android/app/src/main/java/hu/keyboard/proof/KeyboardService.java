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
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.*;
import hu.keyboard.proof.chinese.CandidatePanel;
import hu.keyboard.proof.chinese.PinyinDecoder;
import hu.keyboard.proof.chinese.PinyinEngine;
import hu.keyboard.proof.chinese.PinyinSession;
import hu.keyboard.proof.clipboard.ClipboardFile;
import hu.keyboard.proof.clipboard.ClipboardHistory;
import hu.keyboard.proof.clipboard.ClipboardPanel;
import hu.keyboard.proof.dictation.Dictation;
import hu.keyboard.proof.dictation.DictationText;
import hu.keyboard.proof.dictation.OnlineDictation;
import hu.keyboard.proof.dictation.Speech;
import hu.keyboard.proof.emoji.EmbeddedEmojiView;
import hu.keyboard.proof.emoji.EmojiCatalog;
import hu.keyboard.proof.emoji.EmojiQuery;
import hu.keyboard.proof.emoji.EmojiSearchPanel;
import hu.keyboard.proof.emoji.EmojiWords;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.keyboard.KeyboardLayoutMetrics;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import hu.keyboard.proof.swipe.SwipePath;
import hu.keyboard.proof.swipe.SwipeTyping;
import hu.keyboard.proof.typing.CorrectionManager;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.LanguageProfile;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.TextReplacements;
import hu.keyboard.proof.typing.TypingMemory;
import hu.keyboard.proof.typing.TypingModels;
import hu.keyboard.proof.update.Channel;
import hu.keyboard.proof.vietnamese.Telex;
import hu.keyboard.proof.vietnamese.VietnameseSuggestions;

/**
 * The keyboard as Android sees it. It holds the connection to the text field, the pages that take turns on the screen,
 * and dictation, and it carries out what the keys say.
 */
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
  /** Types Chinese in place of {@link #composition}. */
  private PinyinSession pinyin;
  private PinyinEngine pinyinEngine;
  /** What the strip offers for the open pinyin. */
  private List<PinyinDecoder.Candidate> candidates = List.of();
  /** Whether the field holds a password, whether letters go into the emoji search, and whether accents are open. */
  private boolean sensitive, searching, popupVisible;
  /** Whether the strip has emoji for the words in this field. */
  private boolean offersEmoji;
  /** Whether this field is one to learn from. */
  private boolean learns;
  /** Whether the keyboard is gone, so that what was still being read for it has no use. */
  private boolean destroyed;
  /**
   * Whether the phone is locked. Calls, alarms and other apps show text fields over the lock screen, and whoever
   * types there may not be the owner. Such a field gets nothing that was copied or learned.
   */
  private boolean locked;

  private final ActiveEditor editor = new ActiveEditor(this);
  private final EmojiQuery query = new EmojiQuery();
  private EmojiSearchPanel searchPanel;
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
  /**
   * When something was last copied while the phone was locked, or 0. Android lets nobody read it until the phone is
   * unlocked, and then it must not come into the list as if its owner had copied it. Android may start another keyboard
   * in between, so this is one for all of them.
   */
  private static long copiedLocked;
  /**
   * The app that asked not to learn from its last field, until it says something else or another app comes; else null.
   * The menu in which a private window offers to copy a link is a window of its own. It has no field and says nothing.
   */
  private String forgetfulApp;
  /** Whether a field is open and the keyboard on the screen. */
  private boolean inputViewActive;
  /** Whether Android's caption bar was already hidden for this window session. */
  private boolean imeBarHidden;
  /** Cached window theme signature so unchanged opens skip a surface re-layout. */
  private int lastThemeKey;
  private boolean hasThemeKey;
  /** When a space was typed that nothing has followed yet, and how soon a second one makes a full stop of it. */
  private long lastSpace;
  private static final long DOUBLE_SPACE_MS = 700;
  private final ClipboardManager.OnPrimaryClipChangedListener clipListener =
      () -> {
        if (isLocked()) copiedLocked = System.currentTimeMillis();
        clipChanged();
      };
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
  private final SharedPreferences.OnSharedPreferenceChangeListener listener =
      (p, k) -> {
        if ("emoji_recent".equals(k) || "emoji_category".equals(k)) return;
        Runnable apply = () -> applyPreferenceChange(k);
        if (Looper.myLooper() == Looper.getMainLooper()) apply.run();
        else mainHandler.post(apply);
      };

  private void applyPreferenceChange(String key) {
    // Only the shortcuts changed: the keys stay as they are, and so does the open word.
    if (TextReplacements.CHANGED_KEY.equals(key)) {
      loadReplacements();
      return;
    }
    // Whoever turns dictation off, or no longer agrees to it, means what is being said right now as well.
    if (!settings.enabled("dictation", true) || !settings.enabled(MicPermissionActivity.CONSENT_KEY, false))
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
    if (root == null || keyboard == null) return;
    applyWindowTheme();
    // The search field above the letters is made anew, in the colors of now.
    if (!searching && keyboard.getParent() == root) {
      keyboard.setSuggestionStrip(stripEnabled());
      keyboard.setImeBoardPixels(boardHeight(), compactLandscape());
      keyboard.refreshSettings();
      refreshStrip();
    } else {
      showLetters(false);
    }
  }

  private void loadReplacements() {
    TextReplacements.load(this)
        .thenAcceptAsync(
            list -> {
              if (!destroyed) composition.setReplacements(list);
            },
            getMainExecutor());
  }

  /** Leaves the open word as it stands. */
  private void finishWord() {
    composition.finish();
    pinyin.finish();
  }

  private void syncComposition(EditorInfo info) {
    if (composition == null) return;
    finishWord();
    composition.reset(correctionAllowed(info));
    pinyin.open(chineseAllowed(info));
  }

  /**
   * Whether letters are pinyin in this field, and gets ready for that. In all others they are only letters. Like Telex
   * it goes on where an app wants no suggestions: without the strip nobody could write Chinese there.
   */
  private boolean chineseAllowed(EditorInfo info) {
    boolean chinese =
        settings.language().equals(Languages.CHINESE) && !locked && !searching && !sensitive && swipeAllowed(info);
    pinyin.setMemory(learns ? memory.pinyin : null);
    pinyin.setPredictions(suggestionsEnabled() && info != null && helped(info.inputType));
    if (chinese) {
      pinyinEngine.prepare();
      prepareSwipes();
    }
    return chinese;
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
    correction = new CorrectionManager(memory.words, models);
    swiping = new SwipeTyping(models, memory.words);
    // Android starts the keyboard before it is needed, so the words are there for the first swipe.
    prepareSwipes();
    composition = new CompositionSession(editor, new WordRequests());
    pinyinEngine = new PinyinEngine(models::chinese, memory.pinyin, getMainExecutor());
    pinyin =
        new PinyinSession(
            editor,
            pinyinEngine,
            value -> {
              candidates = value;
              if (root != null && root.getChildAt(0) instanceof CandidatePanel panel && !value.isEmpty()) panel.show(value);
              refreshStrip();
            });
    // Its words take longest to load.
    if (settings.language().equals(Languages.CHINESE)) pinyinEngine.prepare();
    composition.setListener(
        value -> {
          if (guessing) return;
          shown = value;
          refreshStrip();
        });
    loadReplacements();
    clipboard = getSystemService(ClipboardManager.class);
    clipboard.addPrimaryClipChangedListener(clipListener);
    Dictation.Listener dictationListener = new Transcript();
    dictation = new Dictation(this, dictationListener, models.names());
    online = new OnlineDictation(this, dictationListener, models.names());
    speech = dictation;
    settings.prefs.registerOnSharedPreferenceChangeListener(listener);
    // It hears at once whether Android blurs, and again whenever that changes.
    getSystemService(WindowManager.class).addCrossWindowBlurEnabledListener(getMainExecutor(), blurListener);
  }

  /** Each request belongs to the language in use when the key was pressed. */
  private final class WordRequests implements CompositionSession.Engine {
    @Override
    public EmojiWords.Found emoji(String before, String word) {
      if (!offersEmoji) return null;
      EmojiWords catalog = models.emoji(settings.language());
      if (catalog == null) return null;
      EmojiWords.Found match = catalog.find(before, word, settings.text("skin", ""));
      return match != null && EmojiCatalog.draws(KeyboardService.this, match.emoji()) ? match : null;
    }

    @Override
    public void request(String word, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> reply) {
      request(word, "", previous, x, y, reply);
    }

    @Override
    public void request(
        String word, String keys, String previous, int[] x, int[] y, Consumer<CompositionSession.Result> reply) {
      if (locked) return; // Telex goes on, but nobody looks anything up among the words of the owner.
      KeyTargets targets = keyboard.targets();
      String language = settings.language();
      if ("vi".equals(language)) {
        if (vietnamese == null) vietnamese = new VietnameseSuggestions(models, memory.words);
        vietnamese.request(
            word, keys, composition.raw(), composition.before(), composition.last(), composition.marks(),
            learns, x, y, targets, composition.vietnameseMode() == Telex.Mode.VNI, reply);
      } else {
        correction.request(language, word, composition.before(), composition.last(), learns, x, y, targets, reply);
      }
    }
  }

  /** Both recognizers share the same composing region in the editor. */
  private final class Transcript implements Dictation.Listener {
    private String fit(String words) {
      return DictationText.fit(words, dictationBefore, dictationCaps, models.names());
    }

    @Override
    public void ready() {
      if (keyboard != null && settings.enabled("haptic", false)) {
        keyboard.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
      }
    }

    @Override
    public void status(String message) {
      showDictation(message);
    }

    @Override
    public void partial(String words) {
      dictated = fit(words);
      editor.composePlain(dictated);
    }

    @Override
    public void piece(String words) {
      String result = fit(words);
      CharSequence prior = dictationBefore;
      boolean caps = dictationCaps;
      // On Android 13 committing to our own fields can synchronously report the new selection.
      // Acknowledge the final result before that happens so it cannot look like a cursor move.
      dictated = "";
      editor.commit(result);
      dictationPlace();
      dictatedLast = speech == online ? result : "";
      dictatedAfter = prior;
      dictatedCaps = caps;
    }

    @Override
    public void finished(int error) {
      editor.finish();
      dictated = "";
      boolean onlineFailure = error < 0 && speech == online;
      if (onlineFailure && goOnByPhone(error)) return;
      showDictation(null);
      updateShift();
      if (!onlineFailure && error != 0) dictationError(error);
    }
  }

  @Override
  public void onDestroy() {
    destroyed = true;
    inputViewActive = false;
    if (settings != null) settings.prefs.unregisterOnSharedPreferenceChangeListener(listener);
    if (clipboard != null) clipboard.removePrimaryClipChangedListener(clipListener);
    getSystemService(WindowManager.class).removeCrossWindowBlurEnabledListener(blurListener);
    if (speech != null) speech.cancel();
    if (online != null) forgetDictation();
    if (correction != null) correction.close();
    if (swiping != null) swiping.close();
    if (vietnamese != null) vietnamese.close();
    if (pinyinEngine != null) pinyinEngine.close();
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
    mainHandler.removeCallbacksAndMessages(null); // What still waits there is for a keyboard that is gone.
  }

  @Override
  public boolean onEvaluateInputViewShown() {
    super.onEvaluateInputViewShown(); // Says no next to a keyboard of keys, and that is not asked here.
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
    private int sidePadding, sideInset, bottomInset;

    Frame() {
      super(KeyboardService.this);
      setOrientation(VERTICAL);
      setWillNotDraw(false);
      updatePadding();
    }

    void setFoot(int color) {
      foot.setColor(color);
      invalidate();
    }

    void updatePadding() {
      int side = KeyboardLayoutMetrics.landscapeSidePadding(getResources(), sideInset);
      if (side != sidePadding) {
        sidePadding = side;
        for (int i = 0; i < getChildCount(); i++) padContent(getChildAt(i));
      }
      if (bottomInset != getPaddingBottom()) setPadding(0, 0, 0, bottomInset);
    }

    @Override
    public void onViewAdded(View child) {
      super.onViewAdded(child);
      padContent(child);
    }

    private void padContent(View child) {
      // Each panel paints across its full width, including the space beside its contents.
      if (child instanceof EmojiSearchPanel panel) panel.setSideInset(sidePadding);
      else child.setPadding(sidePadding, child.getPaddingTop(), sidePadding, child.getPaddingBottom());
      child.invalidate();
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
      var edges = insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout());
      sideInset = Math.max(edges.left, edges.right);
      // Up to Android 14 the window itself ends above the buttons.
      int bar = android.os.Build.VERSION.SDK_INT < 35 ? 0 : insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
      bottomInset = bar > dp(36) && !steeredByGestures() ? bar : 0;
      updatePadding();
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
    if (!value) searchPanel = null;
    InputConnection ic = getCurrentInputConnection();
    if (ic != null) ic.setImeConsumesInput(value);
  }

  @Override
  public void onStartInput(EditorInfo info, boolean restarting) {
    KeyboardSettings.refreshPhoneLanguage();
    super.onStartInput(info, restarting);
    swiping.forget();
    guessing = false;
    endDictation();
    searching = popupVisible = false;
    searchPanel = null;
    query.clear();
    sensitive = isSensitive(info);
    lastSpace = 0;
    locked = isLocked();
    if (forgetful(info)) forgetfulApp = info.packageName;
    else if (!saysNothing(info) || !java.util.Objects.equals(info.packageName, forgetfulApp)) forgetfulApp = null;
    // A web page is one view for Android, which only starts anew there when the user goes from field to field.
    if (!restarting || sensitive || locked || dictatedBefore() == 0) forgetDictation();
    editor.open();
    composition.open(correctionAllowed(info));
    pinyin.open(chineseAllowed(info));
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting) {
    super.onStartInputView(info, restarting);
    inputViewActive = true;
    sensitive = isSensitive(info);
    locked = isLocked();
    searching = false;
    syncComposition(info);
    recordClipboard();
    hideSystemImeBar();
    if (root != null && !(restarting && goOn(info))) {
      showLetters(true);
    } else {
      applyWindowTheme();
    }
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

  @Override
  public void onWindowHidden() {
    imeBarHidden = false;
    super.onWindowHidden();
  }

  /**
   * Since Android 15 the phone draws its own back and keyboard-switch buttons over the bottom of the
   * keyboard, exactly where the globe and the microphone sit (iOS has no such buttons). Tapping the
   * microphone switched keyboards. The IME may hide that bar (captionBar insets);
   * Android brings it back with the window, so it is hidden once per window session.
   */
  private void hideSystemImeBar() {
    if (android.os.Build.VERSION.SDK_INT < 35 || imeBarHidden) return;
    Window window = getWindow().getWindow();
    WindowInsetsController bars = window == null ? null : window.getInsetsController();
    if (bars != null) {
      bars.hide(WindowInsets.Type.captionBar());
      imeBarHidden = true;
    }
  }

  @Override
  public void keyboardPicker() {
    endDictation();
    getSystemService(InputMethodManager.class).showInputMethodPicker();
  }

  private boolean suggestionsEnabled() {
    return settings.enabled("suggestions", true);
  }

  /** The strip holds suggestions and the clipboard button; it goes away only with both off. */
  private boolean stripEnabled() {
    return suggestionsEnabled() || clipboardAllowed() || pinyin.enabled();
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

  /** Whether this is no field at all, but a view that one cannot type into. */
  private static boolean saysNothing(EditorInfo info) {
    return info != null && info.inputType == InputType.TYPE_NULL && info.imeOptions == EditorInfo.IME_NULL;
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

  /**
   * @param time when it was copied, or 0 if Android does not tell
   * @param secret whether the app that copied it marks it as sensitive, as password managers do
   */
  private record CopiedText(String text, String key, long time, boolean secret) {}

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
      return new CopiedText(text, stamp > 0 ? "t" + stamp : "h" + text.hashCode(), stamp, secret);
    } catch (RuntimeException refused) {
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
   * Adds a new copy to the list. Copies made while a private field is being edited or the phone is locked are skipped
   * and marked seen, so they are not added later from another field either. A field stays the one that is edited also
   * while the keyboard is hidden, until the user goes to another one or to another app; see {@link #forgetfulApp}.
   */
  private void recordClipboard() {
    if (!settings.enabled("clipboard_suggest", true)) return;
    CopiedText copied = readClipboard();
    if (copied == null) return;
    EditorInfo info = getCurrentInputEditorInfo();
    boolean whileLocked = isLocked() || copied.time() > 0 && copied.time() <= copiedLocked;
    boolean privateField = whileLocked || isSensitive(info) || forgetful(info) || forgetfulApp != null;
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

  /** Something was copied, or may have been while no field was open. */
  private void clipChanged() {
    recordClipboard();
    refreshStrip();
  }

  /** Shows in the strip what belongs there now, and makes room for it. */
  private void refreshStrip() {
    if (keyboard == null) return;
    // An empty, non-null value shows the clipboard symbol in the middle of the idle strip.
    String clip = clipboardAllowed() ? "" : null;
    boolean privateField = !inputViewActive || searching || privateEditor(getCurrentInputEditorInfo());
    // With suggestions off the strip stays idle while typing, so the clipboard button never leaves.
    boolean words = !privateField && suggestionsEnabled();
    keyboard.setSuggestionStrip(stripEnabled());
    keyboard.showSuggestions(words ? shown : CompositionSession.Suggestions.NONE, clip);
    keyboard.showCandidates(pinyin.enabled(), privateField ? List.of() : candidates);
    applyHeight();
  }

  /** Makes the letters as high as the board and what stands above it need. */
  private void applyHeight() {
    if (keyboard == null || keyboard.getParent() == null) return;
    int board = boardHeight(), wanted = board + extraHeight(board);
    ViewGroup.LayoutParams size = keyboard.getLayoutParams();
    if (size.height != wanted) {
      size.height = wanted;
      keyboard.setLayoutParams(size);
    }
  }

  /**
   * An open accent popup may borrow room above the board. The app is not told about it, so that nothing jumps there.
   */
  @Override
  public void onComputeInsets(Insets insets) {
    super.onComputeInsets(insets);
    if (searching || keyboard == null || keyboard.getParent() != root) return;
    int board = boardHeight();
    int reserved = board + (keyboard.stripVisible() ? stripPixels(board) : 0);
    int borrowed = keyboard.getLayoutParams().height - reserved;
    if (borrowed > 0) {
      insets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE;
      insets.contentTopInsets += borrowed;
      insets.visibleTopInsets += borrowed;
    }
  }

  private void updateShift() {
    // In the emoji search Shift is the user's alone.
    if (keyboard != null && !searching) keyboard.autoShift(capitalsAtCursor());
  }

  /** Decode class and variation together. The same variation bits mean different things for numbers and text. */
  private enum Field {
    UNSPECIFIED, TEXT, EMAIL, URL, TEXT_PASSWORD, PIN, OTHER;

    static Field of(int type) {
      int variant = type & InputType.TYPE_MASK_VARIATION;
      return switch (type & InputType.TYPE_MASK_CLASS) {
        case InputType.TYPE_NULL -> UNSPECIFIED;
        case InputType.TYPE_CLASS_NUMBER -> variant == InputType.TYPE_NUMBER_VARIATION_PASSWORD ? PIN : OTHER;
        case InputType.TYPE_CLASS_TEXT -> switch (variant) {
          case InputType.TYPE_TEXT_VARIATION_URI -> URL;
          case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> EMAIL;
          case InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
              InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> TEXT_PASSWORD;
          default -> TEXT;
        };
        default -> OTHER;
      };
    }

    boolean acceptsLetters() {
      return this == TEXT || this == UNSPECIFIED || this == URL;
    }

    boolean secret() {
      return this == TEXT_PASSWORD || this == PIN;
    }

    /** Where the user's shortcuts may be written out: also in an address, but never in a password or a number. */
    boolean expandsShortcuts() {
      return acceptsLetters() || this == EMAIL;
    }
  }

  /** Whether the next letter is a capital one, as the app sees it. */
  private boolean capitalsAtCursor() {
    EditorInfo info = getCurrentInputEditorInfo();
    InputConnection ic = getCurrentInputConnection();
    return info != null
        && !searching
        && !sensitive
        && !pinyin.enabled()
        && Field.of(info.inputType) != Field.EMAIL
        && ic != null
        && settings.enabled("auto_caps", true)
        && ic.getCursorCapsMode(info.inputType) != 0;
  }

  @Override
  public void onFinishInputView(boolean finishingInput) {
    swiping.settle();
    swiping.cancel();
    endDictation();
    inputViewActive = false;
    mainHandler.removeCallbacks(lockWatch);
    if (composition != null) composition.done();
    if (pinyin != null) pinyin.finish();
    if (memory != null) memory.save();
    search(false);
    query.clear();
    if (keyboard != null) {
      keyboard.showSuggestions(CompositionSession.Suggestions.NONE, null);
      keyboard.setFieldLayout(false, false);
      keyboard.startEditor(false, false, true, "", false);
    }
    super.onFinishInputView(finishingInput);
  }

  /** Whether Vietnamese Telex should compose in a field with this Android {@code inputType}. */
  public static boolean telexAllowed(int inputType, boolean searching) {
    // Editors with TYPE_NULL can still display the full keyboard, for example a terminal.
    return !searching && Field.of(inputType).acceptsLetters();
  }

  /** Sets the typing core up for a field, and tells whether it composes words there. */
  private boolean correctionAllowed(EditorInfo info) {
    String language = settings.language();
    boolean vietnameseKeys = "vi".equals(language);
    boolean words = info != null && !locked && !searching && prose(info);
    boolean automatic = !locked && (info == null || helped(info.inputType));
    boolean correct = settings.enabled("autocorrect", true);
    boolean suggest = suggestionsEnabled();
    learns = words && !forgetful(info) && settings.enabled("learn_typing", true);
    memory.words.setLanguage(language);

    composition.setReplacementsAllowed(
        info != null && !locked && !searching && Field.of(info.inputType).expandsShortcuts());
    composition.setKeyAreas(
        !locked && !searching && swipeAllowed(info) && settings.enabled("dynamic_targets", true));
    composition.setAutocorrect(correct && (words || !vietnameseKeys));
    composition.setLearner(learns ? memory : null);
    composition.setTelex(vietnameseKeys);
    composition.setVietnameseMode(settings.vietnameseMode());
    composition.setApostrophes(LanguageProfile.of(language).apostrophes());
    composition.setAutoTone(automatic && settings.enabled("vi_auto_marks", false));
    composition.setPredictions(automatic && suggest);
    offersEmoji = suggest && words;
    // Queue the smaller emoji table first so it can be used while the dictionaries load.
    if (offersEmoji) models.emoji(language);
    boolean active = vietnameseKeys ? info != null && telexAllowed(info.inputType, searching)
                                    : words && (correct || suggest);
    if (active) {
      models.next(language);
      prepareSwipes();
    }
    return active;
  }

  static boolean prose(EditorInfo info) {
    return Field.of(info.inputType) == Field.TEXT && helped(info.inputType);
  }

  /** Manual accents still work in a URL or a field that opts out of suggestions. */
  public static boolean helped(int inputType) {
    if (Field.of(inputType) == Field.URL) return false;
    int mask = InputType.TYPE_MASK_CLASS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
    return (inputType & mask) != (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
  }

  @Override
  public void onUpdateSelection(
      int oldStart, int oldEnd, int newStart, int newEnd, int candidatesStart, int candidatesEnd) {
    super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
    if (speech != null && speech.active()) followDictation(newStart, newEnd, candidatesEnd);
    composition.selectionChanged(newStart, newEnd, candidatesEnd);
    pinyin.selectionChanged(newStart, newEnd, candidatesEnd);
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
    if (pinyin.enabled()) {
      lastSpace = 0;
      pinyin.type(value);
      return;
    }
    if (!value.equals(" ")) lastSpace = 0;
    else if (doubleSpacePeriod()) return;
    composition.type(value, x, y);
  }

  /** Makes sure that words are composed the way of the typing language. */
  private void followLanguage() {
    EditorInfo info = getCurrentInputEditorInfo();
    String language = settings.language();
    boolean wantTelex = language.equals("vi");
    boolean wantApostrophes = LanguageProfile.of(language).apostrophes();
    if (!language.equals(Languages.CHINESE) && pinyin.enabled()
        || composition.isTelex() != wantTelex
        || composition.vietnameseMode() != settings.vietnameseMode()
        || composition.isApostrophes() != wantApostrophes
        || (wantTelex && !composition.isEnabled() && info != null && telexAllowed(info.inputType, false)))
      syncComposition(info);
  }

  // ---- Swipes ----

  /** Loads the words of at most two typing languages (the active one first). */
  private void prepareSwipes() {
    if (!settings.enabled("swipe", true)) return;
    List<String> languages = new ArrayList<>(settings.languages());
    languages.remove(settings.language());
    // Its word list is a large one, so it only loads for who types Chinese now.
    languages.remove(Languages.CHINESE);
    languages.add(0, settings.language());
    if (languages.size() > 2) languages = List.copyOf(languages.subList(0, 2));
    swiping.prepare(languages);
  }

  /** Words can be swiped wherever words are typed: not in passwords, addresses and the emoji search. */
  static boolean swipeAllowed(EditorInfo info) {
    if (info == null) return false;
    Field field = Field.of(info.inputType);
    return field == Field.TEXT || field == Field.UNSPECIFIED;
  }

  @Override
  public boolean swipes() {
    return !searching
        && !locked // Swipes are read with the learned words too.
        && settings.enabled("swipe", true)
        && (pinyin.enabled() || !settings.language().equals(Languages.CHINESE))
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
    // For Chinese the strip holds texts, which are looked up once the finger lifts.
    if (keyboard == null || pinyin.enabled()) return;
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
          if (pinyin.enabled()) {
            pinyin.swipe(found.words().get(0).text());
            return;
          }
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
    String typed = pinyin.enabled() ? pinyin.keys() : composition.typedKeys(), before = composition.before();
    if (next == null || typed == null) return null;
    List<String> words = composition.expected();
    if (next != expectedBy || words != expectedWords || !before.equals(expectedAfter)) {
      expected = next.expect(before, words);
      expectedBy = next;
      expectedWords = words;
      expectedAfter = before;
    }
    return next.after(typed, expected, memory.words.own(settings.language()));
  }

  static boolean sentences(EditorInfo info) {
    if (info == null) return false;
    Field field = Field.of(info.inputType);
    return field == Field.TEXT || field == Field.TEXT_PASSWORD;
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
    // Only a word can end so, and only if the first space still stands there.
    if (before == null || before.length() < 2) return false;
    if (before.charAt(1) != ' ' || !Character.isLetterOrDigit(before.charAt(0))) return false;
    finishWord();
    ic.deleteSurroundingText(1, 0);
    ic.commitText(". ", 1);
    lastSpace = 0;
    return true;
  }

  static boolean isSensitiveInputType(int inputType) {
    return Field.of(inputType).secret();
  }

  private static boolean isSensitive(EditorInfo info) {
    return info != null && isSensitiveInputType(info.inputType);
  }

  /**
   * Blurs what shows through the keyboard, and only that (FLAG_BLUR_BEHIND, Android's older way,
   * would blur the whole app). Off when the system disables cross-window blur, and while an accent
   * popup enlarges a window without a strip, since the room above the board would show as a blurred
   * band. Liquid Glass keeps it on even then: its clear board barely differs from that band, while
   * dropping the blur would flash the whole board opaque for every accent popup.
   */
  private void applyWindowTheme() {
    Window window = getWindow().getWindow();
    if (window == null) return;
    WindowManager.LayoutParams attributes = window.getAttributes();
    attributes.flags &= ~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
    attributes.setBlurBehindRadius(0);
    window.setAttributes(attributes);
    WindowManager wm = getSystemService(WindowManager.class);
    boolean blur =
        wm != null
            && wm.isCrossWindowBlurEnabled()
            && (!popupVisible || settings.liquidGlass() || (keyboard != null && keyboard.stripVisible()));
    // Rounded at the top only: extend the RoundRect outline below the bottom edge so Android's
    // cross-window blur clips smoothly to the top corners while staying square at the bottom.
    final int radius =
        KeyboardLayoutMetrics.surfaceRadiusPixels(
            width(), boardHeight(), settings.showsNumberRow(), KeyboardLayoutMetrics.landscape(getResources()));
    boolean dark = settings.dark(getResources());
    boolean liquid = settings.liquidGlass();
    int themeKey =
        ((blur ? 1 : 0) << 24)
            | ((dark ? 1 : 0) << 25)
            | ((liquid ? 1 : 0) << 26)
            | (radius & 0x00FFFFFF);
    if (!hasThemeKey || themeKey != lastThemeKey) {
      hasThemeKey = true;
      lastThemeKey = themeKey;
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
      int blurDp = liquid ? 30 : 36;
      window.setBackgroundBlurRadius(blur ? Math.round(blurDp * density) : 0);
    }
    if (keyboard != null) keyboard.setBlurred(blur);
    if (root != null)
      root.setFoot(
          KeyboardProofView.footColor(KeyboardProofView.boardTint(dark, blur && liquid, blur), dark));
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
    if (root != null) root.updatePadding();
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
    if (child instanceof ClipboardPanel || child instanceof CandidatePanel) {
      int board = boardHeight();
      wanted = board + stripPixels(board);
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
    if (subtype != null && settings.followAndroid(subtype.getLanguageTag())) {
      syncComposition(getCurrentInputEditorInfo());
      updateShift();
    }
  }

  /**
   * Brings the letters back, below a search field while an emoji is searched for.
   *
   * @param reset whether they begin anew, as for another field
   */
  private void showLetters(boolean reset) {
    if (root == null) return;
    boolean reuse =
        !searching
            && keyboard != null
            && keyboard.getParent() == root
            && root.getChildCount() == 1;
    int height = boardHeight();
    if (!reuse) {
      root.removeAllViews();
      searchPanel = null;
      if (searching) {
        searchPanel = new EmojiSearchPanel(this, settings, this::showEmoji, () -> {
          query.clear();
          showEmoji();
        }, this::takeFound);
        root.addView(searchPanel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        updateEmojiResults();
      }
      if (keyboard == null) {
        keyboard = new KeyboardProofView(this);
        keyboard.setOutput(this);
      } else if (keyboard.getParent() instanceof ViewGroup earlier) earlier.removeView(keyboard);
    }
    keyboard.setSuggestionStrip(stripEnabled());
    keyboard.setImeBoardPixels(height, compactLandscape());
    memory.attach(keyboard, compactLandscape());
    int wanted = height + extraHeight(height);
    if (reuse) {
      ViewGroup.LayoutParams lp = keyboard.getLayoutParams();
      if (lp.height != wanted) {
        lp.height = wanted;
        keyboard.setLayoutParams(lp);
      }
    } else {
      root.addView(keyboard, new LinearLayout.LayoutParams(-1, wanted));
    }
    applyWindowTheme();
    if (reset) {
      EditorInfo info = getCurrentInputEditorInfo();
      keyboard.setFieldLayout(addressKeys(info), searching);
      keyboard.startEditor(
          capitalsAtCursor(),
          numpad(info),
          privateEditor(info),
          EnterKey.label(info, searching),
          EnterKey.primary(info, searching));
    }
    refreshStrip();
  }

  private KeyboardLayoutMetrics.NumpadMode numpad(EditorInfo info) {
    return KeyboardLayoutMetrics.numpadMode(info == null ? InputType.TYPE_CLASS_TEXT : info.inputType, searching);
  }

  /** Whether the letters come with the keys of addresses and passwords. */
  private boolean addressKeys(EditorInfo info) {
    if (searching || info == null) return false;
    Field field = Field.of(info.inputType);
    return field == Field.EMAIL || field == Field.TEXT_PASSWORD;
  }

  private int stripPixels(int board) {
    return Math.round(board * KeyboardProofView.STRIP / boardUnits());
  }

  /** The strip's height; without a strip, an open accent popup borrows the same room. */
  private int extraHeight(int board) {
    if (popupVisible || (!searching && keyboard != null && keyboard.stripVisible())) return stripPixels(board);
    // EmojiSearchPanel already gives the margin above the top row; drop the board's own top gap.
    return searching ? -Math.round(board * KeyboardProofView.TOP_GAP / boardUnits()) : 0;
  }

  @Override
  public void text(String value) {
    endDictation();
    lastSpace = 0;
    if (searching) {
      query.type(value, settings.language().equals("vi"), settings.vietnameseMode());
      updateEmojiResults();
      return;
    }
    finishWord();
    editor.commit(value);
  }

  @Override
  public void backspace() {
    if (!searching) composition.backspace();
  }

  /** Resolve any pending swipe before a command changes the text or the selection. */
  private void finishGesture() {
    endDictation();
    lastSpace = 0;
    swiping.settle();
  }

  @Override
  public void delete() {
    finishGesture();
    if (searching) {
      query.delete(foundByKeys);
      updateEmojiResults();
      return;
    }
    if (getCurrentInputConnection() == null) return;
    if (editor.hasSelection()) {
      finishWord();
      editor.commit("");
    } else if (pinyin.enabled() ? !pinyin.delete() : !composition.delete()) {
      String prefix = sensitive ? "" : editor.before(512);
      if (prefix.isEmpty()) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
      else editor.deleteBefore(prefix.length() - removeLast(prefix).length());
    }
  }

  @Override
  public void deleteWord() {
    if (searching || sensitive || getCurrentInputConnection() == null) {
      delete();
      return;
    }
    finishGesture();
    finishWord();
    if (editor.hasSelection()) {
      editor.commit("");
      return;
    }
    String prefix = editor.before(64);
    if (prefix.isEmpty()) delete();
    else editor.deleteBefore(wordDeletionLength(prefix));
  }

  /** Include trailing spaces. For punctuation or emoji, take just the preceding grapheme. */
  public static int wordDeletionLength(String prefix) {
    int end = prefix.length();
    while (end > 0 && Character.isWhitespace(prefix.codePointBefore(end))) end = prefix.offsetByCodePoints(end, -1);
    int start = end;
    while (start > 0 && Character.isLetterOrDigit(prefix.codePointBefore(start)))
      start = prefix.offsetByCodePoints(start, -1);
    if (start == end) start = removeLast(prefix.substring(0, end)).length();
    return prefix.length() - start;
  }

  @Override
  public void shiftCheck() {
    updateShift();
  }

  @Override
  public void pick(String value) {
    finishGesture();
    if (searching) return;
    // The clipboard button comes without a word.
    if (value != null) {
      if (!composition.pick(value)) composition.pickPrediction(value);
      return;
    }
    locked = isLocked();
    if (clipboardAllowed()) showClipboard();
  }

  @Override
  public void pickCandidate(PinyinDecoder.Candidate value) {
    endDictation();
    pinyin.pick(value);
  }

  /** All that the pinyin may stand for, in place of the keys and as tall as they are with the strip. */
  @Override
  public void showAllCandidates() {
    if (root == null || keyboard == null || candidates.isEmpty()) return;
    int board = boardHeight(), height = board + stripPixels(board);
    CandidatePanel panel =
        new CandidatePanel(
            this,
            settings.dark(getResources()),
            settings.liquidGlass(),
            settings.blurActive(),
            value -> {
              pinyin.pick(value);
              if (!pinyin.composing()) showLetters(true);
            },
            () -> showLetters(true));
    panel.show(candidates);
    root.removeAllViews();
    root.addView(panel, new LinearLayout.LayoutParams(-1, height));
  }

  @Override
  public void pickEmoji() {
    finishGesture();
    String emoji = searching ? null : composition.pickEmoji();
    if (emoji != null) rememberEmoji(emoji);
  }

  /** The clipboard list in place of the keys, as tall as the keys and strip so nothing jumps. */
  private void showClipboard() {
    if (root == null || keyboard == null) return;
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
    finishWord();
    if (popupVisible) {
      popupVisible = false;
      applyWindowTheme();
    }
    int board = boardHeight();
    int height = board + stripPixels(board);
    root.removeAllViews();
    boolean blurred = settings.blurActive();
    ClipboardPanel panel =
        new ClipboardPanel(
            this,
            settings.dark(getResources()),
            blurred && settings.liquidGlass(),
            blurred,
            history,
            new ClipboardPanel.Actions() {
              @Override
              public void paste(String text) {
                editor.commit(text);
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

  /** What a reader takes for one character, such as an emoji of several signs. */
  private static final Pattern CHARACTER = Pattern.compile("\\X");

  /** The text without its last character. */
  public static String removeLast(String value) {
    Matcher matcher = CHARACTER.matcher(value);
    int last = 0;
    while (matcher.find()) last = matcher.start();
    return value.substring(0, last);
  }

  @Override
  public void enter() {
    finishGesture();
    if (searching) {
      showEmoji();
      return;
    }
    if (pinyin.enter()) return; // As on iOS, this Return only leaves the pinyin as it is.
    composition.enter();
    EditorInfo info = getCurrentInputEditorInfo();
    InputConnection ic = getCurrentInputConnection();
    if (info == null || ic == null) return;
    if (EnterKey.acts(info)) ic.performEditorAction(EnterKey.action(info));
    else ic.commitText("\n", 1);
  }

  @Override
  public void emoji() {
    endDictation();
    swiping.settle();
    if (sensitive || locked) return;
    finishWord();
    query.clear();
    showEmoji();
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  /** Searches on a thread of its own, so that neither a key nor the panel waits for it. Only the last search counts. */
  private void findEmoji(Consumer<EmojiCatalog.Found> taker) {
    String text = query.text(), typed = query.typed();
    int search = ++emojiSearch;
    found = null;
    if (emojiWork.isShutdown()) return;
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

  /** Searches for what stands in the field above the letters, and shows what that finds. */
  private void updateEmojiResults() {
    EmojiSearchPanel panel = searchPanel;
    if (!searching || panel == null) return;
    if (query.text().isEmpty()) foundByKeys = false;
    panel.showQuery(shownQuery());
    findEmoji(result -> {
      if (searching && searchPanel == panel) panel.show(result);
    });
  }

  /** An emoji that a search found goes into the app's field, and the letters come back. */
  private void takeFound(EmojiCatalog.Entry entry) {
    editor.commit(entry.emoji);
    rememberEmoji(entry.emoji);
    returnFromEmoji();
  }

  private void returnFromEmoji() {
    query.clear();
    search(false);
    composition.reset(correctionAllowed(getCurrentInputEditorInfo()));
    pinyin.open(chineseAllowed(getCurrentInputEditorInfo()));
    showLetters(true);
  }

  /**
   * Whether an emoji that is chosen in a field becomes a recent one: not in a password or an address, and not where an
   * app wants no suggestions or asks not to learn.
   */
  static boolean remembersEmoji(EditorInfo info) {
    return swipeAllowed(info) && helped(info.inputType) && !forgetful(info);
  }

  /** The catalog may still be loading, so remember this choice off the UI thread. */
  private void rememberEmoji(String emoji) {
    if (!locked && remembersEmoji(getCurrentInputEditorInfo()) && !emojiWork.isShutdown())
      emojiWork.execute(() -> EmojiCatalog.get(this).remember(settings, emoji));
  }

  /** The emoji panel in place of the letters, with what a search has found if there was one. */
  private void showEmoji() {
    if (root == null) return;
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
            !forgetful(getCurrentInputEditorInfo()),
            blank ? "" : shownQuery(),
            query::clear,
            value -> {
              editor.commit(value);
              rememberEmoji(value);
              if (settings.enabled("emoji_return", false)) {
                query.clear();
                search(false);
                syncComposition(getCurrentInputEditorInfo());
                showLetters(true);
              }
            },
            this::delete,
            this::returnFromEmoji,
            () -> {
              finishWord();
              composition.reset(false);
              pinyin.open(false);
              search(true);
              showLetters(true);
            },
            () -> {
              returnFromEmoji();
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
      Toast.makeText(this, R.string.no_dictation_field, Toast.LENGTH_SHORT).show();
      return;
    }
    if (!settings.enabled("dictation", true)) {
      Toast.makeText(this, R.string.dictation_disabled, Toast.LENGTH_SHORT)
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
    finishWord();
    dictationPlace();
    if (key.isEmpty()) dictateByPhone(List.of());
    else {
      speech = online;
      List<String> languages = spokenLanguages();
      boolean correct = settings.enabled(OnlineDictation.CORRECT, true)
          && OnlineDictation.supportsCorrections(languages.get(0));
      boolean goOn = correct && dictateOn();
      dictatedLast = "";
      online.start(key, languages, correct, goOn);
    }
  }

  /**
   * Takes up the text of the last dictation if it still stands right before the cursor, so that
   * "Jimmy, not Gemini" can correct it after the microphone was off.
   */
  private boolean dictateOn() {
    InputConnection ic = getCurrentInputConnection();
    int length = dictatedBefore();
    if (ic == null || length == 0 || !online.canGoOn()) return false;
    ExtractedText all = ic.getExtractedText(new ExtractedTextRequest(), 0);
    if (all == null || all.selectionStart != all.selectionEnd) return false;
    if (all.selectionEnd < 0 || all.startOffset < 0) return false; // It has no cursor, or does not say where.
    int end = all.startOffset + all.selectionEnd;
    if (end < length || !ic.setComposingRegion(end - length, end)) return false;
    dictated = dictatedLast;
    dictationBefore = dictatedAfter;
    dictationCaps = dictatedCaps;
    ic.setComposingText(new SpannableString(dictated), 1); // Without the underline.
    return true;
  }

  /**
   * How much of the text right before the cursor is that of the last online dictation, or 0 if something else stands
   * there. A space typed after it does not matter and counts as well.
   */
  private int dictatedBefore() {
    int length = dictatedLast.length();
    if (length == 0) return 0;
    String before = editor.before(length + 1);
    if (before.equals(dictatedLast + " ")) return length + 1;
    return before.endsWith(dictatedLast) ? length : 0;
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
      Toast.makeText(this, R.string.recognizer_missing, Toast.LENGTH_SHORT).show();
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
    startActivity(new Intent(this, MicPermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }

  /** Ends dictation at once. What it has written so far stays as it is. */
  private void endDictation() {
    if (speech == null || !speech.active()) return;
    speech.cancel();
    editor.finish();
    forgetDictation();
    showDictation(null);
  }

  /**
   * What was dictated belongs to the text field that it went to. The next one gets neither the text nor what stood
   * around it, and nothing of it goes to Google again.
   */
  private void forgetDictation() {
    dictated = dictatedLast = "";
    dictationBefore = dictatedAfter = "";
    online.forget();
  }

  /** @param text what dictation is at, or null once it is over */
  private void showDictation(String text) {
    if (keyboard == null) return;
    keyboard.setDictation(text);
    applyHeight();
  }

  private void dictationError(int error) {
    // Where the keyboard may listen, it is the recognizer that may not. Asked for the microphone again, the keyboard
    // would only begin anew, on and on.
    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS && !mayListen()) {
      askMicrophone();
      return;
    }
    int message =
        switch (error) {
          case SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.nothing_heard;
          case SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER,
              SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> R.string.recognizer_connection;
          case SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.recognizer_busy;
          case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
              R.string.speech_language_unavailable;
          default -> R.string.speech_error;
        };
    Toast.makeText(this, getString(message, error), Toast.LENGTH_SHORT).show();
  }

  @Override
  public void next() {
    endDictation(); // It listens for the language of before.
    swiping.settle();
    List<String> languages = settings.languages();
    if (languages.size() < 2) {
      switchToNextInputMethod(false);
      return;
    }
    String code = languages.get((languages.indexOf(settings.language()) + 1) % languages.size());
    settings.setLanguage(code);
    syncComposition(getCurrentInputEditorInfo());
    updateShift(); // Pinyin takes no capitals, so the one that was due here would stand alone in the text.
    if (keyboard != null) keyboard.showLanguage(Languages.get(code).name());
  }

  @Override
  public void popup(boolean visible) {
    if (popupVisible == visible) return;
    popupVisible = visible;
    if (keyboard != null && keyboard.getParent() == root) {
      applyHeight();
      applyWindowTheme();
    }
  }

  @Override
  public void cursor(int columns, int rows) {
    finishGesture();
    if (searching || getCurrentInputConnection() == null) return;
    finishWord();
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
