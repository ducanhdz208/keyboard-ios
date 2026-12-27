// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Toast;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Native Canvas keyboard. Layouts are generated from row rules; labels use the Inter font. */
public final class KeyboardProofView extends View {
  private static final float W = 1179, PANEL_TOP = 1650, ROW = 162, H = PANEL_TOP + KeyboardLayoutMetrics.BOARD_UNITS;
  /** The suggestion strip above the board; it also uses the board's top margin below it. */
  static final float STRIP = 58;
  /** From the top of the board, below the strip, to its first keys. */
  private static final float TOP_GAP = 78;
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
  private static final int BOARD = Color.rgb(226, 227, 232);
  private static final Set<String> ICON_KEYS =
      Set.of("shift", "delete", "return", "space", "emoji", "globe");
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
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

  public interface Output {
    default void key(String value, int x, int y) {
      text(value);
    }

    void text(String value);

    void delete();

    /** Backspace was pressed, before the first {@link #delete} of it. */
    default void backspace() {}

    void enter();

    void emoji();

    void settings();

    void next();

    /** Moves the text cursor by whole characters and lines; negative is left and up. */
    void cursor(int columns, int rows);

    void popup(boolean shown);

    default void deleteWord() {
      delete();
    }

    /** A suggestion strip slot was tapped; null (the idle middle) opens the clipboard list. */
    default void pick(String value) {}

    /** The emoji on the right of the strip was tapped. */
    default void pickEmoji() {}

    /** Re-reads the editor's capitalization after a held key that suppressed it. */
    default void shiftCheck() {}

    /** The microphone key: starts dictation, or stops the running one. */
    default void dictate() {}

    /** Holding the emoji key lists the other keyboards, like holding the iOS globe key. */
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

  private Output output;
  private boolean imeMode, privateEditor, numericEditor, stripShown, addressKeys, emojiSearch;
  private String enterLabel = "";
  // Search, Go, Send and Done draw as a blue key with a white icon, as on iOS.
  private boolean primaryEnter;
  // After a language switch the space bar shows the language name for a moment, as on iOS.
  private String spaceLabel;
  private long spaceLabelUntil;
  private static final long SPACE_LABEL_MS = 1300, SPACE_LABEL_FADE_MS = 300;
  private float imeBoardPixels;
  private Boolean landscapeOverride;
  private CompositionSession.Suggestions suggestions = CompositionSession.Suggestions.NONE;
  private String clipPreview, dictation;
  // True while the window blurs what is behind it; the tint then can be lighter (frosted glass).
  private boolean blurred;
  private int stripSlot = -1, deleteRepeats;

  /** Reserves the strip area above the keys; accent popups and key previews draw inside it. */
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
    if (!imeMode || privateEditor || emojiSearch) return false;
    if (compactLandscape()) {
      if (numericEditor) return false;
      return dictation != null
          || (stripShown && !suggestions.equals(CompositionSession.Suggestions.NONE));
    }
    return dictation != null || stripShown;
  }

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
  static final PorterDuffXfermode REPLACE = new PorterDuffXfermode(PorterDuff.Mode.SRC);

  static int glassFill(boolean dark) {
    return dark ? GLASS_FILL_DARK : GLASS_FILL_LIGHT;
  }

  static int glassFillDown(boolean dark) {
    return dark ? GLASS_FILL_DOWN_DARK : GLASS_FILL_DOWN_LIGHT;
  }

  static int boardTint(boolean dark, boolean glass, boolean blurred) {
    if (glass) return dark ? GLASS_BOARD_DARK : GLASS_BOARD_LIGHT;
    if (dark) return blurred ? 0xe02b2b2b : 0xf82a2a2a;
    return blurred ? 0xc4e0e1e5 : 0xf8e2e3e6;
  }

  /** Dictation status or live text in the strip; null when not dictating. */
  public void setDictation(String value) {
    dictation = value;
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
    if (caps || !page.equals("letters") || popupKey != null || trailing) return;
    if (pressed != null && (shifted || !letterKeys.contains(pressed))) return;
    if (upper != capital) {
      upper = capital;
      invalidate();
    }
  }

  public void setImeBoardPixels(float pixels) {
    imeBoardPixels = pixels;
    landscapeOverride = null;
    invalidate();
  }

  public void setImeBoardPixels(float pixels, boolean landscape) {
    imeBoardPixels = pixels;
    landscapeOverride = landscape;
    invalidate();
  }

  private float spaceX, touchX, touchY;
  // The letter keys of the current layout and their dynamic areas.
  private List<Key> letterKeys = List.of();
  private KeyTargets targets;
  private TapHabit.Shift tapShift = TapHabit.Shift.NONE;
  // The pressed letter was chosen by the word; the finger lies in a neighbour's own area.
  private boolean targeted;
  private float downX, downY;
  // The way of the finger from a letter key, which may become a swipe; null where none can start.
  private SwipePath path;
  /** The trail follows the finger; from a little further on it is a word that the finger swipes. */
  private boolean trailing, swiping;
  private Key swipedFrom;
  private long lastTap;
  /** The trail of this swipe, and that of the last one, which may still run dry. */
  private SwipeTrail trail = new SwipeTrail(), lastTrail = new SwipeTrail();
  /**
   * How far a finger goes, in steps from key to key, until it leaves a trail, until it is no tap any
   * more, and the same right after a tap, when a thumb may only have slipped.
   */
  private static final float TRAILS = 0.6f, SWIPES = 0.85f, SWIPES_IN_HASTE = 1.3f;
  private static final long HASTE_MS = 180;
  // Holding or dragging the space bar turns the whole board into a trackpad for the text cursor.
  private boolean trackpad, trackpadDragged;
  private float padX, padY;
  /** Finger travel in dp per character and per line, close to the size of body text. */
  static final float PAD_COLUMN = 9, PAD_ROW = 23;
  /** How far the key labels have faded for the trackpad, and the accent the highlight lies on. */
  private final LiquidGlass.Spring blank = new LiquidGlass.Spring(0, 1, 700),
      pill = new LiquidGlass.Spring(0, 0.8f, 900);
  private final LiquidGlass.Motion motion = new LiquidGlass.Motion(this::onMotion, blank, pill);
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
    imeMode = value != null;
    setContentDescription(getContext().getString(R.string.keyboard_description));
  }

  /** Shows the typing language's name inside the space bar after it changes. */
  public void showLanguage(String name) {
    spaceLabel = name;
    spaceLabelUntil = android.os.SystemClock.uptimeMillis() + SPACE_LABEL_MS + SPACE_LABEL_FADE_MS;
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

  public void startEditor(
      boolean capitals,
      KeyboardLayoutMetrics.NumpadMode numpad,
      boolean sensitive,
      String action,
      boolean primary) {
    primaryEnter = primary;
    letGo();
    trail.clear();
    lastTrail.clear();
    input.setLength(0);
    upper = capital = capitals;
    caps = unsure = shifted = false;
    privateEditor = sensitive;
    numpadMode = numpad == null ? KeyboardLayoutMetrics.NumpadMode.NONE : numpad;
    numericEditor = numpadMode != KeyboardLayoutMetrics.NumpadMode.NONE;
    suggestions = CompositionSession.Suggestions.NONE;
    enterLabel = action;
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
    if (popupKey != null) output.popup(true);
    if (swiping) output.swipeStarted();
    primaryEnter = primary;
    enterLabel = action;
    invalidate();
    return true;
  }

  /** Board height in layout units for these settings: four rows, or five with the number row. */
  static float boardUnits(KeyboardSettings settings) {
    return boardUnits(settings, false);
  }

  static float boardUnits(KeyboardSettings settings, boolean landscape) {
    return KeyboardLayoutMetrics.boardUnits(settings.enabled("number_row", false), landscape);
  }

  static float boardBottom(boolean landscape) {
    return landscape ? LANDSCAPE_BOTTOM : H;
  }

  private float boardBottom() {
    return boardBottom(compactLandscape());
  }

  private float extra() {
    return settings.enabled("number_row", false) ? NUMBER_ROW : 0;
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

  private void emit(String value) {
    if (imeMode) output.key(value, Math.round(touchX), Math.round(touchY - PANEL_TOP));
    else input.append(value);
  }

  private boolean drawingBoard, emojiMode, slidingText, globeDown, microphoneDown;
  private float boardHeight = 1;
  private final Typeface font;
  /** The letters on the keys, whose strokes are about as heavy as on iOS. */
  private final Typeface keyFont;
  /** Medium weight for the letters under the number pad digits. */
  private final Typeface mediumFont;
  /** Semibold weight for the space bar's language code. */
  private final Typeface codeFont;
  /** What draws the emoji in the strip. */
  private Typeface emojiFont;
  private final StringBuilder input = new StringBuilder();
  private KeyboardLayoutMetrics.NumpadMode numpadMode = KeyboardLayoutMetrics.NumpadMode.NONE;
  private String page = "letters", popupKey;
  private Key pressed;
  private int popupSelection;
  private boolean upper = true, caps = false, longPressed = false;
  private float scale = 1, shiftY = 0;
  private long lastShift;
  private static final String[] CONTROLS = {"ABC", "123", "#+=", "Á", "É", "Ő", "Ű"};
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

  private static final class Key {
    final String label;
    final RectF rect;

    Key(JSONObject obj) throws JSONException {
      label = obj.getString("label");
      rect = rect(obj.getJSONArray("rect"));
    }

    /** A key whose label is drawn with the font. */
    Key(String label, RectF rect) {
      this.label = label;
      this.rect = rect;
    }
  }

  private static final class Popup {
    /** Over the top row this height ends right under the strip's upper edge. */
    static final float HEIGHT = 126, PAD = 10, RADIUS = 44;
    final RectF rect;
    final List<Key> cells = new ArrayList<>();
    final int initial;

    /** Accent choices are laid out from the active key and its language definition. */
    Popup(Key key, List<String> labels) {
      float cellWidth = Math.min(98, (W - 40 - 2 * PAD) / labels.size());
      float width = 2 * PAD + labels.size() * cellWidth;
      initial = labels.indexOf(key.label);
      float left = key.rect.centerX() - PAD - (initial + 0.5f) * cellWidth;
      left = Math.max(20, Math.min(W - 20 - width, left));
      float bottom = key.rect.top - 4, top = bottom - HEIGHT;
      rect = new RectF(left, top, left + width, bottom);
      for (int i = 0; i < labels.size(); i++)
        cells.add(new Key(labels.get(i), new RectF(left + PAD + i * cellWidth, top + PAD,
            left + PAD + (i + 1) * cellWidth, bottom - PAD)));
    }
  }

  private static RectF rect(JSONArray a) throws JSONException {
    return new RectF(
        (float) a.getDouble(0),
        (float) a.getDouble(1),
        (float) a.getDouble(2),
        (float) a.getDouble(3));
  }

  public KeyboardProofView(Context context) {
    super(context);
    settings = new KeyboardSettings(context);
    font =
        new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
            .setFontVariationSettings("'wght' 460, 'opsz' 20")
            .build();
    keyFont =
        new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
            .setFontVariationSettings("'wght' 580, 'opsz' 20")
            .build();
    mediumFont =
        new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
            .setFontVariationSettings("'wght' 540, 'opsz' 20")
            .build();
    codeFont =
        new Typeface.Builder(context.getAssets(), "fonts/Inter.ttf")
            .setFontVariationSettings("'wght' 560, 'opsz' 24")
            .build();
    try {
      String json =
          new String(
              context.getAssets().open("geometry.json").readAllBytes(), StandardCharsets.UTF_8);
      JSONObject data = new JSONObject(json);
      JSONObject layouts = data.getJSONObject("states");
      for (String state : List.of("letters", "numbers", "symbols", "numpad")) {
        JSONArray arr = layouts.getJSONArray(state);
        List<Key> keys = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) keys.add(new Key(arr.getJSONObject(i)));
        states.put(state, keys);
      }
      JSONArray digits = data.getJSONArray("numberRow");
      for (int i = 0; i < digits.length(); i++) numberRowKeys.add(new Key(digits.getJSONObject(i)));
    } catch (Exception ex) {
      throw new IllegalStateException("Invalid generated keyboard geometry", ex);
    }
    setFocusable(true);
    setContentDescription("Keyboard iOS, interactive keyboard preview");
  }

  public void showPreview(String name) {
    handler.removeCallbacksAndMessages(null);
    popupKey = null;
    pressed = null;
    upper = true;
    caps = false;
    input.setLength(0);
    page =
        name != null && (name.equals("numbers") || name.equals("symbols") || name.equals("numpad"))
            ? name
            : "letters";
    if (page.equals("numpad") && numpadMode == KeyboardLayoutMetrics.NumpadMode.NONE)
      numpadMode = KeyboardLayoutMetrics.NumpadMode.PLAIN;
    if (name != null && name.startsWith("accent-"))
      openPopup(name.substring(7).toUpperCase(Locale.ROOT));
    invalidate();
  }

  @Override
  protected void onDraw(Canvas c) {
    super.onDraw(c);
    if (getWidth() <= 0 || getHeight() <= 0) return;
    boolean landscape = compactLandscape();
    float bottom = boardBottom(landscape);
    float units = boardUnits(settings, landscape);
    scale = getWidth() / W;
    shiftY = getHeight() / scale - bottom;
    boardHeight =
        Math.max(
            0.05f,
            imeMode
                ? imeBoardPixels / (units * scale)
                : settings.heightScale());
    if (imeMode) c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
    else c.drawColor(Color.rgb(252, 252, 252));
    c.save();
    c.scale(scale, scale);
    if (!imeMode) drawHost(c);
    c.restore();
    boardMatrix.setScale(scale, scale * boardHeight);
    boardMatrix.postTranslate(0, scale * (shiftY + bottom * (1 - boardHeight)));
    drawingBoard = true;
    Popup popup = popupKey == null ? null : popups().get(popupKey);
    long now = android.view.animation.AnimationUtils.currentAnimationTimeMillis();
    boolean trailed = trail.alive(now) || lastTrail.alive(now);
    if ((popup == null && !trailed) || !c.isHardwareAccelerated()) drawStill(c, popup);
    else {
      if (!stillRecorded) {
        still.setPosition(0, 0, getWidth(), getHeight());
        drawStill(still.beginRecording(), popup);
        still.endRecording();
        stillRecorded = true;
      }
      c.drawRenderNode(still);
    }
    if (popup != null) drawChoices(c, popup);
    drawingBoard = false;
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
  private void drawStill(Canvas c, Popup popup) {
    Callout callout = popup == null ? callout(pressed) : null;
    boolean keep = imeMode && c.isHardwareAccelerated() && ink() == 255;
    if (keep) drawKept(c, callout);
    c.save();
    c.concat(boardMatrix);
    if (keep) {
      if (stripVisible()) drawStrip(c, isDark());
    } else drawBoard(c, callout);
    drawTargets(c);
    if (popup != null) drawPopup(c, popup);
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
    if (popupKey != null) super.invalidate();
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
      Path outline = new Path();
      shape.transform(boardMatrix, outline);
      RectF at = new RectF();
      outline.computeBounds(at, true);
      left = (int) Math.floor(at.left);
      top = (int) Math.floor(at.top);
      mask =
          Bitmap.createBitmap(
              Math.max(1, (int) Math.ceil(at.right) - left),
              Math.max(1, (int) Math.ceil(at.bottom) - top),
              Bitmap.Config.ALPHA_8);
      Canvas pixels = new Canvas(mask);
      pixels.translate(-left, -top);
      pixels.drawPath(outline, new Paint(Paint.ANTI_ALIAS_FLAG));
    }

    /** Draws it with the current paint on a canvas that counts in pixels. */
    void draw(Canvas c) {
      c.drawBitmap(mask, left, top, paint);
    }
  }

  private static final PorterDuffXfermode CUT = new PorterDuffXfermode(PorterDuff.Mode.DST_OUT),
      ADD = new PorterDuffXfermode(PorterDuff.Mode.ADD);

  public void refreshSettings() {
    letGo();
    trail.clear();
    lastTrail.clear();
    invalidate();
  }

  /** Forgets every finger that is still down, and ends what it has begun. */
  private void letGo() {
    boolean swiped = swiping, opened = popupKey != null;
    handler.removeCallbacksAndMessages(null);
    globeDown = microphoneDown = slidingText = false;
    activePointer = stripSlot = -1;
    pressed = null;
    popupKey = null;
    endTrackpad();
    dropSwipe();
    if (swiped) output.swipeCancelled();
    if (opened && imeMode) output.popup(false);
  }

  private boolean isDark() {
    String theme = settings.text("theme", "system");
    return theme.equals("dark")
        || (theme.equals("system")
            && (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES);
  }

  private String layoutKey = "";
  private List<Key> letters = List.of();
  private final Map<String, Popup> languagePopups = new HashMap<>();

  private static final Map<String, Map<String, String>> MOVES =
      Map.of(
          "QWERTZ", Map.of(),
          "QWERTY", Map.of("Z", "Y", "Y", "Z"),
          "AZERTY", Map.of("Q", "A", "W", "Z", "Z", "Y", "A", "Q", "Y", "W", "M", "'"));

  /** Applies the active language to the generated base rows and builds accent choices. */
  private void ensureLayout() {
    Languages.Language language = settings.current();
    boolean numberRow = extra() > 0, emoji = emojiKey(), landscape = compactLandscape();
    boolean landscapeGlobe = landscape && !emojiSearch;
    String layout = settings.layout(),
        wanted =
            language.code()
                + layout
                + addressKeys
                + numberRow
                + emoji
                + numpadMode
                + landscape
                + emojiSearch;
    if (wanted.equals(layoutKey)) return;
    layoutKey = wanted;
    Map<String, String> moves = MOVES.get(layout);
    String extra = layout.equals("AZERTY") ? "M" : null;
    List<Key> baseRows = states.get("letters"), result = new ArrayList<>(), top = new ArrayList<>();
    List<Key> middle = new ArrayList<>();
    for (Key k : baseRows) {
      if (k.rect.top < 1800) top.add(k);
      else if (k.rect.top < 1950) middle.add(k);
    }
    for (Key k : baseRows) {
      if (addressKeys && k.label.equals("space")) {
        // Keep the outside controls fixed. Drawing and hit testing share these bounds.
        RectF r = k.rect;
        result.add(new Key("space", new RectF(r.left, r.top, r.right - 268, r.bottom)));
        result.add(new Key("@", new RectF(r.right - 252, r.top, r.right - 134, r.bottom)));
        result.add(new Key(".", new RectF(r.right - 118, r.top, r.right, r.bottom)));
        continue;
      }
      String label = moves.getOrDefault(k.label, k.label);
      if (extra != null && middle.contains(k)) continue;
      result.add(label.equals(k.label) ? k : new Key(label, k.rect));
    }
    if (extra != null) {
      for (int i = 0; i < 10; i++) {
        String label = i < middle.size()
            ? moves.getOrDefault(middle.get(i).label, middle.get(i).label)
            : extra;
        RectF rect =
            new RectF(top.get(i).rect.left, middle.get(0).rect.top, top.get(i).rect.right,
                middle.get(0).rect.bottom);
        result.add(new Key(label, rect));
      }
    }
    result = bottomRow(result, emoji, landscapeGlobe);
    if (numberRow) result.addAll(0, numberRowKeys);
    letters = result;
    buildTargets(top);
    for (String name : List.of("numbers", "symbols")) {
      List<Key> keys = bottomRow(states.get(name), emoji, landscapeGlobe);
      pages.put(name, numberRow ? stretched(keys) : keys);
    }
    pages.put("numpad", buildNumpad(numpadMode, numberRow, landscape));
    languagePopups.clear();
    Map<String, String> accents = language.accentMap();
    for (Key k : letters) {
      String variants = accents.get(k.label);
      if (variants != null) languagePopups.put(k.label, new Popup(k, language.popupLabels(k.label, k.rect.centerX() < W / 2)));
    }
    if (popupKey == null) return;
    // The open accents were for the keys of before. The window hears of it later, as this may be in the middle of a frame.
    popupKey = null;
    if (imeMode)
      post(
          () -> {
            if (popupKey == null) output.popup(false);
          });
  }

  /** Letter keys keep their size on every layout, so one step between neighbours fits them all. */
  private void buildTargets(List<Key> top) {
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
    float step = top.get(1).rect.centerX() - top.get(0).rect.centerX();
    float spaceLeft = 0, spaceRight = 0;
    for (Key k : letters)
      if (k.label.equals("space")) {
        spaceLeft = k.rect.left;
        spaceRight = k.rect.right;
      }
    targets = new KeyTargets(labels, x, y, step, ROW, spaceLeft, spaceRight, tapShift);
  }

  /** Where the taps for each letter land, in the coordinates of {@link Output#key}. */
  KeyTargets targets() {
    ensureLayout();
    return targets;
  }

  /** Expects the taps where the user's thumbs usually land. */
  void setTapShift(TapHabit.Shift shift) {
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
    float targetTop = (landscape ? 1728f : 1700f) - (numberRow ? NUMBER_ROW : 0);
    float targetBottom = landscape ? 2346f : 2406f;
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

  private Map<String, Popup> popups() {
    ensureLayout();
    return languagePopups;
  }

  private Locale locale() {
    return settings.current().locale();
  }

  private void fill(int color) {
    paint.reset();
    paint.setLetterSpacing(0); // reset() keeps it, so the strip's would squeeze the key labels
    paint.setAntiAlias(true);
    paint.setSubpixelText(true);
    if (drawingBoard && isDark()) {
      if (color == Color.BLACK) color = Color.WHITE;
      else if (color == Color.WHITE) color = 0xe84f4f4f;
      else if (color == BOARD) color = boardTint(true, glass(), blurred);
      else if (color == Color.rgb(183, 184, 190)) color = 0x77515151;
      else if (color == Color.rgb(230, 231, 235)) color = 0xb86b6b6b;
      else if (color == Color.rgb(211, 212, 218)) color = 0x995c5c5c;
      else if (color == Color.rgb(230, 230, 234)) color = 0xb8656565;
    } else if (drawingBoard && color == BOARD)
      color = boardTint(false, glass(), blurred);
    paint.setColor(color);
    paint.setStyle(Paint.Style.FILL);
    paint.setTextAlign(Paint.Align.LEFT);
  }

  private void text(Canvas c, String value, float x, float baseline, float size, int color) {
    fill(color);
    paint.setTypeface(font);
    paint.setTextSize(size);
    c.drawText(value, x, baseline, paint);
  }

  private void drawHost(Canvas c) {
    float top =
        Math.max(
            140,
            getRootWindowInsets() == null
                ? 140
                : getRootWindowInsets().getDisplayCutout() == null
                    ? 140
                    : getRootWindowInsets().getDisplayCutout().getSafeInsetTop() / scale + 80);
    text(c, "Keyboard iOS", 56, top + 35, 65, Color.BLACK);
    text(c, getContext().getString(R.string.interactive_preview), 58, top + 102, 32, Color.rgb(112, 112, 120));
    for (int i = 0; i < CONTROLS.length; i++) {
      RectF r = controlRect(i);
      boolean active =
          (i == 0 && page.equals("letters") && popupKey == null)
              || (i == 1 && page.equals("numbers"))
              || (i == 2 && page.equals("symbols"))
              || (popupKey != null
                  && i >= 3
                  && "AE OU".contains(popupKey)
                  && controlPopup(i).equals(popupKey));
      fill(active ? Color.BLACK : Color.rgb(235, 235, 239));
      c.drawRoundRect(r, 31, 31, paint);
      fill(active ? Color.WHITE : Color.BLACK);
      paint.setTypeface(font);
      paint.setTextSize(35);
      paint.setTextAlign(Paint.Align.CENTER);
      c.drawText(CONTROLS[i], r.centerX(), r.centerY() + 12, paint);
    }
    text(c, getContext().getString(R.string.preview_instruction), 58, 605, 31, Color.rgb(108, 108, 118));
    text(
        c,
        "⚙ " + getContext().getString(R.string.settings) + " · "
            + settings.language().toUpperCase(Locale.ROOT)
            + " · "
            + settings.layout(),
        58,
        710,
        34,
        Color.rgb(20, 95, 195));
    float composerY = (emojiMode ? 1090 : 1320) + shiftY - extra();
    fill(Color.WHITE);
    c.drawRoundRect(new RectF(36, composerY, 1143, composerY + 180), 48, 48, paint);
    fill(Color.rgb(220, 220, 226));
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(1.5f);
    c.drawRoundRect(new RectF(36, composerY, 1143, composerY + 180), 48, 48, paint);
    String value = input.length() == 0 ? getContext().getString(R.string.type_here) : input.toString();
    fill(input.length() == 0 ? Color.rgb(150, 150, 158) : Color.BLACK);
    paint.setTypeface(font);
    paint.setTextSize(43);
    c.save();
    c.clipRect(74, composerY + 16, 1106, composerY + 164);
    String[] lines = value.split("\n", -1);
    c.drawText(lines[lines.length - 1], 78, composerY + 107, paint);
    float end = 78 + paint.measureText(lines[lines.length - 1]);
    fill(Color.rgb(0, 174, 239));
    c.drawRoundRect(
        new RectF(
            Math.min(end + 5, 1100), composerY + 57, Math.min(end + 8, 1103), composerY + 113),
        1,
        1,
        paint);
    c.restore();
  }

  private RectF controlRect(int i) {
    return new RectF(56 + i * 154, 390, 194 + i * 154, 478);
  }

  private String controlPopup(int i) {
    return new String[] {"A", "E", "O", "U"}[i - 3];
  }

  // Coordinates use the same 1179-unit width on the keyboard, emoji and clipboard panels.
  static void drawSurface(Canvas c, float top, float bottom, int tint, boolean dark, boolean joined) {
    drawSurface(c, top, bottom, tint, dark, joined, 1f);
  }

  /**
   * Draws the keyboard surface with symmetric, curvature-continuous (G2) top corners matching iOS.
   * {@code scaleY} compensates for any vertical board scaling on the canvas so the rendered corners
   * stay circularly symmetric at every keyboard height.
   */
  static void drawSurface(
      Canvas c, float top, float bottom, int tint, boolean dark, boolean joined, float scaleY) {
    drawSurface(c, top, bottom, tint, dark, joined, scaleY, true);
  }

  /** The colour in which a surface ends at the bottom: when dark, a little darker and denser than its tint. */
  static int footColor(int tint, boolean dark) {
    if (!dark) return tint;
    return Math.min(255, (tint >>> 24) + 8) << 24
        | Math.round(Color.red(tint) * 0.86f) << 16
        | Math.round(Color.green(tint) * 0.86f) << 8
        | Math.round(Color.blue(tint) * 0.86f);
  }

  /** @param foot whether the surface ends here, rather than going on in the keys below it */
  static void drawSurface(
      Canvas c, float top, float bottom, int tint, boolean dark, boolean joined, float scaleY, boolean foot) {
    Path outline = new Path();
    float sy = Math.max(0.05f, scaleY);
    float cf = Math.min(1f, sy);
    if (joined) {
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
    if (joined) return;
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
      int width, int height, float boardHeight, float top, String layout, String page,
      boolean upper, boolean caps, boolean dark, boolean glass, boolean blurred,
      String enterLabel, boolean primaryEnter, boolean privateEditor, boolean dictating) {}

  private void drawKept(Canvas c, Callout callout) {
    ensureLayout();
    boolean dark = isDark();
    Look look =
        new Look(
            getWidth(), getHeight(), boardHeight, surfaceTop(), layoutKey, page,
            upper, caps, dark, glass(), blurred,
            enterLabel, primaryEnter, privateEditor, dictation != null);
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
      boolean named = spaceLabel != null && k.label.equals("space");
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
      if (named) drawSpaceLabel(c, k, dark);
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
      if (k.label.equals("space")) drawSpaceLabel(c, k, dark);
    }
    drawBottomKeys(c);
    c.restoreToCount(saved);
  }

  /** As on iOS, the keys go blank while the board is a trackpad: 255 is full ink, 0 is none. */
  private int ink() {
    return Math.round(255 * (1 - Math.max(0, Math.min(1, blank.value))));
  }

  private boolean isDown(Key k) {
    return (pressed == k && !trackpad) || (popupKey != null && k.label.equals(popupKey));
  }

  private float surfaceTop() {
    return emojiSearch ? PANEL_TOP - extra() : boardTop() - (stripVisible() ? STRIP : 0);
  }

  private void drawGround(Canvas c, boolean dark) {
    fill(BOARD);
    drawSurface(c, surfaceTop(), boardBottom(), paint.getColor(), dark, emojiSearch, boardHeight);
  }

  /** The key without its label. */
  private void drawCap(Canvas c, Key k, boolean dark, boolean down) {
    boolean numpad = page.equals("numpad");
    float cf = cornerFactor();
    float rx = (numpad ? 32f : 26f) * cf, ry = rx / boardHeight;
    boolean secondaryNumpad =
        numpad && !(k.label.length() == 1 && Character.isDigit(k.label.charAt(0)));
    if (secondaryNumpad && !down) return;
    int keyColor =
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
    boolean blue = blueEnter(k);
    if (blue) keyColor = down ? (dark ? 0xff0a6fd6 : 0xff0062cc) : (dark ? 0xff0a84ff : 0xff007aff);
    fill(keyColor);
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

  private boolean blueEnter(Key k) {
    return imeMode && primaryEnter && !enterLabel.isEmpty() && k.label.equals("return");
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

  /** The language name in the space bar after a switch; it fades out like the iOS label. */
  private void drawSpaceLabel(Canvas c, Key k, boolean dark) {
    if (spaceLabel == null) return;
    long left = spaceLabelUntil - android.os.SystemClock.uptimeMillis();
    if (left <= 0) {
      spaceLabel = null;
      return;
    }
    float alpha = Math.min(1f, left / (float) SPACE_LABEL_FADE_MS);
    int base = dark ? 0xd8d8dc : 0x6c6c72;
    fill((Math.round(alpha * 255) << 24) | base);
    paint.setTypeface(font);
    paint.setTextSize(40);
    paint.setLetterSpacing(LABEL_LETTER_SPACING);
    paint.setTextAlign(Paint.Align.CENTER);
    String value = spaceLabel;
    float room = k.rect.width() / glyphFactor() - 48f;
    if (paint.measureText(value) > room && room > 0)
      paint.setTextSize(40 * room / paint.measureText(value));
    Paint.FontMetrics metrics = paint.getFontMetrics();
    int saved = unstretch(c, k.rect.centerX(), k.rect.centerY());
    c.drawText(value, k.rect.centerX(), k.rect.centerY() - (metrics.ascent + metrics.descent) / 2, paint);
    c.restoreToCount(saved);
    if (left > SPACE_LABEL_FADE_MS) postInvalidateDelayed(left - SPACE_LABEL_FADE_MS);
    else postInvalidateOnAnimation();
  }

  private String[] stripSlots() {
    if (privateEditor) return new String[3];
    if (dictation != null) return new String[] {null, dictation, null};
    if (suggestions.swiping()) {
      List<String> others = suggestions.others();
      return new String[] {
        others.size() > 0 ? others.get(0) : null, suggestions.correction(), others.size() > 1 ? others.get(1) : null
      };
    }
    String emoji = suggestions.emoji();
    if (predicting()) {
      List<String> next = suggestions.others();
      return new String[] {
        next.size() > 1 ? next.get(1) : null,
        next.isEmpty() ? null : next.get(0),
        emoji != null ? emoji : next.size() > 2 ? next.get(2) : null
      };
    }
    if (suggestions.typed().isEmpty())
      return new String[] {null, clipPreview, null};
    List<String> rest = new ArrayList<>(suggestions.others());
    String middle =
        suggestions.correction() != null
            ? suggestions.correction()
            : rest.isEmpty() ? null : rest.remove(0);
    return new String[] {
      settings.current().quote(suggestions.typed()),
      middle,
      emoji != null ? emoji : rest.isEmpty() ? null : rest.get(0)
    };
  }

  /** After a word and a space: the next words the language model expects, or the word's emoji, as on iOS. */
  private boolean predicting() {
    return suggestions.typed().isEmpty() && (!suggestions.others().isEmpty() || suggestions.emoji() != null);
  }

  private void drawStrip(Canvas c, boolean dark) {
    // The strip also uses the gap above the first key row.
    float top = stripTop() + 4, bottom = stripTop() + STRIP + 60, slot = W / 3;
    String[] slots = stripSlots();
    // Everything is in three equal cells, as on iOS, but the dictation status is one plain line in
    // the middle between the keyboard's edge and the first keys.
    boolean wide = dictation != null;
    float middle = (stripTop() + boardTop() + TOP_GAP) / 2;
    boolean idle = suggestions.typed().isEmpty() && !suggestions.swiping() && !predicting();
    float cf = cornerFactor();
    float g = glyphFactor();
    for (int i = 0; i < 3; i++) {
      if (slots[i] == null) continue;
      RectF cell =
          wide
              ? new RectF(150, middle - 40, W - 150, middle + 40)
              : new RectF(i * slot + 12, top + 8, (i + 1) * slot - 12, bottom - 8);
      boolean highlight = !wide && (i == stripSlot || (i == 1 && suggestions.correction() != null));
      if (highlight) {
        boolean glass = glass();
        fill(glass ? glassFill(dark) : dark ? 0xa05b5b5b : 0xe0ffffff);
        if (i == stripSlot) fill(glass ? glassFillDown(dark) : dark ? 0xc0707070 : 0xe6d9d9dc);
        if (glass) paint.setXfermode(REPLACE);
        c.drawRoundRect(cell, 30f * cf, 30f * cf / boardHeight, paint);
        paint.setXfermode(null);
      }
      if (idle && !wide && i == 1) {
        // Before typing, the middle holds only the clipboard symbol; it opens the clipboard list.
        drawClipboardGlyph(c, cell.centerX(), cell.centerY(), dark);
        continue;
      }
      if (i == 2 && !wide && suggestions.emoji() != null) {
        drawEmoji(c, slots[i], cell.centerX(), cell.centerY());
        continue;
      }
      float size = 46;
      fill(Color.BLACK);
      paint.setTypeface(font);
      paint.setTextSize(size);
      paint.setLetterSpacing(STRIP_LETTER_SPACING);
      float room = cell.width() / g - 36f;
      String value = slots[i];
      while (paint.measureText(value) > room && size > 30) paint.setTextSize(size -= 2);
      if (paint.measureText(value) > room) {
        while (value.length() > 1 && paint.measureText(value + "…") > room) value = KeyboardService.removeLast(value);
        value += "…";
      }
      float textWidth = paint.measureText(value);
      float textLeft = cell.centerX() - textWidth / 2;
      fill(Color.BLACK);
      // iOS sets suggestions in a dark grey rather than black.
      if (!dark) paint.setColor(0xff404144);
      paint.setTypeface(font);
      paint.setTextSize(size);
      paint.setLetterSpacing(STRIP_LETTER_SPACING);
      paint.setTextAlign(Paint.Align.LEFT);
      int saved = unstretch(c, cell.centerX(), cell.centerY());
      c.drawText(value, textLeft, cell.centerY() + size * 0.36f, paint);
      c.restoreToCount(saved);
    }
    boolean hasSlot = slots[0] != null || slots[1] != null || slots[2] != null;
    if (!wide && hasSlot) {
      float div = Math.max(0.5f, cf);
      for (int i = 1; i < 3; i++) {
        boolean besideHighlight =
            (suggestions.correction() != null && (i == 1 || i == 2))
                || stripSlot == i
                || stripSlot == i - 1;
        if (besideHighlight) continue;
        fill(glass() ? (dark ? 0x30ffffff : 0x383c3c43) : dark ? 0x884f4f4f : 0xffd0d1d5);
        c.drawRect(i * slot - div, top + 26, i * slot + div, bottom - 26, paint);
      }
    }
  }

  /** The emoji for the typed word, somewhat larger than the words, as on iOS. */
  private void drawEmoji(Canvas c, String emoji, float cx, float cy) {
    fill(Color.BLACK);
    paint.setTypeface(emojiFont);
    paint.setTextSize(62);
    paint.setTextAlign(Paint.Align.CENTER);
    Paint.FontMetrics metrics = paint.getFontMetrics();
    int saved = unstretch(c, cx, cy);
    c.drawText(emoji, cx, cy - (metrics.ascent + metrics.descent) / 2, paint);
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

  private int stripSlotAt(float x, float y) {
    if (!stripVisible() || y < stripTop() || y >= stripTop() + STRIP + 44) return -1;
    String[] slots = stripSlots();
    if (dictation != null) return slots[1] == null ? -1 : 1;
    int i = Math.max(0, Math.min(2, (int) (x / (W / 3))));
    return slots[i] == null ? -1 : i;
  }

  /** Whether a tap on the strip writes a word, and neither opens the clipboard nor ends dictation. */
  private boolean offersWords() {
    return dictation == null && (predicting() || !suggestions.typed().isEmpty());
  }

  private void selectStripSlot(int i) {
    unsure = true;
    if (dictation != null) {
      output.dictate();
      return;
    }
    if (i == 2 && suggestions.emoji() != null) {
      output.pickEmoji();
      return;
    }
    if (predicting()) {
      String value = stripSlots()[i];
      if (value != null) output.pick(value);
      return;
    }
    if (suggestions.typed().isEmpty()) {
      if (i == 1) output.pick(null);
      return;
    }
    if (i == 0) output.pick(suggestions.typed());
    else {
      String value = stripSlots()[i];
      if (value != null) output.pick(value);
    }
  }

  private boolean hasKeyPreview(Key k) {
    return k != null
        && !privateEditor
        && settings.enabled("key_preview", true)
        && !page.equals("numpad")
        && !ICON_KEYS.contains(k.label)
        && k.label.length() <= 2
        && !List.of(CONTROLS).contains(k.label);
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
    float ceiling = boardTop() - (stripVisible() ? STRIP : 0) + (stripVisible() ? 10f : 6f);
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
    String label = callout.key.label;
    if (page.equals("letters") && !upper) label = label.toLowerCase(locale());
    fill(Color.BLACK);
    paint.setTypeface(keyFont);
    float head = from - top;
    paint.setTextSize(1.62f * letterSize(label) * Math.min(1f, Math.min(key.height(), head) / 108f));
    paint.setTextAlign(Paint.Align.CENTER);
    Paint.FontMetrics metrics = paint.getFontMetrics();
    // Small letters sit low in their line, so they are lifted to look centred in the head too.
    float x = (left + right) / 2, y = top + head * (label.equals(label.toUpperCase(locale())) ? 0.6f : 0.54f);
    int saved = c.save();
    c.scale(cf, cf / boardHeight, x, y);
    c.drawText(label, x, y - (metrics.ascent + metrics.descent) / 2f, paint);
    c.restoreToCount(saved);
  }

  /** Capitals fill their whole height, so they are set slightly smaller than the rest, as on iOS. */
  private static float letterSize(String label) {
    return Character.isUpperCase(label.codePointAt(0)) ? 61 : 66;
  }

  private void drawKeyLabel(Canvas c, Key k) {
    String label = k.label;
    if (page.equals("letters") && label.length() == 1 && !upper)
      label = label.toLowerCase(locale());
    if (page.equals("numpad")) {
      boolean digit = label.length() == 1 && Character.isDigit(label.charAt(0));
      String sub = digit ? NUMPAD_LETTERS.get(label) : null;
      boolean showSub = sub != null && boardHeight >= 0.65f;
      boolean topRowsPortrait = digit && !label.equals("0") && boardHeight >= 0.65f;
      fill(Color.BLACK);
      paint.setTypeface(keyFont);
      paint.setTextSize(digit ? 80 : 76);
      paint.setTextAlign(Paint.Align.CENTER);
      Paint.FontMetrics metrics = paint.getFontMetrics();
      float cy = topRowsPortrait ? k.rect.centerY() - 16f : k.rect.centerY();
      int saved = unstretch(c, k.rect.centerX(), k.rect.centerY());
      c.drawText(label, k.rect.centerX(), cy - (metrics.ascent + metrics.descent) / 2f, paint);
      if (showSub) {
        fill(isDark() ? 0xffdfdfdf : 0xff45464a);
        paint.setTypeface(mediumFont);
        paint.setTextSize(24);
        paint.setLetterSpacing(0.14f);
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics subMetrics = paint.getFontMetrics();
        c.drawText(
            sub,
            k.rect.centerX(),
            k.rect.centerY() + 42f - (subMetrics.ascent + subMetrics.descent) / 2f,
            paint);
      }
      c.restoreToCount(saved);
      return;
    }
    fill(Color.BLACK);
    paint.setTypeface(keyFont);
    paint.setTextSize(label.length() > 2 ? 42 : numberRowKeys.contains(k) ? 50 : letterSize(label));
    if (label.length() > 1) paint.setLetterSpacing(LABEL_LETTER_SPACING);
    paint.setTextAlign(Paint.Align.CENTER);
    Paint.FontMetrics metrics = paint.getFontMetrics();
    int saved = unstretch(c, k.rect.centerX(), k.rect.centerY());
    c.drawText(label, k.rect.centerX(), k.rect.centerY() - (metrics.ascent + metrics.descent) / 2, paint);
    c.restoreToCount(saved);
  }

  private void stroke(float width) {
    fill(Color.BLACK);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(width);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
  }

  private void drawKeyIcon(Canvas c, Key k) {
    float g = glyphFactor();
    if (page.equals("numpad") && k.label.equals("delete")) g *= 1.20f;
    c.save();
    c.translate(k.rect.centerX(), k.rect.centerY());
    c.scale(g, g / boardHeight);
    switch (k.label) {
      case "emoji":
        drawEmojiGlyph(c, 27);
        break;
      case "globe":
        fill(Color.BLACK);
        drawGlobeGlyph(c, paint, 26f, paint.getColor(), 3.6f);
        break;
      case "shift":
        {
          // Rounded arrow as on iOS: outlined when off, filled for one capital, filled and
          // lifted above a bar for Caps Lock.
          float lift = caps ? -5 : 0;
          Path p = new Path();
          p.moveTo(0, -25 + lift);
          p.lineTo(27, 2 + lift);
          p.lineTo(11, 2 + lift);
          p.lineTo(11, (caps ? 18 : 25) + lift);
          p.lineTo(-11, (caps ? 18 : 25) + lift);
          p.lineTo(-11, 2 + lift);
          p.lineTo(-27, 2 + lift);
          p.close();
          if (upper) {
            // Filled, with the outline drawn too so it keeps the same size as the outlined arrow.
            fill(Color.BLACK);
            paint.setPathEffect(new CornerPathEffect(4));
            c.drawPath(p, paint);
          }
          stroke(5.5f);
          paint.setPathEffect(new CornerPathEffect(4));
          c.drawPath(p, paint);
          paint.setPathEffect(null);
          if (caps) {
            fill(Color.BLACK);
            c.drawRoundRect(new RectF(-13, 21, 13, 27), 2.5f, 2.5f, paint);
          }
          break;
        }
      case "delete":
        {
          Path p = new Path();
          p.moveTo(-30, 0);
          p.lineTo(-12, -22);
          p.quadTo(-9, -25, -5, -25);
          p.lineTo(24, -25);
          p.quadTo(31, -25, 31, -18);
          p.lineTo(31, 18);
          p.quadTo(31, 25, 24, 25);
          p.lineTo(-5, 25);
          p.quadTo(-9, 25, -12, 22);
          p.close();
          stroke(5.5f);
          paint.setPathEffect(new CornerPathEffect(5));
          c.drawPath(p, paint);
          paint.setPathEffect(null);
          c.drawLine(-1, -8.5f, 15, 7.5f, paint);
          c.drawLine(-1, 7.5f, 15, -8.5f, paint);
          break;
        }
      case "return":
        drawEnter(c, k, g);
        break;
    }
    c.restore();
  }

  /** The return key shows with an icon what it does, unless the app has a name of its own for that. */
  private void drawEnter(Canvas c, Key k, float g) {
    stroke(6.1f);
    if (blueEnter(k)) paint.setColor(Color.WHITE);
    Path p = new Path();
    switch (imeMode ? enterLabel : "") {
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
        // 0xfffffffe: pure white on the blue key, outside the dark-theme colour mapping.
        fill(blueEnter(k) ? 0xfffffffe : Color.BLACK);
        paint.setTypeface(keyFont);
        float size = 40f;
        paint.setTextSize(size);
        paint.setLetterSpacing(LABEL_LETTER_SPACING);
        float room = k.rect.width() / g - 28f;
        float measured = paint.measureText(enterLabel);
        if (measured > room && room > 0) paint.setTextSize(size * room / measured);
        paint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = paint.getFontMetrics();
        c.drawText(enterLabel, 0, -(fm.ascent + fm.descent) / 2f, paint);
        return;
    }
    c.drawPath(p, paint);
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
    fill(Color.BLACK);
    c.drawOval(new RectF(-11.5f, -13.5f, -5, -2.5f), paint);
    c.drawOval(new RectF(5, -13.5f, 11.5f, -2.5f), paint);
    Path mouth = new Path();
    mouth.moveTo(-15.5f, 3);
    mouth.quadTo(0, 6, 15.5f, 3);
    mouth.cubicTo(15, 14.5f, 8, 18.5f, 0, 18.5f);
    mouth.cubicTo(-8, 18.5f, -15, 14.5f, -15.5f, 3);
    mouth.close();
    c.save();
    c.clipPath(mouth);
    Path lower = new Path();
    lower.moveTo(-20, 9);
    lower.quadTo(0, 12.5f, 20, 9);
    lower.lineTo(20, 24);
    lower.lineTo(-20, 24);
    lower.close();
    c.drawPath(lower, paint);
    c.restore();
    stroke(3.9f);
    c.drawPath(mouth, paint);
    c.restore();
  }

  /** The globe below the keys, in design units, and the scale of the microphone beside it. */
  static final float GLOBE_RADIUS = 35, GLOBE_STROKE = 5, MICROPHONE_SCALE = 0.94f, MICROPHONE_STROKE = 5.8f;

  /** The globe and microphone below the keys are as dark as the letters, as on iOS 26. */
  static int bottomGlyphColor(boolean dark) {
    return dark ? Color.WHITE : Color.BLACK;
  }

  /** Draws the iOS globe centered at the origin with radius {@code r}. */
  static void drawGlobeGlyph(Canvas c, Paint p, float r, int color, float strokeWidth) {
    float y = r * 0.5f, half = (float) Math.sqrt(r * r - y * y);
    p.setColor(color);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(strokeWidth);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
    c.drawCircle(0, 0, r, p);
    c.drawOval(-r * (14.5f / 33f), -r, r * (14.5f / 33f), r, p);
    c.drawLine(0, -r, 0, r, p);
    c.drawLine(-r, 0, r, 0, p);
    c.drawLine(-half, -y, half, -y, p);
    c.drawLine(-half, y, half, y, p);
  }

  /** Draws the iOS outline microphone centered at the origin in 1179-unit design scale. */
  static void drawMicrophoneOutline(Canvas c, Paint p, int color, float strokeWidth) {
    p.setColor(color);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(strokeWidth);
    p.setStrokeCap(Paint.Cap.ROUND);
    p.setStrokeJoin(Paint.Join.ROUND);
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
      fill(Color.TRANSPARENT); // It would turn white into the colour of dark keys.
      paint.setColor(isDark() ? Color.WHITE : 0xff50555c);
      // The keys are close, so it is a little smaller, above all on a low board.
      c.drawCircle(0, -1.5f, Math.min(72, (BAR_Y - KEYS_BOTTOM) * boardHeight / glyphFactor() - 11), paint);
      color = isDark() ? 0xff28282a : 0xfff0f2f4;
      stroke = 5.2f;
    }
    drawMicrophoneOutline(c, paint, color, stroke);
    c.restoreToCount(saved);
  }

  /** The pane for the accent choices over the pressed key. */
  private void drawPopup(Canvas c, Popup popup) {
    boolean dark = isDark();
    drawFloating(c, rounded(pane(popup), paneRadius()), dark ? 0xff4a4a4c : Color.WHITE, dark);
  }

  /** The pane in whole pixels, so that its edges are equally sharp and what lies in it keeps one distance. */
  private RectF pane(Popup popup) {
    RectF pane = new RectF();
    boardMatrix.mapRect(pane, popup.rect);
    pane.set(Math.round(pane.left), Math.round(pane.top), Math.round(pane.right), Math.round(pane.bottom));
    return pane;
  }

  private float paneRadius() {
    return Popup.RADIUS * cornerFactor() * scale;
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
  private void drawChoices(Canvas c, Popup popup) {
    // The same distance to the pane all around, also in the corners: both are round about one middle.
    RectF inside = pane(popup);
    float gap = Math.round(Popup.PAD * scale), radius = paneRadius() - gap;
    inside.inset(gap, gap);
    float width = inside.width() / popup.cells.size(), left = inside.left + pill.value * width, right = left + width;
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
      Smooth smooth = new Smooth(shape);
      fill(color);
      smooth.draw(c);
    }
    c.save();
    c.concat(boardMatrix);
    if (!c.isHardwareAccelerated()) {
      fill(color);
      c.drawPath(shape, paint);
    }
    drawAccents(c, popup);
    c.restore();
  }

  private void drawAccents(Canvas c, Popup popup) {
    for (Key cell : popup.cells) {
      String value = upper ? cell.label : cell.label.toLowerCase(locale());
      fill(Color.BLACK);
      paint.setTypeface(keyFont);
      paint.setTextSize(letterSize(value));
      paint.setTextAlign(Paint.Align.CENTER);
      Paint.FontMetrics metrics = paint.getFontMetrics();
      int saved = unstretch(c, cell.rect.centerX(), cell.rect.centerY());
      c.drawText(value, cell.rect.centerX(), cell.rect.centerY() - (metrics.ascent + metrics.descent) / 2, paint);
      c.restoreToCount(saved);
    }
  }

  private void openPopup(String key) {
    if (!popups().containsKey(key)) return;
    popupKey = key;
    popupSelection = popups().get(key).initial;
    pill.snap(popupSelection);
    longPressed = true;
    if (imeMode) output.popup(true);
    invalidate();
  }

  private long emojiHoldMs() {
    return Math.max(450, settings.number("long_press", 360));
  }

  private boolean opensTrackpad(Key key) {
    return imeMode && !emojiSearch && key != null && key.label.equals("space");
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

  /** Cover row gaps with deterministic nearest-key targets, independently of the drawn caps. */
  public int[][] correctionLayout() {
    List<Integer> codes = new ArrayList<>(), rectangles = new ArrayList<>();
    for (Key k : keys("letters")) {
      String label = k.label;
      if (label.equals("space")) label = " ";
      if (label.length() != 1 || Character.isDigit(label.charAt(0))) continue;
      codes.add((int) Character.toLowerCase(label.charAt(0)));
      Collections.addAll(
          rectangles,
          Math.round(k.rect.left),
          Math.round(k.rect.top - PANEL_TOP),
          Math.round(k.rect.width()),
          Math.round(k.rect.height()));
    }
    return new int[][] {
      codes.stream().mapToInt(Integer::intValue).toArray(),
      rectangles.stream().mapToInt(Integer::intValue).toArray()
    };
  }

  /** The lower edge of the last row of keys, and below it the middle of the globe and of the microphone. */
  private static final float KEYS_BOTTOM = 2346, BAR_Y = 2416, GLOBE_X = 124, MICROPHONE_X = 1051;
  /** From their middle to the edge of the screen; the emoji panel has them at the same place. */
  static final float BAR_FOOT = H - BAR_Y;
  /**
   * How far above and beside their middle a finger still means them, which is hardly more than the picture. What lands
   * elsewhere just below the keys was meant for a key: whoever hits Return too low does not want to dictate.
   */
  private static final float BAR_UP = 36, BAR_SIDE = 80;

  private boolean onBar(float x, float y, float middle) {
    boolean disc = dictation != null && middle == MICROPHONE_X; // While it listens there is more of it.
    return y >= (disc ? KEYS_BOTTOM + 8 : BAR_Y - BAR_UP) && Math.abs(x - middle) <= BAR_SIDE;
  }

  private Key hit(float x, float y) {
    boolean landscape = compactLandscape();
    // Lower down begin the gestures of the phone.
    float maxY = landscape ? boardBottom(true) : (page.equals("numpad") ? 2460 : BAR_Y);
    float minY = (page.equals("numpad") ? 1676 : 1696) - extra();
    if (x < 0 || x > W || y < minY || y >= maxY) return null;
    List<Key> keys = keys(page);
    if (page.equals("numpad")) {
      for (Key key : keys) {
        if (key.rect.contains(x, y)) return key;
      }
      Key nearest = null;
      float bestDist = Float.MAX_VALUE;
      for (Key key : keys) {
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
    float rowY = 0, bestY = Float.MAX_VALUE;
    for (Key key : keys) {
      float dy = Math.abs(y - key.rect.centerY());
      if (dy < bestY) {
        bestY = dy;
        rowY = key.rect.centerY();
      }
    }
    Key nearest = null;
    float bestEdge = Float.MAX_VALUE, bestCenter = Float.MAX_VALUE;
    for (Key key : keys) {
      if (Math.abs(key.rect.centerY() - rowY) > 1) continue;
      float edge = Math.max(0, Math.max(key.rect.left - x, x - key.rect.right));
      float center = Math.abs(x - key.rect.centerX());
      if (edge < bestEdge || (edge == bestEdge && center < bestCenter)) {
        nearest = key;
        bestEdge = edge;
        bestCenter = center;
      }
    }
    return nearest;
  }

  /** The key a tap means: the one under it, or a neighbouring letter that fits the word better. */
  private Key target(float x, float y) {
    Key plain = hit(x, y);
    targeted = false;
    if (!imeMode || plain == null || !page.equals("letters")) return plain;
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
    NextKeys.Odds odds = imeMode ? output.nextLetters() : null;
    if (areas == null || !areas.show(targets, odds)) {
      areas = new KeyAreas(targets, odds);
      areaLines.rewind();
      for (float[] line : areas.lines) follow(areaLines, line);
    }
    c.save();
    c.translate(0, PANEL_TOP);
    fill(isDark() ? 0x99409cff : 0x800a7cff);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeJoin(Paint.Join.ROUND);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(3.2f);
    c.drawPath(areaLines, paint);
    c.restore();
  }

  private static void follow(Path path, float[] line) {
    for (int i = 0; i < line.length; i += 2)
      if (i == 0) path.moveTo(line[0], line[1]);
      else path.lineTo(line[i], line[i + 1]);
  }

  private void scheduleAccent(Key key) {
    if (page.equals("numpad")) return;
    if (key != null && popups().containsKey(key.label))
      handler.postDelayed(
          () -> {
            if (pressed == key && !longPressed) openPopup(key.label);
          },
          settings.number("long_press", 360));
  }

  private final Runnable repeatDelete =
      new Runnable() {
        @Override
        public void run() {
          if (pressed != null && pressed.label.equals("delete")) {
            boolean words = imeMode && !privateEditor && !page.equals("numpad") && ++deleteRepeats > 14;
            if (words) output.deleteWord();
            else erase();
            int delay = settings.number("delete_repeat", 65);
            handler.postDelayed(this, words ? Math.max(delay, 190) : delay);
          }
        }
      };

  private void erase() {
    if (imeMode) {
      output.delete();
      return;
    }
    if (input.length() > 0) {
      java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\\X").matcher(input);
      int start = 0;
      while (matcher.find()) start = matcher.start();
      input.delete(start, input.length());
    }
    updateDescription();
    invalidate();
  }

  private void updateDescription() {
    setContentDescription(
        imeMode ? getContext().getString(R.string.keyboard_description) : getContext().getString(R.string.preview_input_description, input));
  }

  private void commit(Key key) {
    switch (key.label) {
      case "shift":
        {
          long now = System.currentTimeMillis();
          if (now - lastShift < settings.number("shift_double", 330)) {
            caps = true;
            upper = true;
          } else {
            upper = !upper;
            caps = false;
          }
          lastShift = now;
          shifted = true;
          break;
        }
      case "delete":
        break; // initial deletion happens on DOWN, then repeat
      case "space":
        emit(" ");
        unsure = true;
        shifted = false;
        if (!numericEditor && !page.equals("letters")) page = "letters";
        break;
      case "return":
        unsure = true;
        shifted = false;
        if (imeMode) output.enter(); // The editor says afterwards whether a capital comes next.
        else {
          emit("\n");
          upper = true;
        }
        break;
      case "123":
        page = "numbers";
        break;
      case "#+=":
        page = "symbols";
        break;
      case "ABC":
        page = "letters";
        // On the other pages nobody sees Shift, so what the editor said there counts from now on.
        if (imeMode && !caps && !shifted) upper = capital;
        break;
      case "emoji":
        if (imeMode) output.emoji();
        else openPreviewEmoji();
        break;
      case "globe":
        break; // handled at ACTION_UP via globeDown (tap = next language, hold = keyboard picker)
      default:
        askForCapital();
        emit(
            upper || !page.equals("letters")
                ? key.label
                : key.label.toLowerCase(locale()));
        lettersGoOn();
        unsure = !page.equals("letters");
        // An apostrophe stands inside a word, "don't", so the letters come back at once, as on iOS.
        if (!page.equals("numpad") && key.label.equals("\u2019")) page = "letters";
    }
    updateDescription();
    invalidate();
  }

  /** Who types fast enough lets go of a letter before the editor has said whether it is a capital. */
  private void askForCapital() {
    if (!unsure || !imeMode || !page.equals("letters")) return;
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
    if (!imeMode || key == null || !page.equals("letters")) return false;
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
    path.add(pixelX / scale, boardY(pixelY / scale) - PANEL_TOP, time, guess);
    if (trailing) trail.add(pixelX, pixelY, time, guess);
  }

  /** From the height on the screen to that on the board, which is drawn stretched. */
  private float boardY(float screenY) {
    return (screenY - shiftY - boardBottom() * (1 - boardHeight)) / boardHeight;
  }

  /** Follows a finger that came down on a letter; from some way on it no longer presses that key. */
  private void followSwipe(MotionEvent e, int index) {
    follow(e, index);
    float reach = path.reach(boardHeight) / targets.step();
    if (!trailing) {
      if (reach < TRAILS || longPressed || popupKey != null) return;
      handler.removeCallbacksAndMessages(null);
      trailing = true;
      swipedFrom = pressed;
      pressed = null;
      SwipeTrail dry = lastTrail;
      lastTrail = trail;
      trail = dry;
      trail.start();
      path.each((x, y, time) -> trail.add(x * scale, screenY(y + PANEL_TOP) * scale, time, false));
      invalidate();
    }
    if (!swiping && reach >= (pressTime - lastTap < HASTE_MS ? SWIPES_IN_HASTE : SWIPES)) {
      swiping = true;
      output.swipeStarted();
    }
    if (swiping) output.swipeMoved(path, boardHeight, upper, caps);
  }

  private float screenY(float boardY) {
    return boardY * boardHeight + shiftY + boardBottom() * (1 - boardHeight);
  }

  /** The finger lifted, or another one came down: writes the word, or the key if it hardly moved. */
  private void endSwipe() {
    SwipePath done = path;
    boolean word = swiping;
    Key from = swipedFrom;
    trail.release();
    dropSwipe();
    if (!shifted) applyCapital(); // The editor may have said something while the finger was on its way.
    if (word) {
      askForCapital();
      output.swiped(done, boardHeight, upper, caps);
      lettersGoOn();
      updateDescription();
    } else if (from != null) {
      touchX = downX;
      touchY = downY;
      commit(from);
    }
    invalidate();
  }

  private void dropSwipe() {
    path = null;
    trailing = swiping = false;
    swipedFrom = null;
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked(), index = e.getActionIndex();
    if (action == MotionEvent.ACTION_MOVE) {
      index = e.findPointerIndex(activePointer);
      if (index < 0) return true;
    }
    if (action == MotionEvent.ACTION_POINTER_DOWN) {
      if (popupKey != null || trackpad) return true;
      handler.removeCallbacksAndMessages(null);
      if (globeDown) {
        globeDown = false;
        pressed = null;
        invalidate();
        if (imeMode) output.next();
        else previewNextLanguage();
        return true;
      }
      microphoneDown = false;
      if (stripSlot >= 0) {
        // The next key is down before the finger has left the suggestion. Whatever else the strip has takes a
        // tap of its own.
        int slot = stripSlot;
        stripSlot = -1;
        if (offersWords()) selectStripSlot(slot);
      } else if (trailing) endSwipe();
      else if (pressed != null && !longPressed) commit(pressed);
      path = null;
      pressed = null;
      // What the editor said while the last key was down, such as Backspace, is for this one.
      if (!shifted) applyCapital();
      action = MotionEvent.ACTION_DOWN;
    } else if (action == MotionEvent.ACTION_POINTER_UP) {
      if (e.getPointerId(index) != activePointer) return true;
      action = MotionEvent.ACTION_UP;
    }
    if (action == MotionEvent.ACTION_UP
        && activePointer >= 0
        && e.getPointerId(index) != activePointer) return true;
    boolean landscape = compactLandscape();
    float bottom = boardBottom(landscape);
    float x = e.getX(index) / scale,
        screenY = e.getY(index) / scale,
        y = (screenY - shiftY - bottom * (1 - boardHeight)) / boardHeight;
    touchX = x;
    touchY = y;
    if (action == MotionEvent.ACTION_DOWN) {
      activePointer = e.getPointerId(index);
      pressTime = e.getEventTime();
      slidingText = false; // Only a finger that comes down on a letter slides on to others.
      if (!imeMode && screenY >= 650 && screenY <= 750) {
        getContext()
            .startActivity(new android.content.Intent(getContext(), SettingsActivity.class));
        return true;
      }
      if (!imeMode && screenY >= 390 && screenY <= 478) {
        for (int i = 0; i < CONTROLS.length; i++)
          if (controlRect(i).contains(x, screenY)) {
            if (i < 3) showPreview(new String[] {"letters", "numbers", "symbols"}[i]);
            else showPreview("accent-" + controlPopup(i).toLowerCase(Locale.ROOT));
            performClick();
            return true;
          }
      }

      if (popupKey != null) {
        updatePopupSelection(x);
        return true;
      }
      stripSlot = stripSlotAt(x, y);
      if (stripSlot >= 0) {
        pressed = null;
        if (settings.enabled("haptic", false))
          performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        invalidate();
        return true;
      }
      boolean bar = !landscape && !page.equals("numpad") && !emojiSearch;
      if (bar && !privateEditor && onBar(x, y, MICROPHONE_X)) {
        if (imeMode) {
          // It begins to listen on release, as the way home and other gestures of the phone start here too.
          microphoneDown = true;
          downX = x;
          downY = y;
        } else
          Toast.makeText(
                  getContext(), getContext().getString(R.string.preview_no_dictation), Toast.LENGTH_SHORT)
              .show();
        return true;
      }
      if (bar && onBar(x, y, GLOBE_X)) {
        if (imeMode) {
          // Next language on release; a hold lists the other keyboards, like the iOS globe. The
          // choice is made at release from the touch's own timestamps, so a busy main thread
          // that delivers the release late cannot turn a tap into a hold.
          globeDown = true;
          longPressed = false;
          downX = x;
          downY = y;
          if (settings.enabled("haptic", false))
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
          handler.postDelayed(
              () -> {
                if (globeDown) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
              },
              emojiHoldMs());
        } else previewNextLanguage();
        return true;
      }
      pressed = target(x, y);
      longPressed = false;
      trackpadDragged = false;
      spaceX = downX = x;
      downY = y;
      slidingText = pressed != null && pressed.label.length() == 1;
      path = null;
      if (swipesFrom(pressed, y)) {
        path = new SwipePath();
        path.add(x, y - PANEL_TOP, e.getEventTime(), false);
      }
      if (pressed != null) {
        if (settings.enabled("haptic", false))
          performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (settings.enabled("sound", false))
          ((android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE))
              .playSoundEffect(android.media.AudioManager.FX_KEY_CLICK, 0.3f);
        if (pressed.label.equals("delete")) {
          deleteRepeats = 0;
          if (imeMode) output.backspace();
          erase();
          handler.postDelayed(repeatDelete, settings.number("delete_delay", 380));
        } else if (pressed.label.equals("globe")) {
          globeDown = true;
          if (imeMode)
            handler.postDelayed(
                () -> {
                  if (globeDown) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                },
                emojiHoldMs());
        } else if (opensTrackpad(hit(x, y)))
          // Also where a tap would mean the letter above: who holds the space bar moves the cursor.
          handler.postDelayed(
              () -> {
                if (pressed != null && !swiping) startTrackpad(false);
              },
              emojiHoldMs());
        else scheduleAccent(pressed);
        invalidate();
      }
      return true;
    }
    if (action == MotionEvent.ACTION_MOVE) {
      if (microphoneDown) {
        // A finger that travels means something else, wherever it is lifted.
        if (travel(x, y) > 2 * slop()) microphoneDown = false;
        return true;
      }
      if (globeDown && pressed == null) {
        // The same goes for the globe below the keys. In landscape it is a key like others.
        if (travel(x, y) > 2 * slop()) {
          globeDown = false;
          handler.removeCallbacksAndMessages(null);
        }
        return true;
      }
      if (stripSlot >= 0) {
        if (stripSlotAt(x, y) != stripSlot) {
          stripSlot = -1;
          invalidate();
        }
        return true;
      }
      if (trackpad) {
        if (trackpadDragged
            || e.getEventTime() - pressTime >= emojiHoldMs()
            || Math.abs(x - spaceX) > 42) {
          trackpadDragged = true;
          dragTrackpad(x, y);
        }
        return true;
      }
      if (popupKey != null) {
        updatePopupSelection(x);
      } else if (path != null) {
        followSwipe(e, index);
      } else if (opensTrackpad(pressed) && Math.abs(x - spaceX) > 42) {
        startTrackpad(true);
      } else if (slidingText && !longPressed) {
        // A letter chosen by the word starts outside its cap: only a real slide moves off it.
        if (targeted) {
          if (travel(x, y) < slop()) return true;
          targeted = false;
        }
        // Keep slight drift on the same key; allow intentional correction to its neighbour.
        if (pressed == null
            || x < pressed.rect.left - 22
            || x > pressed.rect.right + 22
            || y < pressed.rect.top - 28
            || y > pressed.rect.bottom + 28) {
          Key next = hit(x, y);
          if (next != null && next.label.length() != 1) next = null;
          if (next != pressed) {
            handler.removeCallbacksAndMessages(null);
            pressed = next;
            scheduleAccent(next);
            invalidate();
          }
        }
      } else if (pressed != null
          && (x < pressed.rect.left - 30
              || x > pressed.rect.right + 30
              || y < pressed.rect.top - 35
              || y > pressed.rect.bottom + 35)) {
        handler.removeCallbacksAndMessages(null);
        if (pressed.label.equals("globe")) globeDown = false;
        pressed = null;
        invalidate();
      }
      return true;
    }
    if (action == MotionEvent.ACTION_UP) {
      handler.removeCallbacksAndMessages(null);
      slidingText = false;
      if (globeDown) {
        boolean left = pressed == null && travel(x, y) > 2 * slop();
        globeDown = false;
        pressed = null;
        activePointer = -1;
        invalidate();
        if (left) return true;
        if (!imeMode) previewNextLanguage();
        else if (e.getEventTime() - pressTime >= emojiHoldMs()) output.keyboardPicker();
        else output.next();
        return true;
      }
      if (microphoneDown) {
        microphoneDown = false;
        activePointer = -1;
        if (travel(x, y) <= 2 * slop()) output.dictate();
        return true;
      }
      if (stripSlot >= 0) {
        int slot = stripSlot;
        stripSlot = -1;
        activePointer = -1;
        selectStripSlot(slot);
        invalidate();
        return true;
      }
      if (trailing) {
        follow(e, index);
        endSwipe();
        activePointer = -1;
        performClick();
        return true;
      }
      path = null;
      lastTap = e.getEventTime();
      Popup popup = popupKey == null ? null : popups().get(popupKey);
      if (popup != null) {
        String value = popup.cells.get(popupSelection).label;
        emit(upper ? value : value.toLowerCase(locale()));
        popupKey = null;
        if (imeMode) output.popup(false);
        lettersGoOn();
        updateDescription();
      } else if (pressed != null) {
        // As with the globe, judge space taps by the touch's own timestamps: a busy main thread
        // can deliver the release after the hold timer has fired, or before it gets to run.
        if (opensTrackpad(pressed) || trackpad) {
          if (!trackpadDragged && e.getEventTime() - pressTime < emojiHoldMs()) commit(pressed);
        } else if (!longPressed) {
          commit(pressed);
        }
      }
      boolean moved = pressed != null && (pressed.label.equals("delete") || pressed.label.equals("return"));
      pressed = null;
      activePointer = -1;
      endTrackpad();
      if (imeMode && moved) output.shiftCheck();
      performClick();
      invalidate();
      return true;
    }
    if (action == MotionEvent.ACTION_CANCEL) {
      trail.release();
      letGo();
      invalidate();
      return true;
    }
    return true;
  }

  /** The in-app preview has no IME service; the globe cycles the selected languages here. */
  private void previewNextLanguage() {
    List<String> enabled = settings.languages();
    String next = enabled.get((enabled.indexOf(settings.language()) + 1) % enabled.size());
    settings.setLanguage(next);
    showLanguage(Languages.get(next).name());
  }

  private void openPreviewEmoji() {
    emojiMode = true;
    invalidate();
    EmojiPanel.show(
        getContext(),
        settings,
        value -> {
          input.append(value);
          updateDescription();
          invalidate();
        },
        this::erase,
        () -> {
          emojiMode = false;
          invalidate();
        });
  }

  private void updatePopupSelection(float x) {
    Popup popup = popups().get(popupKey);
    if (popup == null) return; // Another language has come meanwhile, without accents for this key.
    int before = popupSelection;
    float best = Float.MAX_VALUE;
    for (int i = 0; i < popup.cells.size(); i++) {
      float distance = Math.abs(popup.cells.get(i).rect.centerX() - x);
      if (distance < best) {
        best = distance;
        popupSelection = i;
      }
    }
    if (popupSelection == before) return;
    pill.target = popupSelection;
    motion.start();
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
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
    popupKey = null; // The window that made room for the accents goes too, or has been told already.
    letGo();
    trail.clear();
    lastTrail.clear();
    removeCallbacks(nextFrame);
    hurry(false);
    motion.stop();
    super.onDetachedFromWindow();
  }
}
