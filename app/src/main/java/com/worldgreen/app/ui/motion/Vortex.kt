package com.worldgreen.app.ui.motion

import android.graphics.Paint
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

private const val GROUPS = 6

/** Position du doigt sur la zone (pour centrer le tourbillon), sans recomposition. */
@Stable
class VortexFinger {
    var x = -1f
    var y = -1f
    var down = false
}

/** Observe le doigt sans rien consommer (le HorizontalPager garde son glissement). */
fun Modifier.trackFinger(f: VortexFinger): Modifier = pointerInput(f) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val c = ev.changes.firstOrNull() ?: continue
            f.x = c.position.x; f.y = c.position.y; f.down = c.pressed
        }
    }
}

/** Intensité du tourbillon pour une position de pager (page + fraction) : 0 posé, 1 à mi-chemin. */
fun vortexIntensity(position: Float): Float {
    val q = position - floor(position)
    if (q < .002f || q > .998f) return 0f
    return sin(PI.toFloat() * q).pow(1.2f)
}

private class VortexParticles(n: Int, seed: Int) {
    val count = n
    val r0 = FloatArray(n)
    val a0 = FloatArray(n)
    val sp = FloatArray(n)
    val group = IntArray(n)
    val alpha = FloatArray(n)
    val counts = IntArray(GROUPS)
    val lines = Array(GROUPS) { FloatArray(0) }
    val heads = Array(GROUPS) { FloatArray(0) }

    init {
        val r = Rng(seed)
        for (i in 0 until n) {
            // Distribution en spirale à 3 bras : la rotation reste lisible au pic.
            val arm = i % 3
            val rr = .12f + .88f * r.next().pow(.7f)
            r0[i] = rr
            a0[i] = arm * (2f * PI.toFloat() / 3f) + rr * 3.4f + (r.next() - .5f) * .55f
            sp[i] = .75f + .5f * r.next()
            group[i] = (r.next() * GROUPS).toInt().coerceIn(0, GROUPS - 1)
            alpha[i] = .55f + .45f * r.next()
            counts[group[i]]++
        }
        for (g in 0 until GROUPS) {
            lines[g] = FloatArray(counts[g] * 8)
            heads[g] = FloatArray(counts[g] * 2)
        }
    }
}

/**
 * Signature 3 — bascule Plantes | Aliments : tourbillon de particules piloté par le glissement du pager.
 * Rotation organisée en spirale à 3 bras autour d'un centre qui suit le doigt, traînées courbes,
 * grosses particules peu nombreuses. Purement dessiné (Canvas natif, tampons pré-alloués) :
 * rien n'est calculé quand le pager est posé.
 */
@Composable
fun VortexOverlay(position: () -> Float, finger: VortexFinger, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    if (!motion.rich) return
    val cs = MaterialTheme.colorScheme
    val n = motion.count(220, 340, 520)
    val parts = remember(n) { VortexParticles(n, 7) }
    val palette = remember(cs.primary, cs.tertiary) {
        intArrayOf(
            cs.primary.toArgb(), 0xFFE3A008.toInt(), 0xFF9FF0A8.toInt(),
            cs.tertiary.toArgb(), 0xFFF1FAF2.toInt(), 0xFF5BB974.toInt(),
        )
    }
    val widths = remember { floatArrayOf(2.2f, 3f, 4f, 2.6f, 1.8f, 5.2f) }
    val paints = remember {
        Array(GROUPS) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        }
    }
    val ix = motion.ix
    val center = remember { FloatArray(2) }
    Canvas(modifier) {
        val pos = position()
        val e = vortexIntensity(pos)
        if (e <= 0f) {
            center[0] = -1f
            return@Canvas
        }
        val q = pos - floor(pos)
        // Centre : suit le doigt (lissé), sinon le milieu de la zone.
        val tx = if (finger.down && finger.x >= 0f) finger.x else size.width / 2f
        val ty = if (finger.down && finger.y >= 0f) finger.y else size.height * .45f
        if (center[0] < 0f) { center[0] = tx; center[1] = ty } else {
            center[0] += (tx - center[0]) * .35f; center[1] += (ty - center[1]) * .35f
        }
        val cx = center[0]
        val cy = center[1]
        val radius = max(size.width, size.height) * .62f
        val contract = 1f - .58f * e
        val spin = q * 2f * PI.toFloat() * (1.1f + .5f * ix)
        val trail = (.18f + .42f * e) * (.6f + .4f * ix)
        for (g in 0 until GROUPS) parts.counts[g] = 0
        for (i in 0 until parts.count) {
            val r = parts.r0[i]
            val rad = r * radius * contract * (1f + .06f * sin(spin * 2f + i))
            val w = parts.sp[i] * (1.6f / (.35f + r))
            val a = parts.a0[i] + spin * w
            val a1 = a - trail * w * .5f
            val a2 = a - trail * w
            val g = parts.group[i]
            val k = parts.counts[g]
            val ln = parts.lines[g]
            val o = k * 8
            val x0 = cx + cos(a) * rad
            val y0 = cy + sin(a) * rad * .9f
            val r1 = rad * (1f + .05f * e)
            val x1 = cx + cos(a1) * r1
            val y1 = cy + sin(a1) * r1 * .9f
            val r2 = rad * (1f + .1f * e)
            val x2 = cx + cos(a2) * r2
            val y2 = cy + sin(a2) * r2 * .9f
            ln[o] = x0; ln[o + 1] = y0; ln[o + 2] = x1; ln[o + 3] = y1
            ln[o + 4] = x1; ln[o + 5] = y1; ln[o + 6] = x2; ln[o + 7] = y2
            val hd = parts.heads[g]
            hd[k * 2] = x0; hd[k * 2 + 1] = y0
            parts.counts[g] = k + 1
        }
        val alpha = (min(1f, e * 1.25f) * 255f).toInt().coerceIn(0, 255)
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (g in 0 until GROUPS) {
                val c = parts.counts[g]
                if (c == 0) continue
                val p = paints[g]
                p.color = palette[g]
                p.alpha = (alpha * .55f).toInt()
                p.strokeWidth = widths[g] * density * (.55f + .6f * e)
                nc.drawLines(parts.lines[g], 0, c * 8, p)
                p.alpha = alpha
                p.strokeWidth = widths[g] * density * (.9f + .9f * e)
                nc.drawPoints(parts.heads[g], 0, c * 2, p)
            }
        }
    }
}

/** Flou des pages pendant la bascule (Android 12+), quantifié pour ne pas allouer à chaque image. */
@Stable
class VortexBlur {
    private val cache = arrayOfNulls<RenderEffect>(8)

    fun effect(e: Float, density: Float): RenderEffect? {
        if (Build.VERSION.SDK_INT < 31 || e < .08f) return null
        val step = (e * 7f).toInt().coerceIn(1, 7)
        val cached = cache[step]
        if (cached != null) return cached
        val r = step * 1.6f * density
        return BlurEffect(r, r, TileMode.Decal).also { cache[step] = it }
    }
}

/** Applique l'atténuation des pages pendant le tourbillon. */
fun GraphicsLayerScope.applyVortexPage(e: Float, blur: VortexBlur, ix: Float) {
    if (e <= 0f) { renderEffect = null; return }
    alpha = 1f - .5f * e
    val s = 1f - .05f * e * ix
    scaleX = s; scaleY = s
    renderEffect = blur.effect(e * min(1f, ix), density)
}
