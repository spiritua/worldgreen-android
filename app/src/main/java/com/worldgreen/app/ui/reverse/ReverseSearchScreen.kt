package com.worldgreen.app.ui.reverse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.nutrition.RichPlant
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.CatalogueListRow
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.food.formatFood
import com.worldgreen.app.ui.food.nutLabel
import com.worldgreen.app.ui.food.nutShort
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.nutrition.etatLabel
import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import kotlinx.coroutines.launch

private val CHOICES = listOf("fer_mg", "vitamine_c_mg", "calcium_mg", "proteines_g", "vitamine_a_ug_er", "fibres_g", "potassium_mg",
    "magnesium_mg", "zinc_mg", "vitamine_b9_ug", "vitamine_e_mg", "vitamine_k_ug")

/**
 * Recherche inverse : plantes riches en un nutriment (meilleur aliment cru, sinon cuit, pour 100 g) et/ou plantes
 * indigènes d'une zone WGSRPD (ou des zones d'un pays).
 */
@Composable
fun ReverseSearchScreen(
    nutrient: String?,
    region: String?,
    regionLabel: String?,
    onBack: () -> Unit,
    onOpenSpecies: (Long) -> Unit,
) {
    val container = appContainer()
    val fr = LocalConfiguration.current.locales[0].language != "en"
    var key by rememberSaveable { mutableStateOf(nutrient) }
    var zone by rememberSaveable { mutableStateOf(region) }
    val codes = zone?.split('+')?.filter { it.isNotBlank() }.orEmpty()
    var rows by remember { mutableStateOf<List<Pair<CatalogueHit, RichPlant?>>?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pageSize = 150

    suspend fun loadRegionPage(p: Int): List<CatalogueHit> {
        // Plusieurs zones (pays) : on les parcourt l'une après l'autre.
        val out = ArrayList<CatalogueHit>()
        for (c in codes) out += container.catalogue.speciesInRegion(c, p * pageSize, pageSize)
        return out.distinctBy { it.id }
    }

    LaunchedEffect(key, zone) {
        rows = null
        page = 0
        container.catalogue.prepare()
        val k = key
        rows = if (k != null) {
            val among = if (codes.isEmpty()) null else codes.flatMap { container.catalogue.namesInRegion(it) }.toSet()
            val rich = container.plantNutrition.richIn(k, fr, 300, among)
            val hits = container.catalogue.hitsForNames(rich.map { it.scientific }).associateBy { it.name.lowercase() }
            more = false
            rich.mapNotNull { r -> hits[r.scientific.lowercase()]?.let { it to r } }
        } else if (codes.isNotEmpty()) {
            val l = loadRegionPage(0)
            more = l.size >= pageSize
            l.map { it to null }
        } else emptyList()
    }

    val cs = MaterialTheme.colorScheme
    val chips = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
            Column(Modifier.weight(1f)) {
                Text(
                    key?.let { stringResource(R.string.rev_rich_in, nutLabel(it).lowercase()) } ?: stringResource(R.string.rev_plants_of),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (zone != null) Text(stringResource(R.string.rev_zone, regionLabel ?: zone.orEmpty()), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        LazyRow(
            state = chips,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 6.dp).horizontalNudgeTarget(chips),
        ) {
            if (zone != null) item(key = "zone") {
                FilterChip(selected = true, onClick = { zone = null }, label = { Text(regionLabel ?: zone.orEmpty()) },
                    leadingIcon = { Icon(WgIcons.Close, null, Modifier.size(16.dp)) }, shape = RoundedCornerShape(8.dp))
            }
            items(CHOICES, key = { it }) { k ->
                FilterChip(selected = key == k, onClick = { key = if (key == k && zone != null) null else k },
                    label = { Text(nutShort(k)) }, shape = RoundedCornerShape(8.dp))
            }
        }
        val list = rows
        when {
            list == null -> Muted(stringResource(R.string.catalogue_searching), Modifier.padding(20.dp))
            list.isEmpty() -> Muted(stringResource(if (key != null) R.string.rev_none_nutrient else R.string.rev_none), Modifier.padding(20.dp))
            else -> LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "note") {
                    Muted(
                        if (key != null) stringResource(R.string.rev_note_nutrient, list.size) else stringResource(R.string.rev_note_region),
                        small = true,
                    )
                }
                itemsIndexed(list, key = { _, r -> r.first.id }) { i, (hit, rich) ->
                    Column {
                        CatalogueListRow(hit, complete = false) { onOpenSpecies(hit.id) }
                        if (rich != null) {
                            val unit = FOOD_NUTRIENTS.firstOrNull { it.key == key }?.unit.orEmpty()
                            Muted(
                                "${i + 1}. ${formatFood(rich.value)} $unit / 100 g — ${rich.foodName} (${etatLabel(rich.etat)})",
                                Modifier.padding(start = 8.dp, top = 2.dp), small = true,
                            )
                        }
                    }
                }
                if (more && key == null) item(key = "more") {
                    TextButton(onClick = {
                        scope.launch {
                            page += 1
                            val l = loadRegionPage(page)
                            more = l.size >= pageSize
                            rows = (rows.orEmpty() + l.map { it to null }).distinctBy { it.first.id }
                        }
                    }) { Text(stringResource(R.string.rev_more)) }
                }
            }
        }
    }
}
