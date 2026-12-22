package com.worldgreen.app.ui.community

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.worldgreen.app.domain.EARTH_CIRCUMFERENCE_M
import com.worldgreen.app.domain.community.PublicPlace
import com.worldgreen.app.ui.motion.LocalMotion
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.cos
import kotlin.math.ln

/** Demande de recentrage ; [n] change à chaque demande, même pour un lieu identique. */
data class Focus(val lat: Double, val lon: Double, val zoom: Double, val n: Int = 0)

/** Zoom qui montre un cercle de [radiusM] mètres dans une petite carte. */
fun zoomFor(radiusM: Double, lat: Double): Double =
    (ln(EARTH_CIRCUMFERENCE_M * cos(Math.toRadians(lat)) / (radiusM.coerceAtLeast(60.0) * 2 * 256) * 100) / ln(2.0)).coerceIn(5.0, 17.0)

/** Petite carte osmdroid : choix de la position ([onMove]) ou simple aperçu de la zone publique ([onMove] null). */
@Composable
fun PickerMap(dark: Boolean, pin: Pair<Double, Double>?, place: PublicPlace?, focus: Focus, modifier: Modifier = Modifier, onMove: ((Double, Double) -> Unit)? = null) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val dp = LocalDensity.current.density
    val calm = LocalMotion.current.calm
    val move by rememberUpdatedState(onMove)
    val locked = onMove == null
    val overlay = remember { PinOverlay(dp, locked) { la, lo -> move?.invoke(la, lo) } }
    val map = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(!locked)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            isHorizontalMapRepetitionEnabled = false; isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(85.0, -85.0, 0); setScrollableAreaLimitLongitude(-180.0, 180.0, 0)
            minZoomLevel = 2.5; maxZoomLevel = 19.0
            controller.setZoom(focus.zoom); controller.setCenter(GeoPoint(focus.lat, focus.lon))
            overlays.add(overlay)
            if (locked) setOnTouchListener { _, _ -> true }
        }
    }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) map.onResume() else if (e == Lifecycle.Event.ON_PAUSE) map.onPause() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); map.onDetach() }
    }
    LaunchedEffect(dark) { map.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERT_COLORS else null); map.invalidate() }
    LaunchedEffect(pin, place) { overlay.pin = pin; overlay.place = place; map.invalidate() }
    LaunchedEffect(focus) {
        if (calm || locked) { map.controller.setZoom(focus.zoom); map.controller.setCenter(GeoPoint(focus.lat, focus.lon)) }
        else map.controller.animateTo(GeoPoint(focus.lat, focus.lon), focus.zoom, 600L)
    }
    AndroidView(factory = { map }, modifier = modifier)
}

fun hasAnyLocation(c: Context) = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    .any { ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED }

/** Position actuelle avec sa précision ; null si le téléphone n'en a pas. Une ancienne position n'est jamais proposée. */
@SuppressLint("MissingPermission")
fun currentPosition(context: Context, onResult: (Location?) -> Unit) {
    LocationServices.getFusedLocationProviderClient(context)
        .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
        .addOnSuccessListener { onResult(it) }.addOnFailureListener { onResult(null) }
}
