// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import static org.junit.Assert.*;

import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;

public final class SwipePathTest {
  /** From T over a rest on H to E. */
  private static final float[][] WAY = {
    {0, 531.55f, 144f},
    {8, 532f, 146f},
    {16, 540f, 160f},
    {24, 556f, 190f},
    {33, 575f, 226f},
    {41, 592f, 262f},
    {50, 602f, 290f},
    {58, 605f, 303f},
    {66, 605.4f, 306f},
    {140, 605f, 306f},
    {148, 590f, 298f},
    {156, 540f, 270f},
    {165, 470f, 225f},
    {173, 390f, 180f},
    {181, 330f, 152f},
    {190, 299.7f, 144f}
  };

  private static SwipePath way() {
    SwipePath path = new SwipePath();
    for (float[] p : WAY) path.add(p[1], p[2], 1000 + (long) p[0], false);
    return path;
  }

  /** The points must be those of tools/swipe/prepare.py, which the model was trained on. */
  @Test
  public void pointsAreSpacedAsInTraining() {
    float[] points = way().points(TypingData.TARGETS, 1.13f);
    float[][] expected = {
      {0, 0.45000f, 0.16667f, 0.00000f},
      {7, 0.47014f, 0.25706f, 0.12341f},
      {20, 0.51260f, 0.48588f, 0.29275f},
      {31, 0.51347f, 0.50000f, 0.62729f},
      {40, 0.47071f, 0.44384f, 0.80796f},
      {52, 0.35412f, 0.27595f, 0.89452f},
      {63, 0.24996f, 0.16667f, 1.00000f}
    };
    assertEquals(3 * 64, points.length);
    for (float[] e : expected)
      for (int i = 0; i < 3; i++) assertEquals(e[0] + "/" + i, e[1 + i], points[3 * (int) e[0] + i], 2e-4);
  }

  @Test
  public void theModelsBoardGoesFromZeroToOne() {
    float[] board = TypingData.TARGETS.board();
    assertEquals(0.05, board[2 * ('q' - 'a')], 1e-3);
    assertEquals(0.95, board[2 * ('p' - 'a')], 1e-3);
    assertEquals(0.1, board[0], 1e-3);
    assertEquals(0.2, board[2 * ('z' - 'a')], 1e-3);
    assertEquals(1 / 6.0, board[2 * ('q' - 'a') + 1], 1e-3);
    assertEquals(5 / 6.0, board[2 * ('m' - 'a') + 1], 1e-3);
    assertTrue(TypingData.TARGETS.qwerty());
  }

  @Test
  public void aGuessedPointGivesWayToWhereTheFingerWent() {
    SwipePath path = new SwipePath();
    path.add(0, 0, 0, false);
    path.add(500, 0, 8, true);
    assertEquals(500, path.reach(1), 0);
    path.add(20, 0, 9, false);
    path.add(30, 0, 9, false); // The same moment again.
    assertEquals(20, path.reach(1), 0);
  }

  @Test
  public void aTapHasNoPoints() {
    SwipePath path = new SwipePath();
    path.add(5, 5, 0, false);
    assertNull(path.points(TypingData.TARGETS, 1));
    path.add(5, 5, 10, false);
    path.add(5, 5, 20, false);
    assertNull(path.points(TypingData.TARGETS, 1));
  }

  @Test
  public void aPlaceThatIsNoNumberMakesNoPath() {
    for (float odd : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY})
      for (boolean across : new boolean[] {true, false}) {
        SwipePath path = way();
        path.add(across ? odd : 300, across ? 144 : odd, 1200, false);
        path.add(310, 144, 1210, false);
        assertNull(path.points(TypingData.TARGETS, 1.13f));
      }
  }
}
