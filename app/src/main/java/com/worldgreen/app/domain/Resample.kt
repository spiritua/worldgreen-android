package com.worldgreen.app.domain

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Redimensionnement identique à celui de Pillow (filtre adapté à l'échelle, puis arrondi à l'entier à chaque passe) :
 * c'est la préparation d'image avec laquelle le modèle a été appris. Pixels ARGB, alpha ignoré.
 */
object Resample {
    enum class Filter(val support: Double) { BOX(.5), BILINEAR(1.0), BICUBIC(2.0) }

    private fun weight(f: Filter, x: Double): Double = when (f) {
        Filter.BOX -> if (x > -.5 && x <= .5) 1.0 else 0.0
        Filter.BILINEAR -> max(0.0, 1.0 - abs(x))
        Filter.BICUBIC -> abs(x).let { t -> if (t < 1) (1.5 * t - 2.5) * t * t + 1 else if (t < 2) -.5 * (((t - 5) * t + 8) * t - 4) else 0.0 }
    }

    private class Coeffs(val start: IntArray, val w: Array<DoubleArray>)

    private fun coeffs(src: Int, dst: Int, f: Filter): Coeffs {
        val scale = src.toDouble() / dst
        val fs = max(1.0, scale)
        val sup = f.support * fs
        val start = IntArray(dst)
        val w = Array(dst) { i ->
            val c = (i + .5) * scale
            val lo = max(0, (c - sup + .5).toInt())
            val hi = min(src, (c + sup + .5).toInt())
            start[i] = lo
            val k = DoubleArray(max(0, hi - lo)) { j -> weight(f, (lo + j - c + .5) / fs) }
            val s = k.sum()
            if (s != 0.0) for (j in k.indices) k[j] /= s
            k
        }
        return Coeffs(start, w)
    }

    private fun round8(v: Double): Int = (v + .5).toInt().coerceIn(0, 255)

    /** Carré [src] de côté [n] -> carré de côté [m]. */
    fun square(src: IntArray, n: Int, m: Int, f: Filter): IntArray {
        require(src.size >= n * n)
        if (n == m) return src
        val c = coeffs(n, m, f)
        val tmp = IntArray(m * n)
        for (y in 0 until n) for (x in 0 until m) {
            var r = 0.0; var g = 0.0; var b = 0.0
            val k = c.w[x]; var o = y * n + c.start[x]
            for (q in k) { val p = src[o++]; r += q * (p shr 16 and 255); g += q * (p shr 8 and 255); b += q * (p and 255) }
            tmp[y * m + x] = round8(r) shl 16 or (round8(g) shl 8) or round8(b)
        }
        val out = IntArray(m * m)
        for (y in 0 until m) {
            val k = c.w[y]
            for (x in 0 until m) {
                var r = 0.0; var g = 0.0; var b = 0.0
                var o = c.start[y] * m + x
                for (q in k) { val p = tmp[o]; r += q * (p shr 16 and 255); g += q * (p shr 8 and 255); b += q * (p and 255); o += m }
                out[y * m + x] = round8(r) shl 16 or (round8(g) shl 8) or round8(b)
            }
        }
        return out
    }

    /** Préparation d'Iris 9 : ≤ 448 px (BOX), 366 px (BILINEAR), centre de 320 px ; valeurs 0..255 en RVB. */
    fun iris(src: IntArray, n: Int): FloatArray {
        val a = if (n > 448) square(src, n, 448, Filter.BOX) else src
        val b = square(a, min(n, 448), 366, Filter.BILINEAR)
        val out = FloatArray(320 * 320 * 3)
        var i = 0
        for (y in 23 until 343) for (x in 23 until 343) {
            val p = b[y * 366 + x]
            out[i++] = (p shr 16 and 255).toFloat(); out[i++] = (p shr 8 and 255).toFloat(); out[i++] = (p and 255).toFloat()
        }
        return out
    }
}
