// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import java.util.ArrayList;
import java.util.List;

/**
 * The areas of the letter keys as lines, for "Show key areas": where a tap turns from one letter into the
 * next.
 *
 * <p>A grid over the keys tells which of its edges a border crosses, and each crossing is then looked up
 * exactly. Neighbours share these points, so there is one line between them.
 */
public final class KeyAreas {
  /** The size of a cell of the grid. */
  private static final float CELL = 9;
  /** How far a line may pass by the points that it leaves out. */
  private static final float STRAIGHT = 0.8f;

  /** The borders between all areas, each as x, y, x, y and so on. */
  public final List<float[]> lines = new ArrayList<>();

  private final KeyTargets targets;
  private final NextKeys.Odds odds;

  /** Where a border crosses the grid, or where several borders meet. */
  private static final class Point {
    final float x, y;
    final boolean meeting;
    final List<Point> next = new ArrayList<>(4);

    Point(float x, float y, boolean meeting) {
      this.x = x;
      this.y = y;
      this.meeting = meeting;
    }
  }

  /** @param odds which letters fit next, or null when only the position of a tap counts */
  public KeyAreas(KeyTargets targets, NextKeys.Odds odds) {
    this.targets = targets;
    this.odds = odds;
    // Half a cell off the edges of the keys, so that no node lies on one.
    float left = targets.left() - CELL / 2, top = targets.top() - CELL / 2;
    int columns = (int) Math.ceil((targets.right() - left) / CELL), rows = (int) Math.ceil((targets.bottom() - top) / CELL);
    int[][] letter = new int[rows + 1][columns + 1];
    for (int r = 0; r <= rows; r++)
      for (int c = 0; c <= columns; c++) letter[r][c] = targets.at(left + c * CELL, top + r * CELL, odds);

    Point[][] across = new Point[rows + 1][columns + 1], down = new Point[rows + 1][columns + 1];
    List<Point> points = new ArrayList<>();
    for (int r = 0; r <= rows; r++)
      for (int c = 0; c <= columns; c++) {
        float x = left + c * CELL, y = top + r * CELL;
        if (c < columns) across[r][c] = cross(points, x, y, letter[r][c], CELL, 0, letter[r][c + 1]);
        if (r < rows) down[r][c] = cross(points, x, y, letter[r][c], 0, CELL, letter[r + 1][c]);
      }
    for (int r = 0; r < rows; r++)
      for (int c = 0; c < columns; c++)
        join(points, left + c * CELL, top + r * CELL, across[r][c], down[r][c + 1], across[r + 1][c], down[r][c]);
    lines(points);
  }

  /** Whether these are the areas of the same keys, with the same letters to come. */
  public boolean show(KeyTargets targets, NextKeys.Odds odds) {
    return this.targets == targets && (this.odds == odds || (odds != null && odds.same(this.odds)));
  }

  /** The point between two nodes with different letters where the one turns into the other. */
  private Point cross(List<Point> points, float x, float y, int here, float dx, float dy, int there) {
    if (here == there) return null;
    float from = 0, to = 1;
    for (int i = 0; i < 5; i++) {
      float half = (from + to) / 2;
      if (targets.at(x + half * dx, y + half * dy, odds) == here) from = half;
      else to = half;
    }
    float at = (from + to) / 2;
    Point point = new Point(x + at * dx, y + at * dy, false);
    points.add(point);
    return point;
  }

  /** Joins the crossings on the sides of the cell at a node: two by a line, more of them where they meet. */
  private void join(List<Point> points, float x, float y, Point... sides) {
    List<Point> crossings = new ArrayList<>(4);
    for (Point side : sides) if (side != null) crossings.add(side);
    if (crossings.size() == 2) join(crossings.get(0), crossings.get(1));
    if (crossings.size() <= 2) return;
    Point meeting = meeting(x, y);
    points.add(meeting);
    for (Point crossing : crossings) join(crossing, meeting);
  }

  /** The place in a cell where more than two letters come together: in the quarter that still has them all. */
  private Point meeting(float x, float y) {
    // The letters at three by three places: the corners, the middles of the sides and the middle.
    int[] at = new int[9];
    float side = CELL;
    for (int i = 0; i < 9; i += 2) if (i != 4) at[i] = letter(x, y, side / 2, i);
    for (int step = 0; step < 4; step++) {
      side /= 2;
      for (int i : MIDDLES) at[i] = letter(x, y, side, i);
      int most = 0, corner = 0;
      for (int i : QUARTERS) {
        int kinds = kinds(at[i], at[i + 1], at[i + 3], at[i + 4]);
        if (kinds <= most) continue;
        most = kinds;
        corner = i;
      }
      x += corner % 3 * side;
      y += corner / 3 * side;
      int a = at[corner], b = at[corner + 1], c = at[corner + 3], d = at[corner + 4];
      at[0] = a;
      at[2] = b;
      at[6] = c;
      at[8] = d;
    }
    return new Point(x + side / 2, y + side / 2, true);
  }

  private static final int[] MIDDLES = {1, 3, 4, 5, 7}, QUARTERS = {0, 1, 3, 4};

  private int letter(float x, float y, float step, int place) {
    return targets.at(x + place % 3 * step, y + place / 3 * step, odds);
  }

  private static int kinds(int a, int b, int c, int d) {
    return 1 + (b != a ? 1 : 0) + (c != a && c != b ? 1 : 0) + (d != a && d != b && d != c ? 1 : 0);
  }

  private static void join(Point a, Point b) {
    a.next.add(b);
    b.next.add(a);
  }

  /** Takes the net of borders apart into ways from meeting to meeting, then into what goes round and round. */
  private void lines(List<Point> points) {
    for (boolean rings : new boolean[] {false, true})
      for (Point start : points)
        while (!start.next.isEmpty() && (rings || start.next.size() != 2 || start.meeting)) {
          List<Point> way = new ArrayList<>();
          way.add(start);
          Point at = start;
          do {
            Point next = at.next.get(0);
            at.next.remove(next);
            next.next.remove(at);
            way.add(next);
            at = next;
          } while (at != start && !at.meeting && at.next.size() == 1);
          lines.add(straighten(way));
        }
  }

  /** Leaves out the points that lie on the straight line between others, more or less. */
  private static float[] straighten(List<Point> way) {
    int n = way.size(), kept = 0;
    boolean[] keep = new boolean[n];
    if (n > 0) keep[0] = keep[n - 1] = true;
    List<int[]> open = new ArrayList<>();
    if (n > 2) open.add(new int[] {0, n - 1});
    while (!open.isEmpty()) {
      int[] part = open.remove(open.size() - 1);
      Point a = way.get(part[0]), b = way.get(part[1]);
      double length = Math.hypot(b.x - a.x, b.y - a.y), most = STRAIGHT;
      int far = -1;
      for (int i = part[0] + 1; i < part[1]; i++) {
        Point p = way.get(i);
        double off =
            length < 1e-3
                ? Math.hypot(p.x - a.x, p.y - a.y)
                : Math.abs((p.x - a.x) * (b.y - a.y) - (p.y - a.y) * (b.x - a.x)) / length;
        if (off > most) {
          most = off;
          far = i;
        }
      }
      if (far < 0) continue;
      keep[far] = true;
      open.add(new int[] {part[0], far});
      open.add(new int[] {far, part[1]});
    }
    for (boolean k : keep) if (k) kept++;
    float[] line = new float[2 * kept];
    for (int i = 0, at = 0; i < n; i++)
      if (keep[i]) {
        line[at++] = way.get(i).x;
        line[at++] = way.get(i).y;
      }
    return line;
  }
}
