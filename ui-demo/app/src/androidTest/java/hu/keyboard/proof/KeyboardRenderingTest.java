// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Process;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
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
    public void cursor(int direction) {}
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
          if (language.code().equals("es")) assertTrue(letters.contains((int) 'ñ'));
          for (int[] screen :
              new int[][] {{320, 800}, {1080, 2400}, {1200, 800}, {2800, 1260}, {1600, 2560}}) {
            int height = KeyboardLayoutMetrics.boardPixels(screen[0], screen[1], settings);
            view.setImeBoardPixels(height, screen[0] > screen[1]);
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

      // ClipboardPanel: Liquid Glass cards and pills replace the board tint (SRC) instead of
      // stacking SRC_OVER into opaque flat grey.
      ClipboardHistory history = new ClipboardHistory();
      history.add("hi", System.currentTimeMillis());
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
          ViewGroup scroll = (ViewGroup) panel.getChildAt(3);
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

          ViewGroup bottom = (ViewGroup) panel.getChildAt(4);
          View abc = bottom.getChildAt(0);
          int pillX = bottom.getLeft() + abc.getLeft() + Math.round(6 * density);
          int pillY = bottom.getTop() + abc.getTop() + abc.getHeight() / 2;
          int pillAlpha = Color.alpha(bitmap.getPixel(pillX, pillY));
          assertTrue(
              "dark=" + dark + " clipboard pill alpha=" + pillAlpha + " expected=" + expectedAlpha,
              Math.abs(pillAlpha - expectedAlpha) <= 2);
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
      int board = KeyboardLayoutMetrics.boardPixels(w, 2400, settings);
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

  @Test
  public void runnerMatchesRequestedProcessArchitecture() {
    String expected = InstrumentationRegistry.getArguments().getString("expectedProcess64");
    if (expected != null) assertEquals(Boolean.parseBoolean(expected), Process.is64Bit());
  }
}
