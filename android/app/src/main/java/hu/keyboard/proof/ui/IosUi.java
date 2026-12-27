// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import hu.keyboard.proof.R;
import hu.keyboard.proof.keyboard.KeyboardProofView;

/**
 * The look shared by the app's own screens, after iOS 26: system colours for light and dark, Inter
 * set like SF Pro, and the icons. The keyboard itself does not use it.
 */
public final class IosUi {
  public static final int BLUE = 0xff0088ff, PINK = 0xffff2d55, GREY = 0xff8e8e93, RED = 0xffff383c,
      PURPLE = 0xffcb30e0, GREEN = 0xff34c759;
  private static Typeface regularFace, mediumFace, semiboldFace, boldFace, displayFace;

  public final Activity activity;
  public final float density;
  public final boolean dark;
  public final int ink, secondary, ground, card, rule, accent, link, green, destructive, chevron, pressed,
      fill;
  public final Typeface regular, medium, semibold, bold, display;

  public IosUi(Activity activity) {
    this.activity = activity;
    density = activity.getResources().getDisplayMetrics().density;
    dark =
        (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
    ink = dark ? 0xffffffff : 0xff000000;
    // Apple's higher-contrast secondary grey: 4.5:1 or more on cards and on the ground.
    secondary = dark ? 0xff98989f : 0xff6c6c70;
    ground = dark ? 0xff000000 : 0xfff2f2f7;
    card = dark ? 0xff1c1c1e : 0xffffffff;
    rule = dark ? 0x2bffffff : 0x1f000000;
    accent = dark ? 0xff0091ff : BLUE;
    link = dark ? 0xff0091ff : 0xff006edb;
    green = dark ? 0xff30d158 : 0xff34c759;
    destructive = dark ? 0xffff4245 : RED;
    chevron = dark ? 0xff5a5a5f : 0xffc4c4c7;
    pressed = dark ? 0xff3a3a3c : 0xffe5e5ea;
    fill = dark ? 0x5c787880 : 0x33787878;
    if (regularFace == null) {
      regularFace = inter(400, 14);
      mediumFace = inter(500, 14);
      semiboldFace = inter(600, 14);
      boldFace = inter(700, 14);
      displayFace = inter(700, 32);
    }
    regular = regularFace;
    medium = mediumFace;
    semibold = semiboldFace;
    bold = boldFace;
    display = displayFace;
  }

  private Typeface inter(int weight, int opticalSize) {
    return new Typeface.Builder(activity.getAssets(), "fonts/Inter.ttf")
        .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + opticalSize)
        .build();
  }

  public int dp(float value) {
    return Math.round(value * density);
  }

  int hairline() {
    return Math.max(1, Math.round(density / 3));
  }

  public GradientDrawable shape(int color, float radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  /** The iOS cell highlight: a flat grey while pressed that fades out on release. */
  public Drawable highlight() {
    StateListDrawable states = new StateListDrawable();
    states.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(pressed));
    states.addState(new int[] {}, new ColorDrawable(Color.TRANSPARENT));
    states.setExitFadeDuration(260);
    return states;
  }

  public LinearLayout column() {
    LinearLayout v = new LinearLayout(activity);
    v.setOrientation(LinearLayout.VERTICAL);
    return v;
  }

  /** Text in Inter, tracked and led like the iOS text style of the same size. */
  public TextView text(String value, float size, int color, Typeface face) {
    TextView v = new TextView(activity);
    v.setText(value);
    style(v, size, color, face);
    return v;
  }

  public void style(TextView v, float size, int color, Typeface face) {
    v.setTextSize(size);
    v.setTextColor(color);
    v.setTypeface(face);
    v.setIncludeFontPadding(false);
    v.setLetterSpacing(size >= 20 ? -0.012f : size >= 15 ? -0.021f : -0.006f);
    v.setLineSpacing(dp(size >= 15 ? 2 : 2.5f), 1);
  }

  static TextView singleLine(TextView v) {
    v.setSingleLine();
    v.setEllipsize(TextUtils.TruncateAt.END);
    return v;
  }

  public static int blend(int from, int to, float t) {
    int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t);
    int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
    int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
    int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
    return Color.argb(a, r, g, b);
  }

  /** Every symbol is drawn on a square of so many units, which lies in the middle of its view. */
  private static final float GRID = 24;

  /** A single stroked symbol (chevron, arrow, checkmark, cross) in one colour. */
  public final class Glyph extends View {
    private final String type;
    private final int color;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

    public Glyph(String type, int color) {
      super(activity);
      this.type = type;
      this.color = color;
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onDraw(Canvas c) {
      float unit = Math.min(getWidth(), getHeight()) / GRID;
      c.save();
      c.translate((getWidth() - GRID * unit) / 2, (getHeight() - GRID * unit) / 2);
      c.scale(unit, unit);
      pen.setColor(color);
      KeyboardProofView.roundLines(pen);
      Path p = new Path();
      switch (type) {
        case "chevron":
          pen.setStrokeWidth(2.6f);
          p.moveTo(8.5f, 4.5f);
          p.lineTo(16, 12);
          p.lineTo(8.5f, 19.5f);
          break;
        case "updown":
          // chevron.up.chevron.down: the row opens a menu.
          pen.setStrokeWidth(2.5f);
          p.moveTo(6.5f, 9);
          p.lineTo(12, 3.8f);
          p.lineTo(17.5f, 9);
          p.moveTo(6.5f, 15);
          p.lineTo(12, 20.2f);
          p.lineTo(17.5f, 15);
          break;
        case "external":
          // arrow.up.forward: the row leaves the app.
          pen.setStrokeWidth(2.5f);
          p.moveTo(6, 18);
          p.lineTo(17.5f, 6.5f);
          p.moveTo(8.6f, 6.2f);
          p.lineTo(17.8f, 6.2f);
          p.lineTo(17.8f, 15.4f);
          break;
        case "close":
          pen.setStrokeWidth(2.4f);
          p.moveTo(5, 5);
          p.lineTo(19, 19);
          p.moveTo(19, 5);
          p.lineTo(5, 19);
          break;
        case "keyboard":
          pen.setStrokeWidth(1.7f);
          p.addRoundRect(1.6f, 5.4f, 22.4f, 18.6f, 2.8f, 2.8f, Path.Direction.CW);
          for (int i = 0; i < 4; i++) {
            p.moveTo(5.7f + i * 4.2f, 9.6f);
            p.lineTo(5.75f + i * 4.2f, 9.6f);
          }
          p.moveTo(7.2f, 14.4f);
          p.lineTo(16.8f, 14.4f);
          break;
        case "back":
          pen.setStrokeWidth(2.4f);
          p.moveTo(15.5f, 3.5f);
          p.lineTo(7, 12);
          p.lineTo(15.5f, 20.5f);
          break;
        default:
          pen.setStrokeWidth(2.6f);
          p.moveTo(4.5f, 12.5f);
          p.lineTo(9.8f, 18);
          p.lineTo(20, 6);
      }
      c.drawPath(p, pen);
      c.restore();
    }
  }

  /** A coloured rounded-square icon with a white symbol, as beside each row in iOS Settings. */
  public final class Tile extends View {
    private final String type;
    private final int tint;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    // The app's own icon layers, for the "mark" tile at the top of Settings.
    private final Drawable iconBack, iconFront;
    private final Path corners = new Path();
    private Shader shade;

    public Tile(String type, int tint) {
      super(activity);
      this.type = type;
      this.tint = tint;
      boolean mark = type.equals("mark");
      iconBack = mark ? activity.getDrawable(R.drawable.ic_launcher_background) : null;
      iconFront = mark ? activity.getDrawable(R.drawable.ic_launcher_foreground) : null;
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
      float size = Math.min(w, h), r = size * 0.235f;
      corners.reset();
      corners.addRoundRect(0, 0, size, size, r, r, Path.Direction.CW);
      // iOS 26 Settings icons: a soft light-to-deep fall over the tile's colour.
      shade =
          new LinearGradient(
              0, 0, 0, size, blend(tint, Color.WHITE, 0.2f), blend(tint, Color.BLACK, 0.06f),
              Shader.TileMode.CLAMP);
      if (iconBack != null) {
        int s = Math.round(size), big = Math.round(size * 108 / 72f), off = (s - big) / 2;
        iconBack.setBounds(0, 0, s, s);
        iconFront.setBounds(off, off, off + big, off + big);
      }
    }

    @Override
    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), size = Math.min(w, h);
      c.save();
      c.translate((w - size) / 2, (h - size) / 2);
      pen.setStyle(Paint.Style.FILL);
      if (iconBack != null) {
        c.save();
        c.clipPath(corners);
        iconBack.draw(c);
        iconFront.draw(c);
        c.restore();
      } else {
        pen.setShader(shade);
        c.drawPath(corners, pen);
        pen.setShader(null);
      }
      if (dark && type.equals("mark")) {
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(Math.max(1, size / 60));
        pen.setColor(0x40ffffff);
        c.drawRoundRect(0.5f, 0.5f, size - 0.5f, size - 0.5f, size * 0.235f, size * 0.235f, pen);
      }
      if (iconBack == null) {
        c.scale(size / GRID, size / GRID);
        pen.setColor(Color.WHITE);
        symbol(c);
      }
      c.restore();
    }

    private void stroke(float width) {
      KeyboardProofView.roundLines(pen);
      pen.setStrokeWidth(width);
    }

    private void solid() {
      pen.setStyle(Paint.Style.FILL);
    }

    private void symbol(Canvas c) {
      Path p = new Path();
      switch (type) {
        case "keyboard":
          {
            // keyboard.fill: a solid board with the keys cut out of it.
            solid();
            Path board = new Path();
            board.addRoundRect(new RectF(2.4f, 6.2f, 21.6f, 17.8f), 2.8f, 2.8f, Path.Direction.CW);
            Path keys = new Path();
            for (int i = 0; i < 6; i++) key(keys, 4.55f + i * 2.6f, 8.4f, 1.75f);
            for (int i = 0; i < 5; i++) key(keys, 5.85f + i * 2.6f, 11.1f, 1.75f);
            keys.addRoundRect(new RectF(7.6f, 13.85f, 16.4f, 15.6f), 0.7f, 0.7f, Path.Direction.CW);
            board.op(keys, Path.Op.DIFFERENCE);
            c.drawPath(board, pen);
            break;
          }
        case "globe":
          {
            stroke(1.55f);
            float r = 8.1f;
            c.drawCircle(12, 12, r, pen);
            c.drawOval(8.2f, 12 - r, 15.8f, 12 + r, pen);
            c.drawLine(12, 12 - r, 12, 12 + r, pen);
            c.drawLine(12 - r, 12, 12 + r, 12, pen);
            float half = (float) Math.sqrt(r * r - 4.4f * 4.4f);
            p.moveTo(12 - half, 7.6f);
            p.quadTo(12, 8.9f, 12 + half, 7.6f);
            p.moveTo(12 - half, 16.4f);
            p.quadTo(12, 15.1f, 12 + half, 16.4f);
            c.drawPath(p, pen);
            break;
          }
        case "mic":
          // mic.fill: a solid capsule on its stand.
          solid();
          c.drawRoundRect(8.7f, 2.8f, 15.3f, 14.2f, 3.3f, 3.3f, pen);
          stroke(1.65f);
          p.moveTo(6.1f, 11.2f);
          p.cubicTo(6.1f, 19, 17.9f, 19, 17.9f, 11.2f);
          c.drawPath(p, pen);
          c.drawLine(12, 17.2f, 12, 20.3f, pen);
          c.drawLine(9, 20.5f, 15, 20.5f, pen);
          break;
        case "lock":
          {
            // lock.fill: shackle over a solid body with a keyhole.
            stroke(2.1f);
            p.moveTo(8.5f, 11);
            p.lineTo(8.5f, 8.2f);
            p.arcTo(new RectF(8.5f, 4.6f, 15.5f, 11.6f), 180, 180);
            p.lineTo(15.5f, 11);
            c.drawPath(p, pen);
            solid();
            Path body = new Path();
            body.addRoundRect(new RectF(5.6f, 10.2f, 18.4f, 20.4f), 2.6f, 2.6f, Path.Direction.CW);
            Path hole = new Path();
            hole.addCircle(12, 14.4f, 1.45f, Path.Direction.CW);
            hole.addRoundRect(new RectF(11.35f, 14.4f, 12.65f, 17.6f), 0.6f, 0.6f, Path.Direction.CW);
            body.op(hole, Path.Op.DIFFERENCE);
            c.drawPath(body, pen);
            break;
          }
        case "sparkle":
          // sparkles: one large, one small and one tiny four-point star.
          solid();
          star(p, 10.2f, 13.4f, 7.4f);
          star(p, 17.8f, 5.6f, 3.3f);
          star(p, 18.4f, 17.6f, 2f);
          c.drawPath(p, pen);
          break;
        case "update":
          // square.and.arrow.down
          stroke(1.75f);
          p.moveTo(8.6f, 9.4f);
          p.lineTo(6.4f, 9.4f);
          p.lineTo(6.4f, 19.4f);
          p.lineTo(17.6f, 19.4f);
          p.lineTo(17.6f, 9.4f);
          p.lineTo(15.4f, 9.4f);
          p.moveTo(12, 3.8f);
          p.lineTo(12, 14.6f);
          p.moveTo(8.9f, 11.6f);
          p.lineTo(12, 14.7f);
          p.lineTo(15.1f, 11.6f);
          c.drawPath(p, pen);
          break;
        case "heart":
          // heart.fill: smooth symmetric iOS heart.
          solid();
          p.moveTo(12, 19.6f);
          p.cubicTo(10.2f, 18.1f, 4.4f, 13.7f, 4.4f, 9.2f);
          p.cubicTo(4.4f, 6.4f, 6.6f, 4.6f, 9.0f, 4.6f);
          p.cubicTo(10.5f, 4.6f, 11.5f, 5.4f, 12, 6.4f);
          p.cubicTo(12.5f, 5.4f, 13.5f, 4.6f, 15.0f, 4.6f);
          p.cubicTo(17.4f, 4.6f, 19.6f, 6.4f, 19.6f, 9.2f);
          p.cubicTo(19.6f, 13.7f, 13.8f, 18.1f, 12, 19.6f);
          p.close();
          c.drawPath(p, pen);
          break;
      }
    }

    private void key(Path keys, float x, float y, float size) {
      keys.addRoundRect(new RectF(x, y, x + size, y + size), 0.45f, 0.45f, Path.Direction.CW);
    }

    private void star(Path p, float x, float y, float r) {
      float k = r * 0.14f;
      p.moveTo(x, y - r);
      p.quadTo(x + k, y - k, x + r, y);
      p.quadTo(x + k, y + k, x, y + r);
      p.quadTo(x - k, y + k, x - r, y);
      p.quadTo(x - k, y - k, x, y - r);
      p.close();
    }
  }
}
