package com.worldgreen.app.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.util.LruCache
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.worldgreen.app.data.geo.GbifRepository
import com.worldgreen.app.data.geo.GbifResult
import com.worldgreen.app.data.geo.LocatableSpecies
import com.worldgreen.app.data.noms.RegionShape
import com.worldgreen.app.domain.EARTH_CIRCUMFERENCE_M
import com.worldgreen.app.domain.GeoBox
import com.worldgreen.app.domain.PointCluster
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.SafeObservation
import com.worldgreen.app.domain.TileId
import com.worldgreen.app.domain.clusterPoints
import com.worldgreen.app.domain.mercX
import com.worldgreen.app.domain.mercY
import com.worldgreen.app.domain.tilesFor
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.theme.WgTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Couleurs des trois informations de la carte, reprises par la légende. */
@Stable
data class MapPalette(val native: Color, val introduced: Color, val observed: Color, val zone: Color, val halo: Color, val me: Color)

@Composable
fun mapPalette(): MapPalette = MapPalette(
    native = Color(0xFF2E8B4A), introduced = Color(0xFF3E7FB8), observed = Color(0xFFD9541E),
    zone = WgTheme.colors.rareZone, halo = Color.White, me = Color(0xFF1A73E8),
)

/** Commandes de caméra. Les cadrages demandés avant la première mise en page sont appliqués juste après. */
class MapCamera {
    internal var view: MapView? = null

    private fun whenReady(block: (MapView) -> Unit) {
        val v = view ?: return
        if (v.height > 0) block(v) else v.addOnFirstLayoutListener { _, _, _, _, _ -> block(v) }
    }

    fun fit(box: GeoBox, animated: Boolean) = whenReady { v ->
        v.zoomToBoundingBox(BoundingBox(min(box.north, 80.0), min(box.east, 180.0), max(box.south, -60.0), max(box.west, -180.0)), animated, 48)
    }

    fun goTo(lat: Double, lon: Double, zoom: Double, animated: Boolean) = whenReady { v ->
        if (animated) v.controller.animateTo(GeoPoint(lat, lon), zoom, 700L)
        else { v.controller.setZoom(zoom); v.controller.setCenter(GeoPoint(lat, lon)) }
    }

    fun redraw() { view?.invalidate() }

    fun center(): Pair<Double, Double>? = view?.mapCenter?.let { it.latitude to it.longitude }
}

/**
 * Carte osmdroid (tuiles OpenStreetMap standard : cache et User-Agent gérés par osmdroid, aucun préchargement)
 * et une seule surcouche WorldGreen : zones botaniques, densité GBIF, zones floutées, observations regroupées.
 */
@Composable
fun PlantMapView(
    dark: Boolean,
    shapes: List<RegionShape>,
    native: Set<String>,
    introduced: Set<String>,
    density: LocatableSpecies?,
    points: List<SafeObservation>,
    me: Pair<Double, Double>?,
    gbif: GbifRepository,
    camera: MapCamera,
    onViewport: (Viewport) -> Unit,
    onSelect: (List<SafeObservation>) -> Unit,
    modifier: Modifier = Modifier,
    /** Surcouche placée au-dessus (observations partagées). */
    top: Overlay? = null,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val dp = LocalDensity.current.density
    val calm = LocalMotion.current.calm
    val palette = mapPalette()
    val viewportCb by rememberUpdatedState(onViewport)
    val selectCb by rememberUpdatedState(onSelect)

    val overlay = remember { WorldOverlay(dp, gbif, scope) { selectCb(it) } }
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(85.0, -85.0, 0)
            setScrollableAreaLimitLongitude(-180.0, 180.0, 0)
            minZoomLevel = 2.5
            maxZoomLevel = 18.0
            controller.setZoom(3.0)
            controller.setCenter(GeoPoint(8.0, 18.0))
            overlays.add(overlay)
            top?.let { overlays.add(it) }
            fun report(): Boolean {
                if (height > 0) {
                    val b = boundingBox
                    viewportCb(Viewport(GeoBox(b.latSouth, b.lonWest, b.latNorth, b.lonEast), zoomLevelDouble))
                }
                return false
            }
            addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean = report()
                override fun onZoom(event: ZoomEvent?): Boolean = report()
            })
            addOnFirstLayoutListener { _, _, _, _, _ -> report() }
        }.also { camera.view = it }
    }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); camera.view = null; map.onDetach() }
    }
    LaunchedEffect(dark) {
        map.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERT_COLORS else null)
        map.invalidate()
    }
    LaunchedEffect(palette, dark, calm) { overlay.style(palette, calm); map.invalidate() }
    LaunchedEffect(shapes, native, introduced) { overlay.setRegions(shapes, native, introduced); map.invalidate() }
    LaunchedEffect(density) { overlay.setDensity(density); map.invalidate() }
    LaunchedEffect(points) { overlay.setPoints(points); map.invalidate() }
    LaunchedEffect(me) { overlay.me = me; map.invalidate() }
    AndroidView(factory = { map }, modifier = modifier)
}

/** Dessine toutes les couches en Mercator normalisé ; aucune animation ne tourne quand tout est au repos. */
private class WorldOverlay(
    private val dp: Float,
    private val gbif: GbifRepository,
    private val scope: CoroutineScope,
    private val onSelect: (List<SafeObservation>) -> Unit,
) : Overlay() {
    var me: Pair<Double, Double>? = null
    private var pal: MapPalette? = null
    private var calm = false

    /* zones botaniques : chemins en unités 0..1000 */
    private var nativePath: Path? = null
    private var introPath: Path? = null
    private var regionStart = 0L
    private var bloom = 0.0 to 0.0

    /* densité */
    private var density: LocatableSpecies? = null
    private val tiles = LruCache<TileId, Bitmap>(48)
    private val empty = HashSet<TileId>()
    private val shownAt = HashMap<TileId, Long>()
    private var wanted: List<TileId> = emptyList()
    private var tileJob: Job? = null

    /* observations */
    private var zones: List<SafeObservation> = emptyList()
    private var dots: List<SafeObservation> = emptyList()
    private var clusters: List<PointCluster> = emptyList()
    private var clusterStep = Int.MIN_VALUE
    private var pointStart = 0L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; color = AColor.WHITE }
    private val matrix = Matrix()
    private val scratch = Path()
    private val clip = Path()
    private val rect = RectF()
    private val a = Point()
    private val b = Point()

    /* repère écran de l'image en cours : pixel du coin nord-ouest du monde et largeur du monde */
    private var ox = 0.0
    private var oy = 0.0
    private var world = 1.0

    fun style(p: MapPalette, calm: Boolean) { pal = p; this.calm = calm }

    fun setRegions(shapes: List<RegionShape>, native: Set<String>, introduced: Set<String>) {
        fun build(codes: Set<String>): Path? {
            val sel = shapes.filter { it.code in codes }
            if (sel.isEmpty()) return null
            return Path().apply {
                sel.forEach { s ->
                    s.rings.forEach { r ->
                        for (i in 0 until r.size / 2) {
                            val x = (mercX(r[2 * i].toDouble()) * 1000).toFloat()
                            val y = (mercY(r[2 * i + 1].toDouble()) * 1000).toFloat()
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }
                }
            }
        }
        nativePath = build(native)
        introPath = build(introduced)
        val seed = shapes.filter { it.code in native }.ifEmpty { shapes.filter { it.code in introduced } }.maxByOrNull { (it.maxX - it.minX) * (it.maxY - it.minY) }
        if (seed != null) bloom = mercX((seed.minX + seed.maxX) / 2.0) to mercY((seed.minY + seed.maxY) / 2.0)
        regionStart = SystemClock.uptimeMillis()
    }

    fun setDensity(sp: LocatableSpecies?) {
        if (sp?.taxon?.key == density?.taxon?.key && sp?.policy == density?.policy) return
        density = sp
        tileJob?.cancel()
        tiles.evictAll(); empty.clear(); shownAt.clear(); wanted = emptyList()
    }

    fun setPoints(p: List<SafeObservation>) {
        val had = dots.isNotEmpty() || zones.isNotEmpty()
        val (z, d) = p.partition { it.precision == Precision.BLURRED }
        zones = z; dots = d
        clusterStep = Int.MIN_VALUE
        // Les observations germent à leur arrivée ; pas de nouvelle animation à chaque déplacement.
        if (!had) pointStart = SystemClock.uptimeMillis()
    }

    private fun sx(mx: Double) = (ox + mx * world).toFloat()
    private fun sy(my: Double) = (oy + my * world).toFloat()

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        val pal = pal
        if (shadow || pal == null) return
        // Repère mesuré à ±90° de longitude pour rester loin de l'antiméridien.
        val pj = mapView.projection
        pj.toPixels(GeoPoint(0.0, -90.0), a)
        pj.toPixels(GeoPoint(0.0, 90.0), b)
        world = (b.x - a.x) * 2.0
        if (world <= 0) return
        ox = a.x - world / 4
        oy = a.y - world / 2
        val now = SystemClock.uptimeMillis()
        val zoom = mapView.zoomLevelDouble
        val w = mapView.width.toFloat()
        val h = mapView.height.toFloat()
        var moving = drawRegions(canvas, pal, zoom, now, w, h)
        moving = drawDensity(canvas, mapView, zoom, now) || moving
        moving = drawObservations(canvas, pal, zoom, now, w, h) || moving
        drawMe(canvas, pal)
        if (moving) mapView.postInvalidateOnAnimation()
    }

    private fun ease(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)

    private fun progress(start: Long, now: Long, ms: Long) = if (calm) 1f else ((now - start).toFloat() / ms).coerceIn(0f, 1f)

    /** Les zones s'étalent depuis la région d'origine, puis s'effacent quand on s'approche du terrain. */
    private fun drawRegions(cv: Canvas, pal: MapPalette, zoom: Double, now: Long, w: Float, h: Float): Boolean {
        if (nativePath == null && introPath == null) return false
        val fade = (1.0 - (zoom - 7.0) / 1.5).coerceIn(0.0, 1.0).toFloat()
        if (fade <= 0f) return false
        val t = progress(regionStart, now, 900)
        cv.save()
        if (t < 1f) {
            clip.reset()
            clip.addCircle(sx(bloom.first), sy(bloom.second), max(1f, ease(t) * max(world.toFloat(), hypot(w, h))), Path.Direction.CW)
            cv.clipPath(clip)
        }
        matrix.setScale((world / 1000).toFloat(), (world / 1000).toFloat())
        matrix.postTranslate(ox.toFloat(), oy.toFloat())
        fun one(p: Path?, c: Color, alpha: Float) {
            if (p == null) return
            p.transform(matrix, scratch)
            fill.shader = null
            fill.color = c.copy(alpha = alpha * fade).toArgb()
            cv.drawPath(scratch, fill)
            stroke.strokeWidth = 1f * dp
            stroke.color = c.copy(alpha = .8f * fade).toArgb()
            cv.drawPath(scratch, stroke)
        }
        one(introPath, pal.introduced, .26f)
        one(nativePath, pal.native, .36f)
        cv.restore()
        return t < 1f
    }

    private fun drawDensity(cv: Canvas, mapView: MapView, zoom: Double, now: Long): Boolean {
        val sp = density ?: return false
        val fade = (sp.plan.hideAboveZoom - zoom).coerceIn(0.0, 1.0).toFloat()
        if (fade <= 0f) return false
        val z = floor(zoom).toInt().coerceIn(0, sp.plan.maxTileZoom)
        val bb = mapView.boundingBox
        val need = tilesFor(GeoBox(bb.latSouth, bb.lonWest, bb.latNorth, bb.lonEast), z)
        if (need != wanted) { wanted = need; request(mapView, sp, need) }
        var moving = false
        val n = 1 shl z
        need.forEach { t ->
            rect.set(sx(t.x.toDouble() / n), sy(t.y.toDouble() / n), sx((t.x + 1.0) / n), sy((t.y + 1.0) / n))
            val bmp = tiles.get(t)
            if (bmp != null) {
                val p = progress(shownAt.getOrPut(t) { now }, now, 320)
                if (p < 1f) moving = true
                image.alpha = (225 * p * fade).toInt()
                cv.drawBitmap(bmp, null, rect, image)
            } else if (t !in empty && t.z > 0) {
                // En attendant : quart correspondant de la tuile parente, si elle est déjà là.
                tiles.get(TileId(t.z - 1, t.x / 2, t.y / 2))?.let { up ->
                    val hw = up.width / 2; val hh = up.height / 2
                    val src = android.graphics.Rect(t.x % 2 * hw, t.y % 2 * hh, (t.x % 2 + 1) * hw, (t.y % 2 + 1) * hh)
                    image.alpha = (150 * fade).toInt()
                    cv.drawBitmap(up, src, rect, image)
                }
            }
        }
        return moving
    }

    /** Charge les tuiles visibles après une courte pause ; un nouveau cadrage annule les téléchargements en cours. */
    private fun request(mapView: MapView, sp: LocatableSpecies, need: List<TileId>) {
        tileJob?.cancel()
        val missing = need.filter { tiles.get(it) == null && it !in empty }
        if (missing.isEmpty()) return
        tileJob = scope.launch {
            delay(220)
            missing.take(24).forEach { t ->
                launch {
                    val r = gbif.densityTile(sp, t)
                    if (density !== sp || r !is GbifResult.Ok) return@launch
                    val bmp = r.value
                    if (bmp == null) empty += t else tiles.put(t, bmp)
                    mapView.postInvalidate()
                }
            }
        }
    }

    private fun drawObservations(cv: Canvas, pal: MapPalette, zoom: Double, now: Long, w: Float, h: Float): Boolean {
        if (zones.isEmpty() && dots.isEmpty()) return false
        val age = if (calm) 10_000L else now - pointStart
        val grow = progress(pointStart, now, 420)
        zones.forEach { o ->
            val x = sx(mercX(o.lon)); val y = sy(mercY(o.lat))
            val r = metersToPx(o.radiusM, o.lat)
            if (x + r < 0 || y + r < 0 || x - r > w || y - r > h) return@forEach
            softCircle(cv, x, y, max(r, 9 * dp) * (.85f + .15f * ease(grow)), pal.zone, .5f * grow)
        }
        // Regroupement recalculé par demi-niveau de zoom seulement.
        val step = floor(zoom * 2).toInt()
        if (step != clusterStep) { clusterStep = step; clusters = clusterPoints(dots, world, 46.0 * dp) }
        var moving = grow < 1f
        clusters.forEachIndexed { i, c ->
            val x = sx(c.mx); val y = sy(c.my)
            if (x < -60 * dp || y < -60 * dp || x > w + 60 * dp || y > h + 60 * dp) return@forEachIndexed
            val t = ((age - (i % 14) * 28L) / 460f).coerceIn(0f, 1f)
            if (t < 1f) moving = true
            val s = spring(t)
            if (s <= 0f) return@forEachIndexed
            val only = c.members.singleOrNull()
            if (only != null && only.precision == Precision.APPROXIMATE) {
                val r = metersToPx(only.radiusM, only.lat)
                if (r > 8 * dp) {
                    fill.shader = null; fill.color = pal.observed.copy(alpha = .12f * grow).toArgb(); cv.drawCircle(x, y, r, fill)
                    stroke.strokeWidth = dp; stroke.color = pal.observed.copy(alpha = .5f * grow).toArgb(); cv.drawCircle(x, y, r, stroke)
                }
            }
            val r = dotRadius(c) * s
            fill.shader = null
            fill.color = pal.halo.toArgb(); cv.drawCircle(x, y, r + 2 * dp, fill)
            fill.color = pal.observed.toArgb(); cv.drawCircle(x, y, r, fill)
            if (c.count > 1) {
                label.textSize = 12 * dp * s
                cv.drawText(if (c.count > 999) "999+" else c.count.toString(), x, y - (label.ascent() + label.descent()) / 2, label)
            }
        }
        return moving
    }

    private fun drawMe(cv: Canvas, pal: MapPalette) {
        val (lat, lon) = me ?: return
        val x = sx(mercX(lon)); val y = sy(mercY(lat))
        fill.shader = null
        fill.color = pal.me.copy(alpha = .18f).toArgb(); cv.drawCircle(x, y, 18 * dp, fill)
        fill.color = pal.halo.toArgb(); cv.drawCircle(x, y, 8 * dp, fill)
        fill.color = pal.me.toArgb(); cv.drawCircle(x, y, 5.5f * dp, fill)
    }

    /** Bord fondu : la zone ne suggère ni centre ni limite nette. */
    private fun softCircle(cv: Canvas, x: Float, y: Float, r: Float, c: Color, alpha: Float) {
        fill.color = AColor.BLACK
        fill.shader = RadialGradient(
            x, y, max(1f, r), intArrayOf(c.copy(alpha = alpha * .8f).toArgb(), c.copy(alpha = alpha * .7f).toArgb(), c.copy(alpha = 0f).toArgb()),
            floatArrayOf(0f, .7f, 1f), Shader.TileMode.CLAMP,
        )
        cv.drawCircle(x, y, r, fill)
        fill.shader = null
    }

    private fun dotRadius(c: PointCluster): Float = if (c.count == 1) 7 * dp else min(22f, 11f + c.count.toString().length * 3f) * dp

    /** Léger dépassement puis retour, comme une goutte qui se pose. */
    private fun spring(t: Float): Float = if (t >= 1f) 1f else {
        val u = t - 1f
        1f + 2.4f * u * u * u + 1.4f * u * u
    }

    private fun metersToPx(m: Double, lat: Double) = (m / (EARTH_CIRCUMFERENCE_M * cos(Math.toRadians(lat))) * world).toFloat()

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val slack = 14 * dp
        val dot = clusters.map { it to hypot(sx(it.mx) - e.x, sy(it.my) - e.y) }.filter { it.second <= dotRadius(it.first) + slack }.minByOrNull { it.second }?.first
        if (dot != null) {
            val pts = dot.members
            val spread = pts.maxOf { it.lat } - pts.minOf { it.lat } + pts.maxOf { it.lon } - pts.minOf { it.lon }
            if (pts.size > 12 && spread > 1e-4 && mapView.zoomLevelDouble < 17.5) {
                mapView.controller.animateTo(GeoPoint(pts.sumOf { it.lat } / pts.size, pts.sumOf { it.lon } / pts.size), min(18.0, mapView.zoomLevelDouble + 2), 450L)
            } else onSelect(pts)
            return true
        }
        val hit = zones.filter { hypot(sx(mercX(it.lon)) - e.x, sy(mercY(it.lat)) - e.y) <= max(metersToPx(it.radiusM, it.lat), 20 * dp) }
        if (hit.isEmpty()) return false
        onSelect(hit)
        return true
    }

    override fun onDetach(mapView: MapView?) { tileJob?.cancel(); tiles.evictAll() }
}
