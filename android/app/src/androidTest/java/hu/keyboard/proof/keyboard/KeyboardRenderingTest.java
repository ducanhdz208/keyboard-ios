// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.hardware.SyncFence;
import android.media.Image;
import android.media.ImageReader;
import android.os.Process;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.EnterKey;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.Languages;
import hu.keyboard.proof.OwnSettings;
import hu.keyboard.proof.TypingActivity;
import hu.keyboard.proof.clipboard.ClipboardHistory;
import hu.keyboard.proof.clipboard.ClipboardPanel;
import hu.keyboard.proof.swipe.SwipePath;
import hu.keyboard.proof.typing.EnglishWords;
import hu.keyboard.proof.typing.LetterModel;
import hu.keyboard.proof.typing.NextKeys;
import hu.keyboard.proof.typing.Phrases;

@RunWith(AndroidJUnit4.class)
public class KeyboardRenderingTest {
  private static Context fixture() {
    Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    return new OwnSettings(app, app.getSharedPreferences("render-" + UUID.randomUUID(), Context.MODE_PRIVATE));
  }

  private static void layout(View view, int width, int height) {
    int exact = View.MeasureSpec.EXACTLY;
    view.measure(View.MeasureSpec.makeMeasureSpec(width, exact), View.MeasureSpec.makeMeasureSpec(height, exact));
    view.layout(0, 0, width, height);
  }

  private static void drawOnce(View view) {
    Bitmap frame = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
    try {
      view.draw(new Canvas(frame));
    } finally {
      frame.recycle();
    }
  }

  @Test
  public void eachLayoutHasAllLetterTargetsAndDrawsOnPhonesAndTablets() {
    onMain(() -> {
      Context context = fixture();
      var settings = new KeyboardSettings(context);
      var view = new KeyboardProofView(context);
      for (var language : Languages.ALL) {
        settings.setLanguage(language.code());
        for (String layout : language.layouts()) {
          settings.prefs.edit().putString("layout_" + language.code(), layout).apply();
          view.refreshSettings();
          var targets = view.targets();
          for (char letter = 'a'; letter <= 'z'; ++letter) {
            float[] point = targets.middle(letter);
            assertEquals(layout, letter, targets.nearest(point[0], point[1]));
          }
          for (int[] screen :
              // Width, height and smallest width in dp; the last two are one tablet, both ways up.
              new int[][] {
                {320, 800, 320}, {1080, 2400, 411}, {1200, 800, 400}, {2800, 1260, 420},
                {1800, 2560, 900}, {2560, 1800, 900}
              }) {
            boolean compact =
                KeyboardLayoutMetrics.compactLandscape(screen[0], screen[1], screen[2]);
            int height =
                KeyboardLayoutMetrics.boardPixels(screen[0], screen[1], settings, compact);
            view.setImeBoardPixels(height, compact);
            layout(view, screen[0], height);
            Bitmap frame = Bitmap.createBitmap(screen[0], height, Bitmap.Config.ARGB_8888);
            try {
              Canvas canvas = new Canvas(frame);
              for (String style : List.of("light", "dark")) {
                settings.prefs.edit().putString("theme", style).apply();
                for (String page : List.of("letters", "numbers", "symbols", "numpad")) {
                  view.turnTo(page);
                  view.draw(canvas);
                }
              }
            } finally {
              frame.recycle();
            }
          }
        }
      }
    });
  }

  /** Draws a view with the GPU, as in a window; only there does the keyboard keep its picture. */
  private static final class Gpu implements AutoCloseable {
    private final HardwareRenderer renderer = new HardwareRenderer();
    private final RenderNode root = new RenderNode("root");
    private final ImageReader reader;

    Gpu(int width, int height) {
      reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2,
          HardwareBuffer.USAGE_GPU_COLOR_OUTPUT | HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE);
      renderer.setSurface(reader.getSurface());
      renderer.setOpaque(false);
      root.setPosition(0, 0, width, height);
      renderer.setContentRoot(root);
    }

    Bitmap draw(View view) {
      view.draw(root.beginRecording());
      root.endRecording();
      renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
      Image image = reader.acquireLatestImage();
      for (int i = 0; i < 2000 && image == null; i++) {
        SystemClock.sleep(1);
        image = reader.acquireLatestImage();
      }
      assertNotNull("no frame", image);
      try (Image frame = image; SyncFence done = frame.getFence();
          HardwareBuffer buffer = frame.getHardwareBuffer()) {
        if (done.isValid()) assertTrue(done.awaitForever());
        return Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB))
            .copy(Bitmap.Config.ARGB_8888, false);
      } catch (IOException e) {
        throw new AssertionError(e);
      }
    }

    @Override
    public void close() {
      renderer.destroy();
      reader.close();
    }
  }

  private static KeyboardProofView sized(Context context, int width, int height, boolean compact) {
    var view = new KeyboardProofView(context);
    view.setSuggestionStrip(true);
    view.setImeBoardPixels(height, compact);
    layout(view, width, height + 200);
    return view;
  }

  private static void touch(View view, int action, float x, float y) {
    long now = SystemClock.uptimeMillis();
    MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
    view.onTouchEvent(event);
    event.recycle();
  }

  /**
   * The resting board is drawn once and kept. A keyboard that went through many looks must show
   * each one like a keyboard that has never shown another, and a key press must leave no trace.
   */
  @Test
  public void keptPictureFollowsEveryChange() {
    Map<String, java.util.function.BiConsumer<KeyboardProofView, SharedPreferences>> looks =
        new LinkedHashMap<>();
    looks.put("letters", (v, p) -> v.startEditor(false, false, false, "", false));
    looks.put("capitals", (v, p) -> v.startEditor(true, false, false, "", false));
    looks.put("search", (v, p) -> v.startEditor(true, false, false, EnterKey.SEARCH, true));
    looks.put("send", (v, p) -> v.startEditor(true, false, false, EnterKey.SEND, true));
    looks.put("next", (v, p) -> v.startEditor(true, false, false, EnterKey.NEXT, false));
    looks.put("a name", (v, p) -> v.startEditor(true, false, false, "Post", true));
    looks.put("password", (v, p) -> v.startEditor(true, false, true, "", false));
    looks.put("numpad", (v, p) -> v.startEditor(true, true, false, "", false));
    looks.put("numbers", (v, p) -> v.turnTo("numbers"));
    looks.put("symbols", (v, p) -> v.turnTo("symbols"));
    looks.put("address", (v, p) -> v.setFieldLayout(true, false));
    looks.put("emoji search", (v, p) -> v.setFieldLayout(false, true));
    looks.put("no strip", (v, p) -> v.setSuggestionStrip(false));
    looks.put("dictation", (v, p) -> v.setDictation("Listening"));
    looks.put("blurred", (v, p) -> v.setBlurred(true));
    looks.put("dark", (v, p) -> p.edit().putString("theme", "dark").commit());
    looks.put("glass", (v, p) -> {
      p.edit().putString("style", "glass").commit();
      v.setBlurred(true);
    });
    looks.put("number row", (v, p) -> p.edit().putBoolean("number_row", true).commit());
    looks.put("no emoji key", (v, p) -> p.edit().putBoolean("emoji", false).commit());
    looks.put("Vietnamese", (v, p) -> p.edit().putString("language", "vi").commit());
    looks.put("AZERTY", (v, p) -> p.edit().putString("layout_en", "AZERTY").commit());
    onMain(() -> {
      for (int[] screen : new int[][] {{1080, 2400, 411}, {1200, 800, 400}}) {
        Context context = fixture();
        SharedPreferences prefs = new KeyboardSettings(context).prefs;
        Runnable plain = () -> prefs.edit().clear().putString("theme", "light").putString("style", "standard")
            .putString("language", "en").commit();
        plain.run();
        int width = screen[0];
        boolean compact = KeyboardLayoutMetrics.compactLandscape(width, screen[1], screen[2]);
        int board = KeyboardLayoutMetrics.boardPixels(
            width, screen[1], new KeyboardSettings(context), compact);
        KeyboardProofView walked = sized(context, width, board, compact);
        int height = walked.getHeight();
        try (Gpu gpu = new Gpu(width, height); Gpu other = new Gpu(width, height)) {
          for (var look : looks.entrySet()) {
            String name = look.getKey() + " at " + width;
            plain.run();
            walked.setSuggestionStrip(true);
            walked.setDictation(null);
            walked.setBlurred(false);
            walked.setFieldLayout(false, false);
            walked.startEditor(false, false, false, "", false);
            gpu.draw(walked);
            look.getValue().accept(walked, prefs);
            Bitmap shown = gpu.draw(walked);
            KeyboardProofView fresh = sized(context, width, board, compact);
            fresh.startEditor(false, false, false, "", false);
            look.getValue().accept(fresh, prefs);
            assertTrue(name + " is out of date", other.draw(fresh).sameAs(shown));
            float x = width * 0.45f, y = height * 0.6f;
            touch(walked, MotionEvent.ACTION_DOWN, x, y);
            assertFalse(name + " shows no pressed key", gpu.draw(walked).sameAs(shown));
            touch(walked, MotionEvent.ACTION_CANCEL, x, y);
            assertTrue(name + " keeps a pressed key", gpu.draw(walked).sameAs(shown));
          }
        }
      }
    });
  }

  @Test
  public void privateFieldsHideBothClipboardAndWords() {
    onMain(() -> {
      var view = new KeyboardProofView(fixture());
      view.setSuggestionStrip(true);
      var words = new CompositionSession.Suggestions("ni", "hi", List.of("no"));
      for (boolean password : new boolean[] {false, true, false}) {
        view.startEditor(false, false, password, "", false);
        assertEquals(!password, view.stripVisible());
        view.showSuggestions(words, "SYNTHETIC_CLIPBOARD");
        assertEquals(!password, view.stripVisible());
        view.showSuggestions(CompositionSession.Suggestions.NONE, null);
        assertEquals(!password, view.stripVisible());
      }
    });
  }

  @Test
  public void liquidGlassCutsThroughBoardOnClipboardAndSuggestionStrip() {
    onMain(() -> {
      Context context = fixture();
      float density = context.getResources().getDisplayMetrics().density;
      int w = 1080, h = 900;

      // ClipboardPanel: Liquid Glass cards replace the board tint (SRC) instead of
      // stacking SRC_OVER into opaque flat grey.
      ClipboardHistory history = new ClipboardHistory();
      history.add("hi", System.currentTimeMillis(), false);
      ClipboardPanel.Actions actions =
          new ClipboardPanel.Actions() {
            public void paste(String text) {}
            public void changed() {}
            public void letters() {}
          };
      for (boolean dark : new boolean[] {true, false}) {
        int expectedAlpha = Color.alpha(KeyboardProofView.glassFill(dark));
        ClipboardPanel panel = new ClipboardPanel(context, dark, true, true, history, actions);
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
          panel.draw(new Canvas(bitmap));
          ViewGroup scroll = (ViewGroup) panel.getChildAt(2);
          ViewGroup list = (ViewGroup) scroll.getChildAt(0);
          View card = list.getChildAt(0);
          int cardX =
              scroll.getLeft() + list.getLeft() + card.getRight() - Math.round(24 * density);
          int cardY =
              scroll.getTop() + list.getTop() + card.getTop() + card.getHeight() / 2;
          int cardAlpha = Color.alpha(bitmap.getPixel(cardX, cardY));
          assertTrue(
              "dark=" + dark + " clipboard card alpha=" + cardAlpha + " expected=" + expectedAlpha,
              Math.abs(cardAlpha - expectedAlpha) <= 2);
        } finally {
          bitmap.recycle();
        }
      }

      // ClipboardPanel in Standard Light mode respects blurred translucency (0xc4 vs 0xf8).
      for (boolean blurred : new boolean[] {true, false}) {
        int expectedAlpha = blurred ? 0xc4 : 0xf8;
        ClipboardPanel panel = new ClipboardPanel(context, false, false, blurred, history, actions);
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
          panel.draw(new Canvas(bitmap));
          int headerX = w / 4;
          int headerY = Math.round(30 * density);
          int sheetAlpha = Color.alpha(bitmap.getPixel(headerX, headerY));
          assertTrue(
              "blurred=" + blurred + " standard sheet alpha=" + sheetAlpha + " expected=" + expectedAlpha,
              Math.abs(sheetAlpha - expectedAlpha) <= 2);
        } finally {
          bitmap.recycle();
        }
      }

      // KeyboardProofView: Liquid Glass suggestion strip highlight cuts through the board tint.
      var settings = new KeyboardSettings(context);
      settings.prefs.edit().putString("style", "glass").commit();
      var view = new KeyboardProofView(context);
      view.setBlurred(true);
      view.setSuggestionStrip(true);
      view.startEditor(false, false, false, "", false);
      view.showSuggestions(new CompositionSession.Suggestions("a", "a", List.of()), null);
      int board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      float units = KeyboardProofView.boardUnits(settings, false);
      int total = board + Math.round(board * KeyboardProofView.STRIP / units);
      view.setImeBoardPixels(board, false);
      view.measure(
          View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(total, View.MeasureSpec.EXACTLY));
      view.layout(0, 0, w, total);
      int stripX = Math.round(435f * w / 1179f);
      int stripY = Math.round(60f * board / units);
      for (boolean dark : new boolean[] {true, false}) {
        settings.prefs.edit().putString("theme", dark ? "dark" : "light").commit();
        int expectedAlpha = Color.alpha(KeyboardProofView.glassFill(dark));
        Bitmap bitmap = Bitmap.createBitmap(w, total, Bitmap.Config.ARGB_8888);
        try {
          view.draw(new Canvas(bitmap));
          int stripAlpha = Color.alpha(bitmap.getPixel(stripX, stripY));
          assertTrue(
              "dark=" + dark + " strip highlight alpha=" + stripAlpha + " expected=" + expectedAlpha,
              Math.abs(stripAlpha - expectedAlpha) <= 2);
        } finally {
          bitmap.recycle();
        }
      }
    });
  }

  private static void touch(
      KeyboardProofView view, long down, long time, int action, float[]... points) {
    var properties = new MotionEvent.PointerProperties[points.length];
    var coords = new MotionEvent.PointerCoords[points.length];
    for (int i = 0; i < points.length; i++) {
      properties[i] = new MotionEvent.PointerProperties();
      properties[i].id = i;
      properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
      coords[i] = new MotionEvent.PointerCoords();
      coords[i].x = points[i][0];
      coords[i].y = points[i][1];
      coords[i].pressure = coords[i].size = 1f;
    }
    MotionEvent event = MotionEvent.obtain(down, time, action, points.length, properties, coords,
        0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
    view.dispatchTouchEvent(event);
    event.recycle();
  }

  /** Gestures of the phone begin at the bottom edge too, so only a tap that ends on the microphone counts. */
  @Test
  public void theMicrophoneListensOnlyAfterATap() {
    onMain(() -> {
      Context context = fixture();
      var settings = new KeyboardSettings(context);
      StringBuilder typed = new StringBuilder();
      int[] asked = {0};
      var view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void dictate() { asked[0]++; }
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      layout(view, w, board);
      drawOnce(view);
      float unit = board / KeyboardProofView.boardUnits(settings, false);
      float bottom = KeyboardProofView.boardBottom(false);
      float[] microphone = {1051f * w / 1179f, board - (bottom - 2436f) * unit};
      float[] near = {microphone[0] + 6, microphone[1] - 6}, up = {microphone[0], microphone[1] - 200};
      float[] letter = {589f * w / 1179f, board - (bottom - 1956f) * unit};
      int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
      long now = SystemClock.uptimeMillis();

      touch(view, now, now, MotionEvent.ACTION_DOWN, microphone);
      assertEquals("Not yet", 0, asked[0]);
      touch(view, now, now + 40, MotionEvent.ACTION_MOVE, near);
      touch(view, now, now + 60, MotionEvent.ACTION_UP, near);
      assertEquals("A tap, also of a finger that rolls a little", 1, asked[0]);

      touch(view, now, now, MotionEvent.ACTION_DOWN, microphone);
      touch(view, now, now + 40, MotionEvent.ACTION_CANCEL, microphone);
      assertEquals("The phone took the touch away", 1, asked[0]);

      touch(view, now, now, MotionEvent.ACTION_DOWN, microphone);
      touch(view, now, now + 40, MotionEvent.ACTION_MOVE, up);
      touch(view, now, now + 80, MotionEvent.ACTION_MOVE, near);
      touch(view, now, now + 90, MotionEvent.ACTION_UP, near);
      touch(view, now, now, MotionEvent.ACTION_DOWN, microphone);
      touch(view, now, now + 40, MotionEvent.ACTION_UP, up);
      assertEquals("A swipe, also one that comes back", 1, asked[0]);

      touch(view, now, now, MotionEvent.ACTION_DOWN, microphone);
      touch(view, now, now + 40, MotionEvent.ACTION_POINTER_DOWN | second, microphone, letter);
      touch(view, now, now + 80, MotionEvent.ACTION_POINTER_UP | second, microphone, letter);
      touch(view, now, now + 90, MotionEvent.ACTION_UP, microphone);
      assertEquals("Whoever types on does not mean it", 1, asked[0]);
      assertEquals(1, typed.length());

      view.startEditor(false, false, true, "", false);
      touch(view, now, now, MotionEvent.ACTION_DOWN, microphone);
      touch(view, now, now + 40, MotionEvent.ACTION_UP, microphone);
      assertEquals("Passwords have no microphone", 1, asked[0]);
    });
  }

  /** Touches arrive back to back on the main thread, so the hold's timer never gets to run. */
  @Test
  public void spaceHoldIsJudgedByTouchTimesWhenItsTimerIsLate() {
    onMain(() -> {
      Context context = fixture();
      var settings = new KeyboardSettings(context);
      StringBuilder typed = new StringBuilder();
      int[] switches = {0}, moved = {0, 0};
      var view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void next() { switches[0]++; }
        public void cursor(int columns, int rows) { moved[0] += columns; moved[1] += rows; }
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      layout(view, w, board);
      drawOnce(view);
      float unit = board / KeyboardProofView.boardUnits(settings, false);
      float bottom = KeyboardProofView.boardBottom(false);
      float[] space = {589f * w / 1179f, board - (bottom - 2280f) * unit};
      float[] letter = {589f * w / 1179f, board - (bottom - 1956f) * unit};
      long now = SystemClock.uptimeMillis();

      touch(view, now, now, MotionEvent.ACTION_DOWN, space);
      touch(view, now, now + 800, MotionEvent.ACTION_UP, space);
      assertEquals("A held space types nothing", "", typed.toString());

      touch(view, now, now, MotionEvent.ACTION_DOWN, space);
      touch(view, now, now + 60, MotionEvent.ACTION_UP, space);
      assertEquals(" ", typed.toString());

      // Dragging the space bar makes the board a trackpad; a second finger types nothing meanwhile.
      typed.setLength(0);
      float edge = w / 1179f, dp = context.getResources().getDisplayMetrics().density;
      touch(view, now, now, MotionEvent.ACTION_DOWN, space);
      touch(view, now, now + 40, MotionEvent.ACTION_MOVE, new float[] {space[0] - 50 * edge, space[1]});
      assertArrayEquals("Entering the trackpad moves nothing yet", new int[] {0, 0}, moved);
      float[] left = {
        space[0] - 50 * edge - 3.2f * KeyboardProofView.PAD_COLUMN * dp, space[1]
      };
      touch(view, now, now + 60, MotionEvent.ACTION_MOVE, left);
      assertArrayEquals("Left by three characters", new int[] {-3, 0}, moved);
      float[] up = {left[0], left[1] - 1.1f * KeyboardProofView.PAD_ROW * dp};
      touch(view, now, now + 80, MotionEvent.ACTION_MOVE, up);
      assertArrayEquals("Up by one line", new int[] {-3, -1}, moved);
      int other = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
      touch(view, now, now + 90, MotionEvent.ACTION_POINTER_DOWN | other, up, letter);
      touch(view, now, now + 95, MotionEvent.ACTION_POINTER_UP | other, up, letter);
      touch(view, now, now + 99, MotionEvent.ACTION_UP, up);
      assertEquals("", typed.toString());

      // Fast typing overlaps fingers: the gesture is old, but this space was only tapped.
      typed.setLength(0);
      int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
      touch(view, now, now, MotionEvent.ACTION_DOWN, letter);
      touch(view, now, now + 700, MotionEvent.ACTION_POINTER_DOWN | second, letter, space);
      touch(view, now, now + 760, MotionEvent.ACTION_POINTER_UP | second, letter, space);
      touch(view, now, now + 780, MotionEvent.ACTION_UP, letter);
      assertEquals("The space bar never switches language", 0, switches[0]);
      assertEquals(2, typed.length());
      assertEquals(' ', typed.charAt(1));
    });
  }

  /** A quick space tap whose release arrives after the trackpad timer still types a space. */
  @Test
  public void lateDeliveredSpaceTapStillTypesASpace() {
    StringBuilder typed = new StringBuilder();
    KeyboardProofView[] holder = new KeyboardProofView[1];
    float[][] space = new float[1][];
    long[] down = new long[1];
    onMain(() -> {
      Context context = fixture();
      var settings = new KeyboardSettings(context);
      var view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      layout(view, w, board);
      drawOnce(view);
      float unit = board / KeyboardProofView.boardUnits(settings, false);
      float bottom = KeyboardProofView.boardBottom(false);
      holder[0] = view;
      space[0] = new float[] {589f * w / 1179f, board - (bottom - 2280f) * unit};
      down[0] = SystemClock.uptimeMillis();
      touch(view, down[0], down[0], MotionEvent.ACTION_DOWN, space[0]);
    });
    // Let the hold timer fire on the main looper before delivering the 30 ms tap release.
    SystemClock.sleep(550);
    onMain(() -> {
      touch(holder[0], down[0], down[0] + 30, MotionEvent.ACTION_UP, space[0]);
      assertEquals(" ", typed.toString());
    });
  }

  /** A tap just on W's side of the gap to E, which the word so far decides. */
  @Test
  public void tapsBetweenLettersFollowTheWord() throws Exception {
    var assets = InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
    Phrases phrases = Phrases.load(assets.open("phrases/en.bin"));
    EnglishWords words = new EnglishWords(assets.open("letters/en_words.tsv"), phrases);
    NextKeys english = new NextKeys(LetterModel.load(assets.open("letters/en.txt")), words.words.tree);
    onMain(() -> {
      Context context = fixture();
      var settings = new KeyboardSettings(context);
      settings.prefs.edit().putString("language", "en").putBoolean("show_targets", true).commit();
      StringBuilder typed = new StringBuilder();
      NextKeys.Odds[] odds = {null};
      var view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public NextKeys.Odds nextLetters() { return odds[0]; }
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      layout(view, w, board);
      drawOnce(view);
      float unit = board / KeyboardProofView.boardUnits(settings, false);
      float y = board - (KeyboardProofView.boardBottom(false) - 1794f) * unit, edge = w / 1179f;
      float[] gap = {237f * edge, y}, middle = {190f * edge, y}, jitter = {234f * edge, y};
      long now = SystemClock.uptimeMillis();

      touch(view, now, now, MotionEvent.ACTION_DOWN, gap);
      touch(view, now, now + 50, MotionEvent.ACTION_UP, gap);
      odds[0] = english.after("ther", NextKeys.Expected.NOTHING, List.of());
      drawOnce(view);
      touch(view, now, now + 100, MotionEvent.ACTION_DOWN, gap);
      touch(view, now, now + 120, MotionEvent.ACTION_MOVE, jitter);
      touch(view, now, now + 150, MotionEvent.ACTION_UP, jitter);
      touch(view, now, now + 200, MotionEvent.ACTION_DOWN, middle);
      touch(view, now, now + 250, MotionEvent.ACTION_UP, middle);
      assertEquals("Plain area, the word's letter, the middle of W", "wew", typed.toString());
    });
  }

  @Test
  public void instrumentationUsesTheSelectedBitness() {
    String expected = InstrumentationRegistry.getArguments().getString("expectedProcess64");
    if (expected != null) assertEquals(Boolean.parseBoolean(expected), Process.is64Bit());
  }

  /** A keyboard of a phone held upright, and what comes out of it. */
  private final class Board {
    final Context context = fixture();
    final KeyboardSettings settings = new KeyboardSettings(context);
    final StringBuilder typed = new StringBuilder();
    final List<String> told = new ArrayList<>();
    final KeyboardProofView view = new KeyboardProofView(context);
    final int width = 1080, board = KeyboardLayoutMetrics.boardPixels(width, 2400, settings, false);
    final float unit = board / KeyboardProofView.boardUnits(settings, false);
    /** When the finger came down, and the last moment that was told: each event has one of its own. */
    long now, time;
    /** Brings the page that the emoji key asks for. */
    Runnable page = () -> {};

    Board() {
      settings.prefs.edit().putString("languages", "en,vi").putString("language", "en").commit();
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void delete() { told.add("delete"); }
        public void enter() { told.add("enter"); }
        public void emoji() {
          told.add("emoji");
          page.run();
        }
        public void backspace() { told.add("backspace"); }
        public void next() { told.add("next"); }
        public void keyboardPicker() { told.add("picker"); }
        public void cursor(int columns, int rows) {}
        public void popup(boolean shown) { told.add("popup " + shown); }
        public void dictate() { told.add("dictate"); }
        public void pick(String value) { told.add("pick " + value); }
        public boolean swipes() { return true; }
        public void swipeStarted() { told.add("swipe"); }
        public void swiped(SwipePath path, float stretch, boolean capital, boolean capitals) {
          told.add(capital ? "swiped with a capital" : "swiped");
        }
        public void swipeCancelled() { told.add("swipe cancelled"); }
      });
      view.setSuggestionStrip(true);
      view.startEditor(false, false, false, "", false);
      view.setImeBoardPixels(board, false);
      int strip = Math.round(KeyboardProofView.STRIP * unit);
      layout(view, width, board + strip);
      draw();
      told.clear();
    }

    void draw() {
      drawOnce(view);
    }

    /** From a place in the layout to one in the view. */
    float[] at(float x, float y) {
      return new float[] {x * width / 1179f, view.getHeight() - (KeyboardProofView.boardBottom(false) - y) * unit};
    }

    void send(int action, float[]... points) {
      time = Math.max(time + 8, SystemClock.uptimeMillis());
      if (action == MotionEvent.ACTION_DOWN) now = time;
      touch(view, now, time, action, points);
    }

    /** What has come out since the last question. */
    String out() {
      String out = typed + String.join(", ", told);
      typed.setLength(0);
      told.clear();
      return out;
    }
  }

  private static void onMain(Runnable action) {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(action);
  }

  private static final float[] GLOBE = {124, 2436}, HOME = {589, 2440}, MICROPHONE = {1051, 2436}, E = {300, 1794},
      S = {241, 1956}, DELETE = {1090, 2118}, EMOJI = {230, 2280};

  /** Who hits Return too low does not want to dictate: the microphone and the globe take only what lands on their picture. */
  @Test
  public void aTapJustBelowTheKeysMeansTheKeyAboveIt() {
    onMain(() -> {
      Board board = new Board();
      Map<float[], String> places = new LinkedHashMap<>();
      places.put(new float[] {1051, 2382}, "enter");
      places.put(new float[] {1155, 2415}, "enter");
      places.put(new float[] {940, 2415}, "enter");
      places.put(new float[] {589, 2415}, " ");
      places.put(new float[] {230, 2415}, "emoji");
      places.put(new float[] {1051, 2394}, "dictate");
      places.put(new float[] {1100, 2460}, "dictate");
      places.put(new float[] {124, 2394}, "next");
      places.put(new float[] {80, 2460}, "next");
      places.put(new float[] {589, 2440}, "");
      places.put(new float[] {1155, 2440}, "");
      places.forEach((place, meant) -> {
        board.send(MotionEvent.ACTION_DOWN, board.at(place[0], place[1]));
        board.send(MotionEvent.ACTION_UP, board.at(place[0], place[1]));
        assertEquals(place[0] + ", " + place[1], meant, board.out());
      });
      board.view.setDictation("Listening…");
      board.send(MotionEvent.ACTION_DOWN, board.at(1051, 2364));
      board.send(MotionEvent.ACTION_UP, board.at(1051, 2364));
      assertEquals("The disc of a microphone that listens is larger", "dictate", board.out());
      board.view.setDictation(null);
      board.view.startEditor(false, false, true, "", false);
      board.send(MotionEvent.ACTION_DOWN, board.at(1051, 2394));
      board.send(MotionEvent.ACTION_UP, board.at(1051, 2394));
      assertEquals("A password has no microphone there", "enter", board.out());
    });
  }

  @Test
  public void theIconsOfTheReturnKeyStandInItsMiddle() {
    onMain(() -> {
      Board board = new Board();
      for (String icon : new String[] {
        EnterKey.SEARCH, EnterKey.DONE, EnterKey.SEND, EnterKey.NEXT, EnterKey.PREVIOUS
      }) {
        board.view.startEditor(false, false, false, icon, true);
        Bitmap bitmap = Bitmap.createBitmap(board.width, board.view.getHeight(), Bitmap.Config.ARGB_8888);
        board.view.draw(new Canvas(bitmap));
        float[] from = board.at(910, 2229), to = board.at(1146, 2331), middle = board.at(1028, 2280);
        RectF ink = new RectF();
        for (int y = Math.round(from[1]); y < to[1]; y++)
          for (int x = Math.round(from[0]); x < to[0]; x++)
            if (Color.red(bitmap.getPixel(x, y)) > 170) ink.union(new RectF(x, y, x + 1, y + 1));
        bitmap.recycle();
        assertEquals(icon, middle[0], ink.centerX(), 2.5f);
        assertEquals(icon, middle[1], ink.centerY(), 2.5f);
        float key = 132 * board.unit;
        assertTrue(icon + ink, ink.width() > key * 0.3f && ink.width() < key * 0.47f);
        assertTrue(icon + ink, ink.height() > key * 0.3f && ink.height() < key * 0.47f);
      }
    });
  }

  /**
   * The way home, and that to another app, begin at the bottom edge. A finger that slides up from there types nothing,
   * opens no accents and does not switch the language, also right after a letter.
   */
  @Test
  public void aSlideUpFromTheBottomDoesNothing() {
    Board[] made = {null};
    onMain(() -> made[0] = new Board());
    Board board = made[0];
    float[][] starts = {GLOBE, HOME, MICROPHONE};
    for (boolean held : new boolean[] {false, true})
      for (float[] start : starts) {
        float[] from = board.at(start[0], start[1]), letter = board.at(E[0], E[1]), other = board.at(S[0], S[1]);
        onMain(() -> {
          board.send(MotionEvent.ACTION_DOWN, letter);
          board.send(MotionEvent.ACTION_UP, letter);
          assertEquals("A letter before it", "e", board.out());
          board.send(MotionEvent.ACTION_DOWN, from);
          for (int i = 1; i <= 8; i++)
            board.send(MotionEvent.ACTION_MOVE,
                new float[] {from[0] + (other[0] - from[0]) * i / 8, from[1] + (other[1] - from[1]) * i / 8});
          board.send(MotionEvent.ACTION_MOVE, letter);
        });
        if (held) SystemClock.sleep(650); // Longer than a hold for accents, or for the other keyboards.
        onMain(() -> {
          board.draw();
          board.send(MotionEvent.ACTION_UP, letter);
          assertEquals("From " + start[0] + (held ? ", held" : ""), "", board.out());
        });
      }
    onMain(() -> {
      float[] globe = board.at(GLOBE[0], GLOBE[1]);
      board.send(MotionEvent.ACTION_DOWN, globe);
      board.send(MotionEvent.ACTION_UP, new float[] {globe[0], globe[1] - 300});
      assertEquals("Lifted elsewhere at once", "", board.out());
      board.send(MotionEvent.ACTION_DOWN, globe);
      board.send(MotionEvent.ACTION_MOVE, new float[] {globe[0] + 6, globe[1] - 6});
      board.send(MotionEvent.ACTION_UP, new float[] {globe[0] + 6, globe[1] - 6});
      assertEquals("A tap still counts, also of a finger that rolls", "next", board.out());
    });
  }

  @Test
  public void aFingerThatLeavesTheStripTypesNothing() {
    onMain(() -> {
      Board board = new Board();
      board.view.showSuggestions(new CompositionSession.Suggestions("teh", "the", List.of("ten")), null);
      float[] letter = board.at(E[0], E[1]), strip = board.at(589, 1650 - 20);
      board.send(MotionEvent.ACTION_DOWN, letter);
      board.send(MotionEvent.ACTION_UP, letter);
      board.out();
      board.send(MotionEvent.ACTION_DOWN, strip);
      for (int i = 0; i < 3; i++) board.send(MotionEvent.ACTION_MOVE, letter);
      board.send(MotionEvent.ACTION_UP, letter);
      assertEquals("", board.out());
      board.send(MotionEvent.ACTION_DOWN, strip);
      board.send(MotionEvent.ACTION_UP, strip);
      assertEquals("pick the", board.out());
    });
  }

  /** The phone's language changes while a finger chooses an accent: the key may have none in the new one. */
  @Test
  public void anotherLanguageClosesTheAccents() {
    Board[] made = {null};
    onMain(() -> {
      made[0] = new Board();
      made[0].send(MotionEvent.ACTION_DOWN, made[0].at(E[0], E[1]));
    });
    Board board = made[0];
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.settings.prefs.edit().putString("language", "vi").commit();
      board.draw();
      board.send(MotionEvent.ACTION_MOVE, board.at(E[0] + 90, E[1]));
      board.send(MotionEvent.ACTION_MOVE, board.at(E[0] + 180, E[1]));
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(E[0] + 180, E[1]));
      assertEquals("", board.typed.toString());
      board.send(MotionEvent.ACTION_DOWN, board.at(S[0], S[1]));
      board.send(MotionEvent.ACTION_UP, board.at(S[0], S[1]));
      assertEquals("The next key works", "s", board.typed.toString());
    });
  }

  /** From one letter key to the next, in units of the layout. */
  private static final float STEP = 115.9f;

  /** A finger comes down on S, slides to the right at an even pace and is lifted. */
  private static String slide(Board board, float steps, int ms) {
    float[] from = board.at(S[0], S[1]), to = board.at(S[0] + steps * STEP, S[1]);
    board.send(MotionEvent.ACTION_DOWN, from);
    for (int at = 8; at < ms; at += 8)
      board.send(MotionEvent.ACTION_MOVE, new float[] {from[0] + (to[0] - from[0]) * at / ms, from[1]});
    board.send(MotionEvent.ACTION_MOVE, to);
    board.send(MotionEvent.ACTION_UP, to);
    return board.out();
  }

  private static String tap(Board board, float[] place) {
    board.send(MotionEvent.ACTION_DOWN, board.at(place[0], place[1]));
    board.time += 50;
    board.send(MotionEvent.ACTION_UP, board.at(place[0], place[1]));
    return board.out();
  }

  /** In fast typing a thumb slips, or leaves for the next key before it is lifted. */
  @Test
  public void aThumbThatSlipsInFastTypingStillTaps() {
    onMain(() -> {
      Board board = new Board();
      for (int pause : new int[] {40, 120, 220}) {
        assertEquals("e", tap(board, E));
        board.time += pause;
        assertEquals("A slip after " + pause + " ms", "s", slide(board, 1.1f, 60));
      }
      assertEquals("e", tap(board, E));
      board.time += 60;
      assertEquals("Lifted only on the way to the next key", "s", slide(board, 1.8f, 50));
      board.time += 60;
      assertEquals("Also after a key that has slipped", "s", slide(board, 1.1f, 60));
    });
  }

  /** The next key is down before the last one is let go of, so that nothing is lifted in between. */
  @Test
  public void aThumbThatSlipsWhileTheOtherIsDownStillTaps() {
    int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
    onMain(() -> {
      Board board = new Board();
      float[] first = board.at(E[0], E[1]), from = board.at(S[0], S[1]);
      board.time = SystemClock.uptimeMillis() + 1000;
      board.send(MotionEvent.ACTION_DOWN, first);
      board.time += 40;
      board.send(MotionEvent.ACTION_POINTER_DOWN | second, first, from);
      float[] slipped = from;
      for (int i = 1; i <= 7; i++) {
        slipped = board.at(S[0] + 1.1f * STEP * i / 7, S[1]);
        board.send(MotionEvent.ACTION_MOVE, first, slipped);
      }
      board.send(MotionEvent.ACTION_POINTER_UP | second, first, slipped);
      board.send(MotionEvent.ACTION_UP, first);
      assertEquals("es", board.out());

      board.time += 1000;
      board.send(MotionEvent.ACTION_DOWN, from);
      for (int i = 1; i <= 7; i++) board.send(MotionEvent.ACTION_MOVE, board.at(S[0] + 1.1f * STEP * i / 7, S[1]));
      board.send(MotionEvent.ACTION_POINTER_DOWN | second, slipped, first);
      board.send(MotionEvent.ACTION_POINTER_UP | second, slipped, first);
      board.send(MotionEvent.ACTION_UP, slipped);
      assertEquals("The first letter slips, and the other thumb goes on", "seswipe, swipe cancelled", board.out());
    });
  }

  /** What keeps slips out must not keep words out. */
  @Test
  public void aWordIsStillSwipedRightAfterATap() {
    onMain(() -> {
      Board board = new Board();
      board.time = SystemClock.uptimeMillis() + 1000;
      assertEquals("After a rest one step is enough", "swipe, swiped", slide(board, 1, 130));
      for (int pause : new int[] {40, 120, 220}) {
        assertEquals("e", tap(board, E));
        board.time += pause;
        assertEquals("After " + pause + " ms", "swipe, swiped", slide(board, 1.5f, 150));
        assertEquals("e", tap(board, E));
        board.time += pause;
        assertEquals("After " + pause + " ms, in a hurry", "swipe, swiped", slide(board, 4, 90));
      }
      board.time += 40;
      assertEquals("A swipe is no tap", "swipe, swiped", slide(board, 1, 130));
      assertEquals("e", tap(board, E));
      board.time += 400;
      assertEquals("Nobody types fast any more", "swipe, swiped", slide(board, 1, 130));
    });
  }

  /** A setting or another field takes the keys away from under a finger. Whoever made room for it has to hear of that. */
  @Test
  public void whatAFingerHasBegunEndsWithTheField() {
    for (boolean field : new boolean[] {false, true}) {
      Board[] made = {null};
      onMain(() -> {
        made[0] = new Board();
        made[0].send(MotionEvent.ACTION_DOWN, made[0].at(E[0], E[1]));
      });
      Board board = made[0];
      Runnable change = () -> {
        if (field) board.view.startEditor(false, false, false, "", false);
        else board.view.refreshSettings();
      };
      SystemClock.sleep(600);
      onMain(() -> {
        assertEquals("popup true", board.out());
        change.run();
        assertEquals("popup false", board.out());
        board.send(MotionEvent.ACTION_MOVE, board.at(S[0], S[1]));
        board.send(MotionEvent.ACTION_UP, board.at(S[0], S[1]));
        assertEquals("That finger is forgotten", "", board.out());

        float[] from = board.at(S[0], S[1]);
        board.send(MotionEvent.ACTION_DOWN, from);
        for (int i = 1; i <= 6; i++) board.send(MotionEvent.ACTION_MOVE, new float[] {from[0] + 60 * i, from[1]});
        assertEquals("swipe", board.out());
        change.run();
        assertEquals("swipe cancelled", board.out());
        board.send(MotionEvent.ACTION_UP, new float[] {from[0] + 360, from[1]});
        assertEquals("", board.out());
      });
    }
  }

  /** The app has only changed the text: the finger that is down by then belongs to what comes next. */
  @Test
  public void aFingerGoesOnWhereTheKeysStayTheSame() {
    var none = KeyboardLayoutMetrics.NumpadMode.NONE;
    Board[] made = {null};
    onMain(() -> {
      Board board = made[0] = new Board();
      assertFalse("No finger is down", board.view.goOn(none, false, false, "", false));
      board.send(MotionEvent.ACTION_DOWN, board.at(S[0], S[1]));
      assertFalse(board.view.goOn(KeyboardLayoutMetrics.NumpadMode.PLAIN, false, false, "", false));
      assertFalse(board.view.goOn(none, true, false, "", false));
      assertFalse(board.view.goOn(none, false, true, "", false));
      assertTrue(board.view.goOn(none, false, false, "", false));
      board.view.autoShift(true); // The new text begins with a capital.
      board.send(MotionEvent.ACTION_UP, board.at(S[0], S[1]));
      assertEquals("S", board.out());

      float[] from = board.at(S[0], S[1]);
      board.send(MotionEvent.ACTION_DOWN, from);
      for (int i = 1; i <= 6; i++) board.send(MotionEvent.ACTION_MOVE, new float[] {from[0] + 60 * i, from[1]});
      assertEquals("swipe", board.out());
      assertTrue(board.view.goOn(none, false, false, "", false));
      assertEquals("It follows another text now", "swipe", board.out());
      board.view.autoShift(true);
      board.send(MotionEvent.ACTION_UP, new float[] {from[0] + 360, from[1]});
      assertEquals("swiped with a capital", board.out());

      board.view.showSuggestions(new CompositionSession.Suggestions("teh", "the", List.of("ten")), "");
      float strip = 1650 - 20;
      board.send(MotionEvent.ACTION_DOWN, board.at(589, strip));
      board.view.showSuggestions(CompositionSession.Suggestions.NONE, "");
      assertTrue(board.view.goOn(none, false, false, "", false));
      board.send(MotionEvent.ACTION_UP, board.at(589, strip));
      assertEquals("Neither a word nor the clipboard", "", board.out());
      board.send(MotionEvent.ACTION_DOWN, board.at(MICROPHONE[0], MICROPHONE[1]));
      assertTrue(board.view.goOn(none, false, false, "", false));
      board.send(MotionEvent.ACTION_UP, board.at(MICROPHONE[0], MICROPHONE[1]));
      assertEquals("Nothing listens by surprise", "", board.out());

      board.send(MotionEvent.ACTION_DOWN, board.at(E[0], E[1]));
    });
    SystemClock.sleep(600);
    onMain(() -> {
      Board board = made[0];
      assertEquals("popup true", board.out());
      assertTrue(board.view.goOn(none, false, false, "", false));
      assertEquals("The accents still need their room", "popup true", board.out());
      board.send(MotionEvent.ACTION_MOVE, board.at(E[0] + 120, E[1]));
      board.send(MotionEvent.ACTION_UP, board.at(E[0] + 120, E[1]));
      assertTrue(board.out().matches("[èéêëēėę]popup false"));
    });
  }

  @Test
  public void aViewThatLeavesItsWindowLetsGoOfEverything() {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    var activity = (TypingActivity) instrumentation.startActivitySync(
        new android.content.Intent(instrumentation.getTargetContext(), TypingActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    try {
      Board[] made = {null};
      onMain(() -> {
        made[0] = new Board();
        activity.setContentView(made[0].view, new ViewGroup.LayoutParams(1080, made[0].view.getHeight()));
      });
      instrumentation.waitForIdleSync();
      Board board = made[0];
      onMain(() -> board.send(MotionEvent.ACTION_DOWN, board.at(E[0], E[1])));
      SystemClock.sleep(600);
      onMain(() -> {
        assertEquals("popup true", board.out());
        activity.setContentView(new View(activity));
        assertEquals("Whoever made room for the accents hears of it", "popup false", board.out());
        board.send(MotionEvent.ACTION_MOVE, board.at(S[0], S[1]));
        board.send(MotionEvent.ACTION_UP, board.at(S[0], S[1]));
        assertEquals("", board.out());
        activity.setContentView(board.view, new ViewGroup.LayoutParams(1080, board.view.getHeight()));
      });
      instrumentation.waitForIdleSync();
      onMain(() -> {
        board.send(MotionEvent.ACTION_DOWN, board.at(S[0], S[1]));
        board.send(MotionEvent.ACTION_UP, board.at(S[0], S[1]));
        assertEquals("It works again in the next one", "s", board.out());
      });
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  /**
   * Two thumbs in haste: Backspace is down before the finger on the emoji key has left it, and the emoji take the place
   * of the keys. Nobody tells these any more when that finger lifts, so it must not begin anything.
   */
  @Test
  public void aFingerThatComesDownWhileTheKeysGoDoesNothing() {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    var activity = (TypingActivity) instrumentation.startActivitySync(
        new android.content.Intent(instrumentation.getTargetContext(), TypingActivity.class)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
    int second = MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
    try {
      Board[] made = {null};
      onMain(() -> {
        Board board = made[0] = new Board();
        activity.setContentView(board.view, new ViewGroup.LayoutParams(1080, board.view.getHeight()));
        board.page = () -> activity.setContentView(new View(activity));
      });
      instrumentation.waitForIdleSync();
      Board board = made[0];
      for (float[] other : new float[][] {DELETE, E}) {
        onMain(() -> {
          float[] emoji = board.at(EMOJI[0], EMOJI[1]);
          board.send(MotionEvent.ACTION_DOWN, emoji);
          board.send(second, emoji, board.at(other[0], other[1]));
        });
        SystemClock.sleep(900); // Backspace goes on after 380 ms, and accents open after 360.
        onMain(() -> {
          assertEquals("emoji", board.out());
          activity.setContentView(board.view, new ViewGroup.LayoutParams(1080, board.view.getHeight()));
        });
        instrumentation.waitForIdleSync();
      }
      // Where the keys stay, the second thumb counts as ever.
      onMain(() -> {
        board.page = () -> {};
        float[] emoji = board.at(EMOJI[0], EMOJI[1]), delete = board.at(DELETE[0], DELETE[1]);
        board.send(MotionEvent.ACTION_DOWN, emoji);
        board.send(second, emoji, delete);
        assertEquals("emoji, backspace, delete", board.out());
        board.send(MotionEvent.ACTION_CANCEL, emoji);
      });
    } finally {
      instrumentation.runOnMainSync(activity::finish);
    }
  }

  /** A board with the accents of E open and the finger on one of them, once that has come to rest there. */
  private Board choosing(float... places) {
    Board[] made = {null};
    onMain(() -> {
      made[0] = new Board();
      made[0].send(MotionEvent.ACTION_DOWN, made[0].at(E[0], E[1]));
    });
    SystemClock.sleep(600);
    Board board = made[0];
    for (float place : places) {
      onMain(() -> {
        assertTrue(board.told.contains("popup true"));
        board.send(MotionEvent.ACTION_MOVE, board.at(E[0] + place, E[1]));
      });
      SystemClock.sleep(120);
    }
    SystemClock.sleep(1500);
    return board;
  }

  /** The system drops the picture of a hidden keyboard, and what stands behind the accents is one of its own. */
  @Test
  public void theKeysBehindTheAccentsAreDrawnAgainWhenTheirPictureIsGone() throws Exception {
    Board board = choosing(120);
    var still = KeyboardProofView.class.getDeclaredField("still");
    still.setAccessible(true);
    onMain(() -> {
      try (Gpu gpu = new Gpu(board.width, board.view.getHeight())) {
        Bitmap before = gpu.draw(board.view);
        assertTrue("The same twice", gpu.draw(board.view).sameAs(before));
        ((RenderNode) still.get(board.view)).discardDisplayList();
        assertTrue("Nothing but the accents is left", gpu.draw(board.view).sameAs(before));
      } catch (IllegalAccessException changed) {
        throw new AssertionError(changed);
      }
    });
  }

  /** However it got there, the highlight looks the same in the end, and nothing of its way is left. */
  @Test
  public void theHighlightOfAnAccentLeavesNoTrace() {
    Board walked = choosing(90, 300, -40, 420, 10, 210), direct = choosing(210);
    onMain(() -> {
      try (Gpu gpu = new Gpu(walked.width, walked.view.getHeight());
          Gpu other = new Gpu(direct.width, direct.view.getHeight())) {
        for (int i = 0; i < 4; i++) assertTrue("Frame " + i, gpu.draw(walked.view).sameAs(other.draw(direct.view)));
      }
    });
  }

  /** Android draws half an emoji as a box. */
  @Test
  public void aLongWordInTheStripIsCutBetweenCharacters() {
    onMain(() -> {
      Board board = new Board();
      for (String word : new String[] {"👨‍👩‍👧".repeat(30), "a👍🏽".repeat(30), "🇻🇳".repeat(40), "x".repeat(200)}) {
        List<String> drawn = new ArrayList<>();
        board.view.showSuggestions(new CompositionSession.Suggestions(word, null, List.of(word)), null);
        Canvas canvas = new Canvas(Bitmap.createBitmap(1080, board.view.getHeight(), Bitmap.Config.ARGB_8888)) {
          @Override
          public void drawText(String text, float x, float y, android.graphics.Paint paint) {
            if (text.endsWith("…")) drawn.add(text.substring(0, text.length() - 1));
            super.drawText(text, x, y, paint);
          }
        };
        board.view.draw(canvas);
        assertFalse(word, drawn.isEmpty());
        for (String text : drawn) {
          String whole = text.replace("“", "").replace("\"", "");
          assertTrue(text, word.startsWith(whole));
          // A cut in the middle of a character would leave one that the whole word does not have there.
          int end = whole.length();
          var characters = java.util.regex.Pattern.compile("\\X").matcher(word);
          boolean border = end == 0;
          while (!border && characters.find()) border = characters.end() == end;
          assertTrue("Cut inside a character: " + text, border);
        }
      }
    });
  }

  /** Holding a sign or digit pre-selects its first alternate without repeating the key itself. */
  @Test
  public void symbolsAndNumbersOpenPopupsWhenHeld() {
    Board[] made = {null};
    onMain(() -> {
      Board board = made[0] = new Board();
      board.view.turnTo("numbers");
      board.send(MotionEvent.ACTION_DOWN, board.at(68, 1956)); // -
    });
    Board board = made[0];
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(68, 1956)); // hold & release -> _
      assertEquals("_popup false", board.out());

      board.send(MotionEvent.ACTION_DOWN, board.at(68, 1956)); // - again, slide to –
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.send(MotionEvent.ACTION_MOVE, board.at(177, 1956)); // –
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(177, 1956));
      assertEquals("–popup false", board.out());

      board.send(MotionEvent.ACTION_DOWN, board.at(1111, 1794)); // 0
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(1111, 1794)); // hold & release -> °
      assertEquals("°popup false", board.out());

      board.send(MotionEvent.ACTION_DOWN, board.at(1111, 1956)); // ”
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(1111, 1956)); // hold & release -> "
      assertEquals("\"popup false", board.out());

      board.settings.prefs.edit().putString("language", "vi").commit();
      board.draw();
      board.send(MotionEvent.ACTION_DOWN, board.at(763, 1956)); // € in Vietnamese
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(763, 1956)); // hold & release -> ₫
      assertEquals("₫popup false", board.out());
      board.settings.prefs.edit().putString("language", "en").commit();
      board.draw();

      board.send(MotionEvent.ACTION_DOWN, board.at(914, 2118)); // ’
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(914, 2118)); // hold & release -> '
      assertEquals("'popup false", board.out());
      // Straight apostrophe returns to letters, like the curly one.
      board.send(MotionEvent.ACTION_DOWN, board.at(E[0], E[1]));
      board.send(MotionEvent.ACTION_UP, board.at(E[0], E[1]));
      assertEquals("e", board.out());

      board.view.turnTo("symbols");
      board.send(MotionEvent.ACTION_DOWN, board.at(1111, 1794)); // =
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(1111, 1794)); // hold & release -> ≠
      assertEquals("≠popup false", board.out());

      // Email address bar offers domain suffixes on '.', passwords do not.
      board.view.turnTo("letters");
      board.view.setFieldLayout(true, false);
      board.draw();
      board.send(MotionEvent.ACTION_DOWN, board.at(820, 2280)); // .
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(820, 2280)); // hold & release -> .com
      assertEquals(".compopup false", board.out());

      board.view.startEditor(false, false, true, "", false);
      board.view.setFieldLayout(true, false);
      board.draw();
      board.send(MotionEvent.ACTION_DOWN, board.at(820, 2280)); // . in password field
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      board.draw();
      board.send(MotionEvent.ACTION_UP, board.at(820, 2280)); // hold & release -> … instead of .com
      assertEquals("…popup false", board.out());

      // Optional number row above letters also offers ° on 0.
      board.view.setFieldLayout(false, false);
      board.view.startEditor(false, false, false, "", false);
      board.settings.prefs.edit().putBoolean("number_row", true).commit();
      int tall = KeyboardLayoutMetrics.boardPixels(board.width, 2400, board.settings, false);
      float tallUnit = tall / KeyboardProofView.boardUnits(board.settings, false);
      board.view.setImeBoardPixels(tall, false);
      layout(board.view, board.width, tall + Math.round(KeyboardProofView.STRIP * tallUnit));
      board.draw();
      float y0 = board.view.getHeight() - (KeyboardProofView.boardBottom(false) - 1648f) * tallUnit;
      board.send(MotionEvent.ACTION_DOWN, new float[] {1111f * board.width / 1179f, y0});
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("popup true", board.out());
      float tallUnit =
          KeyboardLayoutMetrics.boardPixels(board.width, 2400, board.settings, false)
              / KeyboardProofView.boardUnits(board.settings, false);
      float y0 = board.view.getHeight() - (KeyboardProofView.boardBottom(false) - 1648f) * tallUnit;
      board.draw();
      board.send(MotionEvent.ACTION_UP, new float[] {1111f * board.width / 1179f, y0}); // hold & release -> °
      assertEquals("°popup false", board.out());

      // Numpad stays plain and opens no popups.
      board.settings.prefs.edit().putBoolean("number_row", false).commit();
      board.view.setImeBoardPixels(board.board, false);
      layout(board.view, board.width, board.board + Math.round(KeyboardProofView.STRIP * board.unit));
      board.view.startEditor(false, true, false, "", false);
      board.draw();
      board.send(MotionEvent.ACTION_DOWN, board.at(589, 2340)); // 0 on numpad
    });
    SystemClock.sleep(600);
    onMain(() -> {
      assertEquals("", board.out());
      board.send(MotionEvent.ACTION_UP, board.at(589, 2340));
      assertEquals("0", board.out());
    });
  }
}
