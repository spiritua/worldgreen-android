package com.worldgreen.app.ui.motion

import com.worldgreen.app.ui.scrollnudge.rememberNudgeController
import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import com.worldgreen.app.ui.scrollnudge.NudgeWeight
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** Carte du carrousel Herbier (contenu fourni par l'écran). */
data class HerbariumCard(val id: String, val name: String, val scientific: String)

@Stable
private class HerbariumState(val n: Int) {
    val p = Spr(0f, 150f, .75f)
    val mode = Spr(0f, 120f, .55f)
    val wl = Spr(0f)
    val wr = Spr(0f)
    val f = Array(n) { Spr(0f, 180f, .5f) }
    val lift = Array(n) { Spr(0f, 260f, .4f) }
    var dragging = false
    var t = 0f
    val wake = mutableIntStateOf(0)
    val frame = mutableIntStateOf(0)
    val modeTarget = mutableIntStateOf(0)

    fun kick() { wake.intValue++ }

    fun step(dt: Float, calm: Boolean, ix: Float): Boolean {
        t += dt
        if (!dragging) p.step(dt, if (calm) 260f else 150f, if (calm) 1f else .62f)
        mode.step(dt, if (calm) 260f else 120f, if (calm) 1f else .5f)
        val gap = 1f
        val tgt = clampF(p.x, 0f, (n - 1).toFloat()) * gap
        val dir = sign(tgt - (wl.x + wr.x) / 2f).let { if (it == 0f) 1f else it }
        wl.to = tgt; wr.to = tgt
        wl.step(dt, if (dir < 0f) 900f else 150f, .8f)
        wr.step(dt, if (dir > 0f) 900f else 150f, .8f)
        var moving = dragging || !p.settled(.001f) || !mode.settled(.002f) || !wl.settled(.002f) || !wr.settled(.002f)
        val act = activeIndex()
        for (i in 0 until n) {
            val c = f[i]
            val k = 110f + 90f * (Noise.n3(i * .43f, t * .4f, 0f) * .5f + .5f)
            c.to = p.x
            c.step(dt, if (calm) 400f else k, if (calm) 1f else .42f + .15f * Noise.n3(i.toFloat(), t * .3f, 2f))
            val l = lift[i]
            l.to = if (i == act && !dragging) 1f else 0f
            l.step(dt, 260f, if (calm) 1f else .38f)
            if (!c.settled(.002f) || !l.settled(.004f)) moving = true
        }
        frame.intValue++
        return moving
    }

    fun activeIndex(): Int = clampF(p.x, 0f, (n - 1).toFloat()).roundToInt()
}

/**
 * Signature 9 — carrousel « Herbier » : cartes de plantes posées sur un grand arc ou en éventail de tarot,
 * pilotées au doigt (chaque carte suit avec son propre ressort), pagination « worm » (la tête est raide,
 * la queue traîne). Toucher la carte active ouvre la fiche. Rien ne tourne au repos.
 */
@Composable
fun HerbariumCarousel(
    cards: List<HerbariumCard>,
    photo: @Composable (id: String, modifier: Modifier) -> Unit,
    onOpen: (String) -> Unit,
    title: String,
    arcLabel: String,
    tarotLabel: String,
    openLabel: (String) -> String,
    modifier: Modifier = Modifier,
) {
    if (cards.isEmpty()) return
    val motion = LocalMotion.current
    val cs = MaterialTheme.colorScheme
    val n = cards.size
    val st = remember(n) { HerbariumState(n) }
    val calm = motion.calm
    val ix = if (calm) 0f else motion.ix
    val open by rememberUpdatedState(onOpen)
    val list by rememberUpdatedState(cards)
    LaunchedEffect(st, calm, ix) {
        while (true) {
            var last = -1L
            var moving = true
            while (moving) {
                moving = withFrameNanos { now ->
                    val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                    last = now
                    st.step(dt, calm, ix)
                }
            }
            snapshotFlow { st.wake.intValue }.drop(1).first()
        }
    }
    val active by remember(st) { derivedStateOf { st.frame.intValue; st.activeIndex() } }
    // Bouton de défilement : carte suivante / précédente (cible = destination du ressort, pas la position).
    val nudge = rememberNudgeController(canBack = active > 0, canForward = active < n - 1) { dir ->
        val from = st.p.to.roundToInt().coerceIn(0, n - 1)
        val next = (from + dir).coerceIn(0, n - 1)
        if (next != from) { st.p.to = next.toFloat(); st.kick() }
        next != from
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 0.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            val chipColors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = cs.secondaryContainer,
                selectedLabelColor = cs.onSecondaryContainer,
            )
            listOf(arcLabel, tarotLabel).forEachIndexed { m, label ->
                FilterChip(
                    selected = st.modeTarget.intValue == m,
                    onClick = { st.modeTarget.intValue = m; st.mode.to = m.toFloat(); st.kick() },
                    label = { Text(label, fontSize = 12.sp) },
                    shape = RoundedCornerShape(8.dp),
                    colors = chipColors,
                    modifier = Modifier.padding(start = 6.dp).height(30.dp),
                )
            }
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(214.dp)
                .horizontalNudgeTarget(nudge, NudgeWeight.GALLERY)
                .semantics {
                    role = Role.Button
                    contentDescription = openLabel(list[active].name)
                    onClick { open(list[active].id); true }
                    scrollBy { x, _ ->
                        val next = (st.activeIndex() + if (x > 0f) 1 else -1).coerceIn(0, n - 1)
                        st.p.to = next.toFloat(); st.kick(); true
                    }
                }
                .pointerInput(st, n) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val vt = VelocityTracker()
                        vt.addPosition(down.uptimeMillis, down.position)
                        val p0 = st.p.x
                        var dragging = false
                        var dx = 0f
                        var dy = 0f
                        val unit = mix(150f, 95f, st.mode.x) * (size.width / 412f)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                if (dragging) {
                                    ch.consume()
                                    vt.addPosition(ch.uptimeMillis, ch.position)
                                    val v = -vt.calculateVelocity().x / unit
                                    val target = (st.p.x + v * .22f).roundToInt().coerceIn(0, n - 1)
                                    st.dragging = false
                                    st.p.to = target.toFloat()
                                    st.p.v = v.coerceIn(-12f, 12f)
                                    st.kick()
                                } else if (abs(dx) < slop && abs(dy) < slop) {
                                    // Toucher : carte active au centre → fiche ; sinon on y va.
                                    val cx = size.width / 2f
                                    val half = 70.dp.toPx()
                                    val a = st.activeIndex()
                                    if (abs(down.position.x - cx) < half) open(list[a].id)
                                    else {
                                        st.p.to = (a + if (down.position.x > cx) 1 else -1).coerceIn(0, n - 1).toFloat()
                                        st.kick()
                                    }
                                    ch.consume()
                                }
                                break
                            }
                            val d = ch.positionChange()
                            dx += d.x; dy += d.y
                            vt.addPosition(ch.uptimeMillis, ch.position)
                            if (!dragging) {
                                if (abs(dx) > slop && abs(dx) > abs(dy)) { dragging = true; st.dragging = true }
                                else if (abs(dy) > slop) break // geste vertical : la grille défile
                            }
                            if (dragging) {
                                ch.consume()
                                var np = p0 - dx / unit
                                if (np < 0f) np *= .35f
                                val maxP = (n - 1).toFloat()
                                if (np > maxP) np = maxP + (np - maxP) * .35f
                                val prev = st.p.x
                                st.p.x = np; st.p.to = np
                                st.p.v = 0f
                                if (prev != np) st.kick()
                            }
                        }
                        if (st.dragging) { st.dragging = false; st.p.to = st.activeIndex().toFloat(); st.kick() }
                    }
                },
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val s = wPx / 412f
            val density = LocalDensity.current.density
            val cardW = 124.dp
            val cardH = 168.dp
            for (i in 0 until n) {
                val card = cards[i]
                val z by remember(st, i) { derivedStateOf { st.frame.intValue; 100f - abs(i - st.f[i].x) * 10f } }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .zIndex(z.roundToInt().toFloat())
                        .size(cardW, cardH)
                        .graphicsLayer {
                            st.frame.intValue
                            val c = st.f[i]
                            val d = i - c.x
                            val ad = abs(d)
                            val vel = c.v
                            val m = st.mode.x
                            val aA = d * 13f * PI.toFloat() / 180f
                            val ra = 1080f * s
                            val ax = ra * sin(aA)
                            val ay = ra * (1f - cos(aA))
                            val aT = d * 8.5f * PI.toFloat() / 180f
                            val rt = 640f * s
                            val tx = rt * sin(aT)
                            val ty = rt * (1f - cos(aT)) + min(ad, 4f) * 14f * s
                            val liftV = st.lift[i].x
                            translationX = mix(ax, tx, m)
                            translationY = 22f * s + mix(ay, ty, m) - liftV * 10f * s -
                                (if (ad < .5f) (1f - ad * 2f) * m * 12f * s else 0f)
                            rotationZ = mix(d * 13f, d * 8.5f, m)
                            val sc = mix(1f - min(ad, 3f) * .07f, 1f - min(ad, 4f) * .035f, m) * (1f + liftV * .05f)
                            scaleX = sc; scaleY = sc
                            rotationY = clampF(-vel * 7f * ix, -38f, 38f) + d * mix(-12f, 0f, m) * min(1f, ix + .2f)
                            rotationX = clampF(abs(vel) * 2.5f * ix, 0f, 18f) * (Noise.n3(i.toFloat(), st.t, 1f) * .5f + .5f)
                            alpha = clamp01(4.6f - ad)
                            cameraDistance = 12f * density
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
                        },
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.fillMaxWidth().height(118.dp).clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                                .graphicsLayer {
                                    st.frame.intValue
                                    val d = i - st.f[i].x
                                    translationX = clampF(d * -18f, -24f, 24f) * density
                                    scaleX = 1.12f; scaleY = 1.12f
                                },
                        ) { photo(card.id, Modifier.fillMaxSize()) }
                        // Reflet qui glisse pendant le mouvement.
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                st.frame.intValue
                                val c = st.f[i]
                                val d = i - c.x
                                translationX = (d * -.6f - c.v * .08f) * size.width
                                alpha = clamp01(abs(c.v) * .3f) * min(1f, ix)
                            }.background(
                                Brush.linearGradient(
                                    listOf(Color.Transparent, Color.White.copy(alpha = .28f), Color.Transparent),
                                    start = Offset.Zero, end = Offset(220f, 260f),
                                ),
                            ),
                        )
                        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(card.name, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                card.scientific, fontSize = 11.sp, lineHeight = 15.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                            )
                        }
                    }
                }
            }
        }
        // Nom de la carte active + pagination « worm ».
        AnimatedContent(
            targetState = active,
            transitionSpec = {
                (fadeIn(tween(if (calm) 120 else 320)) + slideInVertically(tween(if (calm) 120 else 320)) { if (calm) 0 else it / 3 }) togetherWith
                    fadeOut(tween(90))
            },
            label = "herbActive",
            modifier = Modifier.fillMaxWidth(),
        ) { a ->
            Text(
                cards.getOrNull(a)?.name.orEmpty(),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val dotColor = cs.outlineVariant
        val worm = cs.primary
        Canvas(Modifier.fillMaxWidth().height(14.dp).padding(top = 4.dp)) {
            st.frame.intValue
            val gap = 14.dp.toPx()
            val r = 3.dp.toPx()
            val total = (n - 1) * gap
            val x0 = (size.width - total) / 2f
            val cy = size.height / 2f
            for (k in 0 until n) drawCircle(dotColor, r, Offset(x0 + k * gap, cy))
            val l = min(st.wl.x, st.wr.x) * gap
            val rr = max(st.wl.x, st.wr.x) * gap
            drawRoundRect(
                worm, topLeft = Offset(x0 + l - r - 1f, cy - r - 1f),
                size = Size(rr - l + 2f * r + 2f, 2f * r + 2f), cornerRadius = CornerRadius(r + 1f),
            )
        }
    }
}
