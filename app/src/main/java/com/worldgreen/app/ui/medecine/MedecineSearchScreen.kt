package com.worldgreen.app.ui.medecine

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.medecine.MedIndication
import com.worldgreen.app.data.medecine.MedPlantHit
import com.worldgreen.app.data.medecine.MedRegion
import com.worldgreen.app.data.medecine.MedecineRepository
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Recherche inverse par usage (« contre la toux », « fever »…) : usages documentés puis plantes,
 * avec le niveau de preuve de chaque plante. Aucune publicité sur cet écran.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedecineSearchScreen(initialQuery: String, onBack: () -> Unit, onOpenSpecies: (Long) -> Unit) {
    val context = LocalContext.current
    val repo = MedecineRepository.get(context)
    val catalogue = appContainer().catalogue
    val fr = LocalConfiguration.current.locales[0].language != "en"
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }

    val indications by produceState<List<MedIndication>?>(null, query) {
        delay(200)
        value = repo.searchIndications(query)
    }
    LaunchedEffect(indications) {
        val list = indications ?: return@LaunchedEffect
        if (selected == null || list.none { it.id == selected }) selected = list.firstOrNull()?.id
    }
    val regions by produceState<Map<String, MedRegion>>(emptyMap()) { value = repo.regionMap() }
    val plants by produceState<List<MedPlantHit>?>(null, selected) {
        value = selected?.let { repo.plantsFor(it) } ?: emptyList()
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "top") {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
                Text(stringResource(R.string.mt_search_title), style = MaterialTheme.typography.titleLarge)
            }
        }
        item(key = "warn") {
            Surface(color = WgTheme.colors.warnBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column(Modifier.padding(10.dp)) {
                    Text(stringResource(R.string.mt_disclaimer), color = WgTheme.colors.warnFg, style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.mt_not_reviewed), color = WgTheme.colors.warnFg, style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.mt_search_note), color = WgTheme.colors.warnFg, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item(key = "field") {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text(stringResource(R.string.mt_search_hint)) },
                leadingIcon = { Icon(WgIcons.Search, null) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        val inds = indications
        when {
            inds == null -> item(key = "busy") { Muted(stringResource(R.string.catalogue_searching), Modifier.padding(16.dp), small = true) }
            inds.isEmpty() -> item(key = "none") { Muted(stringResource(R.string.mt_search_none), Modifier.padding(16.dp)) }
            else -> {
                item(key = "chips") {
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        inds.forEach { ind ->
                            FilterChip(
                                selected = ind.id == selected, onClick = { selected = ind.id },
                                label = { Text(indicationLabel(ind.en, ind.fr, fr) + " · " + ind.count) },
                            )
                        }
                    }
                }
                val list = plants
                if (list == null) item(key = "pbusy") { Muted(stringResource(R.string.catalogue_searching), Modifier.padding(16.dp), small = true) }
                else {
                    item(key = "count") {
                        Muted(stringResource(R.string.mt_search_count, list.size), Modifier.padding(horizontal = 20.dp, vertical = 6.dp), small = true)
                    }
                    items(list, key = { "p-" + it.name }) { p ->
                        PlantHitRow(p, regions, fr) {
                            scope.launch { catalogue.prepare(); catalogue.idOfName(p.name)?.let(onOpenSpecies) }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlantHitRow(p: MedPlantHit, regions: Map<String, MedRegion>, fr: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.surfaceContainerLow, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, style = ScientificStyle.copy(fontStyle = FontStyle.Italic), color = cs.onSurface, modifier = Modifier.weight(1f))
                if (p.hasGuards) Icon(WgIcons.Warn, stringResource(R.string.mt_has_guards), Modifier.size(18.dp), tint = cs.error)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LevelBadge(p.level)
                ResearchBadge(p.research, small = true)
            }
            val regs = p.regions.mapNotNull { regions[it] }.sortedBy { it.order }.joinToString(", ") { if (fr) it.fr else it.en }
            Muted(stringResource(R.string.mt_entries, p.entries) + (if (regs.isNotEmpty()) " · $regs" else ""), small = true)
        }
    }
}

/**
 * Raccourci affiché dans les résultats de la recherche principale quand la saisie correspond à un usage
 * documenté (ex. « toux ») : ouvre la recherche inverse par usage.
 */
@Composable
fun MedecineSearchShortcut(query: String, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fr = LocalConfiguration.current.locales[0].language != "en"
    val top by produceState<MedIndication?>(null, query) {
        value = null
        if (MedecineRepository.tokens(query).isEmpty()) return@produceState
        delay(300)
        value = MedecineRepository.get(context).searchIndications(query, limit = 1).firstOrNull()
    }
    val t = top ?: return
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.secondaryContainer, shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().clickable { onOpen(query) },
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Med, null, Modifier.size(20.dp), tint = cs.onSecondaryContainer)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.mt_search_entry, indicationLabel(t.en, t.fr, fr), t.count),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer, modifier = Modifier.weight(1f),
            )
            Pill(stringResource(R.string.mt_search_open), cs.onSecondaryContainer, cs.secondaryContainer, small = true)
        }
    }
}

/** Ouverture de la recherche par usage (fournie par la navigation). */
val LocalOpenMedecineSearch = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }
