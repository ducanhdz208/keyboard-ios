// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static hu.keyboard.proof.typing.TypingData.*;
import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class KeyAreasTest {
  private static NextKeys.Odds after(NextKeys next, String typed, String previous) {
    return next.after(typed, next.expect(previous, List.of()), List.of());
  }

  private static KeyAreas areas(NextKeys.Odds odds) {
    return new KeyAreas(TARGETS, odds);
  }

  /** How far a point is from the nearest piece of a line. */
  private static double off(float[] line, float x, float y) {
    double least = Double.MAX_VALUE;
    for (int i = 0; i + 3 < line.length; i += 2) {
      double dx = line[i + 2] - line[i], dy = line[i + 3] - line[i + 1], square = dx * dx + dy * dy;
      double t = square == 0 ? 0 : Math.max(0, Math.min(1, ((x - line[i]) * dx + (y - line[i + 1]) * dy) / square));
      least = Math.min(least, Math.hypot(x - line[i] - t * dx, y - line[i + 1] - t * dy));
    }
    return least;
  }

  /** Wherever two letters meet there is a line, and nowhere else. */
  @Test
  public void everyBorderHasItsLine() {
    for (NextKeys.Odds odds : new NextKeys.Odds[] {null, after(ENGLISH, "ther", ""), after(VIETNAMESE, "ddoon", "")}) {
      KeyAreas areas = areas(odds);
      for (float y = 66; y < 549; y += 13)
        for (float x = 3; x < 1176; x += 5) {
          if (TARGETS.at(x, y, odds) == TARGETS.at(x + 5, y, odds)) continue;
          double least = Double.MAX_VALUE;
          for (float[] line : areas.lines) least = Math.min(least, off(line, x + 2.5f, y));
          assertTrue("No line at " + x + ", " + y, least < 9);
        }
      for (float[] line : areas.lines)
        for (int i = 0; i + 3 < line.length; i += 2) {
          float x = (line[i] + line[i + 2]) / 2, y = (line[i + 1] + line[i + 3]) / 2;
          boolean border = false;
          int here = TARGETS.at(x, y, odds);
          for (int a = 0; a < 16; a++)
            border |= TARGETS.at(x + 8 * (float) Math.cos(a * Math.PI / 8), y + 8 * (float) Math.sin(a * Math.PI / 8), odds) != here;
          assertTrue("A line inside a letter at " + x + ", " + y, border);
        }
    }
  }

  @Test
  public void straightBordersNeedFewPoints() {
    int points = 0;
    for (float[] line : areas(null).lines) points += line.length / 2;
    assertTrue(points + " points", points < 200);
  }

  @Test
  public void theyStayWhileTheSameLettersFit() {
    KeyAreas areas = areas(after(ENGLISH, "ther", ""));
    assertTrue(areas.show(TARGETS, after(ENGLISH, "ther", "")));
    assertFalse(areas.show(TARGETS, after(ENGLISH, "there", "")));
    assertFalse(areas.show(TARGETS, null));
  }
}
