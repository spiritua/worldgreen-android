package com.worldgreen.app.ui.motion

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/* ------------------------------------------------------------------------------------------------
 * Signature 2 — carte → fiche : liquéfaction de la photo (AGSL) + texte recomposé lettre par lettre.
 * ---------------------------------------------------------------------------------------------- */

@RequiresApi(33)
private class LiquidShader {
    val shader = RuntimeShader(AGSL_LIQUID)

    fun effect(w: Float, h: Float, t: Float, amt: Float, chroma: Float, dp: Float): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uT", t)
        shader.setFloatUniform("uAmt", amt)
        shader.setFloatUniform("uChroma", chroma)
        shader.setFloatUniform("uDp", dp)
        return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}

/**
 * Liquéfaction de la photo pendant qu'elle s'étire de la carte vers l'en-tête (à placer APRÈS le
 * modificateur d'élément partagé : l'effet voyage avec la photo). Joue une fois par entrée sur la fiche
 * (≈ 0,8 s), puis la couche n'a plus aucun effet. Android 12 et moins / animations réduites : rien.
 */
@Composable
fun Modifier.liquidReveal(key: String): Modifier {
    val motion = LocalMotion.current
    if (!motion.shaders || Build.VERSION.SDK_INT < 33) return this
    var played by rememberSaveable(key) { mutableStateOf(false) }
    val amt = remember { mutableFloatStateOf(if (played) 0f else .001f) }
    val time = remember { mutableFloatStateOf(0f) }
    val fx = remember { runCatching { LiquidShader() }.getOrNull() } ?: return this
    val ix = motion.ix
    LaunchedEffect(key) {
        if (played) return@LaunchedEffect
        val seed = Random.nextFloat() * 40f
        val k = 230f + Random.nextFloat() * 70f
        val spr = Spr(0f, k, .2f)
        spr.v = 6f
        var t = 0f
        var last = -1L
        while (t < 1.05f) {
            withFrameNanos { now ->
                val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                last = now
                t += dt
                spr.step(dt, k, mix(.2f, .9f, sstep(.1f, .8f, t)))
                // Pic au début de l'étirement puis retour au calme (enveloppe < 1 s).
                val env = sstep(0f, .08f, t) * (1f - sstep(.45f, 1.0f, t))
                amt.floatValue = clampF((.55f + .35f * kotlin.math.abs(spr.x)) * env * ix, 0f, .95f)
                time.floatValue = seed + t
            }
        }
        amt.floatValue = 0f
        played = true
    }
    return graphicsLayer {
        val a = amt.floatValue
        renderEffect = if (a > .004f && size.width > 1f && size.height > 1f) {
            fx.effect(size.width, size.height, time.floatValue, a, clamp01(a * 1.1f), density)
        } else null
    }
}

/**
 * Texte qui se recompose lettre par lettre (lettres éparpillées qui rejoignent leur place avec un léger
 * dépassement). Le vrai Text sert à la mise en page et à l'accessibilité ; à la fin, il est dessiné
 * normalement (lisible à l'arrivée). Joue une fois (état sauvegardé).
 */
@Composable
fun ScatterText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    delayMs: Long = 0L,
    spreadDp: Float = 30f,
    durationMs: Int = 620,
) {
    val motion = LocalMotion.current
    var played by rememberSaveable(text) { mutableStateOf(false) }
    if (!motion.rich || played || text.isEmpty()) {
        Text(text, style = style, color = color, modifier = modifier)
        return
    }
    val measurer = rememberTextMeasurer()
    val glyphs = remember(text, style) { Array(text.length) { i -> measurer.measure(text[i].toString(), style = style) } }
    val seeds = remember(text) {
        val r = Random(text.hashCode())
        FloatArray(text.length * 4) { r.nextFloat() }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val progress = remember { mutableFloatStateOf(0f) }
    val ix = motion.ix
    LaunchedEffect(text) {
        if (delayMs > 0) kotlinx.coroutines.delay(delayMs)
        var t = 0f
        var last = -1L
        val total = durationMs / 1000f
        while (t < total) {
            withFrameNanos { now ->
                val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                last = now
                t += dt
                progress.floatValue = clamp01(t / total)
            }
        }
        played = true
    }
    Text(
        text, style = style, color = Color.Transparent,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithContent {
            val lay = layout ?: return@drawWithContent
            val pr = progress.floatValue
            val n = text.length
            val spread = spreadDp * density * max(.4f, ix)
            for (i in 0 until n) {
                if (text[i] == ' ' || text[i] == '\n') continue
                val box = lay.getBoundingBox(i)
                val top = lay.getLineTop(lay.getLineForOffset(i))
                val d0 = seeds[i * 4] * .32f + (i.toFloat() / max(1, n)) * .34f
                val q = clamp01((pr - d0) / .45f)
                if (q <= 0f) continue
                // Ressort sous-amorti approximé : léger dépassement puis stabilisation.
                val e = 1f - (1f - q) * (1f - q) * (1f + 2.2f * q) + sin(q * PI.toFloat()) * .06f
                val dx = (seeds[i * 4 + 1] - .5f) * 2f * spread * (1f - e)
                val dy = (seeds[i * 4 + 2] - .5f) * 2f * spread * (1f - e)
                val rot = (seeds[i * 4 + 3] - .5f) * 70f * (1f - e) * ix
                val tl = Offset(box.left + dx, top + dy)
                rotate(rot, pivot = Offset(tl.x + box.width / 2f, tl.y + box.height / 2f)) {
                    drawText(glyphs[i], color = color, topLeft = tl, alpha = clamp01(q * 1.6f))
                }
            }
        },
    )
}

/* ------------------------------------------------------------------------------------------------
 * Signature 4 — Identifier : onde de scan organique + résultat qui jaillit (ressort sous-amorti).
 * ---------------------------------------------------------------------------------------------- */

@RequiresApi(33)
private class ScanShader {
    val shader = RuntimeShader(AGSL_SCAN)
    val brush = ShaderBrush(shader)

    fun frame(w: Float, h: Float, t: Float, scan: Float, amt: Float, c: Color) {
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uT", t)
        shader.setFloatUniform("uScan", scan)
        shader.setFloatUniform("uAmt", amt)
        shader.setFloatUniform("uColor", c.red, c.green, c.blue, 1f)
    }
}

/**
 * Onde de scan organique dessinée par-dessus l'aperçu tant que [active] (analyse en cours) ;
 * le front repart du bas à chaque passage. Renvoie false si non disponible (l'appelant garde son repli).
 */
@Composable
fun ScanWave(active: Boolean, color: Color, modifier: Modifier = Modifier): Boolean {
    val motion = LocalMotion.current
    if (!motion.shaders || Build.VERSION.SDK_INT < 33) return false
    val fx = remember { runCatching { ScanShader() }.getOrNull() } ?: return false
    val t = remember { mutableFloatStateOf(0f) }
    val scan = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) { scan.floatValue = 0f; return@LaunchedEffect }
        var last = -1L
        var s = 0f
        var lt = 0f
        while (true) {
            withFrameNanos { now ->
                val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                last = now
                t.floatValue += dt
                lt += dt
                val speed = (.42f + 1.25f * sstep(.05f, .62f, lt)) * (1f + .3f * Noise.n3(t.floatValue * 2.2f, 3f, 0f))
                s += dt * speed * 1.45f
                if (s > 1.25f) { s = 0.001f; lt = 0f }
                scan.floatValue = s
            }
        }
    }
    val ix = motion.ix
    Canvas(modifier) {
        val sv = scan.floatValue
        if (!active || sv <= 0f) return@Canvas
        fx.frame(size.width, size.height, t.floatValue, sv, ix, color)
        drawRect(fx.brush)
    }
    return true
}

/** Valeurs du « jaillissement » d'une carte (lues dans graphicsLayer). */
@Stable
class SpringPop internal constructor() {
    internal val x = Spr(); internal val y = Spr(); internal val r = Spr(); internal val s = Spr(1f)
    val frame = androidx.compose.runtime.mutableIntStateOf(0)
    var calm = false
        internal set
}

/**
 * Résultat qui jaillit du bas avec un ressort sous-amorti dont la raideur est légèrement aléatoire
 * (chaque identification rebondit différemment). Calme : fondu court.
 */
@Composable
fun rememberSpringPop(key: Any): SpringPop {
    val motion = LocalMotion.current
    val pop = remember(key) { SpringPop() }
    pop.calm = !motion.rich
    val ix = motion.ix
    LaunchedEffect(pop) {
        val rnd = Random(System.nanoTime())
        val k = if (pop.calm) 300f else 240f + rnd.nextFloat() * 170f
        val z0 = if (pop.calm) 1f else .16f + rnd.nextFloat() * .08f
        pop.y.set(1f); pop.y.v = -(2.2f + rnd.nextFloat() * 1.6f) * ix; pop.y.to = 0f; pop.y.k = k
        pop.x.set((rnd.nextFloat() - .5f) * .22f * ix); pop.x.v = (rnd.nextFloat() - .5f) * 1.5f * ix; pop.x.to = 0f; pop.x.k = k * .8f
        pop.r.set((rnd.nextFloat() - .5f) * 26f * ix); pop.r.v = (rnd.nextFloat() - .5f) * 240f * ix; pop.r.to = 0f; pop.r.k = k * .9f
        pop.s.set(.62f); pop.s.v = 1.5f; pop.s.to = 1f; pop.s.k = k * 1.1f
        if (pop.calm) { pop.y.set(0f); pop.x.set(0f); pop.r.set(0f); pop.s.set(1f) }
        var t = 0f
        var last = -1L
        var go = !pop.calm
        while (go) {
            go = withFrameNanos { now ->
                val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                last = now
                t += dt
                val z = mix(z0, .62f, sstep(.05f, .7f, t))
                pop.x.step(dt, pop.x.k, z); pop.y.step(dt, pop.y.k, z); pop.r.step(dt, pop.r.k, z); pop.s.step(dt, pop.s.k, z)
                pop.frame.intValue++
                t < 1.4f && !(pop.y.settled(.002f) && pop.r.settled(.05f) && pop.s.settled(.002f))
            }
        }
        pop.y.set(0f); pop.x.set(0f); pop.r.set(0f); pop.s.set(1f)
        pop.frame.intValue++
    }
    return pop
}

/** Applique le jaillissement : [pop].y est en hauteurs d'élément (1 = sous lui-même). */
fun Modifier.springPop(pop: SpringPop): Modifier = graphicsLayer {
    pop.frame.intValue
    val h = size.height.takeIf { it > 0f } ?: 300.dp.toPx()
    translationY = pop.y.x * h * 1.2f
    translationX = pop.x.x * size.width
    rotationZ = pop.r.x
    rotationX = clampF(-pop.y.v * 6f, -30f, 30f)
    rotationY = clampF(pop.x.v * 12f, -25f, 25f)
    scaleX = pop.s.x; scaleY = pop.s.x
    cameraDistance = 12f * density
}
