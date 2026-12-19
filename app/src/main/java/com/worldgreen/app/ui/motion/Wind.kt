package com.worldgreen.app.ui.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.sin

private const val SLOTS = 64

/**
 * Signature 6 — le vent du défilement. La vitesse vient du défilement imbriqué (aucun geste intercepté) ;
 * chaque carte a son propre ressort (raideur et amortissement modulés par un bruit) : inclinaison 3D,
 * léger retard vertical, oscillation. Transformations graphicsLayer uniquement : la mise en page ne bouge pas.
 */
@Stable
class WindState internal constructor(private val ix: Float, private val enabled: Boolean, private val density: Float) {
    private var pending = 0f
    /** Vitesse de défilement lissée, en dp/s (positive = le contenu monte). */
    private var vel = 0f
    private var t = 0f
    private val tilt = Array(SLOTS) { Spr(0f, 120f, .3f) }
    private val lag = Array(SLOTS) { Spr(0f, 90f, .35f) }
    internal val wake = mutableIntStateOf(0)
    /** Compteur d'images : lu dans graphicsLayer pour invalider les couches pendant le vent. */
    val frame = mutableIntStateOf(0)

    val connection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (enabled && consumed.y != 0f) {
                pending += consumed.y
                wake.intValue++
            }
            return Offset.Zero
        }
    }

    /** Fait avancer la physique ; renvoie false quand tout est au repos. */
    internal fun step(dt: Float): Boolean {
        t += dt
        val inst = -pending / density / dt
        pending = 0f
        vel = mix(vel, inst, .5f)
        if (abs(vel) < 4f) vel = 0f
        var moving = abs(vel) > 0f
        for (i in 0 until SLOTS) {
            val k = tilt[i]
            val kk = 120f + 80f * Noise.n3(i * .37f, t * .35f, 0f)
            val z = .24f + .2f * (Noise.n3(i * .53f + 9f, t * .3f, 1f) * .5f + .5f)
            k.to = clampF(-vel * .011f * ix, -18f * ix, 18f * ix)
            k.step(dt, kk, z)
            val l = lag[i]
            l.to = clampF(-vel * .012f * (.55f + .9f * (Noise.n3(i * .71f, 4f, 0f) * .5f + .5f)) * ix, -26f, 26f)
            l.step(dt, 90f + 40f * Noise.n3(i.toFloat(), t * .2f, 3f), .33f)
            if (!k.settled(.05f) || !l.settled(.1f)) moving = true
        }
        frame.intValue++
        return moving
    }

    fun tiltOf(index: Int): Float = tilt[index % SLOTS].x
    fun lagDpOf(index: Int): Float = lag[index % SLOTS].x
    fun speed(): Float = abs(vel)
    fun time(): Float = t
}

@Composable
fun rememberWindState(): WindState {
    val motion = LocalMotion.current
    val density = LocalDensity.current.density
    val state = remember(motion, density) { WindState(motion.ix, motion.rich, density) }
    if (motion.rich) {
        LaunchedEffect(state) {
            while (true) {
                snapshotFlow { state.wake.intValue }.drop(1).first()
                var last = -1L
                var moving = true
                while (moving) {
                    moving = withFrameNanos { now ->
                        val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                        last = now
                        state.step(dt)
                    }
                }
            }
        }
    }
    return state
}

/** Applique le vent à une carte de grille (index = position dans la grille). */
fun Modifier.windCard(wind: WindState, index: Int): Modifier = graphicsLayer {
    wind.frame.intValue
    val tl = wind.tiltOf(index)
    if (tl != 0f || wind.lagDpOf(index) != 0f) {
        val col = if (index % 2 == 0) -1f else 1f
        val t = wind.time()
        val av = wind.speed()
        rotationX = tl
        rotationY = tl * .38f * col * (.6f + .8f * Noise.n3(index * .7f, t * .8f, 2f))
        rotationZ = sin(t * 6.4f + index * 1.7f) * (av / 3000f).coerceAtMost(1f) * 2.5f + tl * .12f * col
        translationY = wind.lagDpOf(index) * density
        cameraDistance = 14f * density
    }
}
