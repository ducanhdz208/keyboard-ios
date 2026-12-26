// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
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

@RunWith(AndroidJUnit4.class)
public final class KeyboardRenderingTest {
  private Context fixture() {
    Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    SharedPreferences prefs = target.getSharedPreferences("render-test-" + System.nanoTime(), 0);
    return new ContextWrapper(target) {
      @Override
      public SharedPreferences getSharedPreferences(String name, int mode) {
        return prefs;
      }
    };
  }

  private static final KeyboardProofView.Output OUTPUT = new KeyboardProofView.Output() {
    public void text(String value) {}
    public void delete() {}
    public void enter() {}
    public void emoji() {}
    public void settings() {}
    public void next() {}
    public void cursor(int columns, int rows) {}
    public void popup(boolean shown) {}
  };

  @Test
  public void rendersAllLanguagesAcrossPhoneLandscapeAndTabletSizes() {
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    instrumentation.runOnMainSync(() -> {
      Context context = fixture();
      KeyboardSettings settings = new KeyboardSettings(context);
      KeyboardProofView view = new KeyboardProofView(context);
      view.setOutput(OUTPUT);
      for (Languages.Language language : Languages.ALL) {
        for (String layout : language.layouts()) {
          settings.prefs.edit().putString("language", language.code())
              .putString("layout_" + language.code(), layout).commit();
          view.refreshSettings();
          Set<Integer> letters = new HashSet<>();
          for (int cp : view.correctionLayout()[0]) letters.add(cp);
          for (int cp = 'a'; cp <= 'z'; cp++)
            assertTrue(language.code() + "/" + layout + " missing " + (char) cp, letters.contains(cp));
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
            view.measure(View.MeasureSpec.makeMeasureSpec(screen[0], View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, screen[0], height);
            Bitmap bitmap = Bitmap.createBitmap(screen[0], height, Bitmap.Config.ARGB_8888);
            try {
              for (String theme : new String[] {"light", "dark"}) {
                settings.prefs.edit().putString("theme", theme).commit();
                for (String page : new String[] {"letters", "numbers", "symbols", "numpad"}) {
                  view.showPreview(page);
                  view.draw(new Canvas(bitmap));
                }
              }
            } finally {
              bitmap.recycle();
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
    KeyboardProofView view = new KeyboardProofView(context);
    view.setOutput(OUTPUT);
    view.setSuggestionStrip(true);
    view.setImeBoardPixels(height, compact);
    view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height + 200, View.MeasureSpec.EXACTLY));
    view.layout(0, 0, width, height + 200);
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
    looks.put("search", (v, p) -> v.startEditor(true, false, false, "Search", true));
    looks.put("next", (v, p) -> v.startEditor(true, false, false, "Next", false));
    looks.put("password", (v, p) -> v.startEditor(true, false, true, "", false));
    looks.put("numpad", (v, p) -> v.startEditor(true, true, false, "", false));
    looks.put("numbers", (v, p) -> v.showPreview("numbers"));
    looks.put("symbols", (v, p) -> v.showPreview("symbols"));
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
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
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
  public void privateEditorSuppressesSuggestionAndClipboardStrip() {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      KeyboardProofView view = new KeyboardProofView(fixture());
      view.setOutput(OUTPUT);
      view.setSuggestionStrip(true);
      view.startEditor(false, false, false, "", false);
      // The strip keeps its room for the whole field, typed word or not.
      assertTrue(view.stripVisible());
      view.showSuggestions(new CompositionSession.Suggestions("hi", null, List.of()), null);
      assertTrue(view.stripVisible());
      view.showSuggestions(CompositionSession.Suggestions.NONE, null);
      assertTrue(view.stripVisible());
      view.startEditor(false, false, true, "", false);
      view.showSuggestions(new CompositionSession.Suggestions("synthetic", "example", List.of()),
          "SYNTHETIC_CLIPBOARD");
      assertFalse(view.stripVisible());
    });
  }

  @Test
  public void liquidGlassCutsThroughBoardOnClipboardAndSuggestionStrip() {
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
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
      KeyboardSettings settings = new KeyboardSettings(context);
      settings.prefs.edit().putString("style", "glass").commit();
      KeyboardProofView view = new KeyboardProofView(context);
      view.setOutput(OUTPUT);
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
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      Context context = fixture();
      KeyboardSettings settings = new KeyboardSettings(context);
      StringBuilder typed = new StringBuilder();
      int[] asked = {0};
      KeyboardProofView view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void delete() {}
        public void enter() {}
        public void emoji() {}
        public void settings() {}
        public void next() {}
        public void cursor(int columns, int rows) {}
        public void popup(boolean shown) {}
        public void dictate() { asked[0]++; }
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(board, View.MeasureSpec.EXACTLY));
      view.layout(0, 0, w, board);
      Bitmap bitmap = Bitmap.createBitmap(w, board, Bitmap.Config.ARGB_8888);
      view.draw(new Canvas(bitmap));
      bitmap.recycle();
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
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      Context context = fixture();
      KeyboardSettings settings = new KeyboardSettings(context);
      StringBuilder typed = new StringBuilder();
      int[] switches = {0}, moved = {0, 0};
      KeyboardProofView view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void delete() {}
        public void enter() {}
        public void emoji() {}
        public void settings() {}
        public void next() { switches[0]++; }
        public void cursor(int columns, int rows) { moved[0] += columns; moved[1] += rows; }
        public void popup(boolean shown) {}
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(board, View.MeasureSpec.EXACTLY));
      view.layout(0, 0, w, board);
      Bitmap bitmap = Bitmap.createBitmap(w, board, Bitmap.Config.ARGB_8888);
      view.draw(new Canvas(bitmap));
      bitmap.recycle();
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
    var instrumentation = InstrumentationRegistry.getInstrumentation();
    StringBuilder typed = new StringBuilder();
    KeyboardProofView[] holder = new KeyboardProofView[1];
    float[][] space = new float[1][];
    long[] down = new long[1];
    instrumentation.runOnMainSync(() -> {
      Context context = fixture();
      KeyboardSettings settings = new KeyboardSettings(context);
      KeyboardProofView view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void delete() {}
        public void enter() {}
        public void emoji() {}
        public void settings() {}
        public void next() {}
        public void cursor(int columns, int rows) {}
        public void popup(boolean shown) {}
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(board, View.MeasureSpec.EXACTLY));
      view.layout(0, 0, w, board);
      Bitmap bitmap = Bitmap.createBitmap(w, board, Bitmap.Config.ARGB_8888);
      view.draw(new Canvas(bitmap));
      bitmap.recycle();
      float unit = board / KeyboardProofView.boardUnits(settings, false);
      float bottom = KeyboardProofView.boardBottom(false);
      holder[0] = view;
      space[0] = new float[] {589f * w / 1179f, board - (bottom - 2280f) * unit};
      down[0] = SystemClock.uptimeMillis();
      touch(view, down[0], down[0], MotionEvent.ACTION_DOWN, space[0]);
    });
    // Let the hold timer fire on the main looper before delivering the 30 ms tap release.
    SystemClock.sleep(550);
    instrumentation.runOnMainSync(() -> {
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
    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      Context context = fixture();
      KeyboardSettings settings = new KeyboardSettings(context);
      settings.prefs.edit().putString("language", "en").putBoolean("show_targets", true).commit();
      StringBuilder typed = new StringBuilder();
      NextKeys.Odds[] odds = {null};
      KeyboardProofView view = new KeyboardProofView(context);
      view.setOutput(new KeyboardProofView.Output() {
        public void text(String value) { typed.append(value); }
        public void delete() {}
        public void enter() {}
        public void emoji() {}
        public void settings() {}
        public void next() {}
        public void cursor(int columns, int rows) {}
        public void popup(boolean shown) {}
        public NextKeys.Odds nextLetters() { return odds[0]; }
      });
      view.startEditor(false, false, false, "", false);
      int w = 1080, board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings, false);
      view.setImeBoardPixels(board, false);
      view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(board, View.MeasureSpec.EXACTLY));
      view.layout(0, 0, w, board);
      Bitmap bitmap = Bitmap.createBitmap(w, board, Bitmap.Config.ARGB_8888);
      view.draw(new Canvas(bitmap));
      float unit = board / KeyboardProofView.boardUnits(settings, false);
      float y = board - (KeyboardProofView.boardBottom(false) - 1794f) * unit, edge = w / 1179f;
      float[] gap = {237f * edge, y}, middle = {190f * edge, y}, jitter = {234f * edge, y};
      long now = SystemClock.uptimeMillis();

      touch(view, now, now, MotionEvent.ACTION_DOWN, gap);
      touch(view, now, now + 50, MotionEvent.ACTION_UP, gap);
      odds[0] = english.after("ther", NextKeys.Expected.NOTHING, List.of());
      view.draw(new Canvas(bitmap));
      bitmap.recycle();
      touch(view, now, now + 100, MotionEvent.ACTION_DOWN, gap);
      touch(view, now, now + 120, MotionEvent.ACTION_MOVE, jitter);
      touch(view, now, now + 150, MotionEvent.ACTION_UP, jitter);
      touch(view, now, now + 200, MotionEvent.ACTION_DOWN, middle);
      touch(view, now, now + 250, MotionEvent.ACTION_UP, middle);
      assertEquals("Plain area, the word's letter, the middle of W", "wew", typed.toString());
    });
  }

  @Test
  public void runnerMatchesRequestedProcessArchitecture() {
    String expected = InstrumentationRegistry.getArguments().getString("expectedProcess64");
    if (expected != null) assertEquals(Boolean.parseBoolean(expected), Process.is64Bit());
  }
}
