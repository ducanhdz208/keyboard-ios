// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.swipe;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import java.util.Arrays;

/**
 * The trail behind a swiping finger, as on iOS: one even, see-through colour, round and widest under the
 * finger, thinning to a point over half a second. When the finger lifts, the rest runs dry toward it.
 *
 * <p>It is drawn as a mesh of triangles with a soft edge of one pixel, because the GPU smooths the edge
 * of a path in a few steps only. The parts of a mesh overlap in sharp turns, so it goes to a layer of
 * its own first, which is then as see-through as the trail.
 */
public final class SwipeTrail {
  /** How long a piece lasts, in milliseconds. */
  static final float LIFE = 500;
  /** The least way between two points of the line, in pixels. */
  private static final float NEAR = 5;
  /** The width under the finger, in the 1179 units of the keyboard's width. */
  static final float WIDTH = 65;
  /** On light Liquid Glass, whose keys are darker than white, it needs a little more ink. */
  private static final int LIGHT = 0x52999999, LIGHT_GLASS = 0x6078787e, DARK = 0x85ffffff;

  /** The finger's points in pixels, the oldest first. */
  private float[] x = new float[256], y = new float[256];
  private long[] time = new long[256];
  private int size;
  private boolean down, guessed;

  /** The line through the middle: places, directions and half widths. */
  private float[] lineX = new float[512], lineY = new float[512], half = new float[512];
  private int line;
  private float[] vertices = new float[8192];
  private int[] colors = new int[8192];
  private short[] corners = new short[24576];
  private int vertexCount, cornerCount;
  private final Paint mesh = new Paint(), layer = new Paint();
  private final RectF bounds = new RectF();

  public void start() {
    size = 0;
    down = true;
    guessed = false;
  }

  /** @param guess whether the finger is only expected here, until it is known where it went */
  public void add(float pointX, float pointY, long at, boolean guess) {
    if (guessed) size--;
    guessed = guess;
    if (size > 0 && at <= time[size - 1]) {
      guessed = false;
      return;
    }
    // A slow finger trembles by a pixel or two, which would make the edges rough: of points so close
    // together only the newest counts, as the place where the finger is.
    if (size > 0 && Math.hypot(pointX - x[size - 1], pointY - y[size - 1]) < NEAR) guessed = true;
    if (size == x.length) {
      // What has run dry is no longer needed.
      int old = 0;
      while (old < size - 3 && time[size - 1] - time[old + 2] > LIFE) old++;
      if (old == 0) {
        x = Arrays.copyOf(x, 2 * size);
        y = Arrays.copyOf(y, 2 * size);
        time = Arrays.copyOf(time, 2 * size);
      } else {
        size -= old;
        System.arraycopy(x, old, x, 0, size);
        System.arraycopy(y, old, y, 0, size);
        System.arraycopy(time, old, time, 0, size);
      }
    }
    x[size] = pointX;
    y[size] = pointY;
    time[size++] = at;
  }

  /** The finger lifted. */
  public void release() {
    down = false;
  }

  public void clear() {
    size = 0;
    down = guessed = false;
  }

  /** Whether there is anything to draw now, and so again in the next frame. */
  public boolean alive(long now) {
    return size > 0 && (down || now - time[size - 1] < LIFE);
  }

  /** @param unit pixels in one of the 1179 units */
  public void draw(Canvas c, long now, float unit, boolean dark, boolean glass) {
    if (size == 0) return;
    float radius = WIDTH * unit / 2;
    follow(now, radius);
    if (line == 0) return;
    vertexCount = cornerCount = 0;
    bounds.setEmpty();
    strip();
    // Round under the finger and at the start, and in turns too sharp for the strip.
    disc(line - 1);
    disc(0);
    for (int i = 1; i < line - 1; i++) if (sharp(i)) disc(i);
    int color = dark ? DARK : glass ? LIGHT_GLASS : LIGHT;
    layer.setAlpha(color >>> 24);
    mesh.setColor(Color.WHITE);
    int solid = color | 0xff000000, clear = color & 0xffffff;
    for (int i = 0; i < vertexCount; i++) colors[i] = colors[i] == 0 ? clear : colors[i] == 255 ? solid : colors[i] << 24 | clear;
    int saved = c.saveLayer(bounds, layer);
    c.drawVertices(
        Canvas.VertexMode.TRIANGLES, 2 * vertexCount, vertices, 0, null, 0, colors, 0, corners, 0, cornerCount, mesh);
    c.restoreToCount(saved);
  }

  /** Lays a smooth line through the points that still live, a few pixels from place to place. */
  private void follow(long now, float radius) {
    line = 0;
    int from = 0;
    while (from < size - 1 && now - time[from + 1] >= LIFE) from++;
    float head = down ? 0 : now - time[size - 1];
    if (head >= LIFE) return;
    if (from == size - 1) {
      place(x[from], y[from], radius * (1 - head / LIFE));
      return;
    }
    // Curves from the middle of one stretch to the middle of the next, each point pulling at one: what
    // is drawn no longer moves when the next point comes.
    float startX = x[from], startY = y[from], startAge = age(from, now);
    for (int i = from; i < size - 1; i++) {
      float middleX = (x[i] + x[i + 1]) / 2, middleY = (y[i] + y[i + 1]) / 2;
      float middleAge = (age(i, now) + age(i + 1, now)) / 2;
      curve(startX, startY, startAge, x[i], y[i], middleX, middleY, middleAge, radius);
      startX = middleX;
      startY = middleY;
      startAge = middleAge;
    }
    int last = size - 1;
    curve(startX, startY, startAge, x[last], y[last], x[last], y[last], head, radius);
    place(x[last], y[last], radius * (1 - head / LIFE));
  }

  /** While the finger is down, the trail under it is as new as this moment, even if it rests. */
  private float age(int i, long now) {
    return i == size - 1 && down ? 0 : Math.max(0, now - time[i]);
  }

  private void curve(
      float ax, float ay, float fromAge, float bx, float by, float cx, float cy, float toAge, float radius) {
    float length = (float) (Math.hypot(bx - ax, by - ay) + Math.hypot(cx - bx, cy - by));
    int steps = Math.max(1, Math.min(48, (int) Math.ceil(length / 5)));
    for (int i = 0; i < steps; i++) {
      float t = i / (float) steps, s = 1 - t;
      float width = radius * (1 - (fromAge + (toAge - fromAge) * t) / LIFE);
      if (width <= 0) continue;
      place(s * s * ax + 2 * s * t * bx + t * t * cx, s * s * ay + 2 * s * t * by + t * t * cy, width);
    }
  }

  private void place(float atX, float atY, float width) {
    if (line > 0 && Math.hypot(atX - lineX[line - 1], atY - lineY[line - 1]) < 0.5f) {
      half[line - 1] = Math.max(half[line - 1], width);
      return;
    }
    if (line == lineX.length) {
      lineX = Arrays.copyOf(lineX, 2 * line);
      lineY = Arrays.copyOf(lineY, 2 * line);
      half = Arrays.copyOf(half, 2 * line);
    }
    lineX[line] = atX;
    lineY[line] = atY;
    half[line++] = width;
  }

  private boolean sharp(int i) {
    float ax = lineX[i] - lineX[i - 1], ay = lineY[i] - lineY[i - 1];
    float bx = lineX[i + 1] - lineX[i], by = lineY[i + 1] - lineY[i];
    double turn = Math.abs(Math.atan2(ax * by - ay * bx, ax * bx + ay * by));
    // The outside of the turn moves by the half width times the angle.
    return turn * half[i] > 2.5;
  }

  /** Two edges on each side of the line: solid up to half a pixel inside, clear half a pixel outside. */
  private void strip() {
    if (line < 2) return;
    int start = vertexCount;
    for (int i = 0; i < line; i++) {
      int a = Math.max(0, i - 1), b = Math.min(line - 1, i + 1);
      float dx = lineX[b] - lineX[a], dy = lineY[b] - lineY[a];
      float length = (float) Math.hypot(dx, dy);
      if (length < 1e-3f) length = 1;
      float nx = -dy / length, ny = dx / length, w = half[i];
      float inside = Math.max(0, w - 0.5f), outside = w + 0.5f;
      int ink = Math.round(255 * Math.min(1, 2 * w));
      vertex(lineX[i] - nx * outside, lineY[i] - ny * outside, 0);
      vertex(lineX[i] - nx * inside, lineY[i] - ny * inside, ink);
      vertex(lineX[i] + nx * inside, lineY[i] + ny * inside, ink);
      vertex(lineX[i] + nx * outside, lineY[i] + ny * outside, 0);
      if (i == 0) continue;
      int p = start + 4 * (i - 1), q = p + 4;
      for (int k = 0; k < 3; k++) {
        corner(p + k, p + k + 1, q + k);
        corner(q + k, p + k + 1, q + k + 1);
      }
    }
  }

  private static final int SIDES = 28;
  private static final float[] COS = new float[SIDES], SIN = new float[SIDES];

  static {
    for (int i = 0; i < SIDES; i++) {
      COS[i] = (float) Math.cos(2 * Math.PI * i / SIDES);
      SIN[i] = (float) Math.sin(2 * Math.PI * i / SIDES);
    }
  }

  private void disc(int i) {
    float w = half[i], inside = Math.max(0, w - 0.5f), outside = w + 0.5f;
    int middle = vertexCount;
    vertex(lineX[i], lineY[i], 255);
    for (int k = 0; k < SIDES; k++) {
      vertex(lineX[i] + COS[k] * inside, lineY[i] + SIN[k] * inside, 255);
      vertex(lineX[i] + COS[k] * outside, lineY[i] + SIN[k] * outside, 0);
      int a = middle + 1 + 2 * k, b = middle + 1 + 2 * ((k + 1) % SIDES);
      corner(middle, a, b);
      corner(a, a + 1, b);
      corner(b, a + 1, b + 1);
    }
  }

  private void vertex(float atX, float atY, int ink) {
    if (2 * vertexCount + 2 > vertices.length) {
      vertices = Arrays.copyOf(vertices, 2 * vertices.length);
      colors = Arrays.copyOf(colors, 2 * colors.length);
    }
    vertices[2 * vertexCount] = atX;
    vertices[2 * vertexCount + 1] = atY;
    colors[vertexCount++] = ink;
    if (vertexCount == 1) bounds.set(atX - 1, atY - 1, atX + 1, atY + 1);
    else bounds.union(atX - 1, atY - 1, atX + 1, atY + 1);
  }

  private void corner(int a, int b, int c) {
    // Corners are 16-bit numbers; a trail that long would fill the screen anyway.
    if (Math.max(a, Math.max(b, c)) > 65535) return;
    if (cornerCount + 3 > corners.length) corners = Arrays.copyOf(corners, 2 * corners.length);
    corners[cornerCount++] = (short) a;
    corners[cornerCount++] = (short) b;
    corners[cornerCount++] = (short) c;
  }
}
