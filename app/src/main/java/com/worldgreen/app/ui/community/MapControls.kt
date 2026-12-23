package com.worldgreen.app.ui.community

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.mapPalette

/** Ouvre l'ajout d'une observation : espèce connue ou non, lieu de départ facultatif. */
val LocalAddObservation = staticCompositionLocalOf<(String?, Pair<Double, Double>?) -> Unit> { { _, _ -> } }

@Composable
fun AddHereButton(modifier: Modifier, compact: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    if (compact) {
        Surface(onClick = onClick, modifier = modifier, shape = CircleShape, color = cs.primary, contentColor = cs.onPrimary, shadowElevation = 3.dp) {
            Icon(WgIcons.Add, stringResource(R.string.communaute_add_here), Modifier.padding(12.dp).size(24.dp))
        }
        return
    }
    Surface(onClick = onClick, modifier = modifier, shape = CircleShape, color = cs.primary, contentColor = cs.onPrimary, shadowElevation = 3.dp) {
        Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.communaute_add_here), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Filtre WorldGreen / GBIF, qui sert aussi de légende (losange violet, point orange), et état du serveur. */
@Composable
fun SourceFilter(layer: SharedLayer, onShared: () -> Unit, onGbif: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val cd = stringResource(R.string.communaute_filter_cd)
    Column {
        Row(Modifier.padding(top = 4.dp).semantics { contentDescription = cd }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(layer.shown, stringResource(R.string.communaute_filter_shared), onShared) { Box(Modifier.size(9.dp).rotate(45f).background(CommunityColor)) }
            Chip(layer.gbif, stringResource(R.string.communaute_filter_gbif), onGbif) { Box(Modifier.size(10.dp).background(mapPalette().observed, CircleShape)) }
        }
        val line = when {
            !layer.shown -> null
            layer.trouble != null && layer.trouble != Trouble.NotConfigured -> stringResource(R.string.communaute_map_trouble, stringResource(troubleText(layer.trouble)))
            layer.truncated -> stringResource(R.string.communaute_truncated)
            else -> null
        }
        if (line != null) Text(line, fontSize = 12.sp, lineHeight = 16.sp, color = cs.onSurface, modifier = Modifier.background(cs.surface.copy(alpha = .92f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@Composable
private fun Chip(on: Boolean, label: String, onClick: () -> Unit, dot: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    FilterChip(
        selected = on, onClick = onClick, label = { Text(label) }, leadingIcon = dot, shape = RoundedCornerShape(8.dp),
        colors = FilterChipDefaults.filterChipColors(containerColor = cs.surface.copy(alpha = .75f), labelColor = cs.onSurfaceVariant, selectedContainerColor = cs.surface, selectedLabelColor = cs.onSurface),
        border = BorderStroke(1.dp, if (on) cs.primary else cs.outlineVariant),
    )
}
