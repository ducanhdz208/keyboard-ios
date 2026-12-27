// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import android.text.Spanned;
import android.text.style.URLSpan;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class NoticeTextTest {
  @Test
  public void theBundledCreditsKeepAllComponentsAndLinkToTheRepository() throws Exception {
    var assets = InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets();
    String raw;
    try (var stream = assets.open("licenses/NOTICE.txt")) {
      raw = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
    }
    String project = "https://github.com/ducanhdz208/keyboard-ios";
    Spanned shown = (Spanned) NoticeText.format(raw, project);
    String text = shown.toString();
    assertTrue(text.contains("Jimmy Truong"));
    assertTrue(text.contains("Yxonyx"));
    assertFalse(text.contains("]("));
    assertFalse(text.contains("|"));
    for (String line : raw.split("\n")) {
      if (!line.startsWith("| ") || line.startsWith("| ---") || line.startsWith("| Component |")) continue;
      String component = line.split("\\|")[1].strip();
      assertTrue(component, text.contains(component));
    }
    var links = shown.getSpans(0, text.length(), URLSpan.class);
    assertTrue(Arrays.stream(links).anyMatch(link -> link.getURL().equals(project + "/blob/main/CHANGELOG.md")));
    assertTrue(Arrays.stream(links).anyMatch(link -> link.getURL().startsWith("https://github.com/openboard-team/")));
  }
}
