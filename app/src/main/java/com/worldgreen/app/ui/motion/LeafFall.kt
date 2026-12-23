package com.worldgreen.app.ui.motion

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/** Une seule ouverture en feuilles par lancement de l'appli (processus). */
object IntroGate {
    var played = false
    private const val RETRY = 10

    /**
     * Après deux ouvertures de suite trop saccadées, l'Accueil s'affiche directement ; l'ouverture est retentée une fois sur
     * [RETRY], au cas où la lenteur était passagère. Une seule ne compte pas : au premier lancement, les bases se préparent.
     */
    fun allowed(context: Context): Boolean {
        val p = prefs(context)
        val slow = p.getInt("lentes", 0)
        if (slow < 2) return true
        val skipped = p.getInt("sautees", 0) + 1
        p.edit().putInt("sautees", skipped % RETRY).apply()
        return skipped >= RETRY
    }

    fun report(context: Context, slow: Boolean) {
        val p = prefs(context)
        p.edit().putInt("lentes", if (slow) p.getInt("lentes", 0) + 1 else 0).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("ouverture", Context.MODE_PRIVATE)
}

private const val MAX_CARDS = 6
private const val NP = 40

/**
 * Signature 1 — ouverture : des feuilles tombent avec la physique d'une feuille de papier
 * (balancement, glissade lente aux extrémités, plongée rapide au centre), se posent sur ressort
 * sous-amorti et deviennent les photos des premières cartes de l'Accueil.
 * Ne bloque rien : la superposition ne capte aucun geste et un toucher termine l'ouverture.
 */
@Stable
class IntroController(enabled: Boolean) {
    var active by mutableStateOf(enabled)
        private set
    internal var started = false
    /** Photo de carte i (coordonnées racine), enregistrée par les cartes pendant l'ouverture. */
    val targets = HashMap<Int, Rect>()
    internal val reveal = FloatArray(MAX_CARDS)
    /** Compteur d'images, lu par les cartes pour leur fondu d'arrivée. */
    val frame = mutableIntStateOf(0)

    /** Opacité d'une carte de la grille pendant l'ouverture. */
    fun cardAlpha(index: Int): Float {
        if (!active) return 1f
        frame.intValue
        return if (index < MAX_CARDS) reveal[index] else 1f
    }

    fun register(index: Int, rect: Rect) {
        if (active && index < MAX_CARDS) targets[index] = rect
    }

    fun finish() {
        if (!active) return
        for (i in 0 until MAX_CARDS) reveal[i] = 1f
        active = false
        com.worldgreen.app.Demarrage.etape("ouverture")
        frame.intValue++
    }
}

private class Leaf {
    var card = false
    var slot = -1
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
    var phi = 0f; var w0 = 0f; var a = 0f; var vmin = 0f; var vmax = 0f
    var rz = 0f; var rz0 = 0f; var rx = 0f; var ry = 0f; var ry0 = 0f; var spin = 0f
    var sc = .5f; var m = 0f; var op = 1f
    var tA = .5f
    var land = false; var free = false; var lt = 0f
    var w = 100f; var h = 100f
    var tx = 0f; var ty = 0f
    val sx = Spr(); val sy = Spr(); val srz = Spr(); val srx = Spr(); val sry = Spr(); val ssc = Spr(); val sm = Spr()
    val path = Path()
    var photo: ImageBitmap? = null
    var srcOff = IntOffset.Zero
    var srcSize = IntSize.Zero
    var tint = Color(0xFF3E7D4F)
    var i = 0
}

/** Polygones unitaires (centrés) : feuille pointue et rectangle, échantillonnés au même paramètre. */
private val LEAF_X = FloatArray(NP)
private val LEAF_Y = FloatArray(NP)
private val RECT_X = FloatArray(NP)
private val RECT_Y = FloatArray(NP)

private fun initShapes() {
    if (RECT_X[0] != 0f || RECT_Y[0] != 0f) return
    for (k in 0 until NP) {
        val th = 2f * PI.toFloat() * k / NP
        val sn = sin(th)
        val cs = cos(th)
        // Feuille : pointes en haut et en bas, ventre légèrement décalé vers la base.
        val prof = abs(sn).pow(1.25f) * (1f + .22f * cs)
        LEAF_X[k] = .5f * (if (sn >= 0f) 1f else -1f) * prof * .92f
        LEAF_Y[k] = -.5f * cs
        // Rectangle : projection du même rayon sur le bord du carré unité.
        val m = max(abs(sn), abs(cs))
        RECT_X[k] = .5f * sn / m
        RECT_Y[k] = -.5f * cs / m
    }
}

/**
 * Superposition de l'ouverture (à placer au-dessus de tout l'Accueil, même taille).
 * [photos] : photo par index de carte (peut contenir des null : couleur de repli).
 */
@Composable
fun LeafFallOverlay(intro: IntroController, photos: suspend (Int) -> ImageBitmap?, modifier: Modifier = Modifier) {
    if (!intro.active) return
    val motion = LocalMotion.current
    val context = LocalContext.current
    val origin = remember { FloatArray(2) }
    val size = remember { FloatArray(2) }
    val leaves = remember { Array(motion.count(7, 10, 14)) { Leaf() } }
    val clock = remember { FloatArray(1) }
    LaunchedEffect(intro) {
        initShapes()
        // Attend les cartes mesurées (≤ 1,2 s), sinon on montre directement l'Accueil.
        val ready = withTimeoutOrNull(1200L) {
            while (intro.targets.isEmpty() || size[0] <= 0f) delay(24L)
            delay(40L)
            true
        }
        if (ready != true) { intro.finish(); return@LaunchedEffect }
        val slots = intro.targets.keys.filter { k ->
            val r = intro.targets[k]
            r != null && r.top - origin[1] < size[1] && r.bottom - origin[1] > 0f
        }.sorted().take(MAX_CARDS)
        if (slots.isEmpty()) { intro.finish(); return@LaunchedEffect }
        val imgs = HashMap<Int, ImageBitmap?>()
        withTimeoutOrNull(450L) { for (s in slots) imgs[s] = photos(s) }
        for (k in 0 until MAX_CARDS) intro.reveal[k] = if (k in slots) 0f else 1f
        val seed = (System.nanoTime() and 0x7fffffff).toInt()
        val R = Rng(seed)
        val unit = size[0] / 412f
        val ix = motion.ix
        val tints = arrayOf(Color(0xFF3E7D4F), Color(0xFF5BB974), Color(0xFF2E5E3A), Color(0xFF8DBF6A))
        leaves.forEachIndexed { i, l ->
            l.i = i
            l.card = i < slots.size
            if (l.card) {
                l.slot = slots[i]
                val r = intro.targets.getValue(l.slot)
                l.w = r.width; l.h = r.height
                l.tx = r.center.x - origin[0]; l.ty = r.center.y - origin[1]
                l.x = l.tx + (R.next() - .5f) * 170f * unit
                l.y = l.ty - 150f * unit - R.next() * 210f * unit
                val img = imgs[l.slot]
                l.photo = img
                if (img != null) {
                    val s = max(l.w / img.width, l.h / img.height)
                    val sw = (l.w / s).toInt().coerceIn(1, img.width)
                    val sh = (l.h / s).toInt().coerceIn(1, img.height)
                    l.srcOff = IntOffset((img.width - sw) / 2, (img.height - sh) / 2)
                    l.srcSize = IntSize(sw, sh)
                }
            } else {
                val r = intro.targets.getValue(slots[0])
                l.slot = -1
                l.w = r.width * .8f; l.h = r.height * .8f
                l.x = 30f * unit + R.next() * 350f * unit
                l.y = -120f * unit + R.next() * 420f * unit
                l.photo = null
            }
            l.tint = tints[i % tints.size]
            l.phi = R.next() * 6.28f; l.w0 = 2.6f + R.next() * 1.4f; l.a = (26f + R.next() * 30f) * unit
            l.vmin = (8f + R.next() * 14f) * unit; l.vmax = (190f + R.next() * 120f) * unit
            l.rz0 = (if (R.next() < .5f) -1f else 1f) * (55f + R.next() * 60f)
            l.ry0 = (R.next() - .5f) * 60f; l.spin = (R.next() - .5f) * 120f
            l.sc = .48f + R.next() * .12f; l.m = 0f; l.op = 1f
            l.tA = .44f + ((Noise.n3(i * .9f, seed * .001f, 2f) + 1f) * .5f) * .16f + R.next() * .04f
            l.land = false; l.free = false; l.vx = 0f; l.vy = 0f
        }
        intro.started = true
        var t = 0f
        var last = -1L
        var first = -1L
        var paced = -1L
        var frames = 0
        var tooSlow = false
        var running = true
        while (running && intro.active) {
            running = withFrameNanos { now ->
                if (first < 0L) first = now
                val wall = (now - first) / 1_000_000_000f
                frames++
                // Téléphone trop lent pour cette ouverture (moins de 14 images par seconde, sans compter les deux premières, toujours
                // longues) : on montre tout de suite l'Accueil.
                if (frames == 3) paced = now
                val since = if (paced < 0L) 0f else (now - paced) / 1_000_000_000f
                val slow = (since > .35f && since / (frames - 3) > .07f) || (wall > .9f && wall / (frames - 1) > .12f)
                if (slow) tooSlow = true
                val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                last = now
                t += dt
                clock[0] = t
                var busy = false
                for (l in leaves) {
                    if (!l.land) {
                        val rate = .34f + 1.05f * clamp01(t / l.tA).pow(3)
                        phys(l, dt * rate, t * .9f, unit, ix)
                        if (t >= l.tA) {
                            if (l.card) landing(l, rate, seed) else l.free = true
                            l.land = true
                        }
                        busy = true
                    } else if (l.card) {
                        l.lt += dt
                        val z = .26f + .64f * sstep(0f, .42f, l.lt)
                        l.x = l.sx.step(dt, l.sx.k, z); l.y = l.sy.step(dt, l.sy.k, z)
                        l.rz = l.srz.step(dt, l.srz.k, z); l.rx = l.srx.step(dt, l.srx.k, z); l.ry = l.sry.step(dt, l.sry.k, z)
                        l.sc = l.ssc.step(dt, l.ssc.k, mix(.45f, .9f, sstep(0f, .3f, l.lt)))
                        l.m = clamp01(l.sm.step(dt))
                        intro.reveal[l.slot] = sstep(.82f, 1f, l.m)
                        if (!(l.sx.settled(.6f) && l.sy.settled(.6f) && l.sm.settled(.01f))) busy = true
                    }
                    if (l.free) {
                        phys(l, dt * 1.5f, t * .9f, unit, ix)
                        l.op = 1f - sstep(size[1] - 40f * unit, size[1] + 80f * unit, l.y)
                        if (l.op > 0f) busy = true
                    }
                }
                intro.frame.intValue++
                // Plafond : jamais plus de 1,9 s de temps réel, contenu lisible dès ~1 s (cartes posées). Compté sur t seul, qui
                // avance de 50 ms au plus par image, il durait 8 s à 5 images par seconde.
                busy && wall < 1.9f && !slow
            }
        }
        // Interrompue par un toucher : ne dit rien de la vitesse.
        if (intro.active || tooSlow) IntroGate.report(context, tooSlow)
        intro.finish()
    }
    Canvas(
        modifier
            .onGloballyPositioned { c ->
                val p = c.positionInRoot()
                origin[0] = p.x; origin[1] = p.y
                size[0] = c.size.width.toFloat(); size[1] = c.size.height.toFloat()
            }
            .pointerInput(intro) {
                // Un toucher termine l'ouverture ; l'événement n'est PAS consommé (le geste continue normalement).
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.any { it.pressed }) intro.finish()
                    }
                }
            },
    ) {
        intro.frame.intValue
        if (!intro.started) return@Canvas
        val ixd = motion.ix
        for (l in leaves) {
            val alpha = l.op * (if (l.card && l.slot >= 0) 1f - intro.reveal[l.slot] else 1f)
            if (alpha <= .01f) continue
            buildPath(l)
            val fx = max(.18f, abs(cos(l.ry * PI.toFloat() / 180f)))
            val fy = max(.18f, abs(cos(l.rx * PI.toFloat() / 180f)))
            val sp = kotlin.math.hypot(l.vx, l.vy) / density
            translate(l.x, l.y) {
                rotate(l.rz, pivot = Offset.Zero) {
                    scale(l.sc * fx, l.sc * fy, pivot = Offset.Zero) {
                        // Aberration chromatique fugace aux grandes vitesses.
                        val ca = clamp01((sp - 380f) / 900f) * 2.6f * ixd * density * (1f - l.m)
                        if (ca > .3f) {
                            translate(ca, 0f) { drawPath(l.path, Color(0x73FF466E), alpha = alpha) }
                            translate(-ca, 0f) { drawPath(l.path, Color(0x7346E6FF), alpha = alpha) }
                        }
                        val img = l.photo
                        if (img != null) {
                            clipPath(l.path) {
                                drawImage(
                                    img, srcOffset = l.srcOff, srcSize = l.srcSize,
                                    dstOffset = IntOffset((-l.w / 2f).toInt(), (-l.h / 2f).toInt()),
                                    dstSize = IntSize(l.w.toInt(), l.h.toInt()), alpha = alpha,
                                )
                            }
                        } else {
                            drawPath(l.path, l.tint, alpha = alpha)
                        }
                        val shade = (.35f + .65f * abs(sin(l.rx * PI.toFloat() / 180f))) * (1f - l.m) * .45f
                        if (shade > .01f) drawPath(l.path, Color.Black, alpha = shade * alpha)
                        val vein = (1f - l.m) * .5f * alpha
                        if (vein > .02f) {
                            drawLine(Color.White.copy(alpha = vein), Offset(0f, -l.h * .46f), Offset(0f, l.h * .46f), strokeWidth = 1.4f * density)
                        }
                    }
                }
            }
        }
    }
}

private fun buildPath(l: Leaf) {
    val p = l.path
    p.reset()
    val m = l.m
    for (k in 0 until NP) {
        val px = mix(LEAF_X[k], RECT_X[k], m) * l.w
        val py = mix(LEAF_Y[k], RECT_Y[k], m) * l.h
        if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
    }
    p.close()
}

private fun phys(l: Leaf, dtp: Float, tp: Float, unit: Float, ix: Float) {
    val nA = Noise.n3(l.i * 3.1f, tp * .8f, 0f)
    val nB = Noise.n3(l.i * 1.7f + 20f, tp * .6f, 4f)
    l.phi += l.w0 * (1f + .4f * nA) * dtp
    val s = sin(l.phi)
    val c = cos(l.phi)
    val vx = l.a * l.w0 * c * ix * (1f + .35f * nB) + Noise.n3(l.x * .004f / unit, l.y * .004f / unit, tp * .4f) * 46f * ix * unit
    // Glissade lente aux extrémités du balancement, plongée rapide au centre.
    val vy = l.vmin + (l.vmax - l.vmin) * (c * c).pow(1.5f) - 28f * s * s * unit
    l.x += vx * dtp; l.y += vy * dtp; l.vx = vx; l.vy = vy
    l.rz = l.rz0 + 40f * s * ix + nB * 14f
    l.rx = 58f * sin(l.phi + .7f) * kotlin.math.min(1.25f, ix) + nA * 16f
    l.ry = l.ry0 + tp * l.spin + nB * 24f
}

private fun landing(l: Leaf, rate: Float, seed: Int) {
    l.lt = 0f
    val k = 1f + Noise.n3(l.i.toFloat(), seed * .002f, 5f) * .25f
    l.sx.x = l.x; l.sx.v = l.vx * rate; l.sx.to = l.tx; l.sx.k = 300f * k
    l.sy.x = l.y; l.sy.v = l.vy * rate + 120f; l.sy.to = l.ty; l.sy.k = 300f * k
    val nz = ((l.rz % 360f) + 540f) % 360f - 180f
    val ny = ((l.ry % 360f) + 540f) % 360f - 180f
    l.srz.x = nz; l.srz.v = 0f; l.srz.to = 0f; l.srz.k = 240f * k
    l.srx.x = l.rx; l.srx.v = 0f; l.srx.to = 0f; l.srx.k = 220f
    l.sry.x = ny; l.sry.v = 0f; l.sry.to = 0f; l.sry.k = 220f
    l.ssc.x = l.sc; l.ssc.v = 0f; l.ssc.to = 1f; l.ssc.k = 230f
    l.sm.x = l.m; l.sm.v = 0f; l.sm.to = 1f; l.sm.k = 150f; l.sm.z = .8f
}
