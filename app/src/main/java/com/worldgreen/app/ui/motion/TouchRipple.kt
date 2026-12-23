package com.worldgreen.app.ui.motion

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

private const val RIPPLE_LIFE = 1.0f

/** État des rides : 4 emplacements circulaires (x, y, départ, force), sans allocation par image. */
private class RippleState {
    val data = FloatArray(16)
    var next = 0
    var lastStart = -10f
    /** Horloge des rides (secondes), lue dans graphicsLayer : chaque image invalide la couche. */
    val time = mutableFloatStateOf(0f)
    /** Incrémenté à chaque contact : réveille la boucle d'images. */
    val wake = mutableIntStateOf(0)

    fun add(x: Float, y: Float) {
        val o = next * 4
        data[o] = x; data[o + 1] = y; data[o + 2] = time.floatValue; data[o + 3] = 1f
        lastStart = time.floatValue
        next = (next + 1) % 4
        wake.intValue++
    }

    val active: Boolean get() = time.floatValue - lastStart < RIPPLE_LIFE
}

@RequiresApi(33)
private class RippleShader {
    val shader = RuntimeShader(AGSL_RIPPLE)

    fun effect(st: RippleState, ix: Float, dp: Float): androidx.compose.ui.graphics.RenderEffect {
        val d = st.data
        shader.setFloatUniform("uT", st.time.floatValue)
        shader.setFloatUniform("uIx", ix)
        shader.setFloatUniform("uDp", dp)
        shader.setFloatUniform("uR0", d[0], d[1], d[2], d[3])
        shader.setFloatUniform("uR1", d[4], d[5], d[6], d[7])
        shader.setFloatUniform("uR2", d[8], d[9], d[10], d[11])
        shader.setFloatUniform("uR3", d[12], d[13], d[14], d[15])
        return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}

/**
 * Signature 8 — toucher n'importe où : une ride très courte (≈ 0,6 s visible) part du point de contact.
 * Le contact est seulement OBSERVÉ (passe Initial, rien n'est consommé) : clics, défilements et appuis longs
 * passent exactement comme avant. Rien ne tourne au repos (la couche n'a pas de RenderEffect).
 * Android 12 et moins, ou animations réduites : aucun effet.
 */
@Composable
fun Modifier.touchRipple(): Modifier {
    val motion = LocalMotion.current
    if (!motion.shaders || Build.VERSION.SDK_INT < 33) return this
    val st = remember { RippleState() }
    // Un shader refusé par le pilote ne doit jamais faire planter l'appli : pas d'effet dans ce cas.
    val fx = remember { runCatching { RippleShader() }.getOrNull() } ?: return this
    LaunchedEffect(st) {
        var clock = 0f
        while (true) {
            snapshotFlow { st.wake.intValue }.drop(1).first()
            var last = -1L
            while (st.active) {
                androidx.compose.runtime.withFrameNanos { now ->
                    val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceAtMost(.05f)
                    last = now
                    clock += dt
                    st.time.floatValue = clock
                }
            }
        }
    }
    val ix = motion.ix
    return this
        // Le shader dessine un peu hors de la couche : sans découpe, le bord du contenu bavait en traits sous les barres système.
        .clipToBounds()
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    for (c in ev.changes) if (c.changedToDown()) st.add(c.position.x, c.position.y)
                }
            }
        }
        .graphicsLayer {
            renderEffect = if (st.active) fx.effect(st, ix, density) else null
        }
}
