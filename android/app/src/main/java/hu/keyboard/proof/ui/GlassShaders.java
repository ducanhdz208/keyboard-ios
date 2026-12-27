// SPDX-License-Identifier: Apache-2.0
/*
   Copyright 2025 Kyant

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.

   Changes: ported from Backdrop's Kotlin/Compose sources (Shaders.kt, Lens.kt, HighlightStyle.kt,
   ColorFilter.kt and the progressive blur demo, https://github.com/Kyant0/AndroidLiquidGlass) to
   Java and android.graphics.RenderEffect; one corner radius per shape; the dispersion shader takes
   three samples instead of seven; the edge fade also strengthens its tint towards the top.
 */
package hu.keyboard.proof.ui;

import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

/** The refraction, rim light and edge fade of Liquid Glass, as AGSL render effects. */
final class GlassShaders {
  private GlassShaders() {}

  private static final String ROUNDED_RECT =
      """
      float sdRoundedRect(float2 p, float2 halfSize, float radius) {
        float2 corner = abs(p) - (halfSize - float2(radius));
        return length(max(corner, 0.0)) - radius + min(max(corner.x, corner.y), 0.0);
      }
      float2 gradRoundedRect(float2 p, float2 halfSize, float radius) {
        float2 corner = abs(p) - (halfSize - float2(radius));
        if (corner.x >= 0.0 || corner.y >= 0.0) return sign(p) * normalize(max(corner, 0.0001));
        float gradX = step(corner.y, corner.x);
        return sign(p) * float2(gradX, 1.0 - gradX);
      }
      """;

  private static final String LENS =
      ROUNDED_RECT
          + """
          uniform shader content;
          uniform float2 size;
          uniform float2 offset;
          uniform float radius;
          uniform float height;
          uniform float amount;
          uniform float dispersion;

          half4 main(float2 coord) {
            float2 halfSize = size * 0.5;
            float2 p = coord - offset - halfSize;
            float sd = min(sdRoundedRect(p, halfSize, radius), 0.0);
            if (-sd >= height) return content.eval(coord);
            float x = 1.0 + sd / height;
            float bend = (1.0 - sqrt(max(1.0 - x * x, 0.0))) * -amount;
            float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
            float2 shift = bend * gradRoundedRect(p, halfSize, gradRadius);
            half4 color = content.eval(coord + shift);
            if (dispersion > 0.0) {
              float2 spread = shift * dispersion * (p.x * p.y) / (halfSize.x * halfSize.y);
              color.r = content.eval(coord + shift + spread).r;
              color.b = content.eval(coord + shift - spread).b;
            }
            return color;
          }
          """;

  private static final String RIM =
      ROUNDED_RECT
          + """
          uniform float2 size;
          uniform float radius;
          layout(color) uniform half4 color;

          half4 main(float2 coord) {
            float2 halfSize = size * 0.5;
            float2 p = coord - halfSize;
            float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
            float light = abs(dot(gradRoundedRect(p, halfSize, gradRadius), float2(0.7071, 0.7071)));
            return half4(color.rgb * color.a, color.a) * light;
          }
          """;

  private static final String EDGE =
      """
      uniform shader content;
      uniform float height;
      layout(color) uniform half4 tint;

      half4 main(float2 coord) {
        float y = clamp(coord.y / height, 0.0, 1.0);
        float cover = 1.0 - smoothstep(0.7, 1.0, y);
        return mix(content.eval(coord), tint, 0.94 - 0.16 * y) * cover;
      }
      """;

  /**
   * Bends the content near the rim of a rounded rectangle inwards, like the edge of a thick lens.
   *
   * @param inset how far the shape sits inside the layer the effect runs on
   * @param height width of the bending rim
   * @param amount how far the outermost pixel is displaced
   */
  static RenderEffect lens(
      float width, float tall, float inset, float radius, float height, float amount, float dispersion) {
    RuntimeShader shader = new RuntimeShader(LENS);
    shader.setFloatUniform("size", some(width), some(tall));
    shader.setFloatUniform("offset", inset, inset);
    shader.setFloatUniform("radius", radius);
    shader.setFloatUniform("height", height);
    shader.setFloatUniform("amount", amount);
    shader.setFloatUniform("dispersion", dispersion);
    return RenderEffect.createRuntimeShaderEffect(shader, "content");
  }

  /** Blur plus the saturation boost that keeps colours lively behind glass. */
  static RenderEffect frost(float blur, float saturation) {
    ColorMatrix matrix = new ColorMatrix();
    matrix.setSaturation(saturation);
    return RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(matrix), blur(blur));
  }

  private static RenderEffect blur(float radius) {
    float some = Math.max(0.1f, radius);
    return RenderEffect.createBlurEffect(some, some, Shader.TileMode.CLAMP);
  }

  /** A length that the shaders can divide by, also for a view that has no size yet. */
  private static float some(float length) {
    return Math.max(1, length);
  }

  /** Blurred content that dissolves into nothing at the bottom and into the ground at the top. */
  static RenderEffect edge(float blur, float height, int tint) {
    RuntimeShader shader = new RuntimeShader(EDGE);
    shader.setFloatUniform("height", some(height));
    shader.setColorUniform("tint", tint);
    return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), blur(blur));
  }

  /** Light caught by the rim: strongest at the top left and bottom right corners. */
  static Shader rim(float width, float tall, float radius, int color) {
    RuntimeShader shader = new RuntimeShader(RIM);
    shader.setFloatUniform("size", some(width), some(tall));
    shader.setFloatUniform("radius", radius);
    shader.setColorUniform("color", color);
    return shader;
  }
}
