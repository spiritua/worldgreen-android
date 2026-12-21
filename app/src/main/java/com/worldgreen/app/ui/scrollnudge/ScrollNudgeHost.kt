package com.worldgreen.app.ui.scrollnudge

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize

/*
 * Bouton de défilement horizontal (« Scroll Nudge ») — registre des zones.
 * Chaque zone qui défile horizontalement s'inscrit avec Modifier.horizontalNudgeTarget(...) : ses bornes
 * à l'écran et un contrôleur capable d'avancer / reculer d'un élément. L'hôte choisit la zone la plus
 * visible qui peut encore défiler ; le bouton flottant (ScrollNudgeOverlay) la pilote.
 */

/** Poids d'une zone dans le choix de la cible (surface visible × poids). */
enum class NudgeWeight(val w: Float) {
    /** Galeries photo, carrousels d'images : prioritaires. */
    GALLERY(3f),
    /** Rangées de filtres, onglets, sélecteurs. */
    ROW(1f),
    /** Pages plein écran (HorizontalPager) : seulement s'il n'y a rien d'autre. */
    PAGE(.02f),
}

/** Pilote d'une zone horizontale. canBack / canForward doivent être lisibles comme état Compose. */
interface NudgeController {
    val canBack: Boolean
    val canForward: Boolean

    /** Avance (+1) ou recule (-1) d'un élément. false si la zone était déjà en bout. */
    suspend fun step(dir: Int): Boolean
}

@Stable
class NudgeTarget internal constructor(weight: Float) {
    var weight by mutableStateOf(weight)
    var controller by mutableStateOf<NudgeController?>(null)
    /** Partie visible (déjà découpée par les parents), coordonnées de la racine. */
    var bounds by mutableStateOf(Rect.Zero)
    /** Hauteur complète de la zone (px), pour la part visible. */
    var fullHeight by mutableStateOf(0)
}

@Stable
class ScrollNudgeHost {
    internal val targets = mutableStateListOf<NudgeTarget>()
    internal val avoid = mutableStateMapOf<String, Rect>()
    internal val suppressed = mutableStateMapOf<String, Boolean>()
    var rootSize by mutableStateOf(IntSize.Zero)
        internal set

    /** Zone à éviter (ex. la loupe flottante), en coordonnées racine ; null pour la retirer. */
    fun setAvoid(key: String, rect: Rect?) {
        if (rect == null) avoid.remove(key) else if (avoid[key] != rect) avoid[key] = rect
    }

    /** Masque le bouton tant qu'un élément le demande (ex. barre de recherche ouverte). */
    fun setSuppressed(key: String, on: Boolean) {
        if (on) suppressed[key] = true else suppressed.remove(key)
    }

    fun clear(key: String) { avoid.remove(key); suppressed.remove(key) }

    val isSuppressed: Boolean get() = suppressed.isNotEmpty()

    /** Cible active : la zone la plus visible (pondérée) qui peut encore défiler. */
    fun pick(minVisiblePx: Float): NudgeTarget? {
        val w = rootSize.width.toFloat()
        val h = rootSize.height.toFloat()
        if (w <= 0f || h <= 0f) return null
        val root = Rect(0f, 0f, w, h)
        var best: NudgeTarget? = null
        var bestScore = 0f
        for (t in targets) {
            val c = t.controller ?: continue
            if (!c.canBack && !c.canForward) continue
            val b = t.bounds
            if (b.width <= 1f || b.height <= 1f || !b.overlaps(root)) continue
            val vis = b.intersect(root)
            val full = t.fullHeight.toFloat().coerceAtLeast(1f)
            // Zone à peine entrée à l'écran : ignorée.
            if (vis.height / full < .5f && vis.height < minVisiblePx) continue
            val score = vis.width * vis.height * t.weight
            if (score > bestScore) { bestScore = score; best = t }
        }
        return best
    }
}

val LocalScrollNudge = staticCompositionLocalOf<ScrollNudgeHost?> { null }

/** Inscrit la zone auprès de l'hôte (sans hôte : ne fait rien). */
@Composable
fun Modifier.horizontalNudgeTarget(controller: NudgeController, weight: NudgeWeight = NudgeWeight.ROW): Modifier {
    val host = LocalScrollNudge.current ?: return this
    val target = remember(host) { NudgeTarget(weight.w) }
    SideEffect {
        target.controller = controller
        target.weight = weight.w
    }
    DisposableEffect(host, target) {
        host.targets.add(target)
        onDispose { host.targets.remove(target) }
    }
    return this.onGloballyPositioned {
        target.bounds = it.boundsInRoot()
        target.fullHeight = it.size.height
    }
}

/** LazyRow : un cran = un élément. */
@Composable
fun Modifier.horizontalNudgeTarget(state: LazyListState, weight: NudgeWeight = NudgeWeight.ROW): Modifier =
    horizontalNudgeTarget(remember(state) { LazyListNudge(state) }, weight)

/** HorizontalPager : un cran = une page. */
@Composable
fun Modifier.horizontalNudgeTarget(state: PagerState, weight: NudgeWeight = NudgeWeight.PAGE): Modifier =
    horizontalNudgeTarget(remember(state) { PagerNudge(state) }, weight)

/** Row + horizontalScroll : un cran = [stepFraction] de la largeur visible. */
@Composable
fun Modifier.horizontalNudgeTarget(
    state: ScrollState,
    weight: NudgeWeight = NudgeWeight.ROW,
    stepFraction: Float = .8f,
): Modifier {
    val width = remember { FloatArray(1) }
    val c = remember(state) { ScrollStateNudge(state) { width[0] * stepFraction } }
    return this.onSizeChanged { width[0] = it.width.toFloat() }.horizontalNudgeTarget(c, weight)
}

/**
 * Contrôleur libre (sélection de photo, onglets, carrousel maison). [onStep] renvoie true si la zone a bougé.
 */
@Composable
fun rememberNudgeController(
    canBack: Boolean,
    canForward: Boolean,
    onStep: suspend (dir: Int) -> Boolean,
): NudgeController {
    val c = remember { LambdaNudge() }
    SideEffect {
        c.back = canBack
        c.fwd = canForward
        c.onStep = onStep
    }
    return c
}

private val StepSpec = tween<Float>(260, easing = FastOutSlowInEasing)

private class LazyListNudge(val s: LazyListState) : NudgeController {
    override val canBack: Boolean get() = s.canScrollBackward
    override val canForward: Boolean get() = s.canScrollForward

    override suspend fun step(dir: Int): Boolean {
        if (dir > 0 && !s.canScrollForward || dir < 0 && !s.canScrollBackward) return false
        val first = s.firstVisibleItemIndex
        val target = when {
            dir > 0 -> first + 1
            s.firstVisibleItemScrollOffset > 0 -> first
            else -> first - 1
        }.coerceAtLeast(0)
        val item = s.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        if (item != null) s.animateScrollBy(item.offset.toFloat(), StepSpec)
        else s.animateScrollToItem(target)
        return true
    }
}

private class PagerNudge(val s: PagerState) : NudgeController {
    override val canBack: Boolean get() = s.canScrollBackward
    override val canForward: Boolean get() = s.canScrollForward

    override suspend fun step(dir: Int): Boolean {
        val t = (s.currentPage + dir).coerceIn(0, (s.pageCount - 1).coerceAtLeast(0))
        if (t == s.currentPage) return false
        s.animateScrollToPage(t)
        return true
    }
}

private class ScrollStateNudge(val s: ScrollState, val stepPx: () -> Float) : NudgeController {
    override val canBack: Boolean get() = s.canScrollBackward
    override val canForward: Boolean get() = s.canScrollForward

    override suspend fun step(dir: Int): Boolean {
        if (dir > 0 && !s.canScrollForward || dir < 0 && !s.canScrollBackward) return false
        val px = stepPx().coerceAtLeast(1f)
        s.animateScrollTo((s.value + dir * px).toInt().coerceIn(0, s.maxValue), StepSpec)
        return true
    }
}

private class LambdaNudge : NudgeController {
    var back by mutableStateOf(false)
    var fwd by mutableStateOf(false)
    var onStep: suspend (Int) -> Boolean = { false }

    override val canBack: Boolean get() = back
    override val canForward: Boolean get() = fwd

    override suspend fun step(dir: Int): Boolean {
        if (dir > 0 && !fwd || dir < 0 && !back) return false
        return onStep(dir)
    }
}
