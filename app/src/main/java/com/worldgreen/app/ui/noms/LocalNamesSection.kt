package com.worldgreen.app.ui.noms

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueSpecies
import com.worldgreen.app.data.catalogue.Region
import com.worldgreen.app.data.noms.LocalName
import com.worldgreen.app.data.noms.RegionShape
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.WgTheme

/** Nombre de langues affichées avant « Toutes les langues ». */
private const val SHOWN_LANGS = 8

/**
 * Section « Noms locaux » de la fiche catalogue : noms groupés par langue (français, anglais, langues
 * d'Afrique centrale et de l'Ouest d'abord), avec pays et source ; puis la carte des noms locaux.
 * Données hors ligne (assets/noms) ; rien n'est affiché si l'espèce n'a aucun nom connu.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalNamesSection(sp: CatalogueSpecies, fr: Boolean) {
    val container = appContainer()
    val repo = container.localNames
    val names by produceState<List<LocalName>?>(null, sp.name) { value = repo.names(sp.name) }
    val list = names ?: return
    if (list.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val groups = remember(list, fr) { repo.group(list, fr) }
    var all by rememberSaveable(sp.id) { mutableStateOf(false) }
    Section(stringResource(R.string.noms_title), WgIcons.Label, Modifier.animateContentSize()) {
        val african = groups.count { it.african }
        Muted(
            stringResource(R.string.noms_summary, list.size, groups.size) +
                (if (african > 0) " · " + stringResource(R.string.noms_summary_african, african) else ""),
            small = true,
        )
        Spacer(Modifier.size(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            (if (all) groups else groups.take(SHOWN_LANGS)).forEach { g ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.label, style = MaterialTheme.typography.labelLarge, color = cs.onSurface, fontWeight = FontWeight.SemiBold)
                        if (g.african) {
                            Spacer(Modifier.width(6.dp))
                            Pill(stringResource(R.string.noms_africa), WgTheme.colors.warnBg, WgTheme.colors.warnFg, small = true)
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 3.dp),
                    ) {
                        g.names.forEach { n ->
                            val c = n.countryLabel(fr)
                            Pill(if (c != null) "${n.name} · $c" else n.name, cs.surfaceContainerHigh, cs.onSurface, small = true)
                        }
                    }
                }
            }
        }
        if (groups.size > SHOWN_LANGS) {
            TextButton(onClick = { all = !all }) {
                Text(if (all) stringResource(R.string.cat_hide) else stringResource(R.string.noms_all_langs, groups.size))
            }
        }
        Muted(stringResource(R.string.noms_sources), Modifier.padding(top = 6.dp), small = true)
    }
    LocalNamesMapSection(sp, list, fr)
}

/** Carte des noms locaux : toucher une zone WGSRPD affiche les noms valables dans cette zone. */
@Composable
private fun LocalNamesMapSection(sp: CatalogueSpecies, list: List<LocalName>, fr: Boolean) {
    val container = appContainer()
    val repo = container.localNames
    val shapes by produceState<List<RegionShape>>(emptyList()) { value = repo.shapes() }
    if (shapes.isEmpty()) return
    val regionNames by produceState<Map<String, Region>>(emptyMap()) {
        value = container.catalogue.allRegions().associateBy { it.code }
    }
    // Zones où au moins un nom est connu (pays donné par la source, ou langue parlée dans le pays).
    val withNames by produceState<Set<String>>(emptySet(), list, shapes) {
        value = shapes.map { it.code }.filter { repo.namesInRegion(list, it).isNotEmpty() }.toSet()
    }
    val native = remember(sp) { sp.native.map { it.code }.toSet() }
    val introduced = remember(sp) { sp.introduced.map { it.code }.toSet() }
    var selected by rememberSaveable(sp.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(withNames) {
        if (selected == null) selected = (sp.native.map { it.code } + sp.introduced.map { it.code }).firstOrNull { it in withNames }
    }
    val inRegion by produceState<List<LocalName>>(emptyList(), selected, list) {
        value = selected?.let { repo.namesInRegion(list, it) }.orEmpty()
    }
    val cs = MaterialTheme.colorScheme
    Section(stringResource(R.string.noms_map_title), WgIcons.Map) {
        Muted(stringResource(R.string.noms_map_hint), small = true)
        Spacer(Modifier.size(8.dp))
        WorldRegionsMap(
            shapes = shapes,
            fill = { code ->
                when (code) {
                    in native -> cs.primary
                    in introduced -> cs.primary.copy(alpha = .45f)
                    else -> cs.surfaceContainerHighest
                }
            },
            highlight = withNames,
            selected = selected,
            onSelect = { selected = it },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(cs.primary, stringResource(R.string.noms_map_native))
            Spacer(Modifier.width(10.dp))
            Legend(cs.primary.copy(alpha = .45f), stringResource(R.string.noms_map_introduced))
            Spacer(Modifier.width(10.dp))
            Legend(cs.tertiary, stringResource(R.string.noms_map_named), outline = true)
        }
        val sel = selected
        if (sel != null) {
            val r = regionNames[sel]
            Text(
                (if (fr) r?.nameFr else r?.nameEn) ?: sel,
                style = MaterialTheme.typography.titleSmall, color = cs.onSurface, modifier = Modifier.padding(top = 10.dp),
            )
            if (inRegion.isEmpty()) Muted(stringResource(R.string.noms_map_none), small = true)
            else inRegion.groupBy { it.lang }.forEach { (_, ns) ->
                val n0 = ns.first()
                Text(
                    n0.langLabel(fr).replaceFirstChar { it.uppercase() } + " : " + ns.joinToString(", ") { it.name } +
                        if (ns.all { it.country == null }) " *" else "",
                    style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (inRegion.any { it.country == null }) Muted(stringResource(R.string.noms_map_lang_note), Modifier.padding(top = 4.dp), small = true)
        }
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String, outline: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(if (outline) color.copy(alpha = .35f) else color, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private const val LAT_TOP = 84f
private const val LAT_BOTTOM = -58f

/**
 * Carte du monde (projection équirectangulaire) des régions WGSRPD niveau 3 : un doigt fait défiler la page
 * (sauf carte agrandie), deux doigts zooment et déplacent, un toucher sélectionne la région.
 */
@Composable
fun WorldRegionsMap(
    shapes: List<RegionShape>,
    fill: (String) -> androidx.compose.ui.graphics.Color,
    highlight: Set<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var zoomLevel by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var mapSize by remember { mutableStateOf(Size.Zero) }
    val paths = remember(shapes, mapSize) {
        if (mapSize.width <= 0f) emptyMap() else shapes.associate { s ->
            val p = Path()
            s.rings.forEach { r ->
                for (i in 0 until r.size / 2) {
                    val x = (r[2 * i] + 180f) / 360f * mapSize.width
                    val y = (LAT_TOP - r[2 * i + 1]) / (LAT_TOP - LAT_BOTTOM) * mapSize.height
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            s.code to p
        }
    }
    fun clampOffset(o: Offset, sc: Float): Offset {
        val maxX = mapSize.width * (sc - 1f)
        val maxY = mapSize.height * (sc - 1f)
        return Offset(o.x.coerceIn(-maxX, 0f), o.y.coerceIn(-maxY, 0f))
    }
    Box(modifier) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(360f / (LAT_TOP - LAT_BOTTOM)).clipToBounds()
                .background(cs.surfaceContainer, RoundedCornerShape(10.dp))
                .onSizeChanged { mapSize = Size(it.width.toFloat(), it.height.toFloat()) }
                .pointerInput(shapes) {
                    detectTapGestures { tap ->
                        if (mapSize.width <= 0f) return@detectTapGestures
                        val p = (tap - offset) / zoomLevel
                        val lon = p.x / mapSize.width * 360f - 180f
                        val lat = LAT_TOP - p.y / mapSize.height * (LAT_TOP - LAT_BOTTOM)
                        onSelect(hitRegion(shapes, lon, lat))
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val ev = awaitPointerEvent()
                            val multi = ev.changes.count { it.pressed } >= 2
                            if (multi || zoomLevel > 1.02f) {
                                val zoom = if (multi) ev.calculateZoom() else 1f
                                val pan = ev.calculatePan()
                                val c = ev.calculateCentroid(useCurrent = true)
                                val ns = (zoomLevel * zoom).coerceIn(1f, 8f)
                                val no = (offset - c) * (ns / zoomLevel) + c + pan
                                zoomLevel = ns
                                offset = clampOffset(no, ns)
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (ev.changes.any { it.pressed })
                    }
                },
        ) {
            withTransform({ translate(offset.x, offset.y); scale(zoomLevel, zoomLevel, Offset.Zero) }) {
                val stroke = 0.6f / zoomLevel
                paths.forEach { (code, p) -> drawPath(p, fill(code)) }
                paths.forEach { (code, p) ->
                    if (code in highlight) drawPath(p, cs.tertiary, style = Stroke(width = 1.6f / zoomLevel))
                    else drawPath(p, cs.outlineVariant, style = Stroke(width = stroke))
                }
                selected?.let { paths[it] }?.let { drawPath(it, cs.error, style = Stroke(width = 2.4f / zoomLevel)) }
            }
        }
        if (zoomLevel > 1.02f) {
            TextButton(
                onClick = { zoomLevel = 1f; offset = Offset.Zero },
                modifier = Modifier.align(Alignment.TopEnd).padding(2.dp)
                    .background(cs.surface.copy(alpha = .8f), RoundedCornerShape(8.dp)),
            ) { Text(stringResource(R.string.noms_map_reset), fontSize = 12.sp) }
        }
    }
}

/** Région contenant le point (lon, lat) : boîte englobante puis test pair-impair sur les anneaux. */
private fun hitRegion(shapes: List<RegionShape>, lon: Float, lat: Float): String? {
    var best: String? = null
    var bestArea = Float.MAX_VALUE
    for (s in shapes) {
        if (lon < s.minX || lon > s.maxX || lat < s.minY || lat > s.maxY) continue
        if (s.rings.any { inside(it, lon, lat) }) {
            val a = (s.maxX - s.minX) * (s.maxY - s.minY)
            if (a < bestArea) { bestArea = a; best = s.code }
        }
    }
    if (best != null) return best
    // Petites îles : la boîte englobante la plus proche (tolérance 1,5°).
    return shapes.filter { lon >= it.minX - 1.5f && lon <= it.maxX + 1.5f && lat >= it.minY - 1.5f && lat <= it.maxY + 1.5f }
        .minByOrNull { (it.maxX - it.minX) * (it.maxY - it.minY) }?.code
}

private fun inside(r: FloatArray, x: Float, y: Float): Boolean {
    var c = false
    val n = r.size / 2
    var j = n - 1
    for (i in 0 until n) {
        val xi = r[2 * i]; val yi = r[2 * i + 1]; val xj = r[2 * j]; val yj = r[2 * j + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
        j = i
    }
    return c
}
