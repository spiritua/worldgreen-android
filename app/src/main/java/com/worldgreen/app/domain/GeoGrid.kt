package com.worldgreen.app.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/** Géométrie de la carte (sans dépendance Android) : mailles de floutage, Mercator, tuiles, regroupement. */

const val EARTH_CIRCUMFERENCE_M = 40_075_016.686
private const val M_PER_DEG = EARTH_CIRCUMFERENCE_M / 360.0
const val MAX_MERCATOR_LAT = 85.0511

data class GeoBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun contains(lat: Double, lon: Double) = lat in south..north && lon in west..east
}

/** Maille de floutage : seule information de position gardée pour une espèce sensible. */
data class BlurCell(val row: Int, val col: Int, val lonStep: Double) {
    val south: Double get() = row * BlurGrid.LAT_STEP
    val west: Double get() = col * lonStep
    val centerLat: Double get() = south + BlurGrid.LAT_STEP / 2
    val centerLon: Double get() = west + lonStep / 2

    /** Rayon du cercle qui contient toute la maille : le point réel peut être n'importe où dedans. */
    val radiusM: Double
        get() {
            val nearEquator = min(abs(south), abs(south + BlurGrid.LAT_STEP))
            return hypot(BlurGrid.LAT_STEP / 2 * M_PER_DEG, lonStep / 2 * M_PER_DEG * cos(Math.toRadians(nearEquator))) * 1.02
        }
}

/**
 * Grille FIXE d'environ 8 à 16 km. Le centre affiché dépend de la maille, pas du point : comparer plusieurs
 * observations, ou déplacer la carte, n'apprend rien de plus que la maille.
 */
object BlurGrid {
    const val LAT_STEP = 0.1

    /** Pas en longitude, doublé vers les pôles : les pas sont emboîtés (0,1 / 0,2 / 0,4 / 0,8 / 1,6). */
    fun lonStep(lat: Double): Double = when {
        abs(lat) < 45 -> 0.1
        abs(lat) < 65 -> 0.2
        abs(lat) < 77 -> 0.4
        abs(lat) < 84 -> 0.8
        else -> 1.6
    }

    fun cellOf(lat: Double, lon: Double): BlurCell {
        val row = floor(lat / LAT_STEP + 1e-9).toInt()
        val step = lonStep((row + .5) * LAT_STEP)
        return BlurCell(row, floor(lon / step + 1e-9).toInt(), step)
    }

    /**
     * Agrandit une zone de requête jusqu'aux bords de mailles. Sans cela, un cadrage serré ou un cercle autour de
     * l'utilisateur révélerait, par la présence ou l'absence de résultat, où se trouve le point dans sa maille.
     */
    fun align(b: GeoBox): GeoBox {
        val step = lonStep(max(abs(b.south), abs(b.north)) + LAT_STEP)
        return snap(b, LAT_STEP, step)
    }
}

/** Zone alignée sur une grille : requêtes stables (cache) et position de l'utilisateur jamais envoyée telle quelle. */
fun snap(b: GeoBox, latStep: Double, lonStep: Double) = GeoBox(
    south = (floor(b.south / latStep + 1e-9) * latStep).coerceAtLeast(-90.0),
    west = (floor(b.west / lonStep + 1e-9) * lonStep).coerceAtLeast(-180.0),
    north = (ceil(b.north / latStep - 1e-9) * latStep).coerceAtMost(90.0),
    east = (ceil(b.east / lonStep - 1e-9) * lonStep).coerceAtMost(180.0),
)

fun boxAround(lat: Double, lon: Double, radiusM: Double): GeoBox {
    val dLat = radiusM / M_PER_DEG
    val dLon = radiusM / (M_PER_DEG * max(.02, cos(Math.toRadians(lat))))
    return GeoBox(max(-90.0, lat - dLat), max(-180.0, lon - dLon), min(90.0, lat + dLat), min(180.0, lon + dLon))
}

fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val a = sin(Math.toRadians(lat2 - lat1) / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(Math.toRadians(lon2 - lon1) / 2).pow(2)
    return 2 * asin(min(1.0, sqrt(a))) * EARTH_CIRCUMFERENCE_M / (2 * PI)
}

/** Coordonnées Web Mercator normalisées (0..1, y vers le bas). */
fun mercX(lon: Double) = (lon + 180.0) / 360.0
fun mercY(lat: Double): Double {
    val r = Math.toRadians(lat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT))
    return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
}
fun latOfMercY(y: Double): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * y))))

data class TileId(val z: Int, val x: Int, val y: Int)

/** Tuiles qui couvrent [b] au zoom entier [z]. */
fun tilesFor(b: GeoBox, z: Int): List<TileId> {
    val n = 1 shl z
    val x0 = floor(mercX(b.west) * n).toInt().coerceIn(0, n - 1)
    val x1 = floor(mercX(b.east) * n - 1e-9).toInt().coerceIn(x0, n - 1)
    val y0 = floor(mercY(b.north) * n).toInt().coerceIn(0, n - 1)
    val y1 = floor(mercY(b.south) * n - 1e-9).toInt().coerceIn(y0, n - 1)
    return (y0..y1).flatMap { y -> (x0..x1).map { x -> TileId(z, x, y) } }
}

/**
 * Tuiles de densité GBIF permises. Pour une espèce sensible, le zoom est plafonné pour qu'un hexagone couvre
 * toujours plusieurs kilomètres, et la couche disparaît avant que l'agrandissement ne donne une fausse précision.
 */
data class DensityPlan(val maxTileZoom: Int, val hexPerTile: Int, val hideAboveZoom: Double) {
    /** Largeur d'un hexagone au sol, à la latitude [lat], pour la tuile la plus fine autorisée. */
    fun finestHexKm(lat: Double): Double =
        EARTH_CIRCUMFERENCE_M / 1000 * cos(Math.toRadians(lat)) / (1 shl maxTileZoom) / hexPerTile
}

fun densityPlan(policy: LocationPolicy): DensityPlan? = when (policy) {
    LocationPolicy.FORBIDDEN -> null
    LocationPolicy.BLURRED -> DensityPlan(maxTileZoom = 5, hexPerTile = 40, hideAboveZoom = 8.0)
    LocationPolicy.EXACT -> DensityPlan(maxTileZoom = 9, hexPerTile = 40, hideAboveZoom = 11.0)
}

class PointCluster(val mx: Double, val my: Double, val members: List<SafeObservation>) {
    /** Nombre d'observations représentées. */
    val count: Int = members.sumOf { it.count }
}

/** Regroupe les points par cases de [cellPx] pixels pour un monde large de [worldPx] pixels. */
fun clusterPoints(points: List<SafeObservation>, worldPx: Double, cellPx: Double): List<PointCluster> =
    points.groupBy { floor(mercX(it.lon) * worldPx / cellPx).toLong() to floor(mercY(it.lat) * worldPx / cellPx).toLong() }
        .values.map { g -> PointCluster(g.sumOf { mercX(it.lon) } / g.size, g.sumOf { mercY(it.lat) } / g.size, g) }
