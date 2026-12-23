package com.worldgreen.app.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.domain.GeoBox
import com.worldgreen.app.domain.SafeObservation
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.WgTopBar
import com.worldgreen.app.ui.detail.HarmReportSheet
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.navigation.GuideRoute
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.WgTheme

/** Problème de position à expliquer dans la carte du bas. */
private enum class PositionIssue { DENIED, UNAVAILABLE }

/**
 * Carte des localisations connues : zones botaniques WCVP (hors ligne) et observations GBIF (en ligne).
 * [request] non nul : ouverte depuis une fiche, avec un bouton retour. Aucune publicité sur cet écran.
 */
@Composable
fun MapScreen(
    dark: Boolean,
    onToggleDark: () -> Unit,
    onOpenSheet: (String) -> Unit,
    onOpenSpecies: (Long) -> Unit,
    onGuide: (GuideRoute) -> Unit,
    request: MapRequest? = null,
    onBack: (() -> Unit)? = null,
    onEditShared: (String) -> Unit = {},
) {
    val c = appContainer()
    val context = LocalContext.current
    val lang = LocalConfiguration.current.locales[0].language
    val vm: MapViewModel = viewModel { MapViewModel(c, lang) }
    val target by vm.target.collectAsStateWithLifecycle()
    val points by vm.points.collectAsStateWithLifecycle()
    val nearby by vm.nearby.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val shapes by vm.shapes.collectAsStateWithLifecycle()
    val calm = LocalMotion.current.calm
    val shared: com.worldgreen.app.ui.community.CommunityMapViewModel = viewModel { com.worldgreen.app.ui.community.CommunityMapViewModel(c) }
    val layer by shared.state.collectAsStateWithLifecycle()
    val addHere = com.worldgreen.app.ui.community.LocalAddObservation.current
    var sharedSelected by remember { mutableStateOf<List<com.worldgreen.app.domain.community.SharedObservation>>(emptyList()) }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val sharedOverlay = remember { com.worldgreen.app.ui.community.CommunityOverlay(density) { sharedSelected = it } }

    var searching by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var askWhy by rememberSaveable { mutableStateOf(false) }
    var issue by remember { mutableStateOf<PositionIssue?>(null) }
    var me by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var selected by remember { mutableStateOf<List<SafeObservation>>(emptyList()) }
    var harm by remember { mutableStateOf<PlantItem?>(null) }
    val camera = remember { MapCamera() }

    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(request) { if (request != null && !started) { started = true; vm.show(request) } }
    // Retour d'une fiche : même cadrage qu'au départ.
    LaunchedEffect(Unit) {
        vm.lastViewport?.let { v ->
            val y = (com.worldgreen.app.domain.mercY(v.box.north) + com.worldgreen.app.domain.mercY(v.box.south)) / 2
            camera.goTo(com.worldgreen.app.domain.latOfMercY(y), (v.box.west + v.box.east) / 2, v.zoom, false)
        }
    }

    // Position déjà autorisée : distances affichées sans rien demander.
    LaunchedEffect(Unit) { if (hasLocation(context)) locate(context, fresh = false) { l -> if (l != null) me = l } }

    fun aroundMe() {
        searching = false
        issue = null
        vm.locating()
        locate(context, fresh = true) { l ->
            if (!vm.nearby.value.active) return@locate // fermé entre-temps
            if (l == null) { vm.closeNearby(); issue = PositionIssue.UNAVAILABLE } else {
                me = l
                camera.goTo(l.first, l.second, 13.0, !calm)
                vm.searchAround(l.first, l.second, true)
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.any { it }) aroundMe() else issue = PositionIssue.DENIED
    }
    fun aroundCenter() {
        issue = null
        camera.center()?.let { (la, lo) ->
            camera.goTo(la, lo, 12.0, !calm)
            vm.searchAround(la, lo, false)
        }
    }

    val ready = target as? TargetState.Ready
    // Cadrage sur la zone d'origine (à défaut, d'introduction) à l'arrivée d'une espèce.
    LaunchedEffect(ready?.species?.id, shapes.isEmpty()) {
        val r = ready ?: return@LaunchedEffect
        if (shapes.isEmpty() || vm.fitted == r.species.id) return@LaunchedEffect
        vm.fitted = r.species.id
        val codes = r.native.ifEmpty { r.introduced }
        val sel = shapes.filter { it.code in codes }
        if (sel.isNotEmpty()) camera.fit(
            GeoBox(sel.minOf { it.minY }.toDouble(), sel.minOf { it.minX }.toDouble(), sel.maxOf { it.maxY }.toDouble(), sel.maxOf { it.maxX }.toDouble()), !calm,
        )
    }
    val shown = remember(points, nearby, search.filter) {
        if (nearby.active) nearby.species.filter { c.mapIndex.matches(search.filter, it.foods) }.map { it.nearest } else points.items
    }

    // Observations partagées : celles de la plante affichée, ou toutes ; aucune pour une plante interdite.
    LaunchedEffect(target) {
        when (val t = target) {
            TargetState.None -> shared.target(null, false)
            is TargetState.Ready -> shared.target(t.species.name, false)
            else -> shared.target(null, true)
        }
    }
    LaunchedEffect(layer.items, layer.shown, calm) {
        sharedOverlay.calm = calm
        sharedOverlay.set(if (layer.shown) layer.items else emptyList())
        camera.redraw()
    }

    BackHandler(enabled = searching) { searching = false }
    BackHandler(enabled = !searching && nearby.active) { vm.closeNearby() }

    Column(Modifier.fillMaxSize()) {
        if (onBack == null) WgTopBar(stringResource(R.string.tab_map), dark, onToggleDark)
        else Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
            Text(stringResource(R.string.carte_title), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Petit écran ou grande police : bouton d'ajout réduit et carte du bas plus courte (elle défile), sinon tout se recouvrait.
        var mapHeight by remember { mutableStateOf(0) }
        val mapDp = (mapHeight / density).dp
        val compact = mapHeight > 0 && mapDp < 460.dp
        Box(
            Modifier.weight(1f).fillMaxWidth().onSizeChanged { mapHeight = it.height }.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(22.dp)).background(WgTheme.colors.sea),
        ) {
            PlantMapView(
                dark = dark, shapes = shapes,
                native = ready?.native.orEmpty(), introduced = ready?.introduced.orEmpty(),
                density = (ready?.online as? OnlineTarget.Ready)?.species?.takeIf { layer.gbif },
                points = if (layer.gbif || nearby.active) shown else emptyList(), me = me, gbif = c.gbif, camera = camera,
                onViewport = { vm.onViewport(it); shared.onViewport(it) }, onSelect = { selected = it }, modifier = Modifier.fillMaxSize(), top = sharedOverlay,
            )
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val canAddHere = target !is TargetState.Forbidden
                val add: () -> Unit = {
                    val v = vm.lastViewport
                    addHere(ready?.species?.name, if (v != null && v.zoom >= 10) camera.center() else null)
                }
                if (canAddHere && !compact) com.worldgreen.app.ui.community.AddHereButton(Modifier.align(Alignment.End).padding(end = 10.dp, bottom = 8.dp), onClick = add)
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) { Attribution() }
                    if (canAddHere && compact) {
                        com.worldgreen.app.ui.community.AddHereButton(Modifier.padding(horizontal = 8.dp), compact = true, onClick = add)
                    }
                    RoundButton(WgIcons.Gps, stringResource(R.string.carte_near)) { if (hasLocation(context)) aroundMe() else askWhy = true }
                }
                Spacer(Modifier.size(8.dp))
                MapPanel(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp).heightIn(max = if (mapHeight == 0) Dp.Infinity else mapDp * (if (!compact) .58f else if (nearby.active) .57f else .4f))) {
                    val pb = issue
                    when {
                        pb != null -> Box(Modifier.verticalScroll(rememberScrollState())) { IssueCard(
                            title = stringResource(if (pb == PositionIssue.DENIED) R.string.carte_denied_t else R.string.carte_near),
                            body = stringResource(if (pb == PositionIssue.DENIED) R.string.carte_denied_d else R.string.carte_noposition_d),
                            onCenter = ::aroundCenter,
                            onSettings = if (pb == PositionIssue.DENIED) ({ openAppSettings(context) }) else null,
                            onClose = { issue = null },
                        ) }
                        nearby.active -> NearbyPanel(
                            nearby, search.filter, c.mapIndex, onFilter = vm::setFilter, onRetry = vm::retry, onClose = vm::closeNearby,
                            onPick = { s ->
                                camera.goTo(s.nearest.lat, s.nearest.lon, if (s.nearest.radiusM > 3000) 11.0 else 15.0, !calm)
                                selected = listOf(s.nearest)
                            },
                        )
                        else -> Box(Modifier.verticalScroll(rememberScrollState())) { TargetCard(
                            target, points, onRetry = vm::retry, onClear = if (request == null) vm::clearTarget else null,
                            onOpen = { r -> r.sheet?.let { onOpenSheet(it.id) } ?: onOpenSpecies(r.species.id) },
                        ) }
                    }
                }
            }
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SearchPill(Modifier.weight(1f)) { issue = null; searching = true }
                    Spacer(Modifier.width(8.dp))
                    RoundButton(WgIcons.Shield, stringResource(R.string.map_rules_title)) { showRules = true }
                }
                com.worldgreen.app.ui.community.SourceFilter(layer, shared::toggleShared, shared::toggleGbif)
            }
            androidx.compose.animation.AnimatedVisibility(
                searching, Modifier.fillMaxSize(),
                enter = if (calm) fadeIn(tween(120)) else fadeIn(tween(Motion.SHORT)) + slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { -it / 14 },
                exit = if (calm) fadeOut(tween(90)) else fadeOut(tween(120)) + slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { -it / 18 },
            ) {
                MapSearchPanel(search, vm::setQuery, vm::setFilter, onClose = { searching = false }) { hit ->
                    searching = false
                    vm.show(MapRequest(hit.hit.name))
                }
            }
        }
    }

    if (selected.isNotEmpty()) {
        ObservationSheet(
            selected, me, vm,
            onDismiss = { selected = emptyList() },
            onOpenSheet = { selected = emptyList(); onOpenSheet(it) },
            onOpenSpecies = { selected = emptyList(); onOpenSpecies(it) },
            onGuide = { selected = emptyList(); onGuide(it) },
            onHarm = { selected = emptyList(); harm = it },
            onShow = if (nearby.active) ({ name -> selected = emptyList(); vm.show(MapRequest(name)) }) else null,
        )
    }
    if (sharedSelected.isNotEmpty()) com.worldgreen.app.ui.community.CommunitySheet(
        sharedSelected, me, shared, onDismiss = { sharedSelected = emptyList() },
        onOpenSpecies = { sharedSelected = emptyList(); onOpenSpecies(it) },
        onGuide = { sharedSelected = emptyList(); onGuide(it) },
        onEdit = { sharedSelected = emptyList(); onEditShared(it) },
    )
    harm?.let { HarmReportSheet(plant = it, onDismiss = { harm = null }) }
    if (showRules) RulesSheet { showRules = false }
    if (askWhy) AlertDialog(
        onDismissRequest = { askWhy = false },
        icon = { Icon(WgIcons.Gps, null) },
        title = { Text(stringResource(R.string.carte_near_why_t)) },
        text = { Text(stringResource(R.string.carte_near_why_d)) },
        confirmButton = {
            TextButton(onClick = {
                askWhy = false
                permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }) { Text(stringResource(R.string.carte_continue)) }
        },
        dismissButton = { TextButton(onClick = { askWhy = false }) { Text(stringResource(R.string.carte_cancel)) } },
    )
}

/** Attribution obligatoire des tuiles et des observations, toujours visible sur la carte. */
@Composable
private fun Attribution() {
    val uri = LocalUriHandler.current
    Text(
        stringResource(R.string.carte_attribution), fontSize = 10.sp, lineHeight = 13.sp, color = Color(0xFF333333),
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Color.White.copy(alpha = .82f))
            .clickable { uri.openUri("https://www.openstreetmap.org/copyright") }.padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = CircleShape, color = cs.surface, contentColor = cs.primary, border = BorderStroke(1.dp, cs.outlineVariant), shadowElevation = 2.dp) {
        Icon(icon, label, Modifier.padding(12.dp).size(24.dp))
    }
}

@Composable
private fun SearchPill(modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onClick, modifier = modifier, shape = CircleShape, color = cs.surface, border = BorderStroke(1.dp, cs.outlineVariant), shadowElevation = 2.dp) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Search, stringResource(R.string.carte_search_open), Modifier.size(22.dp), tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.carte_search_hint), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MapPanel(modifier: Modifier, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = cs.surface, border = BorderStroke(1.dp, cs.outlineVariant), shadowElevation = 3.dp) { content() }
}

@Composable
private fun IssueCard(title: String, body: String, onCenter: () -> Unit, onSettings: (() -> Unit)?, onClose: () -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(WgIcons.Close, stringResource(R.string.cd_close), Modifier.size(20.dp)) }
        }
        Muted(body, Modifier.padding(end = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (onSettings != null) TextButton(onClick = onSettings) { Text(stringResource(R.string.carte_settings)) }
            TextButton(onClick = onCenter) { Text(stringResource(R.string.carte_near_map)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RulesSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.map_rules_title), style = MaterialTheme.typography.titleLarge)
            listOf(R.string.map_rule_banned, R.string.carte_rule_status, R.string.carte_rule_source, R.string.carte_rule_guide, R.string.communaute_map_rule)
                .forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
            Text(stringResource(R.string.carte_sources_t), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
            Muted(stringResource(R.string.carte_sources_d), small = true)
        }
    }
}

private fun hasLocation(c: Context) =
    ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Position actuelle (l'approximative suffit), sinon la dernière connue ; null si aucune. */
@SuppressLint("MissingPermission")
private fun locate(context: Context, fresh: Boolean, onResult: (Pair<Double, Double>?) -> Unit) {
    val client = LocationServices.getFusedLocationProviderClient(context)
    fun Location?.pair() = this?.let { it.latitude to it.longitude }
    fun last() { client.lastLocation.addOnSuccessListener { onResult(it.pair()) }.addOnFailureListener { onResult(null) } }
    if (!fresh) { last(); return }
    // Précision équilibrée = Wi-Fi et antennes : sans réseau autour, elle ne trouvait rien. Avec la position précise autorisée, le GPS sert aussi.
    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    client.getCurrentLocation(if (fine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY, CancellationTokenSource().token)
        .addOnSuccessListener { l -> if (l != null) onResult(l.pair()) else last() }
        .addOnFailureListener { last() }
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
}
