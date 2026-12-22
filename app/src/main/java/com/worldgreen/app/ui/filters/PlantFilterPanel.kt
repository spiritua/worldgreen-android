package com.worldgreen.app.ui.filters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.FamilyRow
import com.worldgreen.app.data.chimie.ChimieRepository
import com.worldgreen.app.data.chimie.CompoundHit
import com.worldgreen.app.domain.filters.IdName
import com.worldgreen.app.domain.filters.PlantQuery
import com.worldgreen.app.domain.filters.UseLevel
import com.worldgreen.app.domain.filters.Zone
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.formatInt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.medecine.LocalOpenMedecineSearch
import kotlinx.coroutines.delay

private const val PICK_ZONE = 1
private const val PICK_FAMILY = 2
private const val PICK_MOLECULE = 3

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlantFilterPanel(q: PlantQuery, onChange: (PlantQuery) -> Unit, onOpenRich: () -> Unit) {
    var picking by rememberSaveable { mutableStateOf(0) }
    val chips = Arrangement.spacedBy(8.dp)

    PanelTitle(stringResource(R.string.flt_sec_zone), Modifier.padding(top = 0.dp))
    FlowRow(horizontalArrangement = chips) {
        q.zones.forEach { z -> Choice(true, z.name) { onChange(q.copy(zones = q.zones - z)) } }
        AddButton(stringResource(R.string.flt_add_zone)) { picking = PICK_ZONE }
    }
    if (q.zones.isNotEmpty()) Choice(q.introduced, stringResource(R.string.flt_introduced)) { onChange(q.copy(introduced = !q.introduced)) }
    Muted(stringResource(R.string.flt_zone_note), small = true)

    PanelTitle(stringResource(R.string.flt_sec_family))
    FlowRow(horizontalArrangement = chips) {
        q.families.forEach { x -> Choice(true, x.name) { onChange(q.copy(families = q.families - x)) } }
        AddButton(stringResource(R.string.flt_add_family)) { picking = PICK_FAMILY }
    }

    PanelTitle(stringResource(R.string.flt_sec_molecule))
    FlowRow(horizontalArrangement = chips) {
        q.molecules.forEach { x -> Choice(true, x.name) { onChange(q.copy(molecules = q.molecules - x)) } }
        AddButton(stringResource(R.string.flt_add_molecule)) { picking = PICK_MOLECULE }
    }
    Muted(stringResource(R.string.flt_molecule_note), small = true)

    PanelTitle(stringResource(R.string.flt_sec_use))
    FlowRow(horizontalArrangement = chips) {
        UseLevel.entries.forEach { l -> Choice(q.use == l, useLabel(l)) { onChange(q.copy(use = if (q.use == l) null else l)) } }
        Choice(q.humanTrials, stringResource(R.string.flt_human_trials)) { onChange(q.copy(humanTrials = !q.humanTrials)) }
    }
    Muted(stringResource(R.string.flt_use_note), small = true)
    val openMed = LocalOpenMedecineSearch.current
    TextButton(onClick = { openMed("") }) { Text(stringResource(R.string.flt_by_use)) }

    PanelTitle(stringResource(R.string.flt_sec_safety))
    Choice(q.toxicity, stringResource(R.string.flt_toxicity)) { onChange(q.copy(toxicity = !q.toxicity)) }
    Muted(stringResource(R.string.flt_toxicity_note), small = true)

    PanelTitle(stringResource(R.string.flt_sec_info))
    FlowRow(horizontalArrangement = chips) {
        Choice(q.food, stringResource(R.string.flt_food_linked)) { onChange(q.copy(food = !q.food)) }
        Choice(q.photo, stringResource(R.string.flt_photo)) { onChange(q.copy(photo = !q.photo)) }
        Choice(q.localName, stringResource(R.string.flt_local_name)) { onChange(q.copy(localName = !q.localName)) }
    }
    Muted(stringResource(R.string.flt_food_note), small = true)
    TextButton(onClick = onOpenRich) { Text(stringResource(R.string.flt_by_nutrient)) }

    when (picking) {
        PICK_ZONE -> ZonePicker(q.zones, { picking = 0 }) { z -> onChange(q.copy(zones = if (z in q.zones) q.zones - z else q.zones + z)); picking = 0 }
        PICK_FAMILY -> FamilyPicker(q.families, { picking = 0 }) { x -> onChange(q.copy(families = if (x in q.families) q.families - x else q.families + x)); picking = 0 }
        PICK_MOLECULE -> MoleculePicker({ picking = 0 }) { x -> if (q.molecules.none { it.id == x.id }) onChange(q.copy(molecules = q.molecules + x)); picking = 0 }
    }
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Icon(WgIcons.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

private class ZoneChoice(val zone: Zone, val group: Boolean, val search: String, val sub: String?)

/** Groupes d'abord (Afrique centrale en tête), puis les 369 régions. */
@Composable
private fun ZonePicker(selected: List<Zone>, onDismiss: () -> Unit, onPick: (Zone) -> Unit) {
    val repo = appContainer().plantFilters
    val fr = LocalConfiguration.current.locales[0].language != "en"
    var text by rememberSaveable { mutableStateOf("") }
    val all by produceState<List<ZoneChoice>?>(null, fr) {
        val rows = repo.zones()
        val groups = rows.groupBy { it.group }.mapNotNull { (g, list) ->
            val n = ZONE_GROUPS[g] ?: return@mapNotNull null
            // Un groupe d'une seule région ferait doublon.
            if (list.size < 2) return@mapNotNull null
            val names = list.map { if (fr) it.fr else it.en }.sorted()
            g to ZoneChoice(Zone(list.map { it.code }.sorted(), if (fr) n.first else n.second), true, CatalogueRepository.normalize("${n.first} ${n.second}"), names.joinToString(", "))
        }.sortedWith(compareBy({ it.first != CENTRAL_AFRICA }, { it.first / 10 != CENTRAL_AFRICA / 10 }, { it.second.zone.name })).map { it.second }
        value = groups + rows.map { ZoneChoice(Zone(listOf(it.code), if (fr) it.fr else it.en), false, CatalogueRepository.normalize("${it.fr} ${it.en}"), null) }
            .sortedBy { it.search }
    }
    val nq = CatalogueRepository.normalize(text)
    val list = all?.filter { it.search.contains(nq) }
    PickerDialog(stringResource(R.string.flt_add_zone), stringResource(R.string.flt_zone_hint), text, { text = it }, onDismiss) {
        if (list == null) item(key = "busy") { Muted(stringResource(R.string.flt_preparing), Modifier.padding(16.dp)) }
        else if (list.isEmpty()) item(key = "none") { Muted(stringResource(R.string.flt_nothing), Modifier.padding(16.dp)) }
        else items(list, key = { it.zone.codes.joinToString("+") }) { z -> PickerRow(z.zone.name, z.sub, z.zone in selected, strong = z.group) { onPick(z.zone) } }
    }
}

@Composable
private fun FamilyPicker(selected: List<IdName>, onDismiss: () -> Unit, onPick: (IdName) -> Unit) {
    val repo = appContainer().catalogue
    var text by rememberSaveable { mutableStateOf("") }
    val all by produceState<List<FamilyRow>?>(null) { repo.prepare(); value = repo.families() }
    val list = all?.filter { it.name.contains(text.trim(), ignoreCase = true) }
    PickerDialog(stringResource(R.string.flt_add_family), stringResource(R.string.flt_family_hint), text, { text = it }, onDismiss) {
        if (list == null) item(key = "busy") { Muted(stringResource(R.string.flt_preparing), Modifier.padding(16.dp)) }
        else if (list.isEmpty()) item(key = "none") { Muted(stringResource(R.string.flt_nothing), Modifier.padding(16.dp)) }
        else items(list, key = { it.id }) { x ->
            PickerRow(x.name, pluralStringResource(R.plurals.flt_species, x.count, formatInt(x.count)), selected.any { it.id == x.id }) { onPick(IdName(x.id, x.name)) }
        }
    }
}

@Composable
private fun MoleculePicker(onDismiss: () -> Unit, onPick: (IdName) -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    val list by produceState<List<CompoundHit>?>(emptyList(), text) {
        if (text.trim().length < 2) { value = emptyList(); return@produceState }
        value = null
        delay(250)
        value = ChimieRepository.get(context).search(text, 60)
    }
    PickerDialog(stringResource(R.string.flt_add_molecule), stringResource(R.string.flt_molecule_hint), text, { text = it }, onDismiss) {
        val hits = list
        if (hits == null) item(key = "busy") { Muted(stringResource(R.string.flt_searching), Modifier.padding(16.dp)) }
        else if (hits.isEmpty()) item(key = "none") {
            Muted(stringResource(if (text.trim().length < 2) R.string.flt_molecule_start else R.string.flt_nothing), Modifier.padding(16.dp))
        } else items(hits, key = { it.id }) { m ->
            PickerRow(m.name, pluralStringResource(R.plurals.flt_species, m.plantCount, formatInt(m.plantCount)), false) { onPick(IdName(m.id, m.name)) }
        }
    }
}
