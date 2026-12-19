package com.worldgreen.app.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.location.LocationServices
import com.worldgreen.app.R
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.DemoFlag
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.WgTopBar
import com.worldgreen.app.ui.detail.HarmButton
import com.worldgreen.app.ui.detail.HarmReportSheet
import com.worldgreen.app.domain.isProtected
import com.worldgreen.app.ui.guide.formatDistance
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.navigation.GuideRoute
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.TilesOverlay

/** Carte (osmdroid + tuiles OpenStreetMap). Données de démonstration, règles d'affichage du prototype. */
@Composable
fun MapScreen(dark: Boolean, onToggleDark: () -> Unit, onOpen: (String) -> Unit, onGuide: (GuideRoute) -> Unit) {
    val c = appContainer()
    val vm: MapViewModel = viewModel { MapViewModel(c.plants, c.settings) }
    val state by vm.state.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    /** Plante visée par un signalement d'atteinte (espèce protégée), ouvert depuis la fiche d'un point. */
    var harmId by rememberSaveable { mutableStateOf<String?>(null) }
    val myLocation = rememberLastLocation()

    Column(Modifier.fillMaxSize()) {
        WgTopBar(stringResource(R.string.tab_map), dark, onToggleDark)
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                .clip(MaterialTheme.shapes.medium).background(WgTheme.colors.sea),
        ) {
            OsmMap(state.observations, dark, onSelect = { selected = it.index }, modifier = Modifier.fillMaxSize())
            DemoFlag(stringResource(R.string.map_demo), Modifier.align(Alignment.TopStart).padding(10.dp))
            IconButton(
                onClick = { showRules = true },
                colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = .9f)),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            ) { Icon(WgIcons.Shield, stringResource(R.string.map_rules_title), tint = MaterialTheme.colorScheme.primary) }
            // Attribution obligatoire des tuiles OSM
            Text(
                "© OpenStreetMap contributors",
                fontSize = 10.sp,
                color = Color(0xFF333333),
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color.White.copy(alpha = .75f), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        Legend()
    }

    val obs = state.observations.firstOrNull { it.index == selected }
    if (obs != null) {
        PointSheet(
            obs, myLocation,
            onDismiss = { selected = null },
            onOpen = { selected = null; onOpen(it) },
            onGuide = { selected = null; onGuide(it) },
            onHarm = { selected = null; harmId = it },
        )
    }
    val harmPlant = harmId?.let { id -> state.observations.firstOrNull { it.item?.id == id }?.item }
    if (harmPlant != null) HarmReportSheet(plant = harmPlant, onDismiss = { harmId = null })
    if (showRules) RulesSheet(state.hiddenBanned) { showRules = false }
}

@Composable
private fun Legend() {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendItem({ Box(Modifier.size(10.dp).background(cs.primary, CircleShape)) }, stringResource(R.string.legend_obs))
        LegendItem({ Box(Modifier.size(13.dp).background(WgTheme.colors.rareZone.copy(alpha = .6f), CircleShape)) }, stringResource(R.string.legend_rare))
        LegendItem({ Box(Modifier.size(10.dp).background(cs.outline, RoundedCornerShape(2.5.dp))) }, stringResource(R.string.legend_private))
    }
}

@Composable
private fun LegendItem(swatch: @Composable () -> Unit, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        swatch(); Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OsmMap(observations: List<Observation>, dark: Boolean, onSelect: (Observation) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val primary = MaterialTheme.colorScheme.primary.toArgb()
    val outline = MaterialTheme.colorScheme.outline.toArgb()
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    val rare = WgTheme.colors.rareZone

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            minZoomLevel = 2.5
            controller.setZoom(3.4)
            controller.setCenter(GeoPoint(2.0, 18.0))
        }
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs); mapView.onDetach() }
    }
    LaunchedEffect(dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) TilesOverlay.INVERT_COLORS else null)
        mapView.invalidate()
    }
    LaunchedEffect(observations, primary) {
        mapView.overlays.clear()
        val px = { dp: Int -> with(density) { dp.dp.roundToPx() } }
        observations.forEach { o ->
            val point = GeoPoint(o.lat, o.lon)
            when (o.kind) {
                ObsKind.RARE_ZONE -> {
                    // « Flou » : cercles concentriques semi-transparents, aucun point exact.
                    listOf(1.0, .78, .56, .34).forEach { f ->
                        mapView.overlays.add(Polygon(mapView).apply {
                            setPoints(Polygon.pointsAsCircle(point, o.radiusM * f))
                            fillPaint.color = rare.copy(alpha = .16f).toArgb()
                            outlinePaint.color = android.graphics.Color.TRANSPARENT
                            outlinePaint.strokeWidth = 0f
                            setOnClickListener { _, _, _ -> onSelect(o); true }
                        })
                    }
                }
                ObsKind.EXACT, ObsKind.PRIVATE -> mapView.overlays.add(Marker(mapView).apply {
                    position = point
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = GradientDrawable().apply {
                        shape = if (o.kind == ObsKind.PRIVATE) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
                        if (o.kind == ObsKind.PRIVATE) cornerRadius = px(3).toFloat()
                        setColor(if (o.kind == ObsKind.PRIVATE) outline else primary)
                        setStroke(px(2), surface)
                        setSize(px(16), px(16))
                    }
                    setOnMarkerClickListener { _, _ -> onSelect(o); true }
                })
            }
        }
        mapView.invalidate()
    }
    AndroidView(factory = { mapView }, modifier = modifier)
}

/** Dernière position connue (si l'utilisateur l'a autorisée), pour afficher une distance indicative. */
@SuppressLint("MissingPermission")
@Composable
private fun rememberLastLocation(): Location? {
    val context = LocalContext.current
    var loc by remember { mutableStateOf<Location?>(null) }
    LaunchedEffect(Unit) {
        val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (ok) LocationServices.getFusedLocationProviderClient(context).lastLocation.addOnSuccessListener { loc = it }
    }
    return loc
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PointSheet(
    o: Observation,
    me: Location?,
    onDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onGuide: (GuideRoute) -> Unit,
    onHarm: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val wg = WgTheme.colors
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(R.string.map_obs_title, o.zone), style = MaterialTheme.typography.titleLarge)
            DemoFlag(stringResource(R.string.demo), Modifier.padding(vertical = 8.dp))
            val p = o.item
            if (p == null) { Muted(stringResource(R.string.map_obs_empty)); return@Column }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))) { PlantPhoto(p.id, p.plante.famille, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(p.name, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Text(p.plante.nomScientifique.orEmpty(), style = ScientificStyle.copy(fontSize = 14.sp), color = cs.onSurfaceVariant)
                    val dist = me?.let {
                        val r = FloatArray(1)
                        Location.distanceBetween(it.latitude, it.longitude, o.lat, o.lon, r)
                        (r[0] - if (o.kind == ObsKind.RARE_ZONE) o.radiusM.toFloat() else 0f).coerceAtLeast(0f)
                    }
                    Row(
                        Modifier.padding(top = 6.dp).background(cs.secondaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(WgIcons.Walk, null, Modifier.size(16.dp), tint = cs.onSecondaryContainer)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (dist == null) stringResource(R.string.map_dist_unknown)
                            else stringResource(if (o.kind == ObsKind.RARE_ZONE) R.string.map_dist_zone else R.string.map_dist_you, formatDistance(dist.toDouble())),
                            fontSize = 12.5.sp, color = cs.onSecondaryContainer,
                        )
                    }
                }
            }
            when (o.kind) {
                ObsKind.PRIVATE -> Note(WgIcons.Lock, stringResource(R.string.map_private_t), stringResource(R.string.map_private_d), cs.surfaceContainerHigh, cs.onSurface)
                ObsKind.RARE_ZONE -> Note(WgIcons.Star, stringResource(R.string.map_rare_t), stringResource(R.string.map_rare_d), wg.warnBg, wg.warnFg)
                ObsKind.EXACT -> Unit
            }
            // Espèce protégée : « Signaler une atteinte » (abattage, arrachage, trafic…), comme dans le prototype.
            if (isProtected(p.plante)) HarmButton({ onHarm(p.id) }, Modifier.padding(top = 12.dp))
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                FilledTonalButton(onClick = { onOpen(p.id) }) { Text(stringResource(R.string.map_open_sheet)) }
                if (o.kind != ObsKind.PRIVATE) { // jamais de guidage vers un terrain privé
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        onGuide(GuideRoute(p.id, p.name, o.lat, o.lon, rare = o.kind == ObsKind.RARE_ZONE, radiusM = o.radiusM))
                    }) {
                        Icon(WgIcons.Nav, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (o.kind == ObsKind.RARE_ZONE) R.string.map_guide_zone else R.string.map_guide))
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, bg: Color, fg: Color) {
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).background(bg, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, fontWeight = FontWeight.Medium, color = fg, fontSize = 14.sp)
            Text(body, color = fg, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RulesSheet(hidden: Int, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
            Text(stringResource(R.string.map_rules_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
            Text(stringResource(R.string.map_rule_rare), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
            Text(stringResource(R.string.map_rule_banned), style = MaterialTheme.typography.bodyMedium)
            if (hidden > 0) Muted(pluralStringResource(R.plurals.map_hidden, hidden, hidden), Modifier.padding(bottom = 8.dp), small = true)
            Text(stringResource(R.string.map_rule_guide), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            Muted(stringResource(R.string.map_demo_note), Modifier.padding(top = 12.dp), small = true)
        }
    }
}
