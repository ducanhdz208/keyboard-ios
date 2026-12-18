// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.debug;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;

/**
 * Debug builds only: a backdrop with a text field at the top, so the keyboard's blur and Liquid
 * Glass tints can be checked over real colour on an emulator. The "scene" extra picks bright
 * stripes (default), "purple" (a chat-app gradient) or "dark" (a dark app background). "resize"
 * mimics an app that stops its content at the keyboard and leaves a black window background
 * behind it, as Chrome's dark address-bar suggestions do.
 */
public final class GlassBackdropActivity extends Activity {
  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    FrameLayout root = new FrameLayout(this);
    String scene = getIntent().getStringExtra("scene");
    boolean resize = "resize".equals(scene);
    root.addView(new Backdrop(this, scene == null ? "stripes" : resize ? "dark" : scene));
    if (resize) {
      getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.BLACK));
      root.setOnApplyWindowInsetsListener(
          (v, insets) -> {
            android.graphics.Insets bars =
                insets.getInsets(
                    android.view.WindowInsets.Type.ime()
                        | android.view.WindowInsets.Type.systemBars());
            v.setPadding(0, bars.top, 0, bars.bottom);
            return android.view.WindowInsets.CONSUMED;
          });
    }
    EditText field = new EditText(this);
    field.setHint("Type here");
    field.setBackgroundColor(Color.WHITE);
    field.setTextColor(Color.BLACK); // the field stays white in dark mode too
    field.setHintTextColor(Color.GRAY);
    int pad = Math.round(14 * getResources().getDisplayMetrics().density);
    field.setPadding(pad, pad, pad, pad);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
    lp.setMargins(pad, pad * 5, pad, 0);
    root.addView(field, lp);
    setContentView(root);
    getWindow().setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
    field.requestFocus();
  }

  private static final class Backdrop extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String scene;

    Backdrop(Context context, String scene) {
      super(context);
      this.scene = scene;
    }

    private android.graphics.Shader gradient;

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
      boolean purple = scene.equals("purple");
      gradient =
          new android.graphics.LinearGradient(
              0, 0, 0, h,
              purple ? 0xff9a72a0 : 0xff22252f,
              purple ? 0xff5a3a62 : 0xff22252f,
              android.graphics.Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas c) {
      float w = getWidth(), h = getHeight(), stripe = w / 12f;
      if (scene.equals("purple") || scene.equals("dark")) {
        boolean purple = scene.equals("purple");
        paint.setShader(gradient);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        // A few chat bubbles / list rows so the blur has something to soften.
        for (int i = 0; i < 9; i++) {
          float top = h * (0.22f + i * 0.085f);
          boolean right = i % 2 == 1;
          paint.setColor(purple ? (right ? 0xffc04fd8 : 0xff3a2a40) : 0xff2e3240);
          float left = purple ? (right ? w * 0.38f : w * 0.05f) : w * 0.03f;
          float rightEdge = purple ? (right ? w * 0.95f : w * 0.7f) : w * 0.97f;
          c.drawRoundRect(left, top, rightEdge, top + h * 0.06f, 40, 40, paint);
        }
        return;
      }
      c.drawColor(0xff2b6fc2);
      paint.setColor(0xffe9f3ff);
      for (float x = stripe * 0.7f; x < w; x += stripe) c.drawRect(x, 0, x + stripe * 0.3f, h, paint);
      paint.setColor(0xffffd84a);
      c.drawCircle(w * 0.25f, h * 0.78f, w * 0.2f, paint);
      paint.setColor(0xffffcf3a);
      c.drawCircle(w * 0.72f, h * 0.9f, w * 0.24f, paint);
      paint.setColor(0xffff7a3d);
      c.drawCircle(w * 0.88f, h * 0.66f, w * 0.12f, paint);
      paint.setColor(0xff1d9e5a);
      c.drawCircle(w * 0.08f, h * 0.95f, w * 0.14f, paint);
      paint.setColor(Color.WHITE);
      paint.setTextSize(w * 0.11f);
      c.drawText("Liquid Glass", w * 0.06f, h * 0.36f, paint);
    }
  }
}
