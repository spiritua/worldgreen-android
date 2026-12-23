package com.worldgreen.app.ui.home

import com.worldgreen.app.ui.scrollnudge.LocalScrollNudge
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.DisposableEffect
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.worldgreen.app.R
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.GooShader
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.Spr
import com.worldgreen.app.ui.motion.clamp01
import com.worldgreen.app.ui.theme.Motion
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val OUT_UP = 0
private const val OUT_DRAG = 1
private const val OUT_LONG = 2
private const val LONG_PRESS_MS = 550L

/** Attend soit le relâchement (OUT_UP), soit un déplacement au-delà du seuil (OUT_DRAG). */
private suspend fun AwaitPointerEventScope.awaitSlopOrUp(id: PointerId, start: Offset, slop: Float): Int {
    while (true) {
        val ev: PointerEvent = awaitPointerEvent()
        val ch = ev.changes.firstOrNull { it.id == id } ?: return OUT_UP
        if (!ch.pressed) { ch.consume(); return OUT_UP }
        if ((ch.position - start).getDistance() > slop) return OUT_DRAG
    }
}

/** Forme du dévoilement : du rectangle de la loupe (p = 0) à la barre pleine largeur (p = 1). */
private class RevealShape(
    private val p: Float,
    private val fabLeft: Float,
    private val fabSize: Float,
    private val rStart: Float,
    private val rEnd: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val l = lerp(fabLeft, 0f, p)
        val r = lerp(fabLeft + fabSize, size.width, p)
        return Outline.Rounded(RoundRect(l, 0f, max(l + 1f, r), size.height, CornerRadius(lerp(rStart, rEnd, p))))
    }
}

/**
 * Loupe flottante de l'Accueil (prototype : .lensfab / .lensbar).
 * - glisser : déplace la loupe ; au relâchement elle s'aimante au bord gauche ou droit, la hauteur est mémorisée ;
 * - toucher : déploie la barre de recherche pleine largeur à la hauteur de la loupe ;
 * - appui long (si une recherche est en cours) : efface la recherche ;
 * - pastille : nombre de résultats quand une recherche est active et la barre fermée.
 * À placer par-dessus la zone de contenu (même taille), après celle-ci dans un Box.
 */
@Composable
fun FloatingLens(
    query: String,
    onQueryChange: (String) -> Unit,
    resultCount: Int,
    placeholder: String,
    initialLeft: Boolean,
    initialYDp: Float?,
    onSavePosition: (left: Boolean, yDp: Float) -> Unit,
    modifier: Modifier = Modifier,
    /** Ouvre les filtres avec la saisie en cours (bouton dans la barre déployée). */
    onFilters: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val clearedMsg = stringResource(R.string.lens_cleared)

    var open by rememberSaveable { mutableStateOf(false) }
    var left by rememberSaveable { mutableStateOf(initialLeft) }
    /** Hauteur mémorisée en dp ; < 0 = position par défaut (en bas). */
    var yDp by rememberSaveable { mutableFloatStateOf(initialYDp ?: -1f) }
    var pressed by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    val hasQuery by rememberUpdatedState(query.isNotEmpty())
    val clear by rememberUpdatedState {
        onQueryChange("")
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        Toast.makeText(context, clearedMsg, Toast.LENGTH_SHORT).show()
    }

    BackHandler(enabled = open) { open = false }

    // Partie de la zone recouverte par le clavier (affichage bord à bord : rien n'est redimensionné).
    var overlayBottomInWindow by remember { mutableFloatStateOf(0f) }
    var windowHeight by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density).toFloat()

    // Bouton de défilement horizontal : il évite la loupe et se cache quand la recherche est ouverte.
    val nudge = LocalScrollNudge.current
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(nudge) { onDispose { nudge?.clear(NUDGE_KEY) } }

    // Taille réelle, relue à chaque mise en page. BoxWithConstraints gardait la hauteur d'avant quand la bannière publicitaire
    // arrivait (écran sous SharedTransitionLayout) : la loupe restait cachée derrière elle.
    var area by remember { mutableStateOf(IntSize.Zero) }
    Box(
        modifier.onSizeChanged { area = it }.onGloballyPositioned { c ->
            originInRoot = c.positionInRoot()
            overlayBottomInWindow = c.boundsInWindow().bottom
            windowHeight = c.findRootCoordinates().size.height.toFloat()
        },
    ) {
        if (area == IntSize.Zero) return@Box
        val wPx = area.width.toFloat()
        val hPx = area.height.toFloat()
        val fab = with(density) { 56.dp.toPx() }
        val edge = with(density) { 16.dp.toPx() }
        val minX = with(density) { 8.dp.toPx() }
        val top = with(density) { 6.dp.toPx() }
        val bot = max(top, hPx - fab - with(density) { 12.dp.toPx() })
        fun xFor(l: Boolean) = if (l) edge else wPx - fab - edge
        fun yTarget(): Float = if (yDp < 0f) max(top, bot - with(density) { 8.dp.toPx() })
        else (yDp * density.density).coerceIn(top, bot)

        val pos = remember { Animatable(Offset(xFor(left), yTarget()), Offset.VectorConverter) }
        // Réajuste après un changement de taille (rotation, bannière chargée…).
        LaunchedEffect(wPx, hPx) { if (!dragging) pos.snapTo(Offset(xFor(left), yTarget())) }
        if (nudge != null) {
            LaunchedEffect(nudge) {
                snapshotFlow { Triple(pos.value, originInRoot, open) }.collect { (p, o, op) ->
                    nudge.setAvoid(NUDGE_KEY, Rect(o + p, Size(fab, fab)))
                    nudge.setSuppressed(NUDGE_KEY, op)
                }
            }
        }

        val ring = remember { Animatable(0f) }
        LaunchedEffect(holding) {
            if (holding) { ring.snapTo(0f); ring.animateTo(1f, tween(LONG_PRESS_MS.toInt(), easing = LinearEasing)) } else ring.snapTo(0f)
        }
        val scale by animateFloatAsState(
            when { open -> .6f; dragging -> 1.08f; pressed -> .94f; else -> 1f },
            spring(stiffness = 700f), label = "lensScale",
        )
        val fabAlpha by animateFloatAsState(if (open) 0f else 1f, tween(160), label = "lensAlpha")
        val reveal = remember { Animatable(0f) }

        /* ---------- Signature 5 : goutte visqueuse (metaballs AGSL) ----------
         * Le corps de la loupe et la barre qui se déploie sont dessinés par un seul champ de distance :
         * des gouttelettes suivent la loupe sur ressorts (traînée visqueuse quand on la déplace), la loupe
         * « coule » en barre de recherche. Repli (Android ≤ 12 ou animations réduites) : formes actuelles. */
        val motion = LocalMotion.current
        val gooWanted = motion.shaders && Build.VERSION.SDK_INT >= 33
        // Shader refusé par le pilote : repli silencieux sur les formes actuelles (jamais de plantage).
        val gooFx = remember(gooWanted) {
            if (gooWanted && Build.VERSION.SDK_INT >= 33) runCatching { GooShader() }.getOrNull() else null
        }
        val goo = gooFx != null
        val chainX = remember { arrayOf(Spr(), Spr(), Spr(), Spr()) }
        val chainY = remember { arrayOf(Spr(), Spr(), Spr(), Spr()) }
        val gooTick = remember { mutableIntStateOf(0) }
        val gooClock = remember { FloatArray(1) }
        val gooBarY = remember { FloatArray(1) }
        val r0 = remember { floatArrayOf(20f, 16f, 12f, 8f) }
        if (goo) {
            LaunchedEffect(Unit) {
                val c0 = pos.value
                for (k in 0 until 4) { chainX[k].set(c0.x + fab / 2f); chainY[k].set(c0.y + fab / 2f) }
                while (true) {
                    snapshotFlow { pos.value }.drop(1).first()
                    var last = -1L
                    var moving = true
                    while (moving) {
                        moving = withFrameNanos { now ->
                            val dt = if (last < 0L) 1f / 60f else ((now - last) / 1_000_000_000f).coerceIn(.001f, .05f)
                            last = now
                            gooClock[0] += dt
                            var px = pos.value.x + fab / 2f
                            var py = pos.value.y + fab / 2f
                            var settled = true
                            for (k in 0 until 4) {
                                val kk = 280f - k * 30f
                                chainX[k].to = px; chainY[k].to = py
                                chainX[k].step(dt, kk, .55f); chainY[k].step(dt, kk, .55f)
                                px = chainX[k].x; py = chainY[k].x
                                if (!chainX[k].settled(.5f) || !chainY[k].settled(.5f)) settled = false
                            }
                            gooTick.intValue++
                            !settled || dragging || pos.isRunning
                        }
                    }
                }
            }
            val blobColor = cs.primaryContainer
            val barColor = cs.surfaceContainerHigh
            val ix = motion.ix
            Canvas(Modifier.fillMaxSize()) {
                gooTick.intValue
                val fx = gooFx ?: return@Canvas
                if (Build.VERSION.SDK_INT < 33) return@Canvas
                val p = reveal.value
                val dpx = this.density
                val cx = pos.value.x + fab / 2f
                val cy = pos.value.y + fab / 2f
                val rMain = fab / 2f * scale * fabAlpha
                fx.frame(
                    t = gooClock[0] + p * 2.5f, amt = ix, k = 16f * dpx, dp = dpx,
                    shadow = if (dragging) 1.4f else 1f, blob = blobColor, bar = barColor,
                )
                fx.blob(0, cx, cy, rMain)
                var minX = cx - rMain; var maxX = cx + rMain; var minY = cy - rMain; var maxY = cy + rMain
                for (k in 0 until 4) {
                    val bx = chainX[k].x
                    val by = chainY[k].x
                    val far = hypot(bx - cx, by - cy)
                    val r = r0[k] * dpx * clamp01(far / (30f * dpx)) * kotlin.math.min(1.3f, ix) * fabAlpha
                    fx.blob(k + 1, bx, by, r)
                    if (r > .3f) { minX = kotlin.math.min(minX, bx - r); maxX = kotlin.math.max(maxX, bx + r); minY = kotlin.math.min(minY, by - r); maxY = kotlin.math.max(maxY, by + r) }
                }
                if (p > .001f && p < .999f) {
                    val margin = 12f * dpx
                    val left = lerp(pos.value.x, margin, p)
                    val right = lerp(pos.value.x + fab, size.width - margin, p)
                    val byc = gooBarY[0] + fab / 2f
                    val h = kotlin.math.min(fab / 2f, (right - left) / 2f)
                    fx.bar(left + h, byc, right - h, byc, h)
                    val dropR = 7f * dpx * sin(PI.toFloat() * p) * ix
                    fx.blob(5, left - 10f * dpx * (1f - p), byc + 2f * dpx * sin(gooClock[0] * 11f), dropR)
                    fx.blob(6, right + 10f * dpx * (1f - p), byc - 2f * dpx * sin(gooClock[0] * 9f), dropR * .7f)
                    minX = kotlin.math.min(minX, left - 20f * dpx); maxX = kotlin.math.max(maxX, right + 20f * dpx)
                    minY = kotlin.math.min(minY, byc - h); maxY = kotlin.math.max(maxY, byc + h)
                } else {
                    fx.bar(0f, 0f, 0f, 0f, 0f)
                    fx.blob(5, 0f, 0f, 0f)
                    fx.blob(6, 0f, 0f, 0f)
                }
                if (maxX <= minX) return@Canvas
                val pad = 28f * dpx
                val l = (minX - pad).coerceAtLeast(0f)
                val t = (minY - pad).coerceAtLeast(0f)
                val r = (maxX + pad).coerceAtMost(size.width)
                val b = (maxY + pad).coerceAtMost(size.height)
                if (r > l && b > t) drawRect(fx.brush, topLeft = Offset(l, t), size = Size(r - l, b - t))
            }
        }

        // Toucher hors de la barre : referme (comme le prototype).
        if (open) {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture { awaitFirstDown(requireUnconsumed = false); open = false }
                },
            )
        }

        /* ---------- Loupe ---------- */
        val fabShape = RoundedCornerShape(18.dp)
        val label = if (hasQuery) pluralStringResource(R.plurals.lens_cd_active, resultCount, query, resultCount)
        else stringResource(R.string.lens_cd_idle)
        val clearLabel = stringResource(R.string.lens_clear_action)
        Box(
            Modifier
                .offset { IntOffset(pos.value.x.roundToInt(), pos.value.y.roundToInt()) }
                .size(56.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale; alpha = fabAlpha }
                .drawWithContent {
                    drawContent()
                    val pr = ring.value
                    if (pr > 0f) {
                        val o = 4.dp.toPx()
                        clipRect(left = -o, top = -o, right = -o + (size.width + 2 * o) * pr, bottom = size.height + o) {
                            drawRoundRect(
                                color = cs.primary,
                                topLeft = Offset(-o, -o),
                                size = Size(size.width + 2 * o, size.height + 2 * o),
                                cornerRadius = CornerRadius(21.dp.toPx()),
                                style = Stroke(width = 3.dp.toPx()),
                            )
                        }
                    }
                },
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .shadow(if (goo) 0.dp else if (dragging) 12.dp else 5.dp, fabShape)
                    .clip(fabShape)
                    .background(if (goo) Color.Transparent else cs.primaryContainer)
                    .semantics {
                        role = Role.Button
                        contentDescription = label
                        onClick { open = true; true }
                        if (hasQuery) onLongClick(clearLabel) { clear(); true }
                    }
                    .pointerInput(wPx, hPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (open) return@awaitEachGesture
                            down.consume()
                            val canHold = hasQuery
                            pressed = true
                            holding = canHold
                            try {
                                val slop = viewConfiguration.touchSlop
                                val outcome = if (canHold) {
                                    withTimeoutOrNull(LONG_PRESS_MS) { awaitSlopOrUp(down.id, down.position, slop) } ?: OUT_LONG
                                } else awaitSlopOrUp(down.id, down.position, slop)
                                holding = false
                                pressed = false
                                when (outcome) {
                                    OUT_UP -> open = true
                                    OUT_LONG -> {
                                        clear()
                                        // Absorbe la suite du geste jusqu'au relâchement.
                                        do {
                                            val ev = awaitPointerEvent()
                                            ev.changes.forEach { it.consume() }
                                        } while (ev.changes.any { it.id == down.id && it.pressed })
                                    }
                                    else -> {
                                        dragging = true
                                        var cur = pos.value
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) { ch.consume(); break }
                                            val d = ch.positionChange()
                                            ch.consume()
                                            cur = Offset(
                                                (cur.x + d.x).coerceIn(minX, max(minX, wPx - fab - minX)),
                                                (cur.y + d.y).coerceIn(top, bot),
                                            )
                                            val target = cur
                                            scope.launch { pos.snapTo(target) }
                                        }
                                        dragging = false
                                        left = cur.x + fab / 2f < wPx / 2f
                                        yDp = cur.y / density.density
                                        onSavePosition(left, yDp)
                                        val snapTo = Offset(xFor(left), cur.y)
                                        scope.launch { pos.animateTo(snapTo, spring(dampingRatio = .62f, stiffness = 420f)) }
                                    }
                                }
                            } finally {
                                pressed = false; holding = false; dragging = false
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(WgIcons.Search, null, Modifier.size(26.dp), tint = cs.onPrimaryContainer)
            }
            if (hasQuery && !open) {
                Text(
                    resultCount.toString(),
                    color = cs.onPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-5).dp)
                        .background(cs.surface, CircleShape)
                        .padding(2.dp)
                        .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                        .background(cs.primary, CircleShape)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }

        /* ---------- Barre de recherche déployée ---------- */
        LaunchedEffect(open) {
            if (open) reveal.animateTo(1f, tween(380, easing = Motion.Emphasized))
            else { keyboard?.hide(); reveal.animateTo(0f, tween(260, easing = Motion.EmphasizedAccelerate)) }
        }
        if (open || reveal.value > 0f) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(open) { if (open) runCatching { focus.requestFocus() } }
            // Ne jamais laisser la barre sous le clavier.
            val imeOverlap = max(0f, overlayBottomInWindow - (windowHeight - imeBottom))
            val maxY = max(top, hPx - imeOverlap - fab - with(density) { 8.dp.toPx() })
            val barY by animateFloatAsState(min(pos.value.y, maxY), tween(220), label = "barY")
            gooBarY[0] = barY
            val margin = with(density) { 12.dp.toPx() }
            val p = reveal.value
            val rStart = with(density) { 18.dp.toPx() }
            val rEnd = with(density) { 28.dp.toPx() }
            Row(
                Modifier
                    .offset { IntOffset(0, barY.roundToInt()) }
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .height(56.dp)
                    .graphicsLayer {
                        shape = RevealShape(p, pos.value.x - margin, fab, rStart, rEnd)
                        clip = true
                        shadowElevation = if (goo && p < .999f) 0f else 8.dp.toPx() * p
                    }
                    // Avec la goutte, la forme est dessinée par le shader tant que la barre se déploie.
                    .background(if (goo && p < .999f) Color.Transparent else cs.surfaceContainerHigh)
                    .padding(start = 18.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val contentAlpha = ((p - .3f) / .7f).coerceIn(0f, 1f)
                Icon(WgIcons.Search, null, Modifier.size(22.dp).graphicsLayer { alpha = contentAlpha }, tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                    cursorBrush = SolidColor(cs.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.weight(1f).focusRequester(focus).graphicsLayer { alpha = contentAlpha }
                        .semantics { contentDescription = placeholder },
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                            inner()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    Text(
                        pluralStringResource(R.plurals.lens_results, resultCount, resultCount),
                        fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp).graphicsLayer { alpha = contentAlpha },
                    )
                }
                if (onFilters != null) {
                    IconButton(onClick = { open = false; onFilters() }, modifier = Modifier.graphicsLayer { alpha = contentAlpha }) {
                        Icon(com.worldgreen.app.ui.filters.TuneIcon, stringResource(R.string.flt_title), tint = cs.primary)
                    }
                }
                IconButton(onClick = { open = false }, modifier = Modifier.graphicsLayer { alpha = contentAlpha }) {
                    Icon(WgIcons.Close, stringResource(R.string.lens_close), tint = cs.onSurfaceVariant)
                }
            }
        }
    }
}

private const val NUDGE_KEY = "lens"
