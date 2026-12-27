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
