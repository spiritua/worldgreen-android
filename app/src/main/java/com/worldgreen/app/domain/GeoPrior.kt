package com.worldgreen.app.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder

/* A priori géographique de l'écran Identifier (aucune dépendance Android : testé en JVM). Tout se passe sur le téléphone. */

/** Zones botaniques (WGSRPD niveau 3) où la WCVP connaît l'espèce, indigène ou introduite. [cultivated] : comestible ou souvent cultivée. */
class SpeciesZones(val zones: Set<String>, val cultivated: Boolean)

/** Rapport d'une espèce au lieu indiqué : dans sa zone, seulement dans la même grande région, ou hors de sa zone connue. */
enum class ZoneFit { INSIDE, NEARBY, OUTSIDE }

/**
 * Le lieu déprécie, il n'exclut jamais. Facteurs choisis sur un lot de réglage distinct du banc de mesure
 * (scripts/identification/README.md) ; ils sont plus doux pour les plantes cultivées, souvent vues hors de leur zone.
 */
class GeoPrior(private val species: Map<String, SpeciesZones>, private val regionOf: Map<String, Int>) {
    /** null : répartition inconnue, le lieu ne dit rien. */
    fun fit(name: String, place: Set<String>): ZoneFit? {
        val s = species[name] ?: return null
        if (place.isEmpty() || s.zones.isEmpty()) return null
        if (s.zones.any { it in place }) return ZoneFit.INSIDE
        val near = place.mapNotNullTo(HashSet()) { regionOf[it] }
        return if (s.zones.any { regionOf[it] in near }) ZoneFit.NEARBY else ZoneFit.OUTSIDE
    }

    fun cultivated(name: String): Boolean = species[name]?.cultivated == true

    fun factor(name: String, place: Set<String>): Float = when (fit(name, place)) {
        null, ZoneFit.INSIDE -> 1f
        ZoneFit.NEARBY -> if (cultivated(name)) .8f else .4f
        ZoneFit.OUTSIDE -> if (cultivated(name)) .3f else .1f
    }

    /** Probabilités corrigées puis ramenées à une somme de 1. [keyOf] null (« pas une plante ») : inchangé avant la mise à l'échelle. */
    fun apply(p: FloatArray, place: Set<String>, keyOf: (Int) -> String?): FloatArray {
        val out = FloatArray(p.size) { i -> p[i] * (keyOf(i)?.let { factor(it, place) } ?: 1f) }
        val sum = out.sum()
        if (sum <= 0f) return p
        for (i in out.indices) out[i] /= sum
        return out
    }

    companion object {
        /** Lignes « espèce ⇥ c ou vide ⇥ zones » et « zone ⇥ grande région ». */
        fun parse(zones: Sequence<String>, regions: Sequence<String>) = GeoPrior(
            zones.filter { it.isNotBlank() }.associate { l -> val p = l.split('\t'); p[0] to SpeciesZones(p[2].split(' ').toHashSet(), p[1] == "c") },
            regions.filter { it.isNotBlank() }.associate { l -> val p = l.split('\t'); p[0] to p[1].toInt() },
        )

        /** Lignes « code ISO ⇥ zones ». */
        fun countries(lines: Sequence<String>): Map<String, Set<String>> =
            lines.filter { it.isNotBlank() }.associate { l -> val p = l.split('\t'); p[0] to p[1].split(' ').toSet() }
    }
}

/** Zones du monde sur une grille de 0,25 degré : une position n'est jamais lue plus finement qu'une case (environ 28 km à l'équateur). */
class ZoneGrid private constructor(private val codes: List<String>, private val cells: ShortArray) {
    /** Zones de la case et de ses voisines : près d'une frontière ou d'une côte, toutes comptent. Vide en pleine mer. */
    fun zonesAt(lat: Double, lon: Double): Set<String> {
        if (lat.isNaN() || lon.isNaN() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return emptySet()
        val y = ((90 - lat) * 4).toInt().coerceIn(0, ROWS - 1); val x = ((lon + 180) * 4).toInt() % COLS
        val out = LinkedHashSet<String>()
        for (r in maxOf(0, y - 1)..minOf(ROWS - 1, y + 1)) for (d in -1..1) {
            val c = cells[r * COLS + (x + d + COLS) % COLS].toInt()
            if (c > 0) out += codes[c - 1]
        }
        return out
    }

    companion object {
        const val COLS = 1440
        const val ROWS = 720

        /** Format écrit par scripts/identification/zones.py. */
        fun parse(bytes: ByteArray): ZoneGrid {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val codes = List(b.short.toInt()) { String(ByteArray(3) { b.get() }, Charsets.US_ASCII) }
            val cells = ShortArray(ROWS * COLS)
            var i = 0
            while (b.hasRemaining()) { val v = b.short; val n = b.short.toInt() and 0xFFFF; cells.fill(v, i, i + n); i += n }
            check(i == cells.size) { "grille incomplète" }
            return ZoneGrid(codes, cells)
        }
    }
}

/** Partie de la photo lue par le modèle. */
enum class PhotoView { CENTRE, MIRROR, ZOOM_76, ZOOM_50, EDGE }

object PhotoViews {
    /** Au-delà de cette durée prévue, un premier résultat (un seul cadrage) est montré puis affiné. */
    const val FIRST_RESULT_AFTER_MS = 1500L

    /**
     * Cadrages dont la moyenne a donné les meilleures réponses sur le lot de réglage. Photo carrée (cadre de visée) : le bord
     * serait identique au centre, le miroir le remplace. Fruits et légumes : deux cadrages, les suivants n'apportaient rien.
     */
    fun of(w: Int, h: Int, mode: IdMode): List<PhotoView> = when {
        mode == IdMode.PRODUCE -> listOf(PhotoView.CENTRE, PhotoView.ZOOM_76)
        minOf(w, h) > .95f * maxOf(w, h) -> listOf(PhotoView.CENTRE, PhotoView.ZOOM_76, PhotoView.ZOOM_50, PhotoView.MIRROR)
        else -> listOf(PhotoView.CENTRE, PhotoView.ZOOM_76, PhotoView.ZOOM_50, PhotoView.EDGE)
    }

    fun square(v: PhotoView, w: Int, h: Int): CropSquare {
        val m = minOf(w, h)
        val s = when (v) { PhotoView.ZOOM_76 -> (m * .76).toInt(); PhotoView.ZOOM_50 -> m / 2; else -> m }.coerceAtLeast(1)
        return if (v == PhotoView.EDGE) CropSquare(0, 0, s) else CropSquare((w - s) / 2, (h - s) / 2, s)
    }

    /** Retourne chaque ligne d'un carré de côté [n], sur place. */
    fun mirror(px: IntArray, n: Int) { for (y in 0 until n) px.reverse(y * n, y * n + n) }
}
