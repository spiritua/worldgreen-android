package com.worldgreen.app.ui.guide

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.worldgreen.app.R
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.navigation.GuideRoute
import com.worldgreen.app.ui.theme.Motion
import java.util.Locale
import kotlin.math.roundToInt

private const val ARRIVAL_M = 15.0
private const val WALK_M_PER_MIN = 75.0 // 4,5 km/h

fun formatDistance(m: Double): String = when {
    m < 1000 -> "${maxOf(10, (m / 10).roundToInt() * 10)} m"
    m < 100_000 -> String.format(Locale.getDefault(), "%.1f km", m / 1000)
    else -> "${(m / 1000).roundToInt()} km"
}

/**
 * Guidage à pied « boussole » : flèche vers le point (cap GPS initial), distance et temps à pied.
 * Position floutée ou imprécise : la cible est le centre de la zone et le guidage s'arrête à son bord.
 * Dernier garde-fou : sans nom scientifique, ou pour une plante interdite, l'écran refuse de guider.
 * Pas de publicité sur cet écran (règle).
 */
@Composable
fun GuideScreen(route: GuideRoute, onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasLocation(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = res.values.any { it }
    }
    val rules = appContainer().mapIndex
    val permitted by produceState<Boolean?>(null, route) {
        value = route.scientific.isNotBlank() && !LocationGuard.isForbidden(listOf(route.scientific, route.label), rules.guard())
    }
    val zone = route.radiusM > 0.0
    LaunchedEffect(permitted) {
        if (permitted == true && !granted) ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    val location = rememberLocationUpdates(granted)
    val heading = rememberHeading(location)

    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(cs.surface)) {
        // Bandeau supérieur
        Row(
            Modifier.fillMaxWidth().background(cs.primaryContainer).padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(WgIcons.Close, stringResource(R.string.cd_close), tint = cs.onPrimaryContainer) }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (zone) R.string.guide_to_zone else R.string.guide_to, route.label),
                    style = MaterialTheme.typography.titleMedium, color = cs.onPrimaryContainer,
                )
                Text(stringResource(R.string.guide_compass_mode), fontSize = 12.sp, color = cs.onPrimaryContainer.copy(alpha = .8f))
            }
        }
        if (permitted != true) {
            if (permitted == false) CenterMessage(stringResource(R.string.carte_guide_refused)) { OutlinedButton(onClick = onClose) { Text(stringResource(R.string.guide_finish)) } }
            return@Column
        }

        val loc = location
        if (!granted) {
            CenterMessage(stringResource(R.string.guide_need_location)) {
                Button(onClick = { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }) {
                    Text(stringResource(R.string.guide_allow_location))
                }
            }
            return@Column
        }
        if (loc == null) { CenterMessage(stringResource(R.string.guide_locating)) {}; return@Column }

        val res = FloatArray(2)
        Location.distanceBetween(loc.latitude, loc.longitude, route.lat, route.lon, res)
        val toCenter = res[0].toDouble()
        val bearing = res[1]
        val remaining = (toCenter - route.radiusM).coerceAtLeast(0.0)
        val arrived = if (zone) toCenter <= route.radiusM else toCenter <= ARRIVAL_M

        AnimatedContent(arrived, transitionSpec = { (fadeIn() + scaleIn(initialScale = .9f)) togetherWith fadeOut() }, label = "arrive") { done ->
            if (done) {
                CenterMessage(
                    stringResource(if (route.rare) R.string.guide_arrived_zone else if (zone) R.string.carte_guide_arrived_area else R.string.guide_arrived),
                    title = stringResource(R.string.guide_arrived_title),
                ) { OutlinedButton(onClick = onClose) { Text(stringResource(R.string.guide_finish)) } }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Compass(heading = heading, bearing = bearing, modifier = Modifier.fillMaxWidth(.82f).aspectRatio(1f))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(formatDistance(remaining), fontSize = 40.sp, fontWeight = FontWeight.Medium)
                        val minutes = maxOf(1, (remaining / WALK_M_PER_MIN).roundToInt())
                        Muted(stringResource(R.string.guide_walk_time, minutes))
                        if (heading == null) Muted(stringResource(R.string.guide_no_compass, bearing.roundToInt().mod(360)), Modifier.padding(top = 8.dp), small = true)
                        if (route.rare) Muted(stringResource(R.string.guide_rare_note), Modifier.padding(top = 8.dp), small = true)
                        else if (zone) Muted(stringResource(R.string.carte_guide_area), Modifier.padding(top = 8.dp), small = true)
                        Muted(stringResource(R.string.carte_guide_direct), Modifier.padding(top = 8.dp), small = true)
                    }
                    OutlinedButton(onClick = onClose) { Text(stringResource(R.string.guide_stop)) }
                }
            }
        }
    }
}

@Composable
private fun CenterMessage(msg: String, title: String? = null, action: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(WgIcons.Walk, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        if (title != null) Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 6.dp))
        Text(msg, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        action()
    }
}

/** Cadran : rose tournant selon le cap du téléphone, flèche vers la cible (rotation au plus court). */
@Composable
private fun Compass(heading: Float?, bearing: Float, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val dialRot = remember { Animatable(0f) }
    val arrowRot = remember { Animatable(0f) }
    val h = heading ?: 0f
    LaunchedEffect(h) { dialRot.animateTo(shortest(dialRot.value, -h), spring(stiffness = 120f)) }
    LaunchedEffect(h, bearing) { arrowRot.animateTo(shortest(arrowRot.value, bearing - h), spring(stiffness = 120f)) }
    val navPath = remember { PathParser().parsePathString("M12 2 4.5 20.29l.71.71L12 18l6.79 3 .71-.71z").toPath() }
    val north = stringResource(R.string.guide_north)
    val measurer = rememberTextMeasurer()
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)
            drawCircle(cs.surfaceContainerHigh, r, c)
            drawCircle(cs.outlineVariant, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            rotate(dialRot.value, c) {
                for (i in 0 until 72) {
                    val major = i % 18 == 0
                    rotate(i * 5f, c) {
                        drawLine(
                            if (i == 0) cs.error else cs.outline,
                            Offset(c.x, c.y - r + 6.dp.toPx()),
                            Offset(c.x, c.y - r + (if (major) 22 else 12).dp.toPx()),
                            if (major) 3.dp.toPx() else 1.dp.toPx(),
                        )
                    }
                }
                // Repère « N » qui tourne avec la rose
                val layout = measurer.measure(north, TextStyle(color = cs.error, fontWeight = FontWeight.Bold, fontSize = 16.sp))
                drawText(layout, topLeft = Offset(c.x - layout.size.width / 2f, c.y - r + 26.dp.toPx()))
            }
            val s = r * 1.0f / 24f
            rotate(arrowRot.value, c) {
                translate(c.x - 12f * s, c.y - 12f * s) {
                    scale(s, s, pivot = Offset.Zero) { drawPath(navPath, cs.primary) }
                }
            }
        }
    }
}

/** Angle cible le plus proche de `current` (évite le tour complet 359° -> 0°). */
private fun shortest(current: Float, target: Float): Float {
    var delta = (target - current) % 360f
    if (delta > 180f) delta -= 360f
    if (delta < -180f) delta += 360f
    return current + delta
}

private fun hasLocation(c: Context) =
    ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Localisation fusionnée (Google Play services), mise à jour toutes les ~2 s. */
@SuppressLint("MissingPermission")
@Composable
private fun rememberLocationUpdates(granted: Boolean): Location? {
    val context = LocalContext.current
    var loc by remember { mutableStateOf<Location?>(null) }
    DisposableEffect(granted) {
        if (!granted) return@DisposableEffect onDispose { }
        val client = LocationServices.getFusedLocationProviderClient(context)
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) { result.lastLocation?.let { loc = it } }
        }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L).setMinUpdateIntervalMillis(1000L).build()
        client.requestLocationUpdates(req, cb, Looper.getMainLooper())
        onDispose { client.removeLocationUpdates(cb) }
    }
    return loc
}

/** Cap du téléphone en degrés (0 = nord géographique) via le capteur de rotation. null si indisponible. */
@Composable
private fun rememberHeading(location: Location?): Float? {
    val context = LocalContext.current
    var heading by remember { mutableStateOf<Float?>(null) }
    var declination by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(location?.latitude?.roundToInt(), location?.longitude?.roundToInt()) {
        location?.let {
            declination = GeomagneticField(it.latitude.toFloat(), it.longitude.toFloat(), it.altitude.toFloat(), System.currentTimeMillis()).declination
        }
    }
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensor == null) return@DisposableEffect onDispose { }
        val rot = FloatArray(9); val orient = FloatArray(3)
        var smooth = Float.NaN
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, orient)
                val az = (Math.toDegrees(orient[0].toDouble()).toFloat() + declination + 360f) % 360f
                smooth = if (smooth.isNaN()) az else (smooth + 0.15f * (shortest(smooth, az) - smooth) + 360f) % 360f
                heading = smooth
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }
    return heading
}
