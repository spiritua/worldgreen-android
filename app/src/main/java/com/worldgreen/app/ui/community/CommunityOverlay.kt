package com.worldgreen.app.ui.community

import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.worldgreen.app.domain.EARTH_CIRCUMFERENCE_M
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.community.PublicPlace
import com.worldgreen.app.domain.community.SharedObservation
import com.worldgreen.app.domain.mercX
import com.worldgreen.app.domain.mercY
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Couleur des observations WorldGreen, distincte de GBIF (orange), des zones (vert, bleu) et de « ma position » (bleu). */
val CommunityColor = Color(0xFF7A3E9D)

/** Repère écran de l'image en cours, en Mercator normalisé (même méthode que PlantMapView). */
internal class Frame {
    private val a = Point()
    private val b = Point()
    var ox = 0.0; var oy = 0.0; var world = 0.0
    fun read(v: MapView): Boolean {
        v.projection.toPixels(GeoPoint(0.0, -90.0), a); v.projection.toPixels(GeoPoint(0.0, 90.0), b)
        world = (b.x - a.x) * 2.0; ox = a.x - world / 4; oy = a.y - world / 2
        return world > 0
    }
    fun x(lon: Double) = (ox + mercX(lon) * world).toFloat()
    fun y(lat: Double) = (oy + mercY(lat) * world).toFloat()
    fun px(m: Double, lat: Double) = (m / (EARTH_CIRCUMFERENCE_M * cos(Math.toRadians(lat))) * world).toFloat()
}

/** Observations partagées : losanges violets (forme et couleur différentes des points GBIF), zones pour les espèces floutées. */
class CommunityOverlay(private val dp: Float, private val onSelect: (List<SharedObservation>) -> Unit) : Overlay() {
    private class Group(val lat: Double, val lon: Double, val members: List<SharedObservation>)

    private var points: List<SharedObservation> = emptyList()
    private var zones: List<List<SharedObservation>> = emptyList()
    private var groups: List<Group> = emptyList()
    private var step = Int.MIN_VALUE
    private var start = 0L
    var calm = false
    private val f = Frame()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD; color = AColor.WHITE }
    private val path = Path()

    fun set(list: List<SharedObservation>) {
        val had = points.isNotEmpty() || zones.isNotEmpty()
        val (z, p) = list.partition { it.precision == Precision.BLURRED }
        points = p
        zones = z.groupBy { it.lat to it.lon }.values.toList()
        step = Int.MIN_VALUE
        if (!had) start = SystemClock.uptimeMillis()
    }

    private fun diamond(cv: Canvas, x: Float, y: Float, r: Float) {
        path.reset(); path.moveTo(x, y - r); path.lineTo(x + r, y); path.lineTo(x, y + r); path.lineTo(x - r, y); path.close()
        cv.drawPath(path, fill)
    }

    private fun size(n: Int) = if (n == 1) 9 * dp else min(24f, 13f + n.toString().length * 3f) * dp

    private fun number(cv: Canvas, n: Int, x: Float, y: Float) {
        label.textSize = 12 * dp
        cv.drawText(if (n > 999) "999+" else "$n", x, y - (label.ascent() + label.descent()) / 2, label)
    }

    override fun draw(cv: Canvas, v: MapView, shadow: Boolean) {
        if (shadow || points.isEmpty() && zones.isEmpty() || !f.read(v)) return
        val w = v.width.toFloat(); val h = v.height.toFloat()
        val s = floor(v.zoomLevelDouble * 2).toInt()
        if (s != step) {
            step = s
            val cell = 44.0 * dp
            groups = points.groupBy { floor(mercX(it.lon) * f.world / cell).toLong() to floor(mercY(it.lat) * f.world / cell).toLong() }.values
                .map { g -> Group(g.sumOf { it.lat } / g.size, g.sumOf { it.lon } / g.size, g) }
        }
        val t = if (calm) 1f else ((SystemClock.uptimeMillis() - start) / 420f).coerceIn(0f, 1f)
        val grow = 1f - (1f - t) * (1f - t) * (1f - t)
        val violet = CommunityColor.toArgb()
        zones.forEach { z ->
            val o = z.first(); val x = f.x(o.lon); val y = f.y(o.lat); val r = max(f.px(o.radiusM.toDouble(), o.lat), 12 * dp) * grow
            if (x + r < 0 || y + r < 0 || x - r > w || y - r > h) return@forEach
            fill.color = CommunityColor.copy(alpha = .16f).toArgb(); cv.drawCircle(x, y, r, fill)
            line.strokeWidth = 1.5f * dp; line.color = CommunityColor.copy(alpha = .6f).toArgb(); line.pathEffect = DashPathEffect(floatArrayOf(6 * dp, 5 * dp), 0f)
            cv.drawCircle(x, y, r, line)
            if (z.size > 1) { fill.color = violet; cv.drawCircle(x, y, 11 * dp * grow, fill); number(cv, z.size, x, y) }
        }
        groups.forEach { g ->
            val x = f.x(g.lon); val y = f.y(g.lat)
            if (x < -40 * dp || y < -40 * dp || x > w + 40 * dp || y > h + 40 * dp) return@forEach
            val one = g.members.singleOrNull()
            if (one != null && one.precision == Precision.APPROXIMATE) f.px(one.radiusM.toDouble(), one.lat).let { r ->
                if (r > 10 * dp) { fill.color = CommunityColor.copy(alpha = .13f).toArgb(); cv.drawCircle(x, y, r * grow, fill) }
            }
            val r = size(g.members.size) * grow
            fill.color = AColor.WHITE; diamond(cv, x, y, r + 2.5f * dp)
            fill.color = violet; diamond(cv, x, y, r)
            // Pas encore confirmée : cœur blanc.
            if (one != null && !one.confirmed) { fill.color = AColor.WHITE; diamond(cv, x, y, r * .42f) }
            if (g.members.size > 1) number(cv, g.members.size, x, y)
        }
        if (t < 1f) v.postInvalidateOnAnimation()
    }

    override fun onSingleTapConfirmed(e: MotionEvent, v: MapView): Boolean {
        if (points.isEmpty() && zones.isEmpty() || !f.read(v)) return false
        val hit = groups.map { it to hypot(f.x(it.lon) - e.x, f.y(it.lat) - e.y) }.filter { it.second <= size(it.first.members.size) + 12 * dp }.minByOrNull { it.second }?.first
        if (hit != null) {
            val m = hit.members
            val spread = m.maxOf { it.lat } - m.minOf { it.lat } + m.maxOf { it.lon } - m.minOf { it.lon }
            if (m.size > 8 && spread > 1e-4 && v.zoomLevelDouble < 17.5) v.controller.animateTo(GeoPoint(hit.lat, hit.lon), min(18.0, v.zoomLevelDouble + 2), if (calm) 0L else 450L)
            else onSelect(m)
            return true
        }
        val z = zones.filter { hypot(f.x(it[0].lon) - e.x, f.y(it[0].lat) - e.y) <= max(f.px(it[0].radiusM.toDouble(), it[0].lat), 16 * dp) }.flatten()
        if (z.isEmpty()) return false
        onSelect(z)
        return true
    }
}

/**
 * Repère de l'ajout : on le pose d'un toucher ou on le fait glisser. [place] dessine la zone que tout le monde verra.
 * [locked] : simple aperçu, le repère ne bouge pas et n'est pas affiché si la position publique est une zone.
 */
class PinOverlay(private val dp: Float, private val locked: Boolean, private val onMove: (Double, Double) -> Unit) : Overlay() {
    var pin: Pair<Double, Double>? = null
    var place: PublicPlace? = null
    private var dragging = false
    private var dx = 0f
    private var dy = 0f
    private val f = Frame()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    override fun draw(cv: Canvas, v: MapView, shadow: Boolean) {
        if (shadow || !f.read(v)) return
        place?.let { p ->
            val x = f.x(p.lon); val y = f.y(p.lat); val r = max(f.px(p.radiusM, p.lat), 10 * dp)
            fill.color = CommunityColor.copy(alpha = .16f).toArgb(); cv.drawCircle(x, y, r, fill)
            line.strokeWidth = 4 * dp; line.color = 0xCCFFFFFF.toInt(); cv.drawCircle(x, y, r, line)
            line.strokeWidth = 2 * dp; line.color = CommunityColor.toArgb(); cv.drawCircle(x, y, r, line)
        }
        if (locked && place?.precision == Precision.BLURRED) return
        val (la, lo) = (if (locked) place?.let { it.lat to it.lon } else pin) ?: return
        val x = f.x(lo); val tip = f.y(la); val lift = if (dragging) 8 * dp else 0f; val r = 13 * dp; val cy = tip - 26 * dp - lift
        fill.color = 0x33000000; cv.drawOval(x - 7 * dp, tip - 3 * dp, x + 7 * dp, tip + 3 * dp, fill)
        fill.color = CommunityColor.toArgb()
        path.reset(); path.moveTo(x - r * .8f, cy + r * .6f); path.lineTo(x, tip - lift); path.lineTo(x + r * .8f, cy + r * .6f); path.close()
        cv.drawPath(path, fill); cv.drawCircle(x, cy, r, fill)
        fill.color = AColor.WHITE; cv.drawCircle(x, cy, 5 * dp, fill)
    }

    private fun move(v: MapView, x: Float, y: Float) {
        val g = v.projection.fromPixels(x.toInt(), y.toInt())
        val p = g.latitude.coerceIn(-83.99, 83.99) to g.longitude.coerceIn(-180.0, 179.9999)
        pin = p; onMove(p.first, p.second); v.invalidate()
    }

    override fun onSingleTapConfirmed(e: MotionEvent, v: MapView): Boolean { if (!locked) move(v, e.x, e.y); return true }

    override fun onTouchEvent(e: MotionEvent, v: MapView): Boolean {
        val p = pin
        if (locked || p == null || !f.read(v)) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dx = f.x(p.second) - e.x; dy = f.y(p.first) - e.y
                dragging = abs(dx) < 26 * dp && dy > -14 * dp && dy < 52 * dp
            }
            MotionEvent.ACTION_MOVE -> if (dragging) move(v, e.x + dx, e.y + dy)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) { dragging = false; v.invalidate(); return true }
            MotionEvent.ACTION_POINTER_DOWN -> dragging = false
        }
        return dragging
    }
}
