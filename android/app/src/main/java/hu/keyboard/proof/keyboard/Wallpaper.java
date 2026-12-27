// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RuntimeShader;
import android.view.View;
import hu.keyboard.proof.ui.IosUi;

/**
 * Soft flowing colour in the manner of an iOS wallpaper, for the keyboard's translucent styles to
 * pick up. Its strongest colours lie low, where the keyboard covers them.
 */
@SuppressLint("ViewConstructor")
public final class Wallpaper extends View {
  private static final String SHADER =
      """
      uniform float2 size;
      uniform float3 sky[4];
      uniform float4 spots[3];
      uniform float3 tints[3];
      uniform float silk;

      float fold(float2 at, float base, float swing, float phase, float tilt, float depth) {
        float from = at.y - base - swing * sin(at.x * 4.084 + phase) - tilt * (at.x - 0.5);
        float edge = clamp(from * size.y * 0.5 + 0.5, 0.0, 1.0);
        return edge * pow(clamp(1.0 - from / depth, 0.0, 1.0), 1.6);
      }

      half4 main(float2 coord) {
        float2 at = coord / size;
        float3 color = mix(sky[0], sky[1], clamp(at.y / 0.35, 0.0, 1.0));
        color = mix(color, sky[2], clamp((at.y - 0.35) / 0.35, 0.0, 1.0));
        color = mix(color, sky[3], clamp((at.y - 0.7) / 0.3, 0.0, 1.0));
        for (int i = 0; i < 3; i++) {
          float away = length((at - spots[i].xy) / spots[i].zw);
          color = mix(color, tints[i], 0.92 * (1.0 - smoothstep(0.0, 1.0, away)));
        }
        color = mix(color, float3(1.0), silk * fold(at, 0.30, 0.05, 0.4, -0.16, 0.20));
        color = mix(color, float3(1.0), silk * 0.9 * fold(at, 0.60, 0.045, 2.2, 0.14, 0.17));
        color = mix(color, float3(1.0), silk * 0.8 * fold(at, 0.80, 0.04, 0.2, -0.12, 0.16));
        // A little noise keeps the long gradients from banding.
        float grain = fract(sin(dot(coord, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
        return half4(half3(color + grain / 160.0), 1.0);
      }
      """;

  /** Centre and reach of each spot of colour, as parts of the width and height. */
  private static final float[] SPOTS = {
    -0.05f, 0.5f, 1, 0.34f, 1.02f, 0.7f, 0.95f, 0.3f, 0.1f, 1, 1, 0.28f,
  };
  /** Blue, indigo and violet over shades of blue. */
  private static final int[] DAY = {0xe2f0ff, 0xd2e6ff, 0xc9dcff, 0xd8d8ff};
  private static final int[] DAY_TINTS = {0x6fb6ff, 0x7f9bff, 0xa88cff};
  private static final int[] NIGHT = {0x0a1a36, 0x0d2a5c, 0x123a7a, 0x0c1c48};
  private static final int[] NIGHT_TINTS = {0x1b6be6, 0x3f4fe0, 0x7a3fe0};

  /** The colour along the upper edge. */
  public final int top;

  private final RuntimeShader shader = new RuntimeShader(SHADER);
  private final Paint paint = new Paint();

  public Wallpaper(IosUi ui) {
    super(ui.activity);
    top = 0xff000000 | (ui.dark ? NIGHT : DAY)[0];
    shader.setFloatUniform("sky", parts(ui.dark ? NIGHT : DAY));
    shader.setFloatUniform("spots", SPOTS);
    shader.setFloatUniform("tints", parts(ui.dark ? NIGHT_TINTS : DAY_TINTS));
    shader.setFloatUniform("silk", ui.dark ? 0.12f : 0.5f);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    setLayerType(LAYER_TYPE_HARDWARE, null); // Painted once, then only moved about.
  }

  private static float[] parts(int[] colors) {
    float[] parts = new float[colors.length * 3];
    for (int i = 0; i < colors.length; i++) {
      parts[3 * i] = Color.red(colors[i]) / 255f;
      parts[3 * i + 1] = Color.green(colors[i]) / 255f;
      parts[3 * i + 2] = Color.blue(colors[i]) / 255f;
    }
    return parts;
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (!canvas.isHardwareAccelerated()) {
      canvas.drawColor(top);
      return;
    }
    shader.setFloatUniform("size", getWidth(), getHeight());
    paint.setShader(shader);
    canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
  }
}
