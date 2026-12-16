package com.unquietmile.app.lens

import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi

/**
 * "Victorian Engraving": redraws the live camera as an old ink engraving on paper. Edges become ink lines,
 * shadows become cross-hatching, highlights stay paper. Runs on the GPU (Android 13+).
 */
object EngravingShader {
    private const val SRC = """
        uniform shader image;
        uniform float strength;
        uniform float spacing;

        float lum(half4 c) { return dot(c.rgb, half3(0.299, 0.587, 0.114)); }
        float hash(float2 p) { return fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453); }
        float lines(float v, float width) {
            float f = fract(v / spacing);
            return 1.0 - smoothstep(width, width + 0.18, abs(f - 0.5) * 2.0);
        }

        half4 main(float2 p) {
            half4 c = image.eval(p);
            float o = 1.6;
            float tl = lum(image.eval(p + float2(-o, -o)));
            float t  = lum(image.eval(p + float2( 0, -o)));
            float tr = lum(image.eval(p + float2( o, -o)));
            float l  = lum(image.eval(p + float2(-o,  0)));
            float r  = lum(image.eval(p + float2( o,  0)));
            float bl = lum(image.eval(p + float2(-o,  o)));
            float b  = lum(image.eval(p + float2( 0,  o)));
            float br = lum(image.eval(p + float2( o,  o)));
            float gx = (tr + 2.0 * r + br) - (tl + 2.0 * l + bl);
            float gy = (bl + 2.0 * b + br) - (tl + 2.0 * t + tr);
            float edge = smoothstep(0.12, 0.45, length(float2(gx, gy)));

            // Slightly lifted, contrasty tone, so the hatching has room.
            float y = clamp((lum(c) - 0.06) * 1.25, 0.0, 1.0);
            float ink = 0.0;
            ink = max(ink, lines(p.x + p.y, 0.55) * (1.0 - smoothstep(0.62, 0.78, y)));
            ink = max(ink, lines(p.x - p.y, 0.5) * (1.0 - smoothstep(0.40, 0.55, y)));
            ink = max(ink, lines(p.y, 0.45) * (1.0 - smoothstep(0.20, 0.33, y)));
            ink = max(ink, (1.0 - smoothstep(0.05, 0.14, y)));
            ink = max(ink, edge);

            float grain = hash(floor(p / 2.0));
            half3 paper = half3(0.93, 0.88, 0.76) * (0.93 + 0.07 * grain);
            half3 inkCol = half3(0.20, 0.13, 0.08);
            half3 col = mix(paper, inkCol, clamp(ink * (0.85 + 0.15 * grain), 0.0, 1.0));
            return half4(mix(c.rgb, col, strength), 1.0);
        }
    """

    val supported get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** Applies the colour matrix and, when [strength] > 0 on Android 13+, the engraving to [view]. */
    /** Returns false if the engraving couldn't be applied (the caller then falls back to the colour look). */
    fun apply(view: View, colour: ColorMatrixColorFilter?, strength: Float, density: Float): Boolean {
        if (!supported || strength <= 0f) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) view.setRenderEffect(null)
            return false
        }
        return runCatching { applyEffect(view, colour, strength, density) }.isSuccess
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun applyEffect(view: View, colour: ColorMatrixColorFilter?, strength: Float, density: Float) {
        val shader = RuntimeShader(SRC)
        shader.setFloatUniform("strength", strength.coerceIn(0f, 1f))
        shader.setFloatUniform("spacing", 3.2f * density)
        val engraving = RenderEffect.createRuntimeShaderEffect(shader, "image")
        val effect = if (colour != null) RenderEffect.createChainEffect(engraving, RenderEffect.createColorFilterEffect(colour)) else engraving
        view.setLayerType(View.LAYER_TYPE_NONE, null)
        view.setRenderEffect(effect)
    }
}
