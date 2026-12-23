package com.worldgreen.app.ui.scrollnudge

import android.os.SystemClock
import android.view.ViewTreeObserver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.domain.NudgePlace
import com.worldgreen.app.domain.NudgeSpot
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.clamp01
import com.worldgreen.app.ui.motion.mix
import com.worldgreen.app.ui.motion.sstep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/*
 * Bouton de défilement horizontal : un joystick rond au bord de l'écran (gauche ou droite, ~42 % de la hauteur).
 * Il ne recouvre ni élément cliquable ni texte : il se décale un peu, ou se range dans la marge du bord (domain/NudgePlace).
 * Rangé, un toucher le fait sortir quelques secondes.
 * Glisser → un élément ; maintenir → défilement continu. Double tap → disparaît comme une goutte d'eau.
 * Congédié : un tap libre sur une moitié de l'écran le fait se lever comme le soleil, de ce côté seulement.
 */

private const val HOLD_DELAY_MS = 350L
private const val REPEAT_MS = 280L
private const val DROP_MS = 980
private const val SUN_MS = 1150
/** Sorti de la marge par un toucher, il y retourne après ce délai sans contact. */
private const val OUT_MS = 3500L
private const val SCAN_MS = 180L

/** Partie visible du bouton rangé : tient dans la marge des écrans (16 dp). */
private val TUCKED = 13.dp

private enum class Phase { IDLE, DROP, SUN }

@Stable
private class NudgeUi {
    var phase by mutableStateOf(Phase.IDLE)
    /** Direction poussée : -1, 0, +1. */
    var push by mutableIntStateOf(0)
    var pressed by mutableStateOf(false)
    /** Décalage du bouton sous le doigt (px). */
    var drag by mutableFloatStateOf(0f)
    val knob = Animatable(0f)
    val shake = Animatable(0f)
    val presence = Animatable(0f)
    val drop = Animatable(0f)
    val sun = Animatable(0f)
    var lastTapUp = 0L
    /** Place libre trouvée ; null : aucune, le bouton n'est pas montré. */
    var spot by mutableStateOf<NudgeSpot?>(null)
    /** Sorti de la marge à la demande. */
    var out by mutableStateOf(false)
    /** 0 = entier, 1 = rangé dans la marge. */
    val tuck = Animatable(1f)
}

/**
 * Hôte à placer à la racine de l'appli (autour du NavHost) : fournit le registre des zones,
 * observe les taps libres et dessine le bouton par-dessus le contenu.
 */
@Composable
fun ScrollNudgeScope(content: @Composable () -> Unit) {
    val host = remember { ScrollNudgeHost() }
    val ui = remember { NudgeUi() }
    var side by rememberSaveable { mutableIntStateOf(1) }
    var dismissed by rememberSaveable { mutableStateOf(false) }
    val calm = LocalMotion.current.calm
    val scope = rememberCoroutineScope()
    val minVis = with(LocalDensity.current) { 48.dp.toPx() }
    val active by remember(host) { derivedStateOf { if (host.isSuppressed) null else host.pick(minVis) } }

    // Place du bouton : relue après chaque dessin de l'écran (au plus toutes les 180 ms), rien au repos.
    val view = LocalView.current
    val density = LocalDensity.current
    val sideNow by rememberUpdatedState(side)
    val dirty = remember { Channel<Unit>(Channel.CONFLATED) }
    DisposableEffect(view) {
        val l = ViewTreeObserver.OnPreDrawListener { dirty.trySend(Unit); true }
        view.viewTreeObserver.addOnPreDrawListener(l)
        onDispose { view.viewTreeObserver.removeOnPreDrawListener(l) }
    }
    LaunchedEffect(view, density, side) {
        var free = 0
        dirty.trySend(Unit)
        for (signal in dirty) {
            // Sous le doigt ou sorti à la demande, il ne bouge pas.
            if (!ui.pressed && !ui.out && ui.phase == Phase.IDLE && !dismissed) {
                val t = active
                val size = host.rootSize
                val w = size.width.toFloat()
                val band = with(density) { 84.dp.toPx() }
                val blocks = if (t == null) null else runCatching {
                    if (sideNow < 0) scanBlocks(view, 0f, band, t) else scanBlocks(view, w - band, w, t)
                }.getOrNull()
                if (blocks != null) with(density) {
                    val found = NudgePlace.find(w, size.height.toFloat(), sideNow, 34.dp.toPx(), 46.dp.toPx(), TUCKED.toPx(), 26.dp.toPx(), 8.dp.toPx(), blocks)
                    // Il se range tout de suite, mais ne ressort que si la place reste libre à la lecture suivante.
                    val back = found?.full == true && ui.spot?.full != true
                    if (back && free == 0) { free = 1; dirty.trySend(Unit) } else { free = 0; if (ui.spot != found) ui.spot = found }
                }
            }
            delay(SCAN_MS)
        }
    }

    CompositionLocalProvider(LocalScrollNudge provides host) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged { host.rootSize = it }
                .observeFreeTaps { pos ->
                    if (dismissed && ui.phase == Phase.IDLE && active != null) {
                        side = if (pos.x < host.rootSize.width / 2f) -1 else 1
                        ui.phase = Phase.SUN
                        dismissed = false
                        scope.launch { ui.rise(calm) }
                    }
                },
        ) {
            content()
            ScrollNudgeOverlay(
                host = host,
                active = active,
                side = side,
                dismissed = dismissed,
                ui = ui,
                calm = calm,
                onDismiss = { dismissed = true },
            )
        }
    }
}

private suspend fun NudgeUi.rise(calm: Boolean) {
    phase = Phase.SUN
    if (calm) {
        sun.snapTo(1f)
        presence.snapTo(0f)
        presence.animateTo(1f, tween(220))
    } else {
        sun.snapTo(0f)
        presence.snapTo(1f)
        sun.animateTo(1f, tween(SUN_MS, easing = LinearEasing))
    }
    phase = Phase.IDLE
    sun.snapTo(0f)
}

private suspend fun NudgeUi.dropAway(calm: Boolean, onDone: () -> Unit) {
    phase = Phase.DROP
    if (calm) {
        presence.animateTo(0f, tween(200))
    } else {
        drop.snapTo(0f)
        drop.animateTo(1f, tween(DROP_MS, easing = LinearEasing))
    }
    presence.snapTo(0f)
    onDone()
    phase = Phase.IDLE
    drop.snapTo(0f)
}

/**
 * Observe les taps « libres » sans rien voler aux enfants : le doigt est suivi au passage Final ;
 * un tap consommé (bouton, photo, carte…), un glissement ou un multi-touch est ignoré.
 */
@Composable
private fun Modifier.observeFreeTaps(onTap: (Offset) -> Unit): Modifier {
    val cb by rememberUpdatedState(onTap)
    return pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        val maxMs = viewConfiguration.longPressTimeoutMillis
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var valid = true
            var up: PointerInputChange? = null
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Final)
                if (ev.changes.count { it.pressed } > 1) valid = false
                val ch = ev.changes.firstOrNull { it.id == down.id }
                if (ch == null) { valid = false; break }
                if (ch.isConsumed) valid = false
                if ((ch.position - down.position).getDistance() > slop) valid = false
                if (!ch.pressed) { up = ch; break }
            }
            val u = up
            if (valid && u != null && u.uptimeMillis - down.uptimeMillis < maxMs) cb(u.position)
        }
    }
}

@Composable
private fun ScrollNudgeOverlay(
    host: ScrollNudgeHost,
    active: NudgeTarget?,
    side: Int,
    dismissed: Boolean,
    ui: NudgeUi,
    calm: Boolean,
    onDismiss: () -> Unit,
) {
    val size = host.rootSize
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme

    val r = with(density) { 28.dp.toPx() }
    val margin = with(density) { 18.dp.toPx() }
    val travel = with(density) { 28.dp.toPx() }
    val threshold = with(density) { 24.dp.toPx() }
    val pad = with(density) { 6.dp.toPx() }
    val shakeV = with(density) { 520.dp.toPx() }

    val spot = ui.spot
    val showWanted = active != null && !dismissed && spot != null
    val tucked = spot?.full == false && !ui.out
    LaunchedEffect(tucked) { if (calm) ui.tuck.snapTo(if (tucked) 1f else 0f) else ui.tuck.animateTo(if (tucked) 1f else 0f, tween(200, easing = FastOutSlowInEasing)) }
    // Retour dans la marge après quelques secondes sans contact.
    LaunchedEffect(ui.out, ui.pressed) { if (ui.out && !ui.pressed) { delay(OUT_MS); ui.out = false } }
    LaunchedEffect(active) { if (active == null) ui.out = false }
    LaunchedEffect(showWanted, ui.phase) {
        if (ui.phase != Phase.IDLE) return@LaunchedEffect
        ui.presence.animateTo(
            if (showWanted) 1f else 0f,
            tween(if (showWanted) 320 else 260, easing = FastOutSlowInEasing),
        )
    }

    val activeNow by rememberUpdatedState(active)
    val stepOnce: suspend (Int) -> Boolean = step@{ d ->
        val c = activeNow?.controller ?: return@step false
        val moved = try {
            c.step(d)
        } catch (e: CancellationException) {
            // Animation de la liste interrompue (le doigt a repris la main) : on continue.
            if (!currentCoroutineContext().isActive) throw e
            true
        }
        if (moved) {
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        } else {
            haptic.performHapticFeedback(HapticFeedbackType.Reject)
            scope.launch {
                ui.shake.snapTo(0f)
                ui.shake.animateTo(0f, spring(dampingRatio = .28f, stiffness = 900f), initialVelocity = d * shakeV)
            }
        }
        moved
    }
    val stepRef by rememberUpdatedState(stepOnce)

    // Moteur : un cran dès que le seuil est franchi, puis un cran toutes les 280 ms après 350 ms de maintien.
    LaunchedEffect(ui) {
        while (true) {
            val d = snapshotFlow { ui.push }.first { it != 0 }
            var wait = HOLD_DELAY_MS
            while (ui.push == d) {
                val t0 = SystemClock.uptimeMillis()
                if (!stepRef(d)) {
                    snapshotFlow { ui.push }.first { it != d } // bout atteint : on attend le relâchement
                    break
                }
                val left = wait - (SystemClock.uptimeMillis() - t0)
                wait = REPEAT_MS
                if (left > 0) withTimeoutOrNull(left) { snapshotFlow { ui.push }.first { it != d } }
            }
        }
    }

    val dismiss: () -> Unit = {
        if (ui.phase == Phase.IDLE) {
            ui.push = 0
            ui.phase = Phase.DROP
            scope.launch { ui.dropAway(calm, onDismiss) }
        }
    }
    val dismissRef by rememberUpdatedState(dismiss)

    if (size.width <= 0 || size.height <= 0) return
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val full = if (side < 0) margin + r else w - margin - r
    // Rangé : le même rond, glissé hors de l'écran ; seule une languette reste dans la marge.
    val hidden = with(density) { if (side < 0) TUCKED.toPx() - r else w - TUCKED.toPx() + r }
    val cx = mix(full, hidden, ui.tuck.value)
    var lastY by remember { mutableFloatStateOf(0f) }
    if (spot != null) lastY = spot.y
    val yWanted = if (lastY > 0f) lastY else h * NudgePlace.PREFERRED
    val cy by animateFloatAsState(yWanted, spring(stiffness = 700f, dampingRatio = 1f), label = "nudgeY")
    val pressT by animateFloatAsState(if (ui.pressed) 1f else 0f, spring(stiffness = 600f), label = "nudgePress")

    val canBack = active?.controller?.canBack ?: false
    val canFwd = active?.controller?.canForward ?: false
    val body = lerp(cs.surfaceContainerHigh, cs.primaryContainer, .55f)
    val onBody = cs.onPrimaryContainer
    val rim = cs.primary
    val water = lerp(body, cs.primary, .55f)
    val sunColor = Color(0xFFFFC76A)
    val fall = minOf(with(density) { 140.dp.toPx() }, h * .2f)
    val dp1 = density.density

    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val presence = ui.presence.value
            when (ui.phase) {
                Phase.DROP -> if (!calm) drawWaterDrop(ui.drop.value, cx, cy, r, body, water, onBody, fall, dp1)
                else drawButton(cx, cy, r, 1f, 0f, 0f, presence, canBack, canFwd, 0, body, onBody, rim, travel, dp1)
                Phase.SUN -> drawSunRise(ui.sun.value, side, w, cx, cy, r, presence, canBack, canFwd, body, onBody, rim, sunColor, travel, dp1)
                Phase.IDLE -> if (presence > .001f) {
                    val knob = (if (ui.pressed) ui.drag else ui.knob.value) + ui.shake.value
                    val tuck = ui.tuck.value
                    drawButton(cx, cy, r, 1f, knob * (1f - tuck), pressT * (1f - tuck), presence, canBack, canFwd, ui.push, body, onBody, rim, travel, dp1, chevronAlpha = 1f - tuck)
                    if (tuck > .01f) {
                        // Petit chevron vers l'intérieur : « tirez-moi ».
                        val x = if (side < 0) 6f * dp1 else w - 6f * dp1
                        drawChevron(x, cy, -side, 4.5f * dp1, onBody.copy(alpha = tuck * presence), 2f * dp1)
                    }
                }
            }
        },
    )

    // Zone de toucher (et d'accessibilité) : seulement quand le bouton est vraiment là.
    if (ui.phase == Phase.IDLE && showWanted) {
        val cd = stringResource(R.string.nudge_cd)
        val next = stringResource(R.string.nudge_next)
        val prev = stringResource(R.string.nudge_prev)
        val hide = stringResource(R.string.nudge_hide)
        if (tucked) {
            val halfH = 26.dp
            Box(
                Modifier
                    .offset { IntOffset(if (side < 0) 0 else (w - TUCKED.toPx()).roundToInt(), (cy - halfH.toPx()).roundToInt()) }
                    .size(TUCKED, halfH * 2)
                    .systemGestureExclusion()
                    .semantics {
                        contentDescription = cd
                        role = Role.Button
                        customActions = listOf(
                            CustomAccessibilityAction(next) { scope.launch { stepRef(1) }; true },
                            CustomAccessibilityAction(prev) { scope.launch { stepRef(-1) }; true },
                            CustomAccessibilityAction(hide) { dismissRef(); true },
                        )
                    }
                    .pointerInput(ui) {
                        awaitEachGesture {
                            awaitFirstDown().consume()
                            ui.lastTapUp = 0L
                            ui.out = true
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    },
            )
            return
        }
        val boxPx = 2 * (r + pad)
        Box(
            Modifier
                .offset { IntOffset((cx - r - pad).roundToInt(), (cy - r - pad).roundToInt()) }
                .size(with(density) { boxPx.toDp() })
                .semantics {
                    contentDescription = cd
                    role = Role.Button
                    customActions = listOf(
                        CustomAccessibilityAction(next) { scope.launch { stepRef(1) }; true },
                        CustomAccessibilityAction(prev) { scope.launch { stepRef(-1) }; true },
                        CustomAccessibilityAction(hide) { dismissRef(); true },
                    )
                }
                .pointerInput(ui) {
                    val slop = viewConfiguration.touchSlop
                    val doubleMs = viewConfiguration.doubleTapTimeoutMillis
                    val longMs = viewConfiguration.longPressTimeoutMillis
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        ui.drag = 0f
                        ui.pressed = true
                        var dx = 0f
                        var moved = false
                        var up: PointerInputChange? = null
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) { ch.consume(); up = ch; break }
                            dx += ch.positionChange().x
                            ch.consume()
                            if (abs(dx) > slop || abs(ch.position.y - down.position.y) > slop) moved = true
                            // Course limitée, élastique.
                            ui.drag = travel * tanh(dx / travel)
                            val cur = ui.push
                            ui.push = when {
                                dx > threshold -> 1
                                dx < -threshold -> -1
                                cur == 1 && dx > threshold * .65f -> 1   // hystérésis
                                cur == -1 && dx < -threshold * .65f -> -1
                                else -> 0
                            }
                        }
                        ui.push = 0
                        val from = ui.drag
                        ui.pressed = false
                        scope.launch {
                            ui.knob.snapTo(from)
                            ui.knob.animateTo(0f, spring(dampingRatio = .42f, stiffness = 520f))
                        }
                        val u = up
                        if (u != null && !moved && u.uptimeMillis - down.uptimeMillis < longMs) {
                            if (ui.lastTapUp != 0L && down.uptimeMillis - ui.lastTapUp < doubleMs) {
                                ui.lastTapUp = 0L
                                dismissRef()
                            } else {
                                ui.lastTapUp = u.uptimeMillis
                            }
                        }
                    }
                },
        )
    }
}

/* ---------------------------------------------------------------- dessin */

private fun easeOut(t: Float): Float = 1f - (1f - clamp01(t)).pow(3)

private fun easeInOut(t0: Float): Float {
    val t = clamp01(t0)
    return if (t < .5f) 4f * t * t * t else 1f - (-2f * t + 2f).pow(3) / 2f
}

private fun backOut(t0: Float): Float {
    val t = clamp01(t0) - 1f
    val c1 = 1.70158f
    return 1f + (c1 + 1f) * t * t * t + c1 * t * t
}

private fun DrawScope.drawButton(
    cx: Float, cy: Float, r0: Float, scale: Float, knob: Float, pressT: Float, alpha: Float,
    canBack: Boolean, canFwd: Boolean, push: Int,
    body: Color, onBody: Color, rim: Color, travel: Float, dp: Float,
    chevronAlpha: Float = 1f,
) {
    if (alpha <= .001f) return
    val r = r0 * scale * (1f - .06f * pressT)
    val kx = cx + knob
    // Rail du joystick, visible pendant l'appui.
    if (pressT > .01f) {
        val th = r * .74f
        drawRoundRect(
            color = rim.copy(alpha = .10f * pressT * alpha),
            topLeft = Offset(cx - travel - th, cy - th),
            size = Size(2f * (travel + th), 2f * th),
            cornerRadius = CornerRadius(th),
        )
    }
    // Ombre légère (deux halos).
    drawCircle(Color.Black.copy(alpha = .07f * alpha), r + 5f * dp, Offset(kx, cy + 3.5f * dp))
    drawCircle(Color.Black.copy(alpha = .10f * alpha), r + 1.5f * dp, Offset(kx, cy + 1.8f * dp))
    // Corps « verre » + reflet + liseré.
    drawCircle(body.copy(alpha = .92f * alpha), r, Offset(kx, cy))
    drawCircle(
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = .30f * alpha), Color.Transparent),
            startY = cy - r, endY = cy + r * .1f,
        ),
        r * .9f, Offset(kx, cy - r * .06f),
    )
    drawCircle(rim.copy(alpha = .38f * alpha), r, Offset(kx, cy), style = Stroke(1.2f * dp))
    // Chevrons ‹ ›, celui de la direction poussée s'avance.
    val s = r * .2f
    val aBack = (if (canBack) 1f else .28f) * alpha * chevronAlpha
    val aFwd = (if (canFwd) 1f else .28f) * alpha * chevronAlpha
    drawChevron(kx - r * .36f - (if (push < 0) r * .06f else 0f), cy, -1, s, onBody.copy(alpha = aBack), 2.2f * dp)
    drawChevron(kx + r * .36f + (if (push > 0) r * .06f else 0f), cy, 1, s, onBody.copy(alpha = aFwd), 2.2f * dp)
}

private fun DrawScope.drawChevron(x: Float, y: Float, dir: Int, s: Float, color: Color, stroke: Float) {
    if (color.alpha <= .001f) return
    val p = Path().apply {
        moveTo(x - dir * s * .5f, y - s)
        lineTo(x + dir * s * .5f, y)
        lineTo(x - dir * s * .5f, y + s)
    }
    drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Deux cercles reliés par un col qui se pince (goutte qui se forme sous le bouton). */
private fun DrawScope.drawBlob(cx: Float, y1: Float, r1: Float, y2: Float, r2: Float, neck: Float, color: Color) {
    if (r1 > .5f) drawCircle(color, r1, Offset(cx, y1))
    drawCircle(color, r2, Offset(cx, y2))
    if (neck > .3f && r1 > .5f) {
        val yA = y1 + r1 * .55f
        val xA = r1 * .83f
        val yB = y2 - r2 * .55f
        val xB = r2 * .83f
        val ym = (yA + yB) / 2f
        val p = Path().apply {
            moveTo(cx - xA, yA)
            cubicTo(cx - neck, ym, cx - neck, ym, cx - xB, yB)
            lineTo(cx + xB, yB)
            cubicTo(cx + neck, ym, cx + neck, ym, cx + xA, yA)
            close()
        }
        drawPath(p, color)
    }
}

/** Goutte qui tombe : pointe en haut, ventre rond en bas. */
private fun DrawScope.drawTeardrop(cx: Float, y: Float, r: Float, tail: Float, color: Color) {
    val p = Path().apply {
        moveTo(cx, y - r - tail)
        cubicTo(cx + r * .25f, y - r - tail * .45f, cx + r, y - r * .75f, cx + r, y)
        arcTo(Rect(cx - r, y - r, cx + r, y + r), 0f, 180f, false)
        cubicTo(cx - r, y - r * .75f, cx - r * .25f, y - r - tail * .45f, cx, y - r - tail)
        close()
    }
    drawPath(p, color)
    drawOval(
        Color.White.copy(alpha = .35f * color.alpha),
        topLeft = Offset(cx - r * .55f, y - r * .45f),
        size = Size(r * .32f, r * .5f),
    )
}

/**
 * Goutte d'eau (double tap) : le bouton s'étire vers le bas, le col se pince, la goutte se détache,
 * tombe en accélérant puis s'écrase en petite onde concentrique qui s'efface.
 */
private fun DrawScope.drawWaterDrop(
    u: Float, cx: Float, cy: Float, r: Float, body: Color, water: Color, onBody: Color, fall: Float, dp: Float,
) {
    val detachY = cy + r * 1.38f
    when {
        u < .30f -> {
            val e = easeInOut(u / .30f)
            val col = lerp(body, water, e)
            val r1 = r * (1f - .25f * e)
            val y1 = cy - r * .08f * e
            val r2 = r * (.22f + .43f * e)
            val y2 = cy + r * (.25f + .95f * e)
            drawCircle(Color.Black.copy(alpha = .08f * (1f - e)), r1 + 2f * dp, Offset(cx, y1 + 2f * dp))
            drawBlob(cx, y1, r1, y2, r2, r * (.72f - .30f * e), col)
            // Reflet qui glisse vers le bas avec la matière.
            drawOval(
                Color.White.copy(alpha = .26f),
                topLeft = Offset(cx - r1 * .5f, y1 - r1 * .75f + r1 * .3f * e),
                size = Size(r1 * .55f, r1 * .35f),
            )
            val ca = 1f - clamp01(u / .12f)
            if (ca > 0f) {
                drawChevron(cx - r * .36f, cy, -1, r * .2f, onBody.copy(alpha = ca), 2.2f * dp)
                drawChevron(cx + r * .36f, cy, 1, r * .2f, onBody.copy(alpha = ca), 2.2f * dp)
            }
        }
        u < .42f -> {
            val p = (u - .30f) / .12f
            val r1 = r * .75f * (1f - p).pow(1.6f)
            val y1 = cy - r * .08f - r * .25f * p
            val y2 = cy + r * 1.2f + r * .18f * p
            drawBlob(cx, y1, r1, y2, r * .65f, r * .42f * (1f - p) * (1f - p), water.copy(alpha = water.alpha))
        }
        u < .80f -> {
            val p = (u - .42f) / .38f
            val y = detachY + fall * p * p
            drawTeardrop(cx, y, r * .6f * (1f - .08f * p), r * (.35f + .9f * p), water)
        }
        else -> {
            val p = (u - .80f) / .20f
            val yi = detachY + fall + r * .6f
            val fade = 1f - p
            // Flaque qui s'étale.
            val ww = r * 1.2f * (1f + 1.8f * easeOut(p))
            val hh = r * .5f * fade
            if (hh > .3f) drawOval(water.copy(alpha = water.alpha * fade.pow(1.5f)), Offset(cx - ww / 2f, yi - hh / 2f), Size(ww, hh))
            // Ondes concentriques (ellipses au sol).
            for (k in 0..1) {
                val q = clamp01((p - k * .18f) / (1f - k * .18f))
                if (q <= 0f) continue
                val rw = r * (.8f + 3.2f * easeOut(q))
                drawOval(
                    water.copy(alpha = .55f * (1f - q).pow(1.3f)),
                    topLeft = Offset(cx - rw, yi - rw * .32f),
                    size = Size(2f * rw, rw * .64f),
                    style = Stroke((1.8f * (1f - q) + .4f) * dp),
                )
            }
            // Gouttelettes qui rebondissent.
            for (j in 0 until 4) {
                val sx = (j - 1.5f) / 1.5f
                val x = cx + sx * r * 1.5f * easeOut(p)
                val y = yi - sin(PI.toFloat() * p) * r * (1.1f - .5f * abs(sx))
                val rad = 2.4f * dp * fade * (1f - .3f * abs(sx))
                if (rad > .3f) drawCircle(water.copy(alpha = fade), rad, Offset(x, y))
            }
        }
    }
}

/**
 * Lever de soleil : le bouton monte depuis le bord en arc, un halo chaud s'ouvre, de fins rayons
 * rayonnent puis se résorbent, et la teinte chaude se fond dans la couleur normale.
 */
private fun DrawScope.drawSunRise(
    u: Float, side: Int, w: Float, cx: Float, cy: Float, r: Float, presence: Float,
    canBack: Boolean, canFwd: Boolean, body: Color, onBody: Color, rim: Color, sunColor: Color, travel: Float, dp: Float,
) {
    val rp = clamp01(u / .62f)
    val rise = backOut(rp)
    val edgeX = if (side < 0) -r * .6f else w + r * .6f
    val x = mix(edgeX, cx, rise)
    val y = cy + 26f * dp * (1f - easeOut(rp)) - 6f * dp * sin(PI.toFloat() * rp)
    val scale = mix(.45f, 1f, rise)
    val c = Offset(x, y)

    // Halo qui s'ouvre puis se dissout.
    val halo = sstep(0f, .35f, u) * (1f - sstep(.55f, 1f, u))
    if (halo > .001f) {
        val hr = r * (1.2f + 2.2f * easeOut(u / .7f))
        drawCircle(
            Brush.radialGradient(
                listOf(sunColor.copy(alpha = .55f * halo), sunColor.copy(alpha = .18f * halo), Color.Transparent),
                center = c, radius = hr,
            ),
            hr, c,
        )
    }
    // Rayons fins, alternés longs / courts, qui tournent doucement.
    val ra = sstep(.12f, .38f, u) * (1f - sstep(.58f, .92f, u))
    if (ra > .001f) {
        val inner = r * scale * 1.18f
        val reach = r * (.35f + .9f * sstep(.12f, .55f, u) - .55f * sstep(.6f, .95f, u))
        val rot = .35f * u
        for (i in 0 until 12) {
            val a = rot + i * (2f * PI.toFloat() / 12f)
            val len = reach * (if (i % 2 == 0) 1f else .62f)
            if (len <= 0f) continue
            val ca = cos(a); val sa = sin(a)
            drawLine(
                sunColor.copy(alpha = .85f * ra),
                Offset(x + ca * inner, y + sa * inner),
                Offset(x + ca * (inner + len), y + sa * (inner + len)),
                strokeWidth = 1.6f * dp,
                cap = StrokeCap.Round,
            )
        }
    }
    val warm = 1f - sstep(.45f, 1f, u)
    val bodyNow = lerp(body, sunColor, .7f * warm)
    drawButton(
        x, y, r, scale, 0f, 0f, presence, canBack, canFwd, 0, bodyNow, onBody, rim, travel, dp,
        chevronAlpha = sstep(.35f, .8f, u),
    )
}
