package com.worldgreen.app.ui.motion

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val MAX_SPORES = 900

/**
 * Signature 7 — ajout à la collection : la carte éclate en spores qui tombent comme des feuilles
 * puis convergent vers l'icône Profil de la barre du bas (pastille). Superposition sans geste :
 * ne bloque jamais l'écran. Une seule gerbe à la fois (la suivante remplace la précédente).
 */
@Stable
class SporeHost {
    /** Centre de l'icône Profil (coordonnées racine), enregistré par la barre de navigation. */
    var profileCenter: Offset? = null
    /** Nombre d'ajouts depuis la dernière visite du Profil (pastille). */
    var badge by mutableIntStateOf(0)
        private set
    /** Rebond de l'icône Profil (1 = repos), lu dans graphicsLayer. */
    val bump = mutableFloatStateOf(1f)
    internal val bumpSpr = Spr(1f, 320f, .22f)
    internal val wake = mutableIntStateOf(0)

    internal var n = 0
    internal val x = FloatArray(MAX_SPORES)
    internal val y = FloatArray(MAX_SPORES)
    internal val vx = FloatArray(MAX_SPORES)
    internal val vy = FloatArray(MAX_SPORES)
    internal val ex = FloatArray(MAX_SPORES)
    internal val ey = FloatArray(MAX_SPORES)
    internal val hx = FloatArray(MAX_SPORES)
    internal val hy = FloatArray(MAX_SPORES)
    internal val ph = FloatArray(MAX_SPORES)
    internal val w = FloatArray(MAX_SPORES)
    internal val amp = FloatArray(MAX_SPORES)
    internal val r1 = FloatArray(MAX_SPORES)
    internal val s = FloatArray(MAX_SPORES)
    internal val d = FloatArray(MAX_SPORES)
    internal val col = IntArray(MAX_SPORES)
    internal val glow = IntArray(MAX_SPORES)
    internal val done = BooleanArray(MAX_SPORES)
    internal var t = 0f
    internal var arrived = 0
    internal var running = false
    internal var ix = 1f
    internal var unit = 1f
    internal var ghost = 0f
    /** Image dessinée (lue dans Canvas). */
    internal val frame = mutableIntStateOf(0)

    fun clearBadge() { badge = 0 }

    internal fun onArrive() {
        badge += 1
        bumpSpr.v += 14f
    }

    /**
     * Lance une gerbe depuis [rect] (coordonnées racine) en échantillonnant les couleurs de [photo].
     * [motion] calme : simple rebond de la pastille, sans particules.
     */
    fun burst(photo: ImageBitmap?, rect: Rect, motion: MotionSpec, density: Float) {
        unit = density
        if (!motion.rich || rect.width < 4f || rect.height < 4f) {
            onArrive(); wake.intValue++; return
        }
        ix = motion.ix
        val target = motion.count(320, 520, 820).coerceAtMost(MAX_SPORES)
        val step = max(3f * density, sqrt(rect.width * rect.height / target))
        val bmp: Bitmap? = photo?.asAndroidBitmap()?.takeIf { it.config != Bitmap.Config.HARDWARE }
        val bw = bmp?.width ?: 0
        val bh = bmp?.height ?: 0
        val sc = if (bw > 0 && bh > 0) max(rect.width / bw, rect.height / bh) else 1f
        val rnd = Random(System.nanoTime())
        var k = 0
        var yy = rect.top + step / 2f
        val cx = rect.center.x
        val cy = rect.top + rect.height * .42f
        while (yy < rect.bottom && k < MAX_SPORES) {
            var xx = rect.left + step / 2f
            while (xx < rect.right && k < MAX_SPORES) {
                var c = 0xFF3E7D4F.toInt()
                if (bmp != null) {
                    val px = ((xx - rect.center.x) / sc + bw / 2f).toInt().coerceIn(0, bw - 1)
                    val py = ((yy - rect.center.y) / sc + bh / 2f).toInt().coerceIn(0, bh - 1)
                    c = runCatching { bmp.getPixel(px, py) }.getOrDefault(c)
                }
                val rs = rnd.nextFloat()
                glow[k] = when {
                    rs < .45f -> 0xFFC7FF8C.toInt()
                    rs < .8f -> 0xFF8CF7BD.toInt()
                    else -> 0xFFFFE699.toInt()
                }
                col[k] = c
                x[k] = xx; y[k] = yy; hx[k] = xx; hy[k] = yy
                val dx = xx - cx
                val dy = yy - cy
                val l = hypot(dx, dy) + 1f
                val f = (260f + rnd.nextFloat() * 420f) * ix * density
                val r2 = rnd.nextFloat()
                r1[k] = rnd.nextFloat()
                vx[k] = dx / l * f + (r2 - .5f) * 160f * ix * density
                vy[k] = dy / l * f * .8f - 120f * ix * density
                ph[k] = rnd.nextFloat() * 6.28f
                w[k] = 2.4f + rnd.nextFloat() * 2f
                amp[k] = (10f + rnd.nextFloat() * 26f) * density
                s[k] = rs
                d[k] = .34f + r2 * .2f + r1[k] * .06f + ((rect.bottom - yy) / rect.height) * .05f
                done[k] = false
                k++
                xx += step
            }
            yy += step
        }
        n = k
        t = 0f
        arrived = 0
        running = true
        wake.intValue++
    }

    private fun rate(t: Float): Float = when {
        t < .07f -> 1f
        t < .38f -> mix(.24f, .42f, (t - .07f) / .31f)
        else -> mix(.42f, 1.7f, sstep(.38f, .5f, t))
    }

    /** Avance d'une image ; renvoie false quand tout est terminé. */
    internal fun step(dt: Float, target: Offset): Boolean {
        bumpSpr.step(dt)
        bump.floatValue = bumpSpr.x
        if (!running) {
            ghost = max(0f, ghost - dt * 2.5f)
            frame.intValue++
            return !bumpSpr.settled(.004f) || ghost > 0f
        }
        t += dt
        val r = rate(t)
        val dp = dt * r
        var alive = 0
        val u = unit
        for (i in 0 until n) {
            if (done[i]) continue
            alive++
            hx[i] = x[i]; hy[i] = y[i]
            if (t < d[i]) {
                val damp = exp(-4.2f * dp)
                vx[i] *= damp; vy[i] *= damp
                ph[i] += w[i] * dp
                val c = cos(ph[i]); val sn = sin(ph[i])
                val sway = amp[i] * w[i] * c * ix
                val fall = (22f + 92f * c * c - 18f * sn * sn) * u
                val wx = Noise.n3(x[i] * .01f / u, y[i] * .01f / u, t) * 50f * ix * u
                ex[i] = vx[i] + sway + wx
                ey[i] = vy[i] + fall
                x[i] += ex[i] * dp; y[i] += ey[i] * dp
            } else {
                val a = t - d[i]
                val k = 50f + 700f * sstep(0f, .22f, a)
                val cc = 2f * sqrt(k) * mix(.3f, .95f, sstep(0f, .3f, a))
                val dx = target.x - x[i]
                val dy = target.y - y[i]
                val l = hypot(dx, dy) + .01f
                val sw = (1f - sstep(0f, .3f, a)) * 900f * ix * u * (s[i] - .5f)
                ex[i] += (dx * k - cc * ex[i] - dy / l * sw) * dt
                ey[i] += (dy * k - cc * ey[i] + dx / l * sw) * dt
                x[i] += ex[i] * dt; y[i] += ey[i] * dt
                if (l < 9f * u || a > .9f) {
                    done[i] = true
                    arrived++
                    if (arrived == 1) { onArrive(); ghost = 1f }
                    if (arrived % 120 == 0) bumpSpr.v += 2f
                    if (ghost < 1f) ghost = 1f
                }
            }
        }
        if (alive == 0 && t > .5f) running = false
        frame.intValue++
        return true
    }
}

val LocalSporeHost = staticCompositionLocalOf<SporeHost?> { null }

/**
 * Superposition plein écran des spores. [barVisible] : si la barre du bas est masquée (fiche),
 * une petite bulle Profil apparaît là où se trouve l'onglet pour recevoir les spores.
 */
@Composable
fun SporeOverlay(host: SporeHost, barVisible: Boolean, profileIcon: ImageVector, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val painter = rememberVectorPainter(profileIcon)
    val origin = remember { FloatArray(2) }
    val sizeBox = remember { FloatArray(2) }
    LaunchedEffect(host) {
        while (true) {
            snapshotFlow { host.wake.intValue }.drop(1).first()
            var last = -1L
            var go = true
            while (go) {
                go = withFrameNanos { now ->
                    val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                    last = now
                    host.step(dt, targetLocal(host, origin, sizeBox))
                }
            }
        }
    }
    val bubble = cs.primaryContainer
    val onBubble = cs.onPrimaryContainer
    Canvas(
        modifier.onGloballyPositioned { c ->
            val p = c.positionInRoot()
            origin[0] = p.x; origin[1] = p.y
            sizeBox[0] = c.size.width.toFloat(); sizeBox[1] = c.size.height.toFloat()
        },
    ) {
        host.frame.intValue
        val target = targetLocal(host, origin, sizeBox)
        // Bulle Profil quand la barre est cachée (fiche plein écran).
        if (!barVisible && host.ghost > 0f) {
            val g = host.ghost
            val r = 22.dp2px(density) * host.bump.floatValue.coerceIn(.6f, 1.8f) * sstep(0f, .3f, g)
            drawCircle(Color.Black.copy(alpha = .18f * g), r + 3f * density, Offset(target.x, target.y + 2f * density))
            drawCircle(bubble.copy(alpha = g), r, target)
            val ic = r * 1.1f
            translate(target.x - ic / 2f, target.y - ic / 2f) {
                with(painter) { draw(Size(ic, ic), alpha = g, colorFilter = ColorFilter.tint(onBubble)) }
            }
        }
        if (!host.running) return@Canvas
        val tt = host.t
        val g = sstep(0f, .12f, tt)
        val gm = sstep(0f, .3f, tt)
        val u = density
        for (i in 0 until host.n) {
            if (host.done[i]) continue
            val c = host.col[i]
            val gl = host.glow[i]
            val rr = mix(((c shr 16) and 255) / 255f, ((gl shr 16) and 255) / 255f, gm)
            val gg = mix(((c shr 8) and 255) / 255f, ((gl shr 8) and 255) / 255f, gm)
            val bb = mix((c and 255) / 255f, (gl and 255) / 255f, gm)
            val base = mix(2.2f, 1.2f + host.r1[i] * 1.1f, g) * u * (1f + .35f * sin(tt * 22f + host.ph[i] * 7f) * g)
            val color = Color(rr, gg, bb, 1f)
            val p = Offset(host.x[i], host.y[i])
            val tx = host.x[i] + (host.hx[i] - host.x[i]) * 2.6f
            val ty = host.y[i] + (host.hy[i] - host.y[i]) * 2.6f
            drawLine(color.copy(alpha = .38f), Offset(tx, ty), p, strokeWidth = base * 1.3f, cap = StrokeCap.Round)
            drawCircle(color, base, p)
        }
    }
}

private fun Int.dp2px(density: Float): Float = this * density

/** Cible en coordonnées de la superposition (repli : emplacement de l'onglet Profil, 4e sur 4). */
private fun targetLocal(host: SporeHost, origin: FloatArray, size: FloatArray): Offset {
    val pc = host.profileCenter
    return if (pc != null) Offset(pc.x - origin[0], pc.y - origin[1])
    else Offset(size[0] * .875f, size[1] - 40f * host.unit)
}
