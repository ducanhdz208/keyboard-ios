// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import android.content.Context;
import android.graphics.*;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import hu.keyboard.proof.chinese.CandidateRow;
import hu.keyboard.proof.chinese.PinyinDecoder;
import hu.keyboard.proof.EnterKey;
import hu.keyboard.proof.KeyboardService;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.Languages;
import hu.keyboard.proof.R;
import hu.keyboard.proof.clipboard.ClipboardPanel;
import hu.keyboard.proof.emoji.EmojiCatalog;
import hu.keyboard.proof.swipe.SwipePath;
import hu.keyboard.proof.swipe.SwipeTrail;
import hu.keyboard.proof.typing.KeyAreas;
import hu.keyboard.proof.typing.KeyTargets;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.TapHabit;
import hu.keyboard.proof.ui.LiquidGlass;

/** Draws the keys, and tells the service behind it what the fingers on them mean. */
public final class KeyboardProofView extends View {
  private static final float W = 1179, PANEL_TOP = 1650, ROW = 162, H = PANEL_TOP + KeyboardLayoutMetrics.BOARD_UNITS;
  /** The suggestion strip above the board; it also uses the board's top margin below it. */
  public static final float STRIP = 58;
  /** From the top of the board, below the strip, to its first keys. */
  public static final float TOP_GAP = 78;
  /** Height the optional number row adds: square keys as wide as the letter keys plus a row gap. */
  static final float NUMBER_ROW = 130;
  /** Height of the four letter rows in layout units; the number row adds {@link #NUMBER_ROW}. */
  static final float BOARD_UNITS = KeyboardLayoutMetrics.BOARD_UNITS;
  /** Compact board height in phone landscape (no bottom globe/mic bar below row 3). */
  static final float LANDSCAPE_BOARD_UNITS = KeyboardLayoutMetrics.LANDSCAPE_BOARD_UNITS;
  /** Design-space bottom edge in phone landscape (58 units below row 3 at 2346, clearing gesture nav). */
  static final float LANDSCAPE_BOTTOM = PANEL_TOP + LANDSCAPE_BOARD_UNITS;
  /** Tighter letter tracking for suggestion words to match iOS strip typography. */
  private static final float STRIP_LETTER_SPACING = -0.039f;

  /** Room between the letters of words on keys (123, the name of an action, the language), as on iOS. */
  private static final float LABEL_LETTER_SPACING = 0.045f;
  /** Nominal radius of the top-left and top-right continuous corners in 1179-unit design space. */
  static final float SURFACE_RADIUS = 86;
  private static final Set<String> ICON_KEYS =
      Set.of("shift", "delete", "return", "space", "emoji", "globe");
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Map<String, List<Key>> states = new HashMap<>(), pages = new HashMap<>();
  private final List<Key> numberRowKeys = new ArrayList<>();
  private final KeyboardSettings settings;
  private final android.content.SharedPreferences.OnSharedPreferenceChangeListener
      settingsListener =
          (prefs, key) -> {
            if (Looper.myLooper() == Looper.getMainLooper()) invalidate();
            else post(this::invalidate);
          };

  /** Carries out what the keys say. What is not overridden does nothing. */
  public interface Output {
    /**
     * A letter or a sign was typed.
     *
     * @param x where the finger was, in units of the layout: from the left edge, and {@code y} from the top of the board
     */
    default void key(String value, int x, int y) {
      text(value);
    }

    /** The same for those who do not ask where the finger was. */
    default void text(String value) {}

    /** Deletes one character: once for a tap on Backspace, then on and on while it is held. */
    default void delete() {}

    /** Backspace was pressed, before the first {@link #delete} of it. */
    default void backspace() {}

    default void enter() {}

    default void emoji() {}

    /** The globe was tapped: the next typing language, please. */
    default void next() {}

    /** Moves the text cursor by whole characters and lines; negative is left and up. */
    default void cursor(int columns, int rows) {}

    /** The accents of a key open or close. They may need room above the board. */
    default void popup(boolean visible) {}

    /** Backspace has been held for a while. */
    default void deleteWord() {
      delete();
    }

    /** A suggestion strip slot was tapped; null (the idle middle) opens the clipboard list. */
    default void pick(String value) {}

    /** One of the texts that pinyin may stand for was tapped. */
    default void pickCandidate(PinyinDecoder.Candidate value) {}

    /** All of them are to be shown. */
    default void showAllCandidates() {}

    /** The emoji on the right of the strip was tapped. */
    default void pickEmoji() {}

    /** Something was typed that may be followed by a capital. */
    default void shiftCheck() {}

    /** The microphone was tapped, or the strip while it shows what dictation is at. */
    default void dictate() {}

    /** The globe was held. */
    default void keyboardPicker() {}

    /** Whether a finger that slides from a letter swipes a word here. */
    default boolean swipes() {
      return false;
    }

    /** A finger has begun to swipe a word. */
    default void swipeStarted() {}

    /**
     * The swipe goes on.
     *
     * @param stretch how much higher the keys are drawn than in the coordinates of the path
     * @param capital whether the word gets a capital, {@code capitals} whether it is all capitals
     */
    default void swipeMoved(SwipePath path, float stretch, boolean capital, boolean capitals) {}

    /** The finger lifted, and the word is done. */
    default void swiped(SwipePath path, float stretch, boolean capital, boolean capitals) {}

    /** The system took the touch away in the middle of a swipe. */
    default void swipeCancelled() {}

    /** Which letters fit next in the word being typed; null keeps the plain key areas. */
    default NextKeys.Odds nextLetters() {
      return null;
    }
  }

  /** Until somebody listens, the keys only move. */
  private Output output = new Output() {};
  /** What the field is: a password or a number, and whether the strip, address keys or the emoji search go with it. */
  private boolean privateEditor, numericEditor, stripShown, addressKeys, emojiSearch;
  private Enter enter = new Enter("", false);
  private LanguageName languageName;

  /**
   * What the return key shows: an icon of {@link EnterKey}, the name that the app gives it, or nothing special.
   *
   * @param primary whether it is what one mainly does here. Such a key is blue with white on it, as on iOS.
   */
  private record Enter(String label, boolean primary) {
    Enter {
      if (label == null) label = "";
    }

    boolean blue() {
      return primary && !label.isEmpty();
    }
  }

  /** The typing language, whose name stands on the space bar for a moment after a change, and when it is gone again. */
  private record LanguageName(String text, long end) {}

  private static final long NAME_STAYS_MS = 1300, NAME_FADES_MS = 300;
  /** The height that the service has given the board, or 0. */
  private float imeBoardPixels;
  private Boolean landscapeOverride;
  private CompositionSession.Suggestions suggestions = CompositionSession.Suggestions.NONE;
  /** Not null while the strip has the clipboard button. */
  private String clipPreview;
  /** What dictation is at, or null. */
  private String dictation;
  private boolean blurred;
  /** Whether letters are pinyin here; the keys of signs then have the Chinese ones. */
  private boolean chinese;
  /** What the pinyin may stand for, in a row that a finger can move. */
  private final CandidateRow candidates;
  /** The place of the strip under the finger, or -1. */
  private int stripSlot = -1;
  private int deleteRepeats;

  public void setSuggestionStrip(boolean shown) {
    stripShown = shown;
    invalidate();
  }

  private boolean compactLandscape() {
    if (landscapeOverride != null) return landscapeOverride;
    return KeyboardLayoutMetrics.compactLandscape(getResources());
  }

  /**
   * The strip keeps its room for the whole field, as on iOS, so the keyboard never jumps between
   * words. Sensitive editors and emoji search have none. Phone landscape hides the idle/clipboard
   * strip to keep vertical space compact.
   */
  public boolean stripVisible() {
    if (privateEditor || emojiSearch) return false;
    if (compactLandscape()) {
      if (numericEditor) return false;
      return dictation != null
          || (stripShown && (!suggestions.equals(CompositionSession.Suggestions.NONE) || !candidates.isEmpty()));
    }
    return dictation != null || stripShown;
  }

  /** Whether Android blurs what is behind the window right now. */
  public void setBlurred(boolean value) {
    if (blurred != value) {
      blurred = value;
      invalidate();
    }
  }

  /** Liquid Glass tints apply only while the window really blurs what is behind it. */
  private boolean glass() {
    return blurred && settings.liquidGlass();
  }

  // Liquid Glass: a translucent board whose keys replace it rather than stack on it, so each key lies
  // straight on the blurred app and keeps its colour (deep purple over a purple chat) instead of a
  // flat grey. Light glass stays light over dark apps; dark glass is a near-black veil.
  static final int GLASS_BOARD_LIGHT = 0x94f2f2f5, GLASS_BOARD_DARK = 0x990a0a0c;
  static final int GLASS_FILL_LIGHT = 0xc4ffffff, GLASS_FILL_DOWN_LIGHT = 0xc4cfd0d5;
  static final int GLASS_FILL_DARK = 0xa8464649, GLASS_FILL_DOWN_DARK = 0xb86c6c70;

  /** Fill of a Liquid Glass key, field, pill or card. */
  public static final PorterDuffXfermode REPLACE = new PorterDuffXfermode(PorterDuff.Mode.SRC);

  public static int glassFill(boolean dark) {
    return dark ? GLASS_FILL_DARK : GLASS_FILL_LIGHT;
  }

  static int glassFillDown(boolean dark) {
    return dark ? GLASS_FILL_DOWN_DARK : GLASS_FILL_DOWN_LIGHT;
  }

  public static int boardTint(boolean dark, boolean glass, boolean blurred) {
    if (glass) return dark ? GLASS_BOARD_DARK : GLASS_BOARD_LIGHT;
    if (dark) return blurred ? 0xe02b2b2b : 0xf82a2a2a;
    return blurred ? 0xc4e0e1e5 : 0xf8e2e3e6;
  }

  /** @param text what the strip says while the microphone is on, or null */
  public void setDictation(String text) {
    dictation = text;
    invalidate();
  }

  public void setFieldLayout(boolean address, boolean search) {
    addressKeys = address;
    emojiSearch = search;
    invalidate();
  }

  public void showSuggestions(CompositionSession.Suggestions value, String clip) {
    suggestions = value == null ? CompositionSession.Suggestions.NONE : value;
    clipPreview = clip;
    if (suggestions.emoji() != null) emojiFont = EmojiCatalog.font(getContext()); // The user may have imported one.
    invalidate();
  }

  /** @param chinese whether pinyin is typed here, and {@code values} what the open one may stand for */
  public void showCandidates(boolean chinese, List<PinyinDecoder.Candidate> values) {
    if (this.chinese == chinese && !chinese) return;
    this.chinese = chinese;
    candidates.show(values);
    invalidate();
  }

  /**
   * The editor says whether a capital comes next. In fast typing the next letter is often down by then, and takes it
   * over: it is not written before it is let go of.
   */
  public void autoShift(boolean capitals) {
    capital = capitals;
    unsure = false;
    applyCapital();
  }

  /** Sets Shift as the editor wants it, unless Caps Lock, a key other than a letter or a gesture is active. */
  private void applyCapital() {
    if (caps || !page.equals("letters") || accents != null || trailing) return;
    if (pressed != null && (shifted || !letterKeys.contains(pressed))) return;
    if (upper != capital) {
      upper = capital;
      invalidate();
    }
  }

  public void setImeBoardPixels(float pixels, boolean landscape) {
    imeBoardPixels = pixels;
    landscapeOverride = landscape;
    invalidate();
  }

  /** Where the finger is, in units of the layout. */
  private float touchX, touchY;
  // The letter keys of the current layout and their dynamic areas.
  private List<Key> letterKeys = List.of();
  private KeyTargets targets;
  private TapHabit.Shift tapShift = TapHabit.Shift.NONE;
  // The pressed letter was chosen by the word; the finger lies in a neighbour's own area.
  private boolean targeted;
  private float downX, downY;
  // The way of the finger from a letter key, which may become a swipe; null where none can start.
  private SwipePath path;
  /**
   * The finger has left its key; the trail shows that, unless it may just have slipped; from a little further on it is a
   * word that the finger swipes.
   */
  private boolean trailing, traced, swiping;
  private Key swipedFrom;
  /** When a key was last tapped: let go of, or still held as the next finger came down. */
  private long lastTap;
  /** The trail of this swipe, and that of the last one, which may still run dry. */
  private SwipeTrail trail = new SwipeTrail(), lastTrail = new SwipeTrail();
  /**
   * How far a finger goes, in steps from key to key, until it leaves a trail, until it is no tap any
   * more, and the same right after a tap, when a thumb may only have slipped. A thumb that leaves for the next
   * key too early slips further still, but no longer than a tap lasts: at first it takes {@link #FLICK} more.
   */
  private static final float TRAILS = 0.6f, SWIPES = 0.85f, SWIPES_IN_HASTE = 1.3f, FLICK = 1.2f;
  private static final long HASTE_MS = 250, TAP_MS = 120;
  // Holding or dragging the space bar turns the whole board into a trackpad for the text cursor.
  private boolean trackpad, trackpadDragged;
  private float padX, padY;
  /** Finger travel in dp per character and per line, close to the size of body text. */
  public static final float PAD_COLUMN = 9, PAD_ROW = 23;
  /** How far the key labels have faded for the trackpad, and the accent the highlight lies on. */
  private final LiquidGlass.Spring blank = new LiquidGlass.Spring(0, 1, 700),
      pill = new LiquidGlass.Spring(0, 0.8f, 900);
  private final LiquidGlass.Motion motion = new LiquidGlass.Motion(this::onMotion, blank, pill);
  /** The finger that counts, or -1. */
  private int activePointer = -1;
  // When the active finger went down; a gesture's own down time belongs to its first finger.
  private long pressTime;
  /** Whether a capital comes next, as the editor last said. */
  private boolean capital;
  /** Something that may start a sentence was typed, and the editor has not said yet whether it does. */
  private boolean unsure;
  /** The user has pressed Shift for the next letter, which counts for more than what the editor says. */
  private boolean shifted;

  public void setOutput(Output value) {
    output = value;
  }

  /** Shows the name of the typing language on the space bar for a moment. */
  public void showLanguage(String name) {
    languageName = new LanguageName(name, SystemClock.uptimeMillis() + NAME_STAYS_MS + NAME_FADES_MS);
    announceForAccessibility(name);
    invalidate();
  }

  public void startEditor(
      boolean capitals, boolean numbers, boolean sensitive, String action, boolean primary) {
    startEditor(
        capitals,
        numbers ? KeyboardLayoutMetrics.NumpadMode.PLAIN : KeyboardLayoutMetrics.NumpadMode.NONE,
        sensitive,
        action,
        primary);
  }

  /** Begins anew for a field. */
  public void startEditor(
      boolean capitals,
      KeyboardLayoutMetrics.NumpadMode numpad,
      boolean sensitive,
      String action,
      boolean primary) {
    suggestions = CompositionSession.Suggestions.NONE;
    letGo();
    trail.clear();
    lastTrail.clear();
    privateEditor = sensitive;
    upper = capital = capitals;
    caps = unsure = shifted = false;
    numpadMode = numpad == null ? KeyboardLayoutMetrics.NumpadMode.NONE : numpad;
    numericEditor = numpadMode != KeyboardLayoutMetrics.NumpadMode.NONE;
    enter = new Enter(action, primary);
    page = numericEditor ? "numpad" : "letters";
    invalidate();
  }

  /**
   * The app has changed the text of this field under a finger, as a chat does once a message is sent. A finger on the
   * keys goes on: whoever types fast has the next one down by then.
   *
   * @return false where no finger is down, or where the field wants other keys now
   */
  public boolean goOn(
      KeyboardLayoutMetrics.NumpadMode numpad, boolean sensitive, boolean address, String action, boolean primary) {
    if (activePointer < 0
        || emojiSearch
        || numpad != numpadMode
        || sensitive != privateEditor
        || address != addressKeys
        || path != null && !output.swipes()) return false;
    // The words of the strip went with the text, and with it ends a dictation that the microphone was to stop.
    stripSlot = -1;
    microphoneDown = false;
    // The window has closed the room for the accents, and a swiped word comes after another text now.
    if (accents != null) output.popup(true);
    if (swiping) output.swipeStarted();
    enter = new Enter(action, primary);
    invalidate();
    return true;
  }

  /** Board height in layout units for these settings: four rows, or five with the number row. */
  public static float boardUnits(KeyboardSettings settings) {
    return boardUnits(settings, false);
  }

  public static float boardUnits(KeyboardSettings settings, boolean landscape) {
    return KeyboardLayoutMetrics.boardUnits(settings.showsNumberRow(), landscape);
  }

  public static float boardBottom(boolean landscape) {
    return landscape ? LANDSCAPE_BOTTOM : H;
  }

  private float boardBottom() {
    return boardBottom(compactLandscape());
  }

  private float extra() {
    return settings.showsNumberRow() ? NUMBER_ROW : 0;
  }

  /** Top of the key area; the strip sits above it. */
  private float boardTop() {
    return PANEL_TOP - extra();
  }

  private float stripTop() {
    return boardTop() - STRIP;
  }

  /** The emoji key next to 123; iOS leaves it out of password fields. */
  private boolean emojiKey() {
    return settings.enabled("emoji", true) && !privateEditor && !emojiSearch;
  }

  private float cornerFactor() {
    return KeyboardLayoutMetrics.cornerFactor(boardHeight);
  }

  private float glyphFactor() {
    return KeyboardLayoutMetrics.glyphFactor(boardHeight);
  }

  /** Draws upright inside the vertically scaled board, so glyphs keep their shape at any height. */
  private int unstretch(Canvas c, float cx, float cy) {
    float g = glyphFactor();
    int saved = c.save();
    c.scale(g, g / boardHeight, cx, cy);
    return saved;
  }

  /** Types something at the place of the finger. */
  private void emit(String value) {
    output.key(value, Math.round(touchX), Math.round(touchY - PANEL_TOP));
  }

  /** A finger that slides from letter to letter, and one that is on the globe or on the microphone. */
  private boolean slidingText, globeDown, microphoneDown;
  /** How often this view was taken out of its window. Nobody tells it any more of the fingers that were down then. */
  private int removals;
  /** How much higher the board is drawn than it was laid out. */
  private float boardHeight = 1;
  /** For the words in the strip and on the space bar. */
  private final Typeface font;
  /** The letters on the keys, whose strokes are about as heavy as on iOS. */
  private final Typeface keyFont;
  /** Medium weight for the letters under the number pad digits. */
  private final Typeface mediumFont;
  /** Semibold weight for the space bar's language code. */
  private final Typeface codeFont;
  /** What draws the emoji in the strip. */
  private Typeface emojiFont;
  private KeyboardLayoutMetrics.NumpadMode numpadMode = KeyboardLayoutMetrics.NumpadMode.NONE;
  /** The keys that are shown: letters, numbers, symbols or numpad. */
  private String page = "letters";
  /** The accents that are open, or null, and the one that the finger is on. */
  private Accents accents;
  private int chosen;
  private Key pressed;
  private boolean upper = true, caps, longPressed;
  /** From units of the layout to pixels, and how far down the board is moved for its lower edge to fit. */
  private float scale = 1, shiftY;
  private long lastShift;
  private static final Map<String, String> NUMPAD_LETTERS =
      Map.of(
          "1", "JIM",
          "2", "ABC",
          "3", "DEF",
          "4", "GHI",
          "5", "JKL",
          "6", "MNO",
          "7", "PQRS",
          "8", "TUV",
          "9", "WXYZ");

  /** A key as it stands on the board. */
  record Key(String label, RectF rect) {}

  /**
   * The accents over a held key, in one row.
   *
   * @param own the place of the key's own letter among them
   */
  private record Accents(RectF rect, List<Key> cells, int own) {
    /** Over the top row this height ends right under the strip's upper edge. */
    static final float HEIGHT = 126, PAD = 10, RADIUS = 44;

    static Accents over(Key key, List<String> labels, boolean opensRight) {
      int many = labels.size(), own = opensRight ? 0 : many - 1;
      boolean wide = false;
      for (String label : labels) if (label.length() > 1) wide = true;
      float cell = Math.min(wide ? 148 : 98, (W - 40 - 2 * PAD) / many), width = 2 * PAD + many * cell;
      // The default choice stands right over the key, unless the row would leave the screen.
      float left = Math.max(20, Math.min(key.rect.centerX() - PAD - (own + 0.5f) * cell, W - 20 - width));
      float bottom = key.rect.top - 4, top = bottom - HEIGHT;
      List<Key> cells = new ArrayList<>();
      for (String label : labels) {
        float at = left + PAD + cells.size() * cell;
        cells.add(new Key(label, new RectF(at, top + PAD, at + cell, bottom - PAD)));
      }
      return new Accents(new RectF(left, top, left + width, bottom), cells, own);
    }
  }

  public KeyboardProofView(Context context) {
    super(context);
    settings = new KeyboardSettings(context);
    font = inter(context, 460, 20);
    keyFont = inter(context, 580, 20);
    mediumFont = inter(context, 540, 20);
    codeFont = inter(context, 560, 24);
    candidates =
        new CandidateRow(
            new CandidateRow.Owner() {
              @Override
              public void pick(PinyinDecoder.Candidate value) {
                unsure = true;
                output.pickCandidate(value);
              }

              @Override
              public void more() {
                output.showAllCandidates();
              }

              @Override
              public void redraw() {
                postInvalidateOnAnimation();
                stillRecorded = false;
              }
            });
    try (InputStream file = context.getAssets().open("geometry.json")) {
      JSONObject places = new JSONObject(new String(file.readAllBytes(), StandardCharsets.UTF_8));
      numberRowKeys.addAll(read(places.getJSONArray("numberRow")));
      JSONObject all = places.getJSONObject("states");
      for (Iterator<String> names = all.keys(); names.hasNext(); ) {
        String name = names.next();
        states.put(name, read(all.getJSONArray(name)));
      }
    } catch (IOException | JSONException broken) {
      throw new IllegalStateException("The keys cannot be read", broken);
    }
    setFocusable(true);
    setContentDescription(context.getString(R.string.keyboard_description));
  }

  /** The font Inter in a weight, with its letters shaped for a size. */
  private static Typeface inter(Context context, int weight, int size) {
    return new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
        .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + size)
        .build();
  }

  /** Reads keys as tools/build_layout.py writes them. */
  private static List<Key> read(JSONArray keys) throws JSONException {
    List<Key> result = new ArrayList<>();
    for (int i = 0; i < keys.length(); i++) {
      JSONObject key = keys.getJSONObject(i);
      JSONArray sides = key.getJSONArray("rect");
      float[] side = new float[4];
      for (int j = 0; j < side.length; j++) side[j] = (float) sides.getDouble(j);
      result.add(new Key(key.getString("label"), new RectF(side[0], side[1], side[2], side[3])));
    }
    return result;
  }

  /** Turns to another page of keys. */
  void turnTo(String name) {
    page = name;
    invalidate();
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    int keysWidth = getWidth() - getPaddingLeft() - getPaddingRight();
    if (keysWidth <= 0 || getHeight() <= 0) return;
    boolean landscape = compactLandscape();
    float bottom = boardBottom(landscape);
    float units = boardUnits(settings, landscape);
    scale = keysWidth / W;
    shiftY = getHeight() / scale - bottom;
    boardHeight =
        Math.max(
            0.05f,
            imeBoardPixels > 0
                ? imeBoardPixels / (units * scale)
                : settings.heightScale());
    c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
    boardMatrix.setScale(scale, scale * boardHeight);
    boardMatrix.postTranslate(getPaddingLeft(), scale * (shiftY + bottom * (1 - boardHeight)));
    if (accents != null) ensureLayout();
    Accents open = accents;
    long now = android.view.animation.AnimationUtils.currentAnimationTimeMillis();
    boolean trailed = trail.alive(now) || lastTrail.alive(now);
    if ((open == null && !trailed) || !c.isHardwareAccelerated()) drawStill(c, open);
    else {
      if (!stillRecorded || !still.hasDisplayList()) { // The system drops the picture of a hidden keyboard.
        still.setPosition(0, 0, getWidth(), getHeight());
        drawStill(still.beginRecording(), open);
        still.endRecording();
        stillRecorded = true;
      }
      c.drawRenderNode(still);
    }
    if (open != null) drawChoices(c, open);
    if (trailed) {
      if (lastTrail.alive(now)) lastTrail.draw(c, now, scale, isDark(), glass());
      if (trail.alive(now)) trail.draw(c, now, scale, isDark(), glass());
      postOnAnimation(nextFrame);
    }
    hurry(trailed);
  }

  /** Draws again what moves by itself, over the picture of the rest. */
  private final Runnable nextFrame = this::redraw;

  private void redraw() {
    super.invalidate();
  }

  private boolean hurried;

  /** Asks for the display's highest frame rate, as long as there is a trail. */
  private void hurry(boolean on) {
    if (hurried == on || android.os.Build.VERSION.SDK_INT < 35) return;
    hurried = on;
    setRequestedFrameRate(on ? REQUESTED_FRAME_RATE_CATEGORY_HIGH : REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
  }

  /** Everything but the choices of an open accent popup and the trail, which move from frame to frame. */
  private void drawStill(Canvas c, Accents open) {
    Callout callout = open == null ? callout(pressed) : null;
    boolean keep = c.isHardwareAccelerated() && ink() == 255;
    if (keep) drawKept(c, callout);
    c.save();
    c.concat(boardMatrix);
    if (keep) {
      if (stripVisible()) drawStrip(c, isDark());
    } else drawBoard(c, callout);
    drawTargets(c);
    if (open != null) drawPane(c, open);
    else if (callout != null) drawCallout(c, callout, isDark());
    c.restore();
  }

  private final RenderNode still = new RenderNode("still");
  private boolean stillRecorded;

  @Override
  public void invalidate() {
    stillRecorded = false;
    super.invalidate();
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldW, int oldH) {
    stillRecorded = false;
  }

  private void onMotion() {
    if (accents != null) super.invalidate();
    else invalidate();
  }

  private final Matrix boardMatrix = new Matrix();
  /** Glass floating over the keys is the keys' own glass, in dark mode a little brighter. */
  static final int GLASS_FLOAT_LIGHT = GLASS_FILL_LIGHT, GLASS_FLOAT_DARK = 0xa86a6a6d;

  /**
   * The body of what floats over the keys: the accent popup and the key callout. It replaces what is
   * under it, so in Liquid Glass the blurred app shows through it as through a key; elsewhere it is
   * {@code solid}. Only the light keyboard needs a shadow to set it apart, as on iOS.
   */
  private void drawFloating(Canvas c, Path shape, int solid, boolean dark) {
    if (!dark) {
      // Blurred on its own and not clipped to the outside: a clip would leave a jagged edge.
      float cf = cornerFactor();
      fill(0x38000000);
      paint.setMaskFilter(new BlurMaskFilter(16 * cf, BlurMaskFilter.Blur.NORMAL));
      c.save();
      c.translate(0, 4 * cf);
      c.drawPath(shape, paint);
      c.restore();
    }
    int color = glass() ? (dark ? GLASS_FLOAT_DARK : GLASS_FLOAT_LIGHT) : solid;
    Matrix back = new Matrix();
    if (!c.isHardwareAccelerated() || !boardMatrix.invert(back)) {
      fill(color);
      paint.setXfermode(REPLACE);
      c.drawPath(shape, paint);
      paint.setXfermode(null);
      return;
    }
    Smooth smooth = new Smooth(shape);
    c.save();
    c.concat(back);
    fill(0xff000000);
    paint.setXfermode(CUT);
    smooth.draw(c);
    fill(color);
    paint.setXfermode(ADD);
    smooth.draw(c);
    paint.setXfermode(null);
    c.restore();
  }

  /**
   * A shape of the board as a mask. The GPU smooths a curved outline in four steps only, which looks
   * ragged next to the keys, so this one is drawn in software, in pixels, and then laid over them.
   */
  private final class Smooth {
    private final int left, top;
    private final Bitmap mask;

    Smooth(Path shape) {
      this(shape, null);
    }

    /** @param used the mask of a shape that is no longer drawn, to take again if there is room in it, or null */
    Smooth(Path shape, Bitmap used) {
      Path outline = new Path();
      shape.transform(boardMatrix, outline);
      RectF at = new RectF();
      outline.computeBounds(at, true);
      left = (int) Math.floor(at.left);
      top = (int) Math.floor(at.top);
      int width = Math.max(1, (int) Math.ceil(at.right) - left), height = Math.max(1, (int) Math.ceil(at.bottom) - top);
      if (used != null && used.getWidth() >= width && used.getHeight() >= height) {
        mask = used;
        mask.eraseColor(0);
      } else mask = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
      Canvas pixels = new Canvas(mask);
      pixels.translate(-left, -top);
      pixels.drawPath(outline, new Paint(Paint.ANTI_ALIAS_FLAG));
    }

    /** Draws it with the current paint on a canvas that counts in pixels. */
    void draw(Canvas c) {
      c.drawBitmap(mask, left, top, paint);
    }
  }

  /**
   * The masks of the highlight among the accents, which is another one in every frame while it glides. Three take turns,
   * so triple-buffered frames on the way to the screen are never overwritten in place.
   */
  private final Bitmap[] pillMasks = new Bitmap[3];
  private int pillMaskSlot;

  private static final PorterDuffXfermode CUT = new PorterDuffXfermode(PorterDuff.Mode.DST_OUT),
      ADD = new PorterDuffXfermode(PorterDuff.Mode.ADD);

  /** Any setting may have changed. */
  public void refreshSettings() {
    letGo();
    trail.clear();
    lastTrail.clear();
    invalidate();
  }

  /** Forgets every finger that is still down, and ends what it has begun. */
  private void letGo() {
    boolean swiped = swiping, opened = accents != null;
    handler.removeCallbacksAndMessages(null);
    globeDown = microphoneDown = slidingText = false;
    activePointer = stripSlot = -1;
    candidates.letGo();
    pressed = null;
    accents = null;
    endTrackpad();
    dropSwipe();
    if (swiped) output.swipeCancelled();
    if (opened) output.popup(false);
  }

  private boolean isDark() {
    return settings.dark(getResources());
  }

  /** The rows of letters in each layout. The keys themselves stand in the same places. */
  private static final Map<String, List<String>> ROWS =
      Map.of(
          "QWERTY", List.of("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM"),
          "QWERTY-Ñ", List.of("QWERTYUIOP", "ASDFGHJKLÑ", "ZXCVBNM"),
          "QWERTZ", List.of("QWERTZUIOP", "ASDFGHJKL", "YXCVBNM"),
          "AZERTY", List.of("AZERTYUIOP", "QSDFGHJKLM", "WXCVBN'"));

  /** What the places of the keys depend on. */
  private record Wanted(
      String language, String layout, boolean address, boolean numberRow, boolean emoji,
      KeyboardLayoutMetrics.NumpadMode numpad, boolean landscape, boolean search, boolean chinese) {}

  /** What the keys are laid out for, and the letters among them. */
  private Wanted laidOut;
  private List<Key> letters = List.of();

  /** Lays the keys out again if anything has changed that they depend on. */
  private void ensureLayout() {
    boolean numberRow = extra() > 0, emoji = emojiKey(), landscape = compactLandscape(), globe = landscape && !emojiSearch;
    Wanted wanted =
        new Wanted(
            settings.current().code(), settings.layout(), addressKeys, numberRow, emoji,
            numpadMode, landscape, emojiSearch, chinese);
    if (wanted.equals(laidOut)) return;
    laidOut = wanted;
    letters = bottomRow(lettersIn(ROWS.get(wanted.layout)), emoji, globe);
    if (numberRow) letters.addAll(0, numberRowKeys);
    buildTargets();
    for (String name : List.of("numbers", "symbols")) {
      List<Key> keys = bottomRow(states.get(name), emoji, globe);
      if (chinese) keys.replaceAll(k -> new Key(chineseSign(name, k.label), k.rect));
      pages.put(name, numberRow ? stretched(keys) : keys);
    }
    pages.put("numpad", buildNumpad(numpadMode, numberRow, landscape));
    if (accents == null) return;
    // They were for the keys of before. The window hears of it later, as this may be in the middle of a frame.
    accents = null;
    post(
        () -> {
          if (accents == null) output.popup(false);
        });
  }

  /** The sign that a key has while typing Chinese, as on iOS. */
  private static String chineseSign(String page, String label) {
    return switch (label) {
      case ":" -> "：";
      case ";" -> "；";
      case "(" -> "（";
      case ")" -> "）";
      case "€" -> "¥";
      case "¥" -> "€";
      case "&" -> "@";
      case "@" -> "“";
      case "[" -> "【";
      case "]" -> "】";
      case "•" -> "·";
      case "~" -> "～";
      case "<" -> "《";
      case ">" -> "》";
      case "." -> page.equals("symbols") ? "…" : "。";
      case "," -> "，";
      case "?" -> "、";
      case "!" -> "？";
      case "\u2019" -> "！";
      default -> label;
    };
  }

  /** The letters row by row, and after them the other keys of their page. */
  private List<Key> lettersIn(List<String> rows) {
    List<List<RectF>> places = new ArrayList<>();
    List<Key> result = new ArrayList<>(), others = new ArrayList<>();
    float row = 0;
    for (Key k : states.get("letters")) {
      if (!writes(k)) {
        if (addressKeys && k.label.equals("space")) others.addAll(addressBar(k.rect));
        else others.add(k);
        continue;
      }
      if (k.rect.top != row) places.add(new ArrayList<>());
      row = k.rect.top;
      places.get(places.size() - 1).add(k.rect);
    }
    for (int i = 0; i < rows.size(); i++) {
      List<RectF> own = places.get(i);
      // With a tenth letter the second row stands right below the first.
      List<RectF> columns = rows.get(i).length() > own.size() ? places.get(0) : own;
      for (int n = 0; n < rows.get(i).length(); n++) {
        RectF at = new RectF(columns.get(n).left, own.get(0).top, columns.get(n).right, own.get(0).bottom);
        result.add(new Key(rows.get(i).substring(n, n + 1), at));
      }
    }
    result.addAll(others);
    return result;
  }

  /** In an address field the space bar makes room for two keys at its right end. */
  private static List<Key> addressBar(RectF bar) {
    return List.of(
        new Key("space", new RectF(bar.left, bar.top, bar.right - 268, bar.bottom)),
        new Key("@", new RectF(bar.right - 252, bar.top, bar.right - 134, bar.bottom)),
        new Key(".", new RectF(bar.right - 118, bar.top, bar.right, bar.bottom)));
  }

  /** Letter keys keep their size on every layout, so one step between neighbours fits them all. */
  private void buildTargets() {
    letterKeys = new ArrayList<>();
    for (Key k : letters)
      if (k.label.length() == 1 && Character.isLetter(k.label.charAt(0))) letterKeys.add(k);
    int n = letterKeys.size();
    char[] labels = new char[n];
    float[] x = new float[n], y = new float[n];
    for (int i = 0; i < n; i++) {
      Key k = letterKeys.get(i);
      labels[i] = Character.toLowerCase(k.label.charAt(0));
      x[i] = k.rect.centerX();
      y[i] = k.rect.centerY() - PANEL_TOP;
    }
    float step = x[1] - x[0];
    float spaceLeft = 0, spaceRight = 0;
    for (Key k : letters)
      if (k.label.equals("space")) {
        spaceLeft = k.rect.left;
        spaceRight = k.rect.right;
      }
    targets = new KeyTargets(labels, x, y, step, ROW, spaceLeft, spaceRight, tapShift);
  }

  /** Where the taps for each letter land, in the coordinates of {@link Output#key}. */
  public KeyTargets targets() {
    ensureLayout();
    return targets;
  }

  /** Expects the taps where the user's thumbs usually land. */
  public void setTapShift(TapHabit.Shift shift) {
    tapShift = shift;
    if (targets != null) targets = targets.with(shift);
  }

  private List<Key> keys(String name) {
    ensureLayout();
    return name.equals("letters") ? letters : pages.get(name);
  }

  /**
   * Portrait keeps the emoji key next to 123/ABC (or widens 123/ABC when hidden). Phone
   * landscape drops the bottom globe/mic bar and puts the globe key in the emoji slot instead.
   */
  private static List<Key> bottomRow(List<Key> keys, boolean emoji, boolean landscapeGlobe) {
    Key emojiKey = null;
    for (Key k : keys) if (k.label.equals("emoji")) emojiKey = k;
    if (emojiKey == null) return new ArrayList<>(keys);
    boolean keepSlot = landscapeGlobe || emoji;
    List<Key> result = new ArrayList<>();
    for (Key k : keys) {
      if (k == emojiKey) {
        if (landscapeGlobe) result.add(new Key("globe", k.rect));
        else if (emoji) result.add(k);
        continue;
      }
      boolean pageKey =
          (k.label.equals("123") || k.label.equals("ABC"))
              && Math.abs(k.rect.top - emojiKey.rect.top) < 1;
      result.add(
          pageKey && !keepSlot
              ? new Key(k.label, new RectF(k.rect.left, k.rect.top, emojiKey.rect.right, k.rect.bottom))
              : k);
    }
    return result;
  }

  private List<Key> buildNumpad(
      KeyboardLayoutMetrics.NumpadMode mode, boolean numberRow, boolean landscape) {
    List<Key> base = states.get("numpad");
    List<Key> result = new ArrayList<>();
    for (Key k : base) {
      if (k.label.length() == 1 && Character.isDigit(k.label.charAt(0))) result.add(k);
    }
    RectF col0Row3 = new RectF(36, 2274, 391, 2434);
    RectF col2Row3 = new RectF(788, 2274, 1143, 2434);
    KeyboardLayoutMetrics.NumpadMode active =
        mode == null || mode == KeyboardLayoutMetrics.NumpadMode.NONE
            ? KeyboardLayoutMetrics.NumpadMode.PLAIN
            : mode;
    switch (active) {
      case DECIMAL, SIGNED_DECIMAL -> result.add(new Key(".", col0Row3));
      case SIGNED -> result.add(new Key("-", col0Row3));
      case PHONE -> result.add(new Key("+", col0Row3));
      case DATETIME -> result.add(new Key("/", col0Row3));
      default -> {}
    }
    result.add(new Key("delete", col2Row3));
    // Upright it stands a little higher than the letters, away from the gestures at the edge of the screen.
    float targetTop = (landscape ? 1728f : 1714f) - (numberRow ? NUMBER_ROW : 0);
    float targetBottom = landscape ? 2346f : 2420f;
    return fitVertical(result, 1728f, 2434f, targetTop, targetBottom);
  }

  /** With the number row on, the 123 and #+= pages spread their four rows over five. */
  private static List<Key> stretched(List<Key> keys) {
    float top = 1728f, bottom = top + 3 * ROW + 132;
    return fitVertical(keys, top, bottom, top - NUMBER_ROW, bottom);
  }

  private static List<Key> fitVertical(
      List<Key> keys, float fromTop, float fromBottom, float toTop, float toBottom) {
    float factor = (toBottom - toTop) / (fromBottom - fromTop);
    List<Key> result = new ArrayList<>();
    for (Key k : keys)
      result.add(
          new Key(
              k.label,
              new RectF(
                  k.rect.left,
                  toTop + (k.rect.top - fromTop) * factor,
                  k.rect.right,
                  toTop + (k.rect.bottom - fromTop) * factor)));
    return result;
  }

  /** A letter as it would be written now: small, unless Shift is on. */
  private String cased(String label) {
    return upper || !page.equals("letters") ? label : label.toLowerCase(settings.current().locale());
  }

  /** Gets the paint ready to fill something. */
  private void fill(int color) {
    paint.reset();
    paint.setAntiAlias(true);
    paint.setSubpixelText(true);
    // reset() keeps these two, so the strip's words would squeeze and move the labels of the keys, and the other way round.
    paint.setLetterSpacing(0);
    paint.setTextAlign(Paint.Align.LEFT);
    paint.setColor(color);
  }

  /** Gets the paint ready for what stands on the keys. */
  private void pen() {
    fill(bottomGlyphColor(isDark()));
  }

  // Coordinates use the same 1179-unit width on the keyboard, emoji and clipboard panels.
  public static void drawSurface(Canvas c, float top, float bottom, int tint, boolean dark, boolean squareTop) {
    drawSurface(c, top, bottom, tint, dark, squareTop, 1f);
  }

  /**
   * Draws the keyboard surface with symmetric, curvature-continuous (G2) top corners matching iOS.
   * {@code scaleY} compensates for any vertical board scaling on the canvas so the rendered corners
   * stay circularly symmetric at every keyboard height.
   */
  public static void drawSurface(
      Canvas c, float top, float bottom, int tint, boolean dark, boolean squareTop, float scaleY) {
    drawSurface(c, top, bottom, tint, dark, squareTop, scaleY, true);
  }

  /** The colour in which a surface ends at the bottom: when dark, a little darker and denser than its tint. */
  public static int footColor(int tint, boolean dark) {
    if (!dark) return tint;
    return Math.min(255, (tint >>> 24) + 8) << 24
        | Math.round(Color.red(tint) * 0.86f) << 16
        | Math.round(Color.green(tint) * 0.86f) << 8
        | Math.round(Color.blue(tint) * 0.86f);
  }

  /** @param foot whether the surface ends here, rather than going on in the keys below it */
  public static void drawSurface(
      Canvas c, float top, float bottom, int tint, boolean dark, boolean squareTop, float scaleY, boolean foot) {
    Path outline = new Path();
    float sy = Math.max(0.05f, scaleY);
    float cf = Math.min(1f, sy);
    if (squareTop) {
      outline.addRect(0, top, W, bottom, Path.Direction.CW);
    } else {
      // Exact G2 transition (30° cubic lead-in + 30° circular arc + 30° cubic lead-out):
      // curvature ramps smoothly from 0 on the straight edges to 1/R on the arc with no kink.
      float rx = Math.min(SURFACE_RADIUS * cf, Math.max(0f, (bottom - top) * sy * 0.095f));
      float ry = rx / sy;
      float u0 = 1.022828f, u1 = 0.947441f, u2 = 0.732051f, u3 = 0.5f, v3 = 0.133975f;
      outline.moveTo(0, top + u0 * ry);
      outline.cubicTo(0, top + u1 * ry, 0, top + u2 * ry, v3 * rx, top + u3 * ry);
      outline.arcTo(0, top, 2 * rx, top + 2 * ry, 210, 30, false);
      outline.cubicTo(u2 * rx, top, u1 * rx, top, u0 * rx, top);
      outline.lineTo(W - u0 * rx, top);
      outline.cubicTo(W - u1 * rx, top, W - u2 * rx, top, W - u3 * rx, top + v3 * ry);
      outline.arcTo(W - 2 * rx, top, W, top + 2 * ry, 300, 30, false);
      outline.cubicTo(W, top + u2 * ry, W, top + u1 * ry, W, top + u0 * ry);
      // The bottom fills the screen edge to edge; the display's own corners round it, as on iOS.
      outline.lineTo(W, bottom);
      outline.lineTo(0, bottom);
      outline.close();
    }
    Paint surface = new Paint(Paint.ANTI_ALIAS_FLAG);
    if (dark && foot) {
      surface.setShader(
          new LinearGradient(0, top, 0, bottom, tint, footColor(tint, true), Shader.TileMode.CLAMP));
    } else {
      surface.setColor(tint);
    }
    c.drawPath(outline, surface);
    if (squareTop) return;
    // Clip the subtle glass rim highlight strictly inside the surface so it never fringes outside.
    c.save();
    c.clipPath(outline);
    surface.setStyle(Paint.Style.STROKE);
    surface.setStrokeWidth(2.6f * cf);
    surface.setShader(
        new LinearGradient(
            0,
            top,
            0,
            top + 140f * cf / sy,
            dark ? 0x28e2e2e2 : 0x99ffffff,
            0x00ffffff,
            Shader.TileMode.CLAMP));
    c.drawPath(outline, surface);
    c.restore();
  }

  // The board with no key pressed is kept as a picture on the GPU. A key press then draws that
  // picture and, over it, only what differs: a few keys, the suggestion strip and the callout.
  private final RenderNode ground = new RenderNode("ground"), rest = new RenderNode("rest");
  private Look restLook;

  /** Everything the picture of the resting board depends on; a new look draws it again. */
  private record Look(
      int width, int height, int sidePadding, float boardHeight, float top, Wanted layout, String page,
      boolean upper, boolean caps, boolean dark, boolean glass, boolean blurred,
      Enter enter, boolean privateEditor, boolean dictating, boolean squareTop) {}

  private void drawKept(Canvas c, Callout callout) {
    ensureLayout();
    boolean dark = isDark();
    Look look =
        new Look(
            getWidth(), getHeight(), getPaddingLeft(), boardHeight, surfaceTop(), laidOut, page,
            upper, caps, dark, glass(), blurred,
            enter, privateEditor, dictation != null, squareTop());
    // The system drops the picture of a hidden keyboard, so a known look may still need drawing.
    if (!look.equals(restLook) || !rest.hasDisplayList() || !ground.hasDisplayList()) {
      restLook = look;
      ground.setPosition(0, 0, getWidth(), getHeight());
      Canvas g = ground.beginRecording();
      g.concat(boardMatrix);
      drawGround(g, dark);
      ground.endRecording();
      rest.setPosition(0, 0, getWidth(), getHeight());
      rest.setUseCompositingLayer(true, null);
      Canvas r = rest.beginRecording();
      r.drawRenderNode(ground);
      r.concat(boardMatrix);
      for (Key k : keys(page)) drawCap(r, k, dark, false);
      for (Key k : keys(page)) drawFace(r, k, dark);
      drawBottomKeys(r);
      rest.endRecording();
    }
    c.drawRenderNode(rest);
    RectF hole = new RectF();
    for (Key k : keys(page)) {
      boolean named = languageName != null && k.label.equals("space");
      boolean covered = callout != null && callout.hidesLabel(k);
      if (!isDown(k) && !named && !covered) continue;
      // Keys are see-through, so the resting key goes before the changed one is drawn. The gap
      // between keys is wider than the margin, which takes in the key's smoothed edge.
      boardMatrix.mapRect(hole, k.rect);
      c.save();
      c.clipRect(
          (int) Math.floor(hole.left) - 1, (int) Math.floor(hole.top) - 1,
          (int) Math.ceil(hole.right) + 1, (int) Math.ceil(hole.bottom) + 1);
      c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
      c.drawRenderNode(ground);
      c.concat(boardMatrix);
      if (callout == null || k != callout.key) drawCap(c, k, dark, isDown(k));
      if (!covered) drawFace(c, k, dark);
      if (named) drawLanguageName(c, k, dark);
      c.restore();
    }
  }

  /** @param callout covers its key, which is left out so that its edge does not show around it */
  private void drawBoard(Canvas c, Callout callout) {
    boolean dark = isDark();
    drawGround(c, dark);
    if (stripVisible()) drawStrip(c, dark);
    for (Key k : keys(page))
      if (callout == null || k != callout.key) drawCap(c, k, dark, isDown(k));
    int ink = ink();
    if (ink == 0) return;
    int saved =
        ink == 255 ? c.save() : c.saveLayerAlpha(0, boardTop(), W, boardBottom(), ink);
    for (Key k : keys(page)) {
      if (callout != null && callout.hidesLabel(k)) continue;
      drawFace(c, k, dark);
      if (languageName != null && k.label.equals("space")) drawLanguageName(c, k, dark);
    }
    drawBottomKeys(c);
    c.restoreToCount(saved);
  }

  /** As on iOS, the keys go blank while the board is a trackpad: 255 is full ink, 0 is none. */
  private int ink() {
    return Math.round(255 * (1 - Math.max(0, Math.min(1, blank.value))));
  }

  private boolean isDown(Key k) {
    return pressed == k && !trackpad;
  }

  private float surfaceTop() {
    return emojiSearch ? PANEL_TOP - extra() : boardTop() - (stripVisible() ? STRIP : 0);
  }

  private boolean squareTop() {
    return emojiSearch || compactLandscape() || KeyboardLayoutMetrics.landscape(getResources());
  }

  private void drawGround(Canvas c, boolean dark) {
    int tint = boardTint(dark, glass(), blurred);
    int saved = c.save();
    c.translate(-getPaddingLeft() / scale, 0);
    c.scale(getWidth() / (W * scale), 1f);
    drawSurface(c, surfaceTop(), boardBottom(), tint, dark, squareTop(), boardHeight);
    c.restoreToCount(saved);
  }

  /** The key without its label. */
  private void drawCap(Canvas c, Key k, boolean dark, boolean down) {
    boolean numpad = page.equals("numpad");
    float cf = cornerFactor();
    float rx = (numpad ? 32f : 26f) * cf, ry = rx / boardHeight;
    boolean secondaryNumpad =
        numpad && !(k.label.length() == 1 && Character.isDigit(k.label.charAt(0)));
    if (secondaryNumpad && !down) return;
    int color =
        glass()
            ? (down ? glassFillDown(dark) : glassFill(dark))
            : dark
            ? (down
                ? (secondaryNumpad ? 0x88555555 : 0xf2656565)
                : blurred
                    ? 0xe04f4f4f
                    : 0xff4f4f4f)
            : (down
                ? (secondaryNumpad ? 0x88c4c5cc : 0xffd1d2d6)
                : blurred
                    ? 0xf0ffffff
                    : 0xffffffff);
    boolean blue = enter.blue() && k.label.equals("return");
    if (blue) color = dark ? (down ? 0xff0a6fd6 : 0xff0a84ff) : down ? 0xff0062cc : 0xff007aff;
    fill(color);
    // A glass key replaces the board under it (SRC), so only the key's own translucency covers
    // the blurred app there; anti-aliased edges blend into the board without a seam.
    if (glass() && !blue) paint.setXfermode(REPLACE);
    c.drawRoundRect(k.rect, rx, ry, paint);
    paint.setXfermode(null);
    if (down && !blue && !secondaryNumpad) {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(0.7f * cf);
      paint.setColor(dark ? 0x88909090 : 0x99c7c7ca);
      c.drawRoundRect(k.rect, rx, ry, paint);
    }
  }

  /** The label or icon of a key. */
  private void drawFace(Canvas c, Key k, boolean dark) {
    if (k.label.equals("space")) drawLanguageCode(c, k, dark);
    else if (ICON_KEYS.contains(k.label)) drawKeyIcon(c, k);
    else drawKeyLabel(c, k);
  }

  private void drawBottomKeys(Canvas c) {
    if (compactLandscape() || emojiSearch || page.equals("numpad")) return;
    drawGlobe(c);
    if (!privateEditor) drawMicrophone(c);
  }

  /** The typing language's short code (EN, VI) in the space bar's lower right corner, as on iOS. */
  private void drawLanguageCode(Canvas c, Key k, boolean dark) {
    if (emojiSearch || k.rect.width() < 300) return;
    String code = settings.current().code().toUpperCase(Locale.ROOT);
    fill(dark ? 0xffb8b8b8 : 0xff828388);
    paint.setTypeface(codeFont);
    paint.setTextSize(37);
    paint.setTextScaleX(0.68f);
    paint.setLetterSpacing(LABEL_LETTER_SPACING);
    paint.setTextAlign(Paint.Align.RIGHT);
    float x = k.rect.right - 22, y = k.rect.bottom - 22;
    int saved = unstretch(c, x, y);
    c.drawText(code, x, y, paint);
    c.restoreToCount(saved);
  }

  /** Writes a line in the middle of a key or a cell, upright whatever the height of the board. */
  private void write(Canvas c, String text, RectF cell) {
    int saved = unstretch(c, cell.centerX(), cell.centerY());
    writeAround(c, text, cell.centerX(), cell.centerY());
    c.restoreToCount(saved);
  }

  /** Writes a line around a point, in the font, the size and the color that the paint has. */
  private void writeAround(Canvas c, String text, float x, float y) {
    paint.setTextAlign(Paint.Align.CENTER);
    Paint.FontMetrics line = paint.getFontMetrics();
    c.drawText(text, x, y - (line.ascent + line.descent) / 2, paint);
  }

  private void drawLanguageName(Canvas c, Key space, boolean dark) {
    long left = languageName.end - SystemClock.uptimeMillis();
    if (left <= 0) {
      languageName = null;
      return;
    }
    fill(Math.round(255 * Math.min(1, left / (float) NAME_FADES_MS)) << 24 | (dark ? 0xd8d8dc : 0x6c6c72));
    paint.setTypeface(font);
    paint.setLetterSpacing(LABEL_LETTER_SPACING);
    fit(languageName.text, 40, space.rect.width() / glyphFactor() - 48);
    write(c, languageName.text, space.rect);
    if (left > NAME_FADES_MS) postInvalidateDelayed(left - NAME_FADES_MS);
    else postInvalidateOnAnimation();
  }

  /** Sets this size, or a smaller one in which the text has room. */
  private void fit(String text, float size, float room) {
    paint.setTextSize(size);
    float width = paint.measureText(text);
    if (width > room && room > 0) paint.setTextSize(size * room / width);
  }

  /** What one of the three places of the strip shows, and what a tap on it does. */
  private record Place(Shows shows, String text, Runnable tap) {}

  private enum Shows { WORD, EMOJI, CLIPBOARD, DICTATION }

  /** The places of the strip from left to right, null where there is nothing. */
  private Place[] strip() {
    if (dictation != null) {
      Place whole = new Place(Shows.DICTATION, dictation, output::dictate);
      return new Place[] {whole, whole, whole};
    }
    String typed = suggestions.typed(), correction = suggestions.correction(), emoji = suggestions.emoji();
    List<String> others = suggestions.others();
    if (typed.isEmpty() && !suggestions.swiping() && !predicting()) {
      // Before typing there is only the way to the clipboard list.
      Place clipboard = clipPreview == null ? null : new Place(Shows.CLIPBOARD, clipPreview, () -> output.pick(null));
      return new Place[] {null, clipboard, null};
    }
    // The best word is in the middle and the next one at its left, but there stands what was typed, if anything was.
    boolean corrects = correction != null;
    Place middle = word(corrects ? correction : nth(others, 0)), left = word(nth(others, corrects ? 0 : 1));
    Place right = word(nth(others, corrects ? 1 : 2));
    if (!typed.isEmpty()) {
      right = word(nth(others, corrects ? 0 : 1));
      left = new Place(Shows.WORD, settings.current().quote(typed), () -> output.pick(typed));
    }
    if (emoji != null) right = new Place(Shows.EMOJI, emoji, output::pickEmoji);
    return new Place[] {left, middle, right};
  }

  private static String nth(List<String> words, int n) {
    return n < words.size() ? words.get(n) : null;
  }

  private Place word(String text) {
    return text == null ? null : new Place(Shows.WORD, text, () -> output.pick(text));
  }

  /** After a word and a space: the next words the language model expects, or the word's emoji, as on iOS. */
  private boolean predicting() {
    return suggestions.typed().isEmpty() && (!suggestions.others().isEmpty() || suggestions.emoji() != null);
  }

  private void drawStrip(Canvas c, boolean dark) {
    if (dictation != null) {
      // One plain line in the middle between the keyboard's edge and the first keys.
      float middle = (stripTop() + boardTop() + TOP_GAP) / 2;
      writeWord(c, dictation, new RectF(150, middle - 40, W - 150, middle + 40), dark);
      return;
    }
    if (!candidates.isEmpty()) {
      // As far from the edge of the keyboard as from the keys.
      candidates.draw(c, stripTop() + 26, stripTop() + STRIP + 52, cornerFactor(), boardHeight, dark, glass());
      return;
    }
    // Three equal cells, as on iOS, which also use the gap above the first key row.
    float top = stripTop() + 4, bottom = stripTop() + STRIP + 60, third = W / 3, cf = cornerFactor();
    Place[] places = strip();
    boolean corrects = suggestions.correction() != null, glass = glass(), empty = true;
    for (int i = 0; i < places.length; i++) {
      Place place = places[i];
      if (place == null) continue;
      empty = false;
      RectF cell = new RectF(i * third + 12, top + 8, (i + 1) * third - 12, bottom - 8);
      boolean down = i == stripSlot;
      if (down || i == 1 && corrects) {
        if (glass) fill(down ? glassFillDown(dark) : glassFill(dark));
        else if (dark) fill(down ? 0xc0707070 : 0xa05b5b5b);
        else fill(down ? 0xe6d9d9dc : 0xe0ffffff);
        if (glass) paint.setXfermode(REPLACE);
        c.drawRoundRect(cell, 30 * cf, 30 * cf / boardHeight, paint);
        paint.setXfermode(null);
      }
      switch (place.shows) {
        case CLIPBOARD -> drawClipboardGlyph(c, cell.centerX(), cell.centerY(), dark);
        case EMOJI -> {
          // Somewhat larger than the words, as on iOS.
          pen();
          paint.setTypeface(emojiFont);
          paint.setTextSize(62);
          write(c, place.text, cell);
        }
        default -> writeWord(c, place.text, cell, dark);
      }
    }
    if (empty) return;
    float half = Math.max(0.5f, cf);
    for (int i = 1; i < places.length; i++) {
      // The bright cell of a correction or under the finger has edges of its own.
      if (corrects || stripSlot == i || stripSlot == i - 1) continue;
      fill(glass ? (dark ? 0x30ffffff : 0x383c3c43) : dark ? 0x884f4f4f : 0xffd0d1d5);
      c.drawRect(i * third - half, top + 26, i * third + half, bottom - 26, paint);
    }
  }

  /** So many characters of a suggestion are measured at most. */
  private static final int SHOWN = 64;

  /** Writes a suggestion. A long one gets smaller, but not too small to read: then it loses its end. */
  private void writeWord(Canvas c, String word, RectF cell, boolean dark) {
    // A phrase may be long and have several lines; no more than this could be seen of it anyway.
    word = word.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
    if (word.length() > SHOWN)
      word = word.substring(0, Character.isHighSurrogate(word.charAt(SHOWN - 2)) ? SHOWN - 2 : SHOWN - 1) + "…";
    fill(dark ? Color.WHITE : 0xff404144); // iOS sets suggestions in a dark grey rather than black.
    paint.setTypeface(font);
    paint.setLetterSpacing(STRIP_LETTER_SPACING);
    float size = 46, room = cell.width() / glyphFactor() - 36;
    paint.setTextSize(size);
    while (size > 30 && paint.measureText(word) > room) paint.setTextSize(size -= 2);
    if (paint.measureText(word) > room) {
      while (word.length() > 1 && paint.measureText(word + "…") > room) word = KeyboardService.removeLast(word);
      word += "…";
    }
    int saved = unstretch(c, cell.centerX(), cell.centerY());
    c.drawText(word, cell.centerX() - paint.measureText(word) / 2, cell.centerY() + size * 0.36f, paint);
    c.restoreToCount(saved);
  }

  /** The iOS-style clipboard symbol (a board with a clip and listed lines) in the idle strip. */
  private void drawClipboardGlyph(Canvas c, float cx, float cy, boolean dark) {
    int saved = unstretch(c, cx, cy);
    c.translate(cx, cy);
    c.scale(1.18f, 1.18f);
    stroke(3.6f);
    paint.setColor(dark ? 0xffe5e5ea : 0xff404144);
    ClipboardPanel.ClipboardGlyph.draw(c, paint, 3.6f);
    c.restoreToCount(saved);
  }

  /** The place of the strip that a finger is on, or -1 where there is nothing to tap. */
  private int stripSlotAt(float x, float y) {
    if (!stripVisible() || y < stripTop() || y >= stripTop() + STRIP + 44) return -1;
    if (dictation == null && !candidates.isEmpty()) return -1; // They have a way of their own.
    if (dictation != null) return 1; // It has the whole strip, so a finger never leaves it.
    int third = Math.max(0, Math.min(2, (int) (3 * x / W)));
    return strip()[third] == null ? -1 : third;
  }

  private void tap(Place place) {
    unsure = true;
    if (place != null) place.tap.run();
  }

  private boolean hasKeyPreview(Key k) {
    return k != null
        && !privateEditor
        && settings.enabled("key_preview", true)
        && !page.equals("numpad")
        && !ICON_KEYS.contains(k.label)
        && k.label.length() <= 2;
  }

  /** Where the callout above a pressed key goes; the shoulders join its head to the key. */
  private record Callout(
      Key key, float left, float right, float top, float shoulderTop, float shoulderBottom) {
    /** Letters mostly behind the head are left out, or a sliver of them would show beside it. */
    boolean hidesLabel(Key k) {
      float x = k.rect.centerX(), y = k.rect.centerY();
      return k == key || (x > left && x < right && y > top && y < shoulderBottom);
    }
  }

  /**
   * The callout of a pressed character key, shaped like the iPhone's; null if the key
   * has none. The top row has less room, so its shoulders sit lower on the key.
   */
  private Callout callout(Key k) {
    if (!hasKeyPreview(k)) return null;
    RectF key = k.rect;
    float height = key.height();
    float visibleTop = scale > 0 ? boardY(0) : boardTop();
    float ceiling = Math.max(boardTop() - (stripVisible() ? STRIP : 0), visibleTop) + (stripVisible() ? 10f : 6f);
    float top = Math.max(ceiling, key.top - height * 1.42f);
    float shoulderTop = Math.max(key.top - height * 0.35f, top + height * 0.8f);
    float shoulderBottom = Math.min(shoulderTop + height * 0.44f, key.bottom - height * 0.3f);
    shoulderTop = Math.min(shoulderTop, shoulderBottom - height * 0.3f);
    if (shoulderTop - top < height * 0.4f) return null;
    float half = key.width() * 0.5f + Math.min(key.width() * 0.27f, 27f * cornerFactor());
    float left = Math.max(10f, key.centerX() - half), right = Math.min(W - 10f, left + 2 * half);
    return new Callout(k, right - 2 * half, right, top, shoulderTop, shoulderBottom);
  }

  private void drawCallout(Canvas c, Callout callout, boolean dark) {
    RectF key = callout.key.rect;
    float left = callout.left, right = callout.right, top = callout.top;
    float from = callout.shoulderTop, to = callout.shoulderBottom, drop = to - from;
    float cf = cornerFactor(), bottom = key.bottom + 2;
    float headRx = 36f * cf, headRy = headRx / boardHeight;
    float footRx = 31f * cf, footRy = footRx / boardHeight;
    // One line around the head and the key, with an S-curve for each shoulder.
    Path p = new Path();
    p.moveTo(left, from);
    p.lineTo(left, top + headRy);
    p.arcTo(left, top, left + 2 * headRx, top + 2 * headRy, 180, 90, false);
    p.arcTo(right - 2 * headRx, top, right, top + 2 * headRy, 270, 90, false);
    p.lineTo(right, from);
    p.cubicTo(right, from + drop * 0.35f, key.right, to - drop * 0.45f, key.right, to);
    p.lineTo(key.right, bottom - footRy);
    p.arcTo(key.right - 2 * footRx, bottom - 2 * footRy, key.right, bottom, 0, 90, false);
    p.arcTo(key.left, bottom - 2 * footRy, key.left + 2 * footRx, bottom, 90, 90, false);
    p.lineTo(key.left, to);
    p.cubicTo(key.left, to - drop * 0.45f, left, from + drop * 0.35f, left, from);
    p.close();
    drawFloating(c, p, dark ? 0xff626262 : Color.WHITE, dark);
    String label = cased(callout.key.label);
    pen();
    paint.setTypeface(keyFont);
    float head = from - top;
    paint.setTextSize(1.62f * letterSize(label) * Math.min(1f, Math.min(key.height(), head) / 108f));
    // Small letters sit low in their line, so they are lifted to look centred in the head too.
    boolean high = label.equals(label.toUpperCase(settings.current().locale()));
    float x = (left + right) / 2, y = top + head * (high ? 0.6f : 0.54f);
    int saved = c.save();
    c.scale(cf, cf / boardHeight, x, y);
    writeAround(c, label, x, y);
    c.restoreToCount(saved);
  }

  /** Capitals fill their whole height, so they are set slightly smaller than the rest, as on iOS. */
  private static float letterSize(String label) {
    return Character.isUpperCase(label.codePointAt(0)) ? 61 : 66;
  }

  private void drawKeyLabel(Canvas c, Key k) {
    String label = cased(k.label);
    pen();
    paint.setTypeface(keyFont);
    if (!page.equals("numpad")) {
      paint.setTextSize(label.length() > 2 ? 42 : numberRowKeys.contains(k) ? 50 : letterSize(label));
      if (label.length() > 1) paint.setLetterSpacing(LABEL_LETTER_SPACING);
      write(c, label, k.rect);
      return;
    }
    // The letters of a phone go below the digits, if the keys are high enough.
    float x = k.rect.centerX(), y = k.rect.centerY();
    boolean digit = writes(k) && Character.isDigit(label.charAt(0)), high = boardHeight >= 0.65f;
    String below = digit && high ? NUMPAD_LETTERS.get(label) : null;
    int saved = unstretch(c, x, y);
    paint.setTextSize(digit ? 80 : 76);
    writeAround(c, label, x, digit && high && !label.equals("0") ? y - 16 : y);
    if (below != null) {
      fill(isDark() ? 0xffdfdfdf : 0xff45464a);
      paint.setTypeface(mediumFont);
      paint.setTextSize(24);
      paint.setLetterSpacing(0.14f);
      writeAround(c, below, x, y + 42);
    }
    c.restoreToCount(saved);
  }

  /** Gets the paint ready for the lines of an icon. */
  private void stroke(float width) {
    pen();
    line(paint, width);
  }

  private static void line(Paint p, float width) {
    roundLines(p);
    p.setStrokeWidth(width);
  }

  /** Makes a paint draw lines with round ends and corners, as all symbols of the app have them. */
  public static void roundLines(Paint pen) {
    pen.setStyle(Paint.Style.STROKE);
    pen.setStrokeCap(Paint.Cap.ROUND);
    pen.setStrokeJoin(Paint.Join.ROUND);
  }

  private void drawKeyIcon(Canvas c, Key k) {
    float g = glyphFactor();
    if (page.equals("numpad") && k.label.equals("delete")) g *= 1.2f;
    int saved = c.save();
    c.translate(k.rect.centerX(), k.rect.centerY());
    c.scale(g, g / boardHeight);
    switch (k.label) {
      case "shift" -> drawShift(c);
      case "delete" -> {
        // A label that points to the left, around a cross.
        drawRounded(c, outline(-31, -0.5f, -12, -21.5f, 30, -21.5f, 30, 20.5f, -12, 20.5f), 5);
        c.drawLine(-1, -8.5f, 15, 7.5f, paint);
        c.drawLine(-1, 7.5f, 15, -8.5f, paint);
      }
      case "return" -> drawEnter(c, k, g);
      case "emoji" -> drawEmojiGlyph(c, 27);
      case "globe" -> {
        pen();
        drawGlobeGlyph(c, paint, 26, paint.getColor(), 3.6f);
      }
      default -> {}
    }
    c.restoreToCount(saved);
  }

  /** A closed line through these points, each given by its place to the right and down from the middle of the key. */
  private static Path outline(float... points) {
    Path p = new Path();
    follow(p, points);
    p.close();
    return p;
  }

  /** Draws the edge of an icon with rounded corners, and leaves the paint ready for more lines of the same kind. */
  private void drawRounded(Canvas c, Path shape, float radius) {
    stroke(5.5f);
    paint.setPathEffect(new CornerPathEffect(radius));
    c.drawPath(shape, paint);
    paint.setPathEffect(null);
  }

  /**
   * Rounded arrow as on iOS: outlined when off, filled for one capital, filled and lifted above a bar for Caps Lock.
   */
  private void drawShift(Canvas c) {
    float tip = caps ? -30 : -25, wing = caps ? -3 : 2, foot = caps ? 13 : 25;
    Path arrow = outline(0, tip, 27, wing, 11, wing, 11, foot, -11, foot, -11, wing, -27, wing);
    if (upper) {
      pen();
      paint.setPathEffect(new CornerPathEffect(4));
      c.drawPath(arrow, paint);
    }
    drawRounded(c, arrow, 4); // Also around the filled one, so that both have the same size.
    if (!caps) return;
    pen();
    c.drawRoundRect(new RectF(-13, 21, 13, 27), 2.5f, 2.5f, paint);
  }

  /** The return key shows with an icon what it does, unless the app has a name of its own for that. */
  private void drawEnter(Canvas c, Key k, float g) {
    stroke(6.1f);
    if (enter.blue()) paint.setColor(Color.WHITE);
    Path p = new Path();
    switch (enter.label) {
      case "":
        // Bold, clean iOS return-left arrow: straight vertical stem rounding into a horizontal
        // left shaft and symmetric chevron arrowhead.
        p.moveTo(25, -16);
        p.lineTo(25, -3);
        p.quadTo(25, 6, 16, 6);
        p.lineTo(-24, 6);
        p.moveTo(-9, -9);
        p.lineTo(-24, 6);
        p.lineTo(-9, 21);
        break;
      case EnterKey.SEARCH:
        c.drawCircle(-6.2f, -6.2f, 21.3f, paint);
        paint.setStrokeWidth(7.4f);
        p.moveTo(9.6f, 9.6f);
        p.lineTo(26.8f, 26.8f);
        break;
      case EnterKey.DONE:
        p.moveTo(-29, 1);
        p.lineTo(-7.5f, 22.8f);
        p.lineTo(29, -22.8f);
        break;
      case EnterKey.SEND:
        p.moveTo(0, 26);
        p.lineTo(0, -26);
        p.moveTo(-20, -6);
        p.lineTo(0, -26);
        p.lineTo(20, -6);
        break;
      case EnterKey.NEXT:
        p.moveTo(-26, 0);
        p.lineTo(26, 0);
        p.moveTo(6, -20);
        p.lineTo(26, 0);
        p.lineTo(6, 20);
        break;
      case EnterKey.PREVIOUS:
        p.moveTo(26, 0);
        p.lineTo(-26, 0);
        p.moveTo(-6, -20);
        p.lineTo(-26, 0);
        p.lineTo(-6, 20);
        break;
      default:
        pen();
        if (enter.blue()) paint.setColor(Color.WHITE);
        paint.setTypeface(keyFont);
        paint.setLetterSpacing(LABEL_LETTER_SPACING);
        fit(enter.label, 40, k.rect.width() / g - 28);
        writeAround(c, enter.label, 0, 0);
        return;
    }
    c.drawPath(p, paint);
  }

  /** The mouth of the emoji key's face, and the part of it, and more, that lies below the teeth. */
  private static final Path GRIN = new Path(), BELOW_TEETH = new Path();

  static {
    GRIN.moveTo(-15.5f, 3);
    GRIN.quadTo(0, 6, 15.5f, 3);
    GRIN.cubicTo(15, 14.5f, 8, 18.5f, 0, 18.5f);
    GRIN.cubicTo(-8, 18.5f, -15, 14.5f, -15.5f, 3);
    GRIN.close();
    BELOW_TEETH.moveTo(-20, 9);
    BELOW_TEETH.quadTo(0, 12.5f, 20, 9);
    BELOW_TEETH.lineTo(20, 24);
    BELOW_TEETH.lineTo(-20, 24);
    BELOW_TEETH.close();
  }

  /**
   * The emoji key's face, drawn in code at the origin: an outlined circle, two upright oval eyes
   * and a grinning mouth whose lower part is filled, leaving a band of teeth in the key colour.
   */
  private void drawEmojiGlyph(Canvas c, float radius) {
    c.save();
    c.scale(radius / 27f, radius / 27f);
    stroke(5.3f);
    c.drawCircle(0, 0, 25, paint);
    pen();
    c.drawOval(new RectF(-11.5f, -13.5f, -5, -2.5f), paint);
    c.drawOval(new RectF(5, -13.5f, 11.5f, -2.5f), paint);
    c.save();
    c.clipPath(GRIN);
    c.drawPath(BELOW_TEETH, paint);
    c.restore();
    stroke(3.9f);
    c.drawPath(GRIN, paint);
    c.restore();
  }

  /** The globe below the keys, in design units, and the scale of the microphone beside it. */
  public static final float GLOBE_RADIUS = 35, GLOBE_STROKE = 5, MICROPHONE_SCALE = 0.94f, MICROPHONE_STROKE = 5.8f;

  /** The globe and microphone below the keys are as dark as the letters, as on iOS 26. */
  public static int bottomGlyphColor(boolean dark) {
    return dark ? Color.WHITE : Color.BLACK;
  }

  /** Draws the iOS globe centered at the origin with radius {@code r}. */
  public static void drawGlobeGlyph(Canvas c, Paint p, float r, int color, float strokeWidth) {
    float y = r * 0.5f, half = (float) Math.sqrt(r * r - y * y);
    p.setColor(color);
    line(p, strokeWidth);
    c.drawCircle(0, 0, r, p);
    c.drawOval(-r * (14.5f / 33f), -r, r * (14.5f / 33f), r, p);
    c.drawLine(0, -r, 0, r, p);
    c.drawLine(-r, 0, r, 0, p);
    c.drawLine(-half, -y, half, -y, p);
    c.drawLine(-half, y, half, y, p);
  }

  /** Draws the iOS outline microphone centered at the origin in 1179-unit design scale. */
  public static void drawMicrophoneOutline(Canvas c, Paint p, int color, float strokeWidth) {
    p.setColor(color);
    line(p, strokeWidth);
    c.drawRoundRect(new RectF(-11, -40, 11, 8), 11, 11, p);
    Path stand = new Path();
    stand.moveTo(-23, -10);
    stand.lineTo(-23, -2);
    stand.cubicTo(-23, 29, 23, 29, 23, -2);
    stand.lineTo(23, -10);
    c.drawPath(stand, p);
    c.drawLine(0, 21, 0, 37, p);
    c.drawLine(-16, 37, 16, 37, p);
  }

  /** The globe below the keys: tap for the next typing language, hold for other keyboards. */
  private void drawGlobe(Canvas c) {
    int saved = unstretch(c, GLOBE_X, BAR_Y);
    c.translate(GLOBE_X, BAR_Y);
    drawGlobeGlyph(c, paint, GLOBE_RADIUS, bottomGlyphColor(isDark()), GLOBE_STROKE);
    c.restoreToCount(saved);
  }

  /**
   * The microphone below the keys. While it listens it is turned inside out, as on iOS 26: a light
   * glyph on a dark grey disc of 48 points, or a dark one on white in dark mode.
   */
  private void drawMicrophone(Canvas c) {
    int color = bottomGlyphColor(isDark());
    float stroke = MICROPHONE_STROKE;
    int saved = unstretch(c, MICROPHONE_X, BAR_Y);
    c.translate(MICROPHONE_X, BAR_Y);
    if (dictation == null) c.scale(MICROPHONE_SCALE, MICROPHONE_SCALE);
    else {
      fill(isDark() ? Color.WHITE : 0xff50555c);
      // The keys are close, so it is a little smaller, above all on a low board.
      c.drawCircle(0, -1.5f, Math.min(72, (BAR_Y - KEYS_BOTTOM) * boardHeight / glyphFactor() - 11), paint);
      color = isDark() ? 0xff28282a : 0xfff0f2f4;
      stroke = 5.2f;
    }
    drawMicrophoneOutline(c, paint, color, stroke);
    c.restoreToCount(saved);
  }

  /** The pane for the accent choices over the pressed key. */
  private void drawPane(Canvas c, Accents open) {
    boolean dark = isDark();
    drawFloating(c, rounded(pane(open), paneRadius()), dark ? 0xff4a4a4c : Color.WHITE, dark);
  }

  /** The pane in whole pixels, so that its edges are equally sharp and what lies in it keeps one distance. */
  private RectF pane(Accents open) {
    RectF pane = new RectF();
    boardMatrix.mapRect(pane, open.rect);
    pane.set(Math.round(pane.left), Math.round(pane.top), Math.round(pane.right), Math.round(pane.bottom));
    return pane;
  }

  private float paneRadius() {
    return Accents.RADIUS * cornerFactor() * scale;
  }

  /** A rounded rectangle given in pixels, as a shape of the board. */
  private Path rounded(RectF pixels, float radius) {
    Path shape = new Path();
    shape.addRoundRect(pixels, radius, radius, Path.Direction.CW);
    Matrix back = new Matrix();
    if (boardMatrix.invert(back)) shape.transform(back);
    return shape;
  }

  /** The accents, and the grey highlight that glides to the chosen one, as on iOS 26. */
  private void drawChoices(Canvas c, Accents open) {
    // The same distance to the pane all around, also in the corners: both are round about one middle.
    RectF inside = pane(open);
    float gap = Math.round(Accents.PAD * scale), radius = paneRadius() - gap;
    inside.inset(gap, gap);
    float width = inside.width() / open.cells.size(), left = inside.left + pill.value * width, right = left + width;
    if (pill.velocity == 0) {
      left = Math.round(left);
      right = Math.round(right);
    }
    // It stretches along its path while it moves.
    float more = width / 2 * Math.min(0.22f, Math.abs(pill.velocity) * 0.012f);
    RectF highlight =
        new RectF(
            Math.max(inside.left, left - more), inside.top, Math.min(inside.right, right + more), inside.bottom);
    Path shape = rounded(highlight, Math.max(0, radius));
    int color = isDark() ? 0x33fffffe : 0x37767680;
    if (c.isHardwareAccelerated()) {
      Smooth smooth = new Smooth(shape, pillMasks[pillMaskSlot]);
      pillMasks[pillMaskSlot] = smooth.mask;
      pillMaskSlot = (pillMaskSlot + 1) % pillMasks.length;
      fill(color);
      smooth.draw(c);
    }
    c.save();
    c.concat(boardMatrix);
    if (!c.isHardwareAccelerated()) {
      fill(color);
      c.drawPath(shape, paint);
    }
    for (Key cell : open.cells) {
      String label = cased(cell.label);
      pen();
      paint.setTypeface(keyFont);
      if (label.length() > 1) {
        paint.setLetterSpacing(LABEL_LETTER_SPACING);
        fit(label, 42, cell.rect.width() / glyphFactor() - 16);
      } else {
        paint.setTextSize(letterSize(label));
      }
      write(c, label, cell.rect);
    }
    c.restore();
  }

  /** What holding this key offers, from left to right, or null when the key has no popup. */
  private List<String> popupLabels(Key key, boolean opensRight) {
    if (page.equals("numpad")) return null;
    Languages.Language language = settings.current();
    if (page.equals("letters") && addressKeys && !privateEditor && key.label.equals("."))
      return language.domainLabels(opensRight);
    return language.hasPopup(key.label) ? language.popupLabels(key.label, opensRight) : null;
  }

  /** Opens the alternates of a key, if it has some, once it has been held for long enough. */
  private void awaitAccents(Key key) {
    boolean opensRight = key.rect.centerX() < W / 2;
    List<String> labels = popupLabels(key, opensRight);
    if (labels == null) return;
    handler.postDelayed(
        () -> {
          if (pressed != key) return;
          // They open towards the middle of the screen.
          accents = Accents.over(key, labels, opensRight);
          chosen = accents.own;
          pill.snap(chosen);
          longPressed = true;
          output.popup(true);
          invalidate();
        },
        settings.number("long_press", 360));
  }

  /** Moves the highlight to the accent that the finger is on now. */
  private void choose(float x) {
    float cell = accents.cells.get(0).rect.width(), from = accents.rect.left + Accents.PAD;
    int now = Math.max(0, Math.min(accents.cells.size() - 1, (int) Math.floor((x - from) / cell)));
    if (now == chosen) return;
    pill.target = chosen = now;
    motion.start();
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
  }

  /** How long the space bar or the globe is held until that is no tap any more. */
  private long holdMs() {
    return Math.max(450, settings.number("long_press", 360));
  }

  private boolean opensTrackpad(Key key) {
    return !emojiSearch && key != null && key.label.equals("space");
  }

  private void startTrackpad(boolean dragged) {
    handler.removeCallbacksAndMessages(null);
    path = null;
    trackpad = longPressed = true;
    trackpadDragged = dragged;
    padX = touchX;
    padY = touchY;
    blank.target = 1;
    motion.start();
    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
  }

  /** Steps the cursor by whole characters and lines as the finger travels. */
  private void dragTrackpad(float x, float y) {
    float dp = getResources().getDisplayMetrics().density / scale;
    float column = PAD_COLUMN * dp, row = PAD_ROW * dp / boardHeight;
    int columns = (int) ((x - padX) / column);
    if (columns != 0) {
      padX += columns * column;
      // A thumb swings in an arc: only travel steeper than 45 degrees adds up to a line.
      float drift = Math.abs(columns) * column / boardHeight;
      padY += Math.max(-drift, Math.min(drift, y - padY));
    }
    // One line per event, so each one can see where the last has put the cursor.
    int rows = (int) Math.signum((int) ((y - padY) / row));
    padY += rows * row;
    if (columns != 0 || rows != 0) output.cursor(columns, rows);
  }

  private void endTrackpad() {
    trackpadDragged = false;
    if (!trackpad) return;
    trackpad = false;
    blank.target = 0;
    motion.start();
  }

  /** How far a finger may wander and still tap, in units of the layout. */
  private float slop() {
    return android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop() / scale;
  }

  /** How far the finger is from where it came down. */
  private float travel(float x, float y) {
    return (float) Math.hypot(x - downX, (y - downY) * boardHeight);
  }

  /** The lower edge of the last row of keys, and below it the middle of the globe and of the microphone. */
  private static final float KEYS_BOTTOM = 2346, BAR_Y = 2426, GLOBE_X = 124, MICROPHONE_X = 1051;
  /** From their middle to the edge of the screen; the emoji panel has them at the same place. */
  public static final float BAR_FOOT = H - BAR_Y;
  /**
   * How far above and beside their middle a finger still means them, which is hardly more than the picture. What lands
   * elsewhere just below the keys was meant for a key: whoever hits Return too low does not want to dictate.
   */
  private static final float BAR_UP = 36, BAR_SIDE = 80;

  private boolean onBar(float x, float y, float middle) {
    boolean disc = dictation != null && middle == MICROPHONE_X; // While it listens there is more of it.
    return y >= (disc ? KEYS_BOTTOM + 8 : BAR_Y - BAR_UP) && Math.abs(x - middle) <= BAR_SIDE;
  }

  /** The key at a place, or the nearest one: between the keys nobody aims. Null beside them. */
  private Key hit(float x, float y) {
    boolean landscape = compactLandscape();
    // Lower down begin the gestures of the phone.
    float maxY = landscape ? boardBottom(true) : (page.equals("numpad") ? 2460 : BAR_Y);
    float minY = (page.equals("numpad") ? 1690 : 1696) - extra();
    if (x < 0 || x > W || y < minY || y >= maxY) return null;
    List<Key> all = keys(page);
    Key nearest = null;
    if (page.equals("numpad")) {
      for (Key key : all) {
        if (key.rect.contains(x, y)) return key;
      }
      float bestDist = Float.MAX_VALUE;
      for (Key key : all) {
        float dx = Math.max(0f, Math.max(key.rect.left - x, x - key.rect.right));
        float dy = Math.max(0f, Math.max(key.rect.top - y, y - key.rect.bottom));
        if (dx > 20f || dy > 24f) continue;
        float dist = dx * dx + dy * dy;
        if (dist < bestDist) {
          bestDist = dist;
          nearest = key;
        }
      }
      return nearest;
    }
    // First the row, then the key in it.
    float row = 0, bestY = Float.MAX_VALUE, bestX = Float.MAX_VALUE;
    for (Key key : all) {
      float dy = Math.abs(key.rect.centerY() - y);
      if (dy < bestY) {
        bestY = dy;
        row = key.rect.centerY();
      }
    }
    for (Key key : all) {
      if (Math.abs(key.rect.centerY() - row) > 1) continue;
      float dx = Math.max(0, Math.max(key.rect.left - x, x - key.rect.right));
      if (dx < bestX) {
        bestX = dx;
        nearest = key;
      }
    }
    return nearest;
  }

  /** The key a tap means: the one under it, or a neighbouring letter that fits the word better. */
  private Key target(float x, float y) {
    Key plain = hit(x, y);
    targeted = false;
    if (plain == null || !page.equals("letters")) return plain;
    int index = letterKeys.indexOf(plain);
    if (index < 0 && !BELOW.contains(plain.label)) return plain;
    NextKeys.Odds odds = output.nextLetters();
    index = index < 0 ? targets.above(x, y - PANEL_TOP, odds) : targets.resolve(x, y - PANEL_TOP, index, odds);
    if (index < 0) return plain;
    Key key = letterKeys.get(index);
    targeted = key != plain;
    return key;
  }

  /** What "Show key areas" draws, kept until other letters fit next. */
  private KeyAreas areas;
  private final Path areaLines = new Path();

  /** The border of every letter's area. */
  private void drawTargets(Canvas c) {
    if (!page.equals("letters") || trackpad || !settings.enabled("show_targets", false)) return;
    ensureLayout();
    NextKeys.Odds odds = output.nextLetters();
    if (areas == null || !areas.show(targets, odds)) {
      areas = new KeyAreas(targets, odds);
      areaLines.rewind();
      for (float[] line : areas.lines) follow(areaLines, line);
    }
    c.save();
    c.translate(0, PANEL_TOP);
    fill(isDark() ? 0x99409cff : 0x800a7cff);
    line(paint, 3.2f);
    c.drawPath(areaLines, paint);
    c.restore();
  }

  private static void follow(Path path, float[] line) {
    for (int i = 0; i < line.length; i += 2)
      if (i == 0) path.moveTo(line[0], line[1]);
      else path.lineTo(line[i], line[i + 1]);
  }

  /** Goes on deleting while Backspace is held, and after a while by whole words, at a calmer pace. */
  private void deleteMore() {
    if (pressed == null || !pressed.label.equals("delete") || removals > 0 && !isAttachedToWindow()) return;
    boolean words = !privateEditor && !page.equals("numpad") && ++deleteRepeats > 14;
    if (words) output.deleteWord();
    else output.delete();
    handler.postDelayed(this::deleteMore, words ? 190 : settings.number("delete_repeat", 65));
  }

  /** Whether a finger is still on a key, or has only rolled a little over its edge. */
  private static boolean holds(RectF key, float beside, float above, float x, float y) {
    return Math.abs(x - key.centerX()) <= key.width() / 2 + beside
        && Math.abs(y - key.centerY()) <= key.height() / 2 + above;
  }

  /** Whether a key stands for one character. A finger may slide from one of these to the next. */
  private static boolean writes(Key key) {
    return key != null && key.label.length() == 1;
  }

  /** Does what a key says once it is let go of. */
  private void commit(Key key) {
    switch (key.label) {
      case "delete", "globe" -> {} // Delete has acted when it went down, and the globe has its own way in fingerUp.
      case "shift" -> {
        // Two taps in a row make all letters capitals.
        long now = SystemClock.uptimeMillis();
        caps = now - lastShift < settings.number("shift_double", 330);
        upper = caps || !upper;
        lastShift = now;
        shifted = true;
      }
      case "space" -> {
        emit(" ");
        unsure = true;
        shifted = false;
        page = numericEditor ? "numpad" : "letters";
      }
      case "return" -> {
        unsure = true;
        shifted = false;
        output.enter(); // The editor says afterwards whether a capital comes next.
      }
      case "emoji" -> output.emoji();
      case "123" -> page = "numbers";
      case "#+=" -> page = "symbols";
      case "ABC" -> {
        page = "letters";
        // On the other pages nobody sees Shift, so what the editor said there counts from now on.
        if (!caps && !shifted) upper = capital;
      }
      default -> {
        askForCapital();
        emit(cased(key.label));
        lettersGoOn();
        unsure = !page.equals("letters");
        // An apostrophe stands inside a word, "don't", so the letters come back at once, as on iOS.
        if (!page.equals("numpad") && key.label.equals("\u2019")) page = "letters";
      }
    }
    invalidate();
  }

  /** Who types fast enough lets go of a letter before the editor has said whether it is a capital. */
  private void askForCapital() {
    if (!unsure || !page.equals("letters")) return;
    unsure = false;
    if (!caps && !shifted) output.shiftCheck();
  }

  /** After a letter comes a small one, until the editor says something else. */
  private void lettersGoOn() {
    if (!caps) upper = false;
    capital = shifted = false;
  }

  // ---- Swipes ----

  /**
   * The keys below the letters. So far into them a finger that slides away meant a letter right above; what a
   * tap there means is up to {@link KeyTargets#above}.
   */
  private static final Set<String> BELOW = Set.of("123", "emoji", "space", "return");
  private static final float EDGE = 20;

  /** Whether a finger that comes down here may swipe a word from this key. */
  private boolean swipesFrom(Key key, float y) {
    if (key == null || !page.equals("letters")) return false;
    boolean edge = BELOW.contains(key.label) && y < key.rect.top + EDGE;
    return (edge || letterKeys.contains(key)) && output.swipes();
  }

  /** Follows the finger, with the moments between two frames that the system hands over in one go. */
  private void follow(MotionEvent e, int index) {
    int before = e.getHistorySize();
    for (int h = 0; h < before; h++)
      pass(e.getHistoricalX(index, h), e.getHistoricalY(index, h), e.getHistoricalEventTime(h), false);
    // After such moments the last one is only where the system expects the finger to be by now.
    boolean guess = before > 0 && e.getActionMasked() == MotionEvent.ACTION_MOVE;
    pass(e.getX(index), e.getY(index), e.getEventTime(), guess);
  }

  private void pass(float pixelX, float pixelY, long time, boolean guess) {
    path.add(boardX(pixelX), boardY(pixelY / scale) - PANEL_TOP, time, guess);
    if (traced) trail.add(pixelX, pixelY, time, guess);
  }

  /** From the height on the screen to that on the board, which is drawn stretched. */
  private float boardY(float screenY) {
    return (screenY - shiftY - boardBottom() * (1 - boardHeight)) / boardHeight;
  }

  private float boardX(float pixels) {
    return (pixels - getPaddingLeft()) / scale;
  }

  /** How far the finger went from where it came down, in steps from key to key. */
  private float reach() {
    return path.reach(boardHeight) / targets.step();
  }

  /** How far a finger has to go by now to swipe a word in the middle of fast typing. */
  private float reachInHaste(long time) {
    return SWIPES_IN_HASTE + FLICK * Math.max(0, 1 - (time - pressTime) / (float) TAP_MS);
  }

  /** Follows a finger that came down on a letter; from some way on it no longer presses that key. */
  private void followSwipe(MotionEvent e, int index) {
    follow(e, index);
    long time = e.getEventTime();
    float reach = reach();
    boolean haste = pressTime - lastTap < HASTE_MS, word = reach >= (haste ? reachInHaste(time) : SWIPES);
    if (!trailing) {
      if (reach < TRAILS || longPressed || accents != null) return;
      handler.removeCallbacksAndMessages(null);
      trailing = true;
      swipedFrom = pressed;
      pressed = null;
      invalidate();
    }
    if (!traced && (word || !haste || time - pressTime >= TAP_MS)) {
      traced = true;
      SwipeTrail dry = lastTrail;
      lastTrail = trail;
      trail = dry;
      trail.start();
      path.each((x, y, at) -> trail.add(getPaddingLeft() + x * scale, screenY(y + PANEL_TOP) * scale, at, false));
      invalidate();
    }
    if (!swiping && word) {
      swiping = true;
      output.swipeStarted();
    }
    if (swiping) output.swipeMoved(path, boardHeight, upper, caps);
  }

  private float screenY(float boardY) {
    return boardY * boardHeight + shiftY + boardBottom() * (1 - boardHeight);
  }

  /**
   * The finger lifted, or another one came down: writes the word, or the key if it hardly moved.
   *
   * @param typing whether another finger came down. Then two thumbs type, and this one may have slipped.
   */
  private void endSwipe(long time, boolean typing) {
    SwipePath done = path;
    boolean word = swiping && !(typing && reach() < reachInHaste(time)), slipped = swiping && !word;
    Key from = swipedFrom;
    trail.release();
    dropSwipe();
    if (slipped) output.swipeCancelled();
    if (!shifted) applyCapital(); // The editor may have said something while the finger was on its way.
    if (word) {
      askForCapital();
      output.swiped(done, boardHeight, upper, caps);
      lettersGoOn();
    } else if (from != null) {
      lastTap = time;
      touchX = downX;
      touchY = downY;
      commit(from);
    }
    invalidate();
  }

  private void dropSwipe() {
    path = null;
    trailing = traced = swiping = false;
    swipedFrom = null;
  }

  // ---- Fingers ----

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (accents != null) ensureLayout(); // Another language may have come meanwhile, whose keys have other accents.
    int action = e.getActionMasked(), finger = e.getPointerId(e.getActionIndex());
    switch (action) {
      case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
        float x = e.getX(e.getActionIndex());
        if (getPaddingLeft() > 0 && (x < getPaddingLeft() || x >= getWidth() - getPaddingRight()))
          return action == MotionEvent.ACTION_POINTER_DOWN;
        if (action == MotionEvent.ACTION_POINTER_DOWN && !takesOver(e.getEventTime())) return true;
        activePointer = finger;
        locate(e);
        fingerDown(e);
      }
      case MotionEvent.ACTION_MOVE -> fingerMoved(e, locate(e));
      case MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
        // Only the finger that counts can end anything.
        if (action == MotionEvent.ACTION_UP || finger == activePointer) fingerUp(e, locate(e));
      }
      case MotionEvent.ACTION_CANCEL -> {
        trail.release();
        letGo();
        invalidate();
      }
      default -> {}
    }
    return true;
  }

  /** Notes where the finger that counts is, and tells its place in the event. */
  private int locate(MotionEvent e) {
    int index = Math.max(0, e.findPointerIndex(activePointer));
    touchX = boardX(e.getX(index));
    touchY = boardY(e.getY(index) / scale);
    return index;
  }

  /**
   * Another finger comes down before the last one is lifted, as in fast typing: what the last one was on is done now.
   *
   * @return whether the new finger counts from here on, as if it were the first
   */
  private boolean takesOver(long time) {
    if (accents != null || trackpad) return false;
    int before = removals;
    handler.removeCallbacksAndMessages(null);
    if (globeDown) {
      globeDown = false;
      pressed = null;
      invalidate();
      output.next();
      return false;
    }
    microphoneDown = false;
    if (candidates.held()) candidates.up();
    else if (stripSlot >= 0) {
      // The next key is down before the finger has left the suggestion. Whatever else the strip has takes a
      // tap of its own.
      Place place = strip()[stripSlot];
      stripSlot = -1;
      if (place != null && (place.shows == Shows.WORD || place.shows == Shows.EMOJI)) tap(place);
    } else if (trailing) endSwipe(time, true);
    else if (pressed != null && !longPressed) {
      lastTap = time;
      commit(pressed);
    }
    // The emoji have come in place of the keys, say. A Backspace that began now would go on for ever.
    if (removals != before) return false;
    path = null;
    pressed = null;
    // What the editor said while the last key was down, such as Backspace, is for this one.
    if (!shifted) applyCapital();
    return true;
  }

  private void fingerDown(MotionEvent e) {
    float x = touchX, y = touchY;
    downX = x;
    downY = y;
    pressTime = e.getEventTime();
    longPressed = false;
    slidingText = false; // Only a finger that comes down on a letter slides on to others.
    if (dictation == null && stripVisible() && y >= stripTop() && y < stripTop() + STRIP + 44 && candidates.down(x)) {
      pressed = null;
      tick();
      invalidate();
      return;
    }
    stripSlot = stripSlotAt(x, y);
    if (stripSlot >= 0) {
      tick();
      invalidate();
      return;
    }
    boolean bar = !compactLandscape() && !page.equals("numpad") && !emojiSearch;
    if (bar && !privateEditor && onBar(x, y, MICROPHONE_X)) {
      // It begins to listen on release, as the way home and other gestures of the phone start here too.
      microphoneDown = true;
      return;
    }
    if (bar && onBar(x, y, GLOBE_X)) {
      pressed = null;
      tick();
      holdGlobe();
      return;
    }
    pressed = target(x, y);
    deleteRepeats = 0;
    trackpadDragged = false;
    slidingText = writes(pressed);
    path = null;
    if (swipesFrom(pressed, y)) {
      path = new SwipePath();
      path.add(x, y - PANEL_TOP, e.getEventTime(), false);
    }
    if (pressed == null) return;
    tick();
    if (settings.enabled("sound", false))
      getContext().getSystemService(AudioManager.class).playSoundEffect(AudioManager.FX_KEY_CLICK, 0.3f);
    if (pressed.label.equals("delete")) {
      output.backspace();
      output.delete();
      handler.postDelayed(this::deleteMore, settings.number("delete_delay", 380));
    } else if (pressed.label.equals("globe")) holdGlobe();
    else if (opensTrackpad(hit(x, y)))
      // Also where a tap would mean the letter above: who holds the space bar moves the cursor.
      handler.postDelayed(
          () -> {
            if (pressed != null && !swiping) startTrackpad(false);
          },
          holdMs());
    else awaitAccents(pressed);
    invalidate();
  }

  /** Lets a key be felt, if the user wants that. */
  private void tick() {
    if (settings.enabled("haptic", false)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
  }

  /**
   * Next language on release; a hold lists the other keyboards, like the iOS globe. The choice is made at release from
   * the touch's own timestamps, so a busy main thread that delivers the release late cannot turn a tap into a hold.
   */
  private void holdGlobe() {
    globeDown = true;
    handler.postDelayed(
        () -> {
          if (globeDown) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        },
        holdMs());
  }

  private void fingerMoved(MotionEvent e, int index) {
    float x = touchX, y = touchY;
    if (candidates.held()) {
      candidates.move(x, slop(), e.getEventTime());
      invalidate();
    } else if (microphoneDown || globeDown && pressed == null) {
      // A finger that travels means something else, wherever it is lifted. In landscape the globe is a key like others.
      if (travel(x, y) <= 2 * slop()) return;
      microphoneDown = globeDown = false;
      handler.removeCallbacksAndMessages(null);
    } else if (stripSlot >= 0) {
      if (stripSlotAt(x, y) == stripSlot) return;
      stripSlot = -1;
      invalidate();
    } else if (trackpad) {
      trackpadDragged |= e.getEventTime() - pressTime >= holdMs() || Math.abs(x - downX) > 42;
      if (trackpadDragged) dragTrackpad(x, y);
    } else if (accents != null) choose(x);
    else if (path != null) followSwipe(e, index);
    else if (opensTrackpad(pressed) && Math.abs(x - downX) > 42) startTrackpad(true);
    else if (!longPressed) slide(x, y);
  }

  /** A finger that came down on a letter or a sign slides to the next one; one on another key slides off it. */
  private void slide(float x, float y) {
    if (targeted) {
      // A letter chosen by the word starts outside its cap: only a real slide moves off it.
      if (travel(x, y) < slop()) return;
      targeted = false;
    }
    if (pressed != null && (slidingText ? holds(pressed.rect, 22, 28, x, y) : holds(pressed.rect, 30, 35, x, y))) return;
    Key over = slidingText ? hit(x, y) : null;
    if (!writes(over)) over = null;
    if (over == pressed) return;
    handler.removeCallbacksAndMessages(null);
    globeDown = false;
    pressed = over;
    if (over != null) awaitAccents(over);
    invalidate();
  }

  private void fingerUp(MotionEvent e, int index) {
    boolean stayed = travel(touchX, touchY) <= 2 * slop(), held = e.getEventTime() - pressTime >= holdMs();
    handler.removeCallbacksAndMessages(null);
    slidingText = false;
    if (candidates.held()) {
      activePointer = -1;
      candidates.up();
      invalidate();
    } else if (globeDown) {
      boolean tapped = pressed != null || stayed;
      globeDown = false;
      pressed = null;
      activePointer = -1;
      invalidate();
      if (tapped && held) output.keyboardPicker();
      else if (tapped) output.next();
    } else if (microphoneDown) {
      microphoneDown = false;
      activePointer = -1;
      if (stayed) output.dictate();
    } else if (stripSlot >= 0) {
      Place place = strip()[stripSlot];
      stripSlot = activePointer = -1;
      tap(place);
      invalidate();
    } else if (trailing) {
      follow(e, index);
      endSwipe(e.getEventTime(), false);
      activePointer = -1;
      performClick();
    } else liftKey(e, held);
  }

  /** The finger leaves a key or the open accents, or whatever it was on is over already. */
  private void liftKey(MotionEvent e, boolean held) {
    path = null;
    lastTap = e.getEventTime();
    if (accents != null) {
      askForCapital();
      String picked = cased(accents.cells.get(chosen).label);
      emit(picked);
      lettersGoOn();
      unsure = !page.equals("letters");
      if (!page.equals("numpad") && (picked.equals("\u2019") || picked.equals("'"))) page = "letters";
      output.popup(false);
    } else if (pressed != null) {
      // As with the globe, judge space taps by the touch's own timestamps: a busy main thread
      // can deliver the release after the hold timer has fired, or before it gets to run.
      boolean tapped = opensTrackpad(pressed) || trackpad ? !trackpadDragged && !held : !longPressed;
      if (tapped) commit(pressed);
    }
    boolean moved = pressed != null && (pressed.label.equals("delete") || pressed.label.equals("return"));
    pressed = null;
    accents = null;
    activePointer = -1;
    endTrackpad();
    if (moved) output.shiftCheck();
    performClick();
    invalidate();
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }

  @Override
  protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    settings.prefs.registerOnSharedPreferenceChangeListener(settingsListener);
  }

  @Override
  protected void onDetachedFromWindow() {
    settings.prefs.unregisterOnSharedPreferenceChangeListener(settingsListener);
    removals++;
    letGo(); // Tells whoever made room for the accents, too: the keys may come back into the same window.
    trail.clear();
    lastTrail.clear();
    removeCallbacks(nextFrame);
    hurry(false);
    motion.stop();
    super.onDetachedFromWindow();
  }
}
