package com.worldgreen.app.ui.chimie

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.chimie.ChimieRepository
import com.worldgreen.app.data.chimie.CompoundHit
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.icons.WgIcons
import kotlinx.coroutines.delay

/** Résultats « Molécules » de la recherche de l'Accueil (nom de composé ou formule brute). Rien si aucun résultat. */
@Composable
fun ChimieSearchResults(query: String, onOpenCompound: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { ChimieRepository.get(context) }
    var hits by remember { mutableStateOf<List<CompoundHit>>(emptyList()) }
    var all by remember(query) { mutableStateOf(false) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 3) { hits = emptyList(); return@LaunchedEffect }
        delay(300)
        hits = repo.search(q)
    }
    if (hits.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp)) {
            Icon(WgIcons.Layers, null, Modifier.size(18.dp), tint = cs.primary)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.chimie_search_title), style = MaterialTheme.typography.titleSmall)
        }
        (if (all) hits else hits.take(5)).forEach { h ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpenCompound(h.id) }.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(h.name, style = MaterialTheme.typography.bodyLarge, color = cs.primary, maxLines = 2)
                    Text(
                        listOfNotNull(h.formula, stringResource(R.string.chimie_search_in_plants, h.plantCount)).joinToString(" · "),
                        fontSize = 12.sp, color = cs.onSurfaceVariant,
                    )
                }
                if (h.toxic) Pill(stringResource(R.string.chimie_toxic), cs.errorContainer, cs.onErrorContainer, icon = WgIcons.Warn, small = true)
            }
        }
        if (!all && hits.size > 5) {
            TextButton(onClick = { all = true }) { Text(stringResource(R.string.chimie_show_more, hits.size - 5)) }
        }
    }
}
