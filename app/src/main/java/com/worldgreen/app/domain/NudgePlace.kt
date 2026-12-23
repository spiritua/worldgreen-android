package com.worldgreen.app.domain

import kotlin.math.abs

/** Rectangle en pixels de la racine de l'écran. */
data class Block(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun hits(o: Block): Boolean = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/** Place du bouton de défilement : entier à la hauteur [y], ou rentré dans la marge du bord ([full] = false). */
data class NudgeSpot(val full: Boolean, val y: Float)

/**
 * Le bouton reste du côté choisi, un peu au-dessus du milieu, et ne recouvre jamais un élément cliquable ni un texte.
 * S'il n'y a pas de place libre pour lui à cette hauteur, il se range dans la marge du bord ; sans place du tout, il disparaît.
 */
object NudgePlace {
    const val PREFERRED = .42f
    private const val FULL_MIN = .28f
    private const val FULL_MAX = .50f
    private const val EDGE_MIN = .20f
    private const val EDGE_MAX = .70f

    /**
     * [side] : -1 à gauche, 1 à droite. [half] : demi-taille du bouton entier, centré à [centre] du bord.
     * [edge] et [edgeHalf] : largeur et demi-hauteur de la languette rangée. [step] : pas de recherche.
     */
    fun find(w: Float, h: Float, side: Int, half: Float, centre: Float, edge: Float, edgeHalf: Float, step: Float, blocks: List<Block>): NudgeSpot? {
        if (w <= 0f || h <= 0f || step <= 0f) return null
        val cx = if (side < 0) centre else w - centre
        scan(h, FULL_MIN, FULL_MAX, step) { y -> Block(cx - half, y - half, cx + half, y + half).let { b -> blocks.none(b::hits) } }?.let { return NudgeSpot(true, it) }
        val l = if (side < 0) 0f else w - edge
        return scan(h, EDGE_MIN, EDGE_MAX, step) { y -> Block(l, y - edgeHalf, l + edge, y + edgeHalf).let { b -> blocks.none(b::hits) } }?.let { NudgeSpot(false, it) }
    }

    /** Hauteur libre la plus proche de la hauteur demandée. */
    private inline fun scan(h: Float, min: Float, max: Float, step: Float, free: (Float) -> Boolean): Float? {
        val want = h * PREFERRED
        var best: Float? = null
        var y = want
        while (y >= h * min) { if (free(y)) { best = y; break }; y -= step }
        y = want + step
        while (y <= h * max && (best == null || abs(y - want) < abs(best - want))) { if (free(y)) { best = y; break }; y += step }
        return best
    }
}
