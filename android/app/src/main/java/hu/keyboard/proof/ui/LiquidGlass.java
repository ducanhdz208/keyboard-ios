// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;

/**
 * Liquid Glass for the app's own screens. It belongs to the layer of controls floating over the
 * content (back button, menus, the fade under the bar) and to a switch or slider thumb while it is
 * held, never to cards or rows.
 */
public final class LiquidGlass {
  private LiquidGlass() {}

  /** The content that glass on top of it refracts. */
  @SuppressLint("ViewConstructor")
  public static final class Backdrop extends FrameLayout {
    private final RenderNode node = new RenderNode("backdrop");
    private final List<View> glasses = new ArrayList<>();
    private int ground;

    public Backdrop(Context context, int ground) {
      super(context);
      this.ground = ground;
      setWillNotDraw(false);
    }

    /** Puts a picture behind the content; {@code top} is its colour along the upper edge. */
    void wallpaper(View picture, int top) {
      ground = top;
      addView(picture, 0, new LayoutParams(-1, -1));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
      canvas.drawColor(ground);
      if (!canvas.isHardwareAccelerated()) {
        super.dispatchDraw(canvas);
        return;
      }
      node.setPosition(0, 0, getWidth(), getHeight());
      RecordingCanvas recording = node.beginRecording();
      recording.drawColor(ground);
      super.dispatchDraw(recording);
      node.endRecording();
      canvas.drawRenderNode(node);
    }

    /** Glass keeps its own copy of what lies under it, so it redraws with the content. */
    @Override
    public void onDescendantInvalidated(View child, View target) {
      super.onDescendantInvalidated(child, target);
      for (View glass : glasses) glass.invalidate();
    }

    /** Records the content under {@code over}, {@code inset} pixels beyond its bounds. */
    private boolean record(RenderNode into, View over, int inset) {
      if (!node.hasDisplayList()) return false;
      Rect at = new Rect();
      ((ViewGroup) getParent()).offsetDescendantRectToMyCoords(over, at);
      int width = over.getWidth() + 2 * inset, height = over.getHeight() + 2 * inset;
      into.setPosition(0, 0, width, height);
      RecordingCanvas recording = into.beginRecording();
      recording.drawColor(ground);
      recording.translate(inset - at.left, inset - at.top);
      recording.drawRenderNode(node);
      into.endRecording();
      return true;
    }
  }

  /** A floating pane of glass that bends and frosts the backdrop behind it. */
  @SuppressLint("ViewConstructor")
  static class Pane extends FrameLayout {
    private final Backdrop backdrop;
    private final RenderNode node = new RenderNode("glass");
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final float density, radius, blur, rimHeight, bend;
    private final int tint, rimColor;

    /** Sizes are in dp; a negative radius makes a capsule. */
    Pane(IosUi ui, Backdrop backdrop, float radius, float blur, float rimHeight, float bend, int tint) {
      super(ui.activity);
      this.backdrop = backdrop;
      this.tint = tint;
      density = ui.density;
      this.radius = radius;
      this.blur = blur * density;
      this.rimHeight = rimHeight * density;
      this.bend = bend * density;
      rimColor = ui.dark ? 0x59ffffff : 0xb3ffffff;
      setWillNotDraw(false);
      setOutlineProvider(
          new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
              outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner());
            }
          });
      setClipToOutline(true);
      setElevation(ui.dp(10));
      setOutlineAmbientShadowColor(ui.dark ? 0x59000000 : 0x24000000);
      setOutlineSpotShadowColor(ui.dark ? 0x59000000 : 0x24000000);
    }

    private float corner() {
      float half = Math.min(getWidth(), getHeight()) / 2f;
      return radius < 0 ? half : Math.min(half, radius * density);
    }

    @Override
    protected void onAttachedToWindow() {
      super.onAttachedToWindow();
      backdrop.glasses.add(this);
    }

    @Override
    protected void onDetachedFromWindow() {
      backdrop.glasses.remove(this);
      super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      if (getWidth() <= 0 || getHeight() <= 0) return;
      float w = getWidth(), h = getHeight(), r = corner();
      int inset = Math.round(blur * 2);
      if (canvas.isHardwareAccelerated() && backdrop.record(node, this, inset)) {
        node.setRenderEffect(
            RenderEffect.createChainEffect(
                GlassShaders.lens(w, h, inset, r, rimHeight, bend, 0),
                GlassShaders.frost(blur, 1.5f)));
        canvas.save();
        canvas.translate(-inset, -inset);
        canvas.drawRenderNode(node);
        canvas.restore();
      } else canvas.drawColor(backdrop.ground);
      paint.setShader(null);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(tint);
      canvas.drawRect(0, 0, w, h, paint);
      shape.reset();
      shape.addRoundRect(0, 0, w, h, r, r, Path.Direction.CW);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(1.6f * density);
      paint.setColor(Color.WHITE);
      if (canvas.isHardwareAccelerated()) paint.setShader(GlassShaders.rim(w, h, r, rimColor));
      else paint.setColor(rimColor);
      canvas.drawPath(shape, paint);
    }
  }

  /** The scroll edge effect: content blurs and fades where it passes under the bar. */
  @SuppressLint("ViewConstructor")
  public static final class ScrollEdge extends View {
    private final Backdrop backdrop;
    private final RenderNode node = new RenderNode("edge");
    private final float blur;

    public ScrollEdge(IosUi ui, Backdrop backdrop) {
      super(ui.activity);
      this.backdrop = backdrop;
      blur = ui.density * 7;
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override
    protected void onAttachedToWindow() {
      super.onAttachedToWindow();
      backdrop.glasses.add(this);
    }

    @Override
    protected void onDetachedFromWindow() {
      backdrop.glasses.remove(this);
      super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      if (getWidth() <= 0 || getHeight() <= 0) return;
      if (!canvas.isHardwareAccelerated() || !backdrop.record(node, this, 0)) return;
      node.setRenderEffect(GlassShaders.edge(blur, getHeight(), backdrop.ground));
      canvas.drawRenderNode(node);
    }
  }

  /** One damped spring; the stiffness and damping ratio are those of a unit mass. */
  public static final class Spring {
    private final float stiffness, friction;
    public float value, velocity, target;

    public Spring(float value, float dampingRatio, float stiffness) {
      this.value = target = value;
      this.stiffness = stiffness;
      friction = 2 * dampingRatio * (float) Math.sqrt(stiffness);
    }

    public void snap(float to) {
      value = target = to;
      velocity = 0;
    }

    private boolean step(float seconds) {
      for (int i = 0; i < 4; i++) {
        float dt = seconds / 4;
        velocity += (stiffness * (target - value) - friction * velocity) * dt;
        value += velocity * dt;
      }
      if (Math.abs(target - value) > 0.0015f || Math.abs(velocity) > 0.02f) return true;
      snap(target);
      return false;
    }
  }

  /** Runs springs on the display's frames until they rest; with animations off they jump. */
  public static final class Motion implements Choreographer.FrameCallback {
    private final Spring[] springs;
    private final Runnable onFrame;
    private long last;
    private boolean running;

    public Motion(Runnable onFrame, Spring... springs) {
      this.onFrame = onFrame;
      this.springs = springs;
    }

    public void start() {
      if (running) return;
      running = true;
      last = 0;
      Choreographer.getInstance().postFrameCallback(this);
    }

    public void stop() {
      running = false;
      Choreographer.getInstance().removeFrameCallback(this);
      for (Spring spring : springs) spring.snap(spring.target);
    }

    @Override
    public void doFrame(long now) {
      if (!running) return;
      float seconds = last == 0 ? 1 / 120f : Math.min(1 / 30f, (now - last) / 1e9f);
      last = now;
      boolean moving = false;
      for (Spring spring : springs) {
        if (ValueAnimator.areAnimatorsEnabled()) moving |= spring.step(seconds);
        else spring.snap(spring.target);
      }
      running = moving;
      onFrame.run(); // May retarget a spring and start() again.
      if (moving) Choreographer.getInstance().postFrameCallback(this);
    }
  }

  /** Draws the track a thumb lies on, in the control's own coordinates. */
  interface Track {
    void draw(Canvas canvas);
  }

  /**
   * The thumb of a switch, slider or segmented control: a plain capsule at rest that swells into a
   * clear lens over its track while a finger holds it.
   */
  static final class Thumb {
    private final RenderNode node = new RenderNode("thumb");
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path(), shade = new Path();
    private final float density, swell, seen;
    private final int card, face, light, shadow;
    private final boolean labels;
    float width, height;
    final Spring press = new Spring(0, 1, 1000);
    final Spring swellX = new Spring(1, 0.6f, 250), swellY = new Spring(1, 0.7f, 250);

    /**
     * @param swell how much the thumb grows while held
     * @param seen the size at which the held glass shows the track; below 1 the card shows around it
     * @param shadow the colour of the resting thumb's shadow
     * @param labels the track carries labels that stay readable on the resting thumb
     */
    Thumb(
        IosUi ui,
        float width,
        float height,
        float swell,
        float seen,
        int face,
        int shadow,
        boolean labels) {
      density = ui.density;
      card = ui.card;
      light = ui.dark ? 0x73ffffff : 0xb3ffffff;
      this.seen = seen;
      this.shadow = shadow;
      this.width = width * density;
      this.height = height * density;
      this.swell = swell;
      this.face = face;
      this.labels = labels;
    }

    void hold(boolean held) {
      press.target = held ? 1 : 0;
      swellX.target = swellY.target = held ? swell : 1;
    }

    boolean held() {
      return press.target == 1;
    }

    float glass() {
      return Math.max(0, Math.min(1, press.value));
    }

    private void outline(float left, float top, float w, float h) {
      shape.reset();
      shape.addRoundRect(left, top, left + w, top + h, h / 2, h / 2, Path.Direction.CW);
    }

    /** The resting capsule alone, to lie under a track's labels. */
    void drawFace(Canvas canvas, float x, float y) {
      if (width <= 0 || height <= 0) return;
      float p = glass(), w = width * (1 + (swellX.value - 1) * 0.5f), h = Math.min(height * swellY.value, height);
      outline(x - w / 2, y - h / 2, w, h);
      paint.setShader(null);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(fade(face, 1 - p));
      if (p < 0.5f) paint.setShadowLayer(4 * density, 0, density, fade(0x24000000, 1 - 2 * p));
      canvas.drawPath(shape, paint);
      paint.clearShadowLayer();
    }

    /**
     * @param speed how fast the thumb moves; it stretches the glass along its path
     */
    void draw(Canvas canvas, float x, float y, float speed, Track track) {
      float p = glass();
      if (width <= 0 || height <= 0 || labels && (p <= 0 || !canvas.isHardwareAccelerated())) return;
      float w = width * swellX.value / (1 - clamp(Math.abs(speed) * 0.75f, 0.2f));
      float h = height * swellY.value * (1 - clamp(Math.abs(speed) * 0.25f, 0.2f));
      float left = x - w / 2, top = y - h / 2, r = h / 2;
      outline(left, top, w, h);
      paint.setShader(null);
      paint.setStyle(Paint.Style.FILL);
      if (!labels || p > 0.5f) {
        paint.setColor(p > 0 ? card : face);
        int cast = labels ? fade(shadow, 2 * p - 1) : IosUi.blend(shadow, 0x2e000000, p);
        paint.setShadowLayer(5 * density, 0, 1.2f * density, cast);
        canvas.drawPath(shape, paint);
        paint.clearShadowLayer();
      }
      if (p <= 0) return;
      canvas.save();
      canvas.clipPath(shape);
      if (canvas.isHardwareAccelerated()) {
        node.setPosition(0, 0, (int) Math.ceil(w), (int) Math.ceil(h));
        RecordingCanvas recording = node.beginRecording();
        recording.drawColor(card);
        recording.translate(w / 2, h / 2);
        if (labels) recording.scale(1 + 0.12f * p, 1 + 0.12f * p);
        else recording.scale(0.667f + (seen - 0.667f) * p, seen * p);
        recording.translate(-x, -y);
        track.draw(recording);
        node.endRecording();
        RenderEffect lens =
            GlassShaders.lens(w, h, 0, r, 8 * density * p + 1, 15 * density * p, 0.4f);
        node.setRenderEffect(
            labels || p > 0.98f
                ? lens
                : RenderEffect.createChainEffect(
                    lens, GlassShaders.frost(8 * density * (1 - p) + 0.1f, 1)));
        canvas.save();
        canvas.translate(left, top);
        canvas.drawRenderNode(node);
        canvas.restore();
      }
      if (!labels) {
        paint.setColor(fade(face, 1 - p));
        canvas.drawPath(shape, paint);
      }
      // The thickness of the glass: shade under its upper edge, then the light the rim catches.
      shade.reset();
      shade.setFillType(Path.FillType.EVEN_ODD);
      shade.addRect(left - w, top - h, left + 2 * w, top + 2 * h, Path.Direction.CW);
      float drop = 4 * density * p;
      shade.addRoundRect(left, top + drop, left + w, top + h + drop, r, r, Path.Direction.CW);
      paint.setColor(fade(0x26000000, p));
      paint.setMaskFilter(new BlurMaskFilter(5 * density, BlurMaskFilter.Blur.NORMAL));
      canvas.drawPath(shade, paint);
      paint.setMaskFilter(null);
      if (canvas.isHardwareAccelerated()) {
        canvas.translate(left, top);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density);
        paint.setColor(Color.WHITE);
        paint.setShader(GlassShaders.rim(w, h, r, fade(light, p)));
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        paint.setShader(null);
      }
      canvas.restore();
    }

    private static int fade(int color, float amount) {
      float part = Math.max(0, Math.min(1, amount));
      return (Math.round(Color.alpha(color) * part) << 24) | (color & 0xffffff);
    }

    private static float clamp(float value, float limit) {
      return Math.max(-limit, Math.min(limit, value));
    }
  }

  /** A glass button, round or a capsule: swells under the finger and leans after it. */
  @SuppressLint({"ViewConstructor", "ClickableViewAccessibility"})
  public static final class Button extends Pane {
    private final Spring swell = new Spring(1, 0.55f, 320), x = new Spring(0, 0.6f, 300), y = new Spring(0, 0.6f, 300);
    private final Motion motion = new Motion(this::pose, swell, x, y);
    private float downX, downY;

    public Button(IosUi ui, Backdrop backdrop, int tint) {
      super(ui, backdrop, -1, 4, 12, 22, tint);
      setFocusable(true);
      setClickable(true);
    }

    private void pose() {
      setScaleX(swell.value);
      setScaleY(swell.value);
      setTranslationX(x.value);
      setTranslationY(y.value);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
      switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN:
          downX = event.getRawX();
          downY = event.getRawY();
          swell.target = getHeight() <= 0 ? 1 : 1 + 4 * getResources().getDisplayMetrics().density / getHeight();
          break;
        case MotionEvent.ACTION_MOVE:
          x.target = lean(event.getRawX() - downX);
          y.target = lean(event.getRawY() - downY);
          break;
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL:
          swell.target = 1;
          x.target = y.target = 0;
          break;
        default:
      }
      motion.start();
      return super.onTouchEvent(event);
    }

    private float lean(float distance) {
      float reach = getHeight() * 0.5f;
      return reach <= 0 ? 0 : reach * (float) Math.tanh(0.12 * distance / reach);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
      return android.widget.Button.class.getName();
    }

    @Override
    protected void onDetachedFromWindow() {
      motion.stop();
      super.onDetachedFromWindow();
    }
  }
}
