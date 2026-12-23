package com.worldgreen.app.ui.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.geo.MapFilter
import com.worldgreen.app.data.geo.MapHit
import com.worldgreen.app.data.geo.MapIndex
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.ui.catalogue.CatalogueListRow
import com.worldgreen.app.ui.catalogue.formatInt
import com.worldgreen.app.ui.catalogue.rememberVernacular
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.WebImage
import com.worldgreen.app.ui.guide.formatDistance
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import com.worldgreen.app.ui.theme.ScientificStyle

/* ------------------------------------------------------------------ filtres */

@Composable
private fun filterLabel(f: MapFilter) = stringResource(
    when (f) {
        MapFilter.ALL -> R.string.carte_f_all
        MapFilter.PLANTS -> R.string.carte_f_plants
        MapFilter.FRUITS -> R.string.carte_f_fruits
        MapFilter.VEGETABLES -> R.string.carte_f_vegetables
        MapFilter.OTHER -> R.string.carte_f_other
    },
)

@Composable
private fun FilterRow(current: MapFilter, onFilter: (MapFilter) -> Unit, edge: Int) {
    val st = rememberLazyListState()
    LazyRow(
        state = st, contentPadding = PaddingValues(horizontal = edge.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().horizontalNudgeTarget(st),
    ) {
        items(MapFilter.entries, key = { it.name }) { f ->
            FilterChip(selected = f == current, onClick = { onFilter(f) }, label = { Text(filterLabel(f)) }, shape = RoundedCornerShape(8.dp))
        }
    }
}

/* ------------------------------------------------------------------ recherche */

@Composable
fun MapSearchPanel(st: SearchState, onQuery: (String) -> Unit, onFilter: (MapFilter) -> Unit, onClose: () -> Unit, onPick: (MapHit) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(Modifier.fillMaxSize(), color = cs.surface) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (st.query.isEmpty()) Text(stringResource(R.string.carte_search_hint), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, maxLines = 1)
                    BasicTextField(
                        st.query, onQuery, singleLine = true, cursorBrush = SolidColor(cs.primary),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (st.query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(WgIcons.Close, stringResource(R.string.carte_clear)) }
            }
            FilterRow(st.filter, onFilter, 14)
            val r = st.result
            val idle = st.query.isBlank() && (st.filter == MapFilter.ALL || st.filter == MapFilter.PLANTS)
            when {
                idle -> Muted(stringResource(R.string.carte_search_start), Modifier.padding(20.dp))
                r == null -> Busy(stringResource(R.string.catalogue_searching), Modifier.padding(20.dp))
                r.hits.isEmpty() && r.unlinked.isEmpty() -> Muted(
                    stringResource(if (st.searching) R.string.catalogue_searching else R.string.carte_search_none), Modifier.padding(20.dp),
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(r.hits, key = { it.hit.id }) { h ->
                        CatalogueListRow(h.hit, complete = false) { onPick(h) }
                    }
                    items(r.unlinked, key = { "u-$it" }) { n ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp)) {
                            Icon(WgIcons.Info, null, Modifier.size(18.dp), tint = cs.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                            Muted(stringResource(R.string.carte_search_unlinked, n), small = true)
                        }
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ espèce affichée */

@Composable
internal fun Busy(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Muted(text, small = true)
    }
}

@Composable
private fun StatusLine(text: String, onRetry: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Muted(text, Modifier.weight(1f), small = true)
        if (onRetry != null) TextButton(onClick = onRetry) { Text(stringResource(R.string.carte_retry)) }
    }
}

@Composable
private fun Message(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String, onClear: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Muted(body, Modifier.padding(top = 2.dp), small = true)
        }
        if (onClear != null) IconButton(onClick = onClear) { Icon(WgIcons.Close, stringResource(R.string.carte_clear), Modifier.size(20.dp)) }
    }
}

@Composable
fun TargetCard(target: TargetState, points: PointsState, onRetry: () -> Unit, onClear: (() -> Unit)?, onOpen: (TargetState.Ready) -> Unit) {
    val calm = LocalMotion.current.calm
    AnimatedContent(
        target, contentKey = { it::class to (it as? TargetState.Ready)?.species?.id },
        transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "carte-espece",
    ) { t ->
        when (t) {
            TargetState.None -> Message(WgIcons.Map, stringResource(R.string.carte_intro_t), stringResource(R.string.carte_intro_d), null)
            is TargetState.Loading -> Busy(stringResource(R.string.catalogue_searching), Modifier.padding(18.dp))
            is TargetState.Forbidden -> Message(WgIcons.Lock, stringResource(R.string.carte_forbidden_t), stringResource(R.string.carte_forbidden_d), onClear)
            is TargetState.NotFound -> Message(WgIcons.Info, stringResource(R.string.carte_notfound_t), stringResource(R.string.carte_notfound_d), onClear)
            is TargetState.Ready -> ReadyCard(t, points, onRetry, onClear, { onOpen(t) }, Modifier.animateContentSize(if (calm) snap() else spring(stiffness = 420f)))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadyCard(t: TargetState.Ready, points: PointsState, onRetry: () -> Unit, onClear: (() -> Unit)?, onOpen: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val pal = mapPalette()
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onOpen)) {
                val vern = t.sheet?.name ?: rememberVernacular(t.species.name)
                if (vern != null) Text(vern, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.species.name, style = ScientificStyle.copy(fontSize = 14.sp), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = onOpen) { Text(stringResource(R.string.carte_open_sheet)) }
            if (onClear != null) IconButton(onClick = onClear) { Icon(WgIcons.Close, stringResource(R.string.carte_clear), Modifier.size(20.dp)) }
        }
        Column(Modifier.padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            t.request.food?.let {
                Muted(stringResource(if (t.request.foodVerified) R.string.carte_from_food else R.string.carte_from_food_unverified, it), small = true)
            }
            val species = (t.online as? OnlineTarget.Ready)?.species
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (t.native.isNotEmpty()) LegendDot(pal.native, stringResource(R.string.carte_legend_native))
                if (t.introduced.isNotEmpty()) LegendDot(pal.introduced, stringResource(R.string.carte_legend_introduced))
                if (species != null) LegendDot(pal.observed, stringResource(R.string.carte_legend_observed))
                if (points.items.any { it.precision == Precision.BLURRED }) LegendDot(pal.zone, stringResource(R.string.carte_legend_zone))
            }
            Muted(
                if (t.native.isEmpty() && t.introduced.isEmpty()) stringResource(R.string.carte_no_range)
                else stringResource(R.string.carte_counts, t.native.size, t.introduced.size), small = true,
            )
            when (t.online) {
                OnlineTarget.Loading -> Busy(stringResource(R.string.carte_loading_species))
                OnlineTarget.Offline -> StatusLine(stringResource(R.string.carte_offline), onRetry)
                OnlineTarget.Failed -> StatusLine(stringResource(R.string.carte_failed), onRetry)
                OnlineTarget.Unknown -> StatusLine(stringResource(R.string.carte_unknown_gbif))
                is OnlineTarget.Ready -> {
                    when (points.load) {
                        Load.IDLE -> StatusLine(stringResource(R.string.carte_zoom_in))
                        Load.LOADING -> Busy(stringResource(R.string.carte_loading_points))
                        Load.READY -> StatusLine(
                            when {
                                points.total == 0 -> stringResource(R.string.carte_points_empty)
                                points.items.isEmpty() -> stringResource(R.string.carte_points_filtered)
                                else -> stringResource(R.string.carte_points_count, formatInt(points.items.sumOf { it.count }), formatInt(points.total))
                            },
                        )
                        Load.OFFLINE -> StatusLine(stringResource(R.string.carte_offline), onRetry)
                        Load.FAILED -> StatusLine(stringResource(R.string.carte_failed), onRetry)
                    }
                    val sp = t.online.species
                    Muted(
                        when {
                            sp.policy == LocationPolicy.EXACT -> stringResource(R.string.carte_policy_exact)
                            sp.iucn != null && LocationGuard.iucnCode(sp.iucn) !in setOf(null, "LC", "DD", "NE") -> stringResource(R.string.carte_policy_blurred_iucn, sp.iucn)
                            sp.iucn == LocationGuard.UNREAD -> stringResource(R.string.carte_policy_blurred_unknown)
                            else -> stringResource(R.string.carte_policy_blurred_protected)
                        },
                        small = true,
                    )
                    if (LocationGuard.binomial(sp.taxon.species) != LocationGuard.binomial(t.species.name)) {
                        Muted(stringResource(R.string.carte_gbif_as, sp.taxon.species), small = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

/* ------------------------------------------------------------------ autour de moi */

@Composable
fun NearbyPanel(
    st: NearbyState, filter: MapFilter, index: MapIndex, onFilter: (MapFilter) -> Unit, onRetry: () -> Unit, onClose: () -> Unit,
    onPick: (NearbySpecies) -> Unit,
) {
    val calm = LocalMotion.current.calm
    var open by rememberSaveable { mutableStateOf(true) }
    val list = remember(st.species, filter) { st.species.filter { index.matches(filter, it.foods) } }
    Column(Modifier.fillMaxWidth().animateContentSize(if (calm) snap() else spring(stiffness = 420f)).padding(top = 6.dp, bottom = 8.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(if (st.fromDevice) R.string.carte_near else R.string.carte_near_map) + if (list.isNotEmpty()) " · ${formatInt(list.size)}" else "",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            )
            if (st.load == Load.READY && st.species.isNotEmpty()) IconButton(onClick = { open = !open }) {
                Icon(WgIcons.Back, stringResource(R.string.carte_near_expand), Modifier.size(20.dp).graphicsLayer { rotationZ = if (open) -90f else 90f })
            }
            IconButton(onClick = onClose) { Icon(WgIcons.Close, stringResource(R.string.carte_near_close), Modifier.size(20.dp)) }
        }
        when (st.load) {
            Load.IDLE, Load.LOADING -> Busy(
                stringResource(if (st.lat == 0.0 && st.lon == 0.0) R.string.carte_locating else R.string.carte_near_loading), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Load.OFFLINE -> Row(Modifier.padding(start = 16.dp, end = 8.dp)) { StatusLine(stringResource(R.string.carte_offline), onRetry) }
            Load.FAILED -> Row(Modifier.padding(start = 16.dp, end = 8.dp)) { StatusLine(stringResource(R.string.carte_failed), onRetry) }
            Load.READY -> when {
                st.species.isEmpty() -> Muted(stringResource(R.string.carte_near_empty), Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp))
                open -> {
                    FilterRow(filter, onFilter, 16)
                    if (list.isEmpty()) Muted(stringResource(R.string.carte_near_filter_empty), Modifier.padding(16.dp, 8.dp), small = true)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 230.dp)) {
                        items(list, key = { it.name }) { s -> NearbyRow(s, st.fromDevice) { onPick(s) } }
                    }
                    Muted(stringResource(R.string.carte_near_sample, formatInt(st.examined), formatInt(st.total)), Modifier.padding(16.dp, 6.dp, 16.dp, 0.dp), small = true)
                }
            }
        }
    }
}

@Composable
private fun NearbyRow(s: NearbySpecies, fromDevice: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp))) {
            LeafArt(s.hit?.family, Modifier.fillMaxSize())
            s.hit?.photo?.let { WebImage(it.thumbUrl, null, Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            rememberVernacular(s.name)?.let { Text(it, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(s.name, style = ScientificStyle.copy(fontSize = 13.sp), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Sous le nom : à droite, « Dans votre secteur » prenait la place du nom.
            Text(distanceLabel(s.nearest.precision, s.distanceM, fromDevice), fontSize = 12.5.sp, lineHeight = 16.sp, color = cs.onSurfaceVariant)
        }
    }
}

/** Espèce floutée : jamais de distance chiffrée quand on est dans la zone. */
@Composable
internal fun distanceLabel(p: Precision, m: Double, fromDevice: Boolean): String =
    if (p != Precision.EXACT && m <= 0.0) stringResource(if (fromDevice) R.string.carte_near_in_area else R.string.carte_near_in_area_map)
    else formatDistance(m)
