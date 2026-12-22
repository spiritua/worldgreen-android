package com.worldgreen.app.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.domain.GuideDecision
import com.worldgreen.app.domain.GuideRefusal
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.SafeObservation
import com.worldgreen.app.domain.distanceTo
import com.worldgreen.app.domain.isProtected
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.rememberVernacular
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.WebImage
import com.worldgreen.app.ui.detail.HarmButton
import com.worldgreen.app.ui.guide.formatDistance
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.navigation.GuideRoute
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme

/** Détail d'une ou plusieurs observations touchées : date, observateur, jeu de données, licence, précision. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ObservationSheet(
    list: List<SafeObservation>,
    me: Pair<Double, Double>?,
    vm: MapViewModel,
    onDismiss: () -> Unit,
    onOpenSheet: (String) -> Unit,
    onOpenSpecies: (Long) -> Unit,
    onGuide: (GuideRoute) -> Unit,
    onHarm: (PlantItem) -> Unit,
    onShow: ((String) -> Unit)?,
) {
    val c = appContainer()
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    var index by remember(list) { mutableIntStateOf(0) }
    val o = list[index.coerceIn(0, list.size - 1)]
    val hit by produceState<CatalogueHit?>(null, o.species) { value = c.mapIndex.hitsForGbif(listOf(o.species))[o.species] }
    val sheet by produceState<PlantItem?>(null, o.species, hit) { value = c.mapIndex.sheetOf(listOfNotNull(o.species, hit?.name)) }
    val dataset by produceState(o.datasetName, o.id) {
        value = o.datasetName ?: o.datasetKeys.take(4).mapNotNull { c.gbif.datasetTitle(it) }.distinct().joinToString(" · ").ifEmpty { null }
    }
    val name = hit?.name ?: o.species
    val blurred = o.precision == Precision.BLURRED
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))) {
                    LeafArt(hit?.family, Modifier.fillMaxSize())
                    hit?.photo?.let { WebImage(it.thumbUrl, null, Modifier.fillMaxSize()) }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    (sheet?.name ?: rememberVernacular(name))?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                    Text(name, style = ScientificStyle.copy(fontSize = 15.sp), color = cs.onSurfaceVariant)
                    if (me != null) {
                        Pill(distanceLabel(o.precision, distanceTo(o, me.first, me.second), true), cs.secondaryContainer, cs.onSecondaryContainer,
                            Modifier.padding(top = 6.dp), icon = WgIcons.Walk, small = true)
                    }
                }
            }
            if (blurred) Row(Modifier.fillMaxWidth().padding(top = 14.dp).background(WgTheme.colors.warnBg, RoundedCornerShape(14.dp)).padding(12.dp)) {
                Icon(WgIcons.Shield, null, Modifier.size(20.dp), tint = WgTheme.colors.warnFg)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(stringResource(R.string.carte_zone_t), fontWeight = FontWeight.Medium, fontSize = 14.sp, color = WgTheme.colors.warnFg)
                    Text(stringResource(R.string.carte_zone_d), fontSize = 13.sp, color = WgTheme.colors.warnFg)
                }
            }
            Spacer(Modifier.size(14.dp))
            KeyValues(listOf(
                stringResource(if (blurred) R.string.carte_last_year else R.string.carte_date) to (o.date ?: o.year?.toString()),
                stringResource(R.string.carte_observer) to o.observer,
                stringResource(R.string.carte_kind) to stringResource(basisLabel(o.basis)),
                stringResource(R.string.carte_precision) to when (o.precision) {
                    Precision.EXACT -> stringResource(R.string.carte_precision_exact, formatDistance(o.radiusM))
                    Precision.APPROXIMATE -> stringResource(R.string.carte_precision_unknown, formatDistance(o.radiusM))
                    Precision.BLURRED -> stringResource(R.string.carte_precision_zone, formatDistance(o.radiusM))
                },
                stringResource(R.string.carte_dataset) to dataset,
                stringResource(R.string.carte_licence) to (o.licenses.joinToString(" · ") + " · GBIF.org"),
            ))
            sheet?.let { s -> if (isProtected(s.plante)) HarmButton({ onHarm(s) }, Modifier.padding(top = 12.dp)) }

            val decision = remember(o, me) { vm.guide(o, me?.let { distanceTo(o, it.first, it.second) }) }
            FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                o.gbifUrl?.let { u -> TextButton(onClick = { uri.openUri(u) }) { Text(stringResource(R.string.carte_open_gbif)) } }
                if (onShow != null && hit != null) TextButton(onClick = { onShow(name) }) { Text(stringResource(R.string.carte_show_on_map)) }
                val s = sheet; val h = hit
                if (s != null) FilledTonalButton(onClick = { onOpenSheet(s.id) }) { Text(stringResource(R.string.carte_open_sheet)) }
                else if (h != null) FilledTonalButton(onClick = { onOpenSpecies(h.id) }) { Text(stringResource(R.string.carte_open_sheet)) }
                if (decision is GuideDecision.Allowed) Button(onClick = {
                    onGuide(GuideRoute(h?.id?.toString().orEmpty(), name, decision.lat, decision.lon, decision.sensitive, decision.radiusM, scientific = o.species))
                }) {
                    Icon(WgIcons.Nav, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (decision.zone) R.string.carte_guide_zone else R.string.carte_guide))
                }
            }
            Muted(
                stringResource(when ((decision as? GuideDecision.Refused)?.reason) {
                    null -> R.string.carte_private
                    GuideRefusal.FORBIDDEN -> R.string.carte_guide_refused
                    GuideRefusal.NOT_A_SIGHTING -> R.string.carte_noguide_kind
                    GuideRefusal.OLD -> R.string.carte_noguide_old
                    GuideRefusal.TOO_FAR -> R.string.carte_noguide_far
                }),
                Modifier.padding(top = 8.dp), small = true,
            )
            if (list.size > 1) {
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = cs.outlineVariant)
                list.take(40).forEachIndexed { i, x ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (i == index) cs.secondaryContainer else cs.surfaceContainerLow)
                            .clickable { index = i }.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(x.date ?: x.year?.toString() ?: "—", fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(92.dp))
                        Text(listOfNotNull(x.species.takeIf { onShow != null }, x.observer).joinToString(" · ").ifEmpty { stringResource(basisLabel(x.basis)) },
                            fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1)
                    }
                    Spacer(Modifier.size(4.dp))
                }
            }
        }
    }
}

private fun basisLabel(b: String): Int = when (b) {
    "HUMAN_OBSERVATION", "OBSERVATION", "MACHINE_OBSERVATION" -> R.string.carte_basis_sighting
    "PRESERVED_SPECIMEN" -> R.string.carte_basis_herbarium
    "LIVING_SPECIMEN" -> R.string.carte_basis_living
    else -> R.string.carte_basis_other
}
