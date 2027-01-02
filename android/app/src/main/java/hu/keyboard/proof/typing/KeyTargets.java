// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.Arrays;
import hu.keyboard.proof.keyboard.CompositionSession;

/**
 * Where the taps for each letter land: around the middle of its key, moved by what {@link TapHabit}
 * learned about the user's thumbs.
 *
 * <p>It also holds the dynamic key targets, as on iOS: the drawn keys never move, but a tap between
 * two letters goes to the one that better fits the word. The middle of a key always types that key,
 * so any name, slang or foreign word can still be typed by hitting its keys.
 */
public final class KeyTargets {
  /** Half the width and height of the middle that always wins, in key steps. */
  static final float CORE_X = 0.3f, CORE_Y = 0.3f;
  /** Weight of the word against the position of the tap. */
  private static final float WORD = 0.5f;
  /** The cost of a tap that slipped right next to the key, and of one that landed elsewhere. */
  private static final float SLIP = 8;
  /** The cost of a tap for a key that is not next to it. */
  static final float ASTRAY = 10;
  /** How far into the keys below the letters a tap may still mean a letter, in key steps. */
  private static final float BELOW = 0.3f;

  private final char[] letters;
  private final float[] x, y;
  private final float stepX, stepY;
  private final float spaceLeft, spaceRight, spaceY;
  private final int[] index = new int[KeyTree.LETTERS];
  private final TapHabit.Shift shift;

  /**
   * @param letters lowercase letter keys, with their centres in {@code x} and {@code y}
   * @param stepX distance between neighbouring keys of a row, {@code stepY} between rows
   * @param spaceLeft the ends of the space bar, one row below the letters
   */
  public KeyTargets(
      char[] letters,
      float[] x,
      float[] y,
      float stepX,
      float stepY,
      float spaceLeft,
      float spaceRight,
      TapHabit.Shift shift) {
    this.letters = letters;
    this.x = x;
    this.y = y;
    this.stepX = stepX;
    this.stepY = stepY;
    this.spaceLeft = spaceLeft;
    this.spaceRight = spaceRight;
    float lowest = 0;
    for (float row : y) lowest = Math.max(lowest, row);
    spaceY = lowest + stepY;
    this.shift = shift;
    Arrays.fill(index, -1);
    for (int i = 0; i < letters.length; i++) {
      int slot = KeyTree.slot(letters[i]);
      if (slot >= 0) index[slot] = i;
    }
  }

  /** The middle of the key of a letter in {@link KeyTree#slot}: how far to the right, and how far down. */
  public float[] middle(char letter) {
    int at = index[KeyTree.slot(letter)];
    return new float[] {x[at], y[at]};
  }

  /** The same keys for a user whose taps land elsewhere. */
  public KeyTargets with(TapHabit.Shift shift) {
    return new KeyTargets(letters, x, y, stepX, stepY, spaceLeft, spaceRight, shift);
  }

  /** The letter key at a point for the debug overlay, or -1 where there is none. */
  int at(float pointX, float pointY, NextKeys.Odds odds) {
    int plain = plain(pointX, pointY);
    return plain < 0 ? above(pointX, pointY, odds) : resolve(pointX, pointY, plain, odds);
  }

  /** The letter key whose own area holds the point, or -1 when that is not a letter. */
  int plain(float pointX, float pointY) {
    for (int i = 0; i < letters.length; i++)
      if (Math.abs(pointX - x[i]) <= stepX / 2 && Math.abs(pointY - y[i]) <= stepY / 2) return i;
    return -1;
  }

  /**
   * The letter key a tap means.
   *
   * @param plain index of the key whose own area holds the tap
   * @param odds which letters fit next, or null when only the position counts
   */
  public int resolve(float tapX, float tapY, int plain, NextKeys.Odds odds) {
    if (odds == null && shift == TapHabit.Shift.NONE) return plain;
    if (Math.abs(tapX - x[plain]) <= CORE_X * stepX && Math.abs(tapY - y[plain]) <= CORE_Y * stepY)
      return plain;
    int best = plain;
    float bestScore = score(tapX, tapY, plain, odds);
    for (int i = 0; i < letters.length; i++) {
      // Only the keys around the tap: further ones are never what the finger aimed at.
      if (Math.abs(tapX - x[i]) >= stepX || Math.abs(tapY - y[i]) >= stepY) continue;
      float score = score(tapX, tapY, i, odds);
      if (score > bestScore) {
        bestScore = score;
        best = i;
      }
    }
    return best;
  }

  /**
   * The letter key that a tap at the top edge of the keys below means, or -1 to leave it to them. A thumb
   * that aims at B or N often comes down on the space bar, which would cut the word in two. The letter only
   * gets such a tap where the word goes on with it rather than ends, and there the odds count in full.
   */
  public int above(float tapX, float tapY, NextKeys.Odds odds) {
    float edge = spaceY - stepY / 2;
    if (odds == null || tapY < edge || tapY > edge + BELOW * stepY) return -1;
    float dy = (tapY - spaceY) / stepY / shift.spreadY, bestScore = odds.over - dy * dy / 2;
    int best = -1;
    for (int i = 0; i < letters.length; i++) {
      if (Math.abs(tapX - x[i]) >= stepX || Math.abs(tapY - y[i]) >= stepY) continue;
      float score = odds.open + odds.log(letters[i]) - distance(tapX, tapY, i);
      if (score > bestScore) {
        bestScore = score;
        best = i;
      }
    }
    return best;
  }

  private float score(float tapX, float tapY, int i, NextKeys.Odds odds) {
    return (odds == null ? 0 : WORD * odds.log(letters[i])) - distance(tapX, tapY, i);
  }

  /** Negative log-likelihood of a tap aimed at a key, 0 where its taps land most. */
  private float distance(float tapX, float tapY, int i) {
    float dx = (tapX - x[i]) / stepX - shift.x(letters[i]);
    float dy = (tapY - y[i]) / stepY - shift.y(letters[i]);
    dx /= shift.spreadX;
    dy /= shift.spreadY;
    return (dx * dx + dy * dy) / 2;
  }

  /** The letter from a to z whose taps land closest to a point. */
  public char nearest(float tapX, float tapY) {
    int best = -1;
    for (int i : index) if (i >= 0 && (best < 0 || distance(tapX, tapY, i) < distance(tapX, tapY, best))) best = i;
    return best < 0 ? 'a' : letters[best];
  }

  /**
   * Weighs the taps of a word. A tap without a position is certain: it costs nothing as the typed
   * key and too much as anything else.
   *
   * @param keys the letter keys a to z as typed, one for each tap
   */
  public Taps read(String keys, int[] tapX, int[] tapY) {
    float[][] costs = new float[keys.length()][];
    float[] space = new float[keys.length()];
    for (int i = 0; i < costs.length; i++) {
      boolean placed = tapX[i] != CompositionSession.NO_TAP;
      costs[i] = costs(placed ? tapX[i] : Float.NaN, tapY[i], keys.charAt(i));
      space[i] = placed ? space(tapX[i], tapY[i]) : 2 * ASTRAY;
    }
    return new Taps(keys, costs, space);
  }

  /** Negative log-likelihood of a tap aimed at the space bar, anywhere along its length. */
  private float space(float tapX, float tapY) {
    float dx = Math.max(0, Math.max(spaceLeft - tapX, tapX - spaceRight)) / stepX / shift.spreadX;
    float dy = Math.min(0, tapY - spaceY) / stepY / shift.spreadY;
    return Math.min((dx * dx + dy * dy) / 2, SLIP);
  }

  private float[] costs(float tapX, float tapY, char typed) {
    float[] costs = new float[KeyTree.LETTERS];
    int typedSlot = KeyTree.slot(typed);
    for (int l = 0; l < costs.length; l++) {
      int i = index[l];
      if (Float.isNaN(tapX) || i < 0) {
        costs[l] = l == typedSlot ? 0 : 2 * ASTRAY;
        continue;
      }
      boolean near = Math.abs(tapX - x[i]) < 1.6f * stepX && Math.abs(tapY - y[i]) < 1.5f * stepY;
      costs[l] = Math.min(distance(tapX, tapY, i), near ? SLIP : ASTRAY);
    }
    return costs;
  }

  // The swipe model's board is ten keys wide and three rows high, and goes from 0 to 1 both ways.

  /** Where a point lies from the left to the right edge of the letters. */
  public float across(float pointX) {
    float left = Float.MAX_VALUE;
    for (float key : x) left = Math.min(left, key);
    return (pointX - left) / (10 * stepX) + 0.05f;
  }

  /** Where a point lies from the top to the bottom edge of the letters. */
  public float down(float pointY) {
    return (pointY - spaceY) / (3 * stepY) + 3.5f / 3;
  }

  /** The middle of each letter key a to z on that board, as x and y. */
  public float[] board() {
    float[] board = new float[2 * KeyTree.LETTERS];
    for (int l = 0; l < KeyTree.LETTERS; l++) {
      // A key that the layout lacks lies in the lower right corner, where no letter is.
      board[2 * l] = index[l] < 0 ? 1 : across(x[index[l]]);
      board[2 * l + 1] = index[l] < 0 ? 1 : down(y[index[l]]);
    }
    return board;
  }

  /** Whether the letters lie where the swipe model saw them. */
  public boolean qwerty() {
    float[] board = board();
    // On AZERTY the Q is as far to the left, but a row lower, below the A.
    return Math.abs(board[2 * KeyTree.slot('q')] - 0.05f) < 0.01f
        && board[2 * KeyTree.slot('q') + 1] < board[2 * KeyTree.slot('a') + 1]
        && Math.abs(board[2 * KeyTree.slot('y')] - 0.55f) < 0.01f;
  }

  /** The edges of the letter keys' own areas together. */
  float left() {
    return edge(x, -1) - stepX / 2;
  }

  float right() {
    return edge(x, 1) + stepX / 2;
  }

  float top() {
    return edge(y, -1) - stepY / 2;
  }

  /** With the edge of the keys below that a letter may take over. */
  float bottom() {
    return edge(y, 1) + stepY / 2 + BELOW * stepY;
  }

  private static float edge(float[] middles, int side) {
    float edge = middles[0];
    for (float middle : middles) if ((middle - edge) * side > 0) edge = middle;
    return edge;
  }

  /** The distance between two keys of a row. */
  public float step() {
    return stepX;
  }

  /** The middle of each of these letter keys, as the x and then the y of all. */
  int[][] middles(String keys) {
    int[][] result = new int[2][keys.length()];
    for (int i = 0; i < keys.length(); i++) {
      int l = KeyTree.slot(keys.charAt(i)), at = l < 0 ? -1 : index[l];
      if (at < 0) continue;
      result[0][i] = Math.round(x[at]);
      result[1][i] = Math.round(y[at]);
    }
    return result;
  }

  /** Moves taps by the learned habit, to where an average user would have tapped. */
  void straighten(String keys, int[] x, int[] y) {
    for (int i = 0; i < Math.min(keys.length(), x.length); i++) {
      x[i] -= Math.round(shift.x(keys.charAt(i)) * stepX);
      y[i] -= Math.round(shift.y(keys.charAt(i)) * stepY);
    }
  }

  /** Where a tap landed around the middle of a letter key, in key steps; null without that key. */
  float[] offset(float tapX, float tapY, char letter) {
    int slot = KeyTree.slot(letter);
    int i = slot < 0 ? -1 : index[slot];
    return i < 0 || Float.isNaN(tapX)
        ? null
        : new float[] {(tapX - x[i]) / stepX, (tapY - y[i]) / stepY};
  }
}
