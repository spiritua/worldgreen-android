package com.worldgreen.app.ui.motion

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/* Outils mathématiques partagés par les signatures de mouvement (portage du Motion Lab). */

fun clamp01(x: Float): Float = min(1f, max(0f, x))

fun clampF(x: Float, a: Float, b: Float): Float = min(b, max(a, x))

fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

fun sstep(a: Float, b: Float, x: Float): Float {
    val t = clamp01((x - a) / (b - a))
    return t * t * (3f - 2f * t)
}

/** Déformation temporelle : secousse, ralenti extrême puis accélération brutale. */
fun warp(u0: Float): Float {
    val u = clamp01(u0)
    val a = 1f - (1f - clamp01(u / .14f)).pow(3)
    val b = clamp01((u - .14f) / .36f)
    val c = clamp01((u - .5f) / .5f).pow(2.2f)
    return .12f * a + .08f * b + .8f * c
}

/**
 * Ressort à amortissement variable (classe `Spr` du Motion Lab) : intégration semi-implicite
 * en sous-pas de 4 ms. Aucune allocation : à faire tourner dans une boucle withFrameNanos.
 */
class Spr(x: Float = 0f, var k: Float = 170f, var z: Float = .5f) {
    var x: Float = x
    var v: Float = 0f
    var to: Float = x

    fun step(dt: Float, k: Float = this.k, z: Float = this.z): Float {
        val n = max(1, ceil(dt / .004f).toInt())
        val h = dt / n
        val c = 2f * sqrt(k) * z
        for (i in 0 until n) {
            v += (-k * (x - to) - c * v) * h
            x += v * h
        }
        return x
    }

    fun settled(e: Float = .002f): Boolean = abs(x - to) < e && abs(v) < e * 12f

    fun set(value: Float) {
        x = value; to = value; v = 0f
    }
}

/** Petit générateur pseudo-aléatoire déterministe (mulberry32), sans allocation. */
class Rng(seed: Int) {
    private var s: Int = seed

    fun next(): Float {
        s += 0x6D2B79F5
        var t = s
        t = (t xor (t ushr 15)) * (1 or t)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toFloat() / 4294967296f
    }
}

/** Bruit simplex 3D (même table que le Motion Lab), valeurs dans [-1, 1]. */
object Noise {
    private val perm = IntArray(512)
    private val g3 = intArrayOf(
        1, 1, 0, -1, 1, 0, 1, -1, 0, -1, -1, 0,
        1, 0, 1, -1, 0, 1, 1, 0, -1, -1, 0, -1,
        0, 1, 1, 0, -1, 1, 0, 1, -1, 0, -1, -1,
    )

    init {
        val p = IntArray(256) { it }
        val r = java.util.Random(1337L)
        for (i in 255 downTo 1) {
            val j = r.nextInt(i + 1)
            val t = p[i]; p[i] = p[j]; p[j] = t
        }
        for (i in 0 until 512) perm[i] = p[i and 255]
    }

    private fun corner(g: Int, a: Float, b: Float, d: Float): Float {
        var q = .6f - a * a - b * b - d * d
        if (q < 0f) return 0f
        q *= q
        val o = g * 3
        return q * q * (g3[o] * a + g3[o + 1] * b + g3[o + 2] * d)
    }

    fun n3(x: Float, y: Float, z: Float): Float {
        val f = 1f / 3f
        val g = 1f / 6f
        val s = (x + y + z) * f
        val i = floor(x + s).toInt()
        val j = floor(y + s).toInt()
        val k = floor(z + s).toInt()
        val t = (i + j + k) * g
        val x0 = x - (i - t)
        val y0 = y - (j - t)
        val z0 = z - (k - t)
        val i1: Int; val j1: Int; val k1: Int; val i2: Int; val j2: Int; val k2: Int
        if (x0 >= y0) {
            if (y0 >= z0) { i1 = 1; j1 = 0; k1 = 0; i2 = 1; j2 = 1; k2 = 0 }
            else if (x0 >= z0) { i1 = 1; j1 = 0; k1 = 0; i2 = 1; j2 = 0; k2 = 1 }
            else { i1 = 0; j1 = 0; k1 = 1; i2 = 1; j2 = 0; k2 = 1 }
        } else {
            if (y0 < z0) { i1 = 0; j1 = 0; k1 = 1; i2 = 0; j2 = 1; k2 = 1 }
            else if (x0 < z0) { i1 = 0; j1 = 1; k1 = 0; i2 = 0; j2 = 1; k2 = 1 }
            else { i1 = 0; j1 = 1; k1 = 0; i2 = 1; j2 = 1; k2 = 0 }
        }
        val ii = i and 255
        val jj = j and 255
        val kk = k and 255
        val c0 = corner(perm[ii + perm[jj + perm[kk]]] % 12, x0, y0, z0)
        val c1 = corner(perm[ii + i1 + perm[jj + j1 + perm[kk + k1]]] % 12, x0 - i1 + g, y0 - j1 + g, z0 - k1 + g)
        val c2 = corner(perm[ii + i2 + perm[jj + j2 + perm[kk + k2]]] % 12, x0 - i2 + 2 * g, y0 - j2 + 2 * g, z0 - k2 + 2 * g)
        val c3 = corner(perm[ii + 1 + perm[jj + 1 + perm[kk + 1]]] % 12, x0 - 1 + 3 * g, y0 - 1 + 3 * g, z0 - 1 + 3 * g)
        return 32f * (c0 + c1 + c2 + c3)
    }
}
