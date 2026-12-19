package com.worldgreen.app.ui.motion

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush

/**
 * Signature 5 — pinceau « goutte visqueuse » (metaballs AGSL). 7 gouttes au plus + une capsule (barre).
 * Les uniformes sont modifiés à chaque image puis la même ShaderBrush est redessinée (aucune allocation).
 */
@RequiresApi(33)
class GooShader {
    private val shader = RuntimeShader(AGSL_GOO)
    val brush = ShaderBrush(shader)
    private val names = arrayOf("uB0", "uB1", "uB2", "uB3", "uB4", "uB5", "uB6")

    fun frame(t: Float, amt: Float, k: Float, dp: Float, shadow: Float, blob: Color, bar: Color) {
        shader.setFloatUniform("uT", t)
        shader.setFloatUniform("uAmt", amt)
        shader.setFloatUniform("uK", k)
        shader.setFloatUniform("uDp", dp)
        shader.setFloatUniform("uShadow", shadow)
        shader.setFloatUniform("uColorBlob", blob.red, blob.green, blob.blue, 1f)
        shader.setFloatUniform("uColorBar", bar.red, bar.green, bar.blue, 1f)
    }

    /** Goutte i (0..6) ; rayon < 0.3 = absente. */
    fun blob(i: Int, x: Float, y: Float, r: Float) {
        shader.setFloatUniform(names[i], x, y, r)
    }

    /** Capsule de A à Z de demi-hauteur h (0 = pas de barre). */
    fun bar(ax: Float, ay: Float, zx: Float, zy: Float, h: Float) {
        shader.setFloatUniform("uA", ax, ay)
        shader.setFloatUniform("uZ", zx, zy)
        shader.setFloatUniform("uH", h)
    }
}
