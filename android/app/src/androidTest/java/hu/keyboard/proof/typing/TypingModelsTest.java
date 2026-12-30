// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import hu.keyboard.proof.swipe.SwipeTyping;

/** The words of both languages take so much memory that a phone has no room for many copies. */
@RunWith(AndroidJUnit4.class)
public final class TypingModelsTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test
  public void keyboardsShareOneCopyAndAClosedOneLetsGoOfIt() {
    try (TypingModels old = new TypingModels(context);
        TypingModels current = new TypingModels(context)) {
      TypingModels.Swipes swipes = old.swipes("vi");
      assertNotNull(swipes);
      old.close();
      assertNull(old.swipes("vi"));
      assertNull(old.vietnamese());
      assertNull(old.englishFixer());
      assertSame(swipes.words(), current.swipes("vi").words());
      assertSame(swipes.encoder(), current.swipes("en").encoder());
    }
  }

  /** With three languages, one always has to make room. A swipe in it must not wait for its words then. */
  @Test
  public void anEvictedLanguageIsKnownToBeGone() {
    try (TypingModels models = new TypingModels(context)) {
      // Vietnamese keeps English in memory, so that there is room for one more.
      assertNotNull(models.swipes("vi"));
      assertFalse(models.absent("vi"));
      assertFalse(models.absent("en"));
      assertNotNull(models.swipes("es"));
      assertFalse(models.absent("es"));
      assertFalse(models.together("es", "fr"));
      assertTrue(models.together("es", "vi"));
      assertNotNull(models.swipes("fr"));
      assertFalse(models.absent("fr"));
      assertTrue(models.absent("es"));
      assertNotNull(models.swipes("es"));
      assertFalse(models.absent("es"));
      models.close();
      assertFalse("A closed one has nothing to load again", models.absent("fr"));
    }
  }

  /** The language in use stays in memory when others are enabled as well, and comes back once it is used again. */
  @Test
  public void theActiveLanguageStaysInMemory() throws Exception {
    try (TypingModels models = new TypingModels(context)) {
      assertNotNull(models.swipes("vi"));
      SwipeTyping swiping = new SwipeTyping(models, new WordMemory());
      for (String[] order : new String[][] {{"es", "fr"}, {"fr", "es"}, {"es", "fr"}}) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> swiping.prepare(List.of(order)));
        for (int i = 0; i < 200 && models.absent(order[0]); i++) Thread.sleep(50);
        Thread.sleep(500);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertFalse(order[0], models.absent(order[0]));
      }
      InstrumentationRegistry.getInstrumentation().runOnMainSync(swiping::close);
    }
  }

  /** Someone who goes back and forth between two keyboards. With a copy for each, the app crashed. */
  @Test
  public void manyKeyboardsInARowDoNotFillTheMemory() {
    for (int i = 0; i < 12; i++) {
      TypingModels models = new TypingModels(context);
      SwipeTyping swiping = new SwipeTyping(models, new WordMemory());
      swiping.prepare(List.of("vi", "en"));
      swiping.close();
      models.close();
    }
    try (TypingModels models = new TypingModels(context)) {
      assertNotNull(models.swipes("vi"));
    }
  }
}
