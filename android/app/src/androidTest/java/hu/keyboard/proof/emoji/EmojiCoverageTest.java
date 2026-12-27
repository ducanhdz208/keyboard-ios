// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import hu.keyboard.proof.KeyboardSettings;

/** The emoji of the catalog, all of which the panel has to offer, and the font that draws them. */
public final class EmojiCoverageTest {
  @Test public void onlyAFontIsImportedAsOne() throws Exception {
    var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    var file = java.io.File.createTempFile("font", ".ttf", context.getCacheDir());
    try {
      java.nio.file.Files.write(file.toPath(), "This is no font.".getBytes());
      assertFalse(EmojiCatalog.isFont(file));
      try (var inter = context.getAssets().open("fonts/Inter.ttf")) {
        java.nio.file.Files.write(file.toPath(), inter.readAllBytes());
      }
      assertTrue(EmojiCatalog.isFont(file));
    } finally {
      file.delete();
    }
  }

  /** An emoji stands in a category of the panel, or comes up when another one there is held. */
  @Test public void thePanelOffersTheWholeCatalog() throws Exception {
    var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    var catalog = EmojiCatalog.get(context);
    var settings = new KeyboardSettings(context);
    Set<String> offered = new TreeSet<>();
    List<EmojiCatalog.Entry> all = new ArrayList<>();
    for (int category = 1; category <= 8; category++)
      for (var shown : catalog.filter(settings, category, "", "en"))
        for (var held : catalog.variants(shown)) {
          assertTrue("Offered twice: " + held.name, offered.add(held.emoji));
          all.add(held);
        }

    Set<String> wanted = new TreeSet<>();
    try (var file = context.getAssets().open("emoji/catalog.json")) {
      String json = new String(file.readAllBytes(), StandardCharsets.UTF_8);
      JSONArray entries = new JSONObject(json).getJSONArray("entries");
      assertEquals(entries.length(), catalog.count());
      // The ninth group holds what emoji are made of: skin tones and hair without anybody.
      for (int i = 0; i < entries.length(); i++)
        if (entries.getJSONObject(i).getInt("group") != 9) wanted.add(entries.getJSONObject(i).getString("emoji"));
    }
    assertEquals(wanted, offered);
    int drawn = catalog.renderable(context, all).size();
    assertTrue("This phone draws only " + drawn + " of " + all.size(), drawn > all.size() / 2);
  }
}
