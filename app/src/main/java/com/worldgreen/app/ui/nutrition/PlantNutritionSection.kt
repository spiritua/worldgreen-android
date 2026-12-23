package com.worldgreen.app.ui.nutrition

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.noms.LocalNamesRepository
import com.worldgreen.app.data.nutrition.PlantFood
import com.worldgreen.app.data.nutrition.PlantNutritionRepository
import com.worldgreen.app.data.nutrition.RichPlant
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.onePerFood
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.food.formatFood
import com.worldgreen.app.ui.food.nutLabel
import com.worldgreen.app.ui.food.nutShort
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme

@Composable
fun partLabel(p: String): String = stringResource(
    when (p) {
        "fruit" -> R.string.part_fruit
        "feuille" -> R.string.part_leaf
        "graine" -> R.string.part_seed
        "racine" -> R.string.part_root
        "tige" -> R.string.part_stem
        "fleur" -> R.string.part_flower
        "bulbe" -> R.string.part_bulb
        else -> R.string.part_other
    },
)

@Composable
fun etatLabel(e: String?): String = stringResource(
    when (e) {
        "cru" -> R.string.etat_raw
        "cuit" -> R.string.etat_cooked
        "seche" -> R.string.etat_dried
        "farine" -> R.string.etat_flour
        "jus" -> R.string.etat_juice
        "conserve" -> R.string.etat_canned
        "surgele" -> R.string.etat_frozen
        else -> R.string.etat_other
    },
)

private val MAIN = listOf("energie_kcal", "proteines_g", "glucides_g", "lipides_g", "fibres_g", "fer_mg", "calcium_mg",
    "vitamine_c_mg", "vitamine_a_ug_er", "potassium_mg", "magnesium_mg", "zinc_mg", "vitamine_b9_ug")

/**
 * Section « Nutrition » de la fiche catalogue : aliments reliés à l'espèce, par partie consommée et préparation,
 * valeurs pour 100 g, lien vers la fiche aliment, puis comparateur avec une autre plante. Hors ligne (assets/nutrition).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlantNutritionSection(scientific: String, fr: Boolean, onOpenFood: (String) -> Unit) {
    val container = appContainer()
    val repo = container.plantNutrition
    val foods by produceState<List<PlantFood>?>(null, scientific) {
        val all = repo.foods(scientific)
        container.foodCatalogue.load(if (fr) "fr" else "en")
        // Même aliment dans plusieurs tables : une ligne (lien vérifié d'abord) ; les autres sources sont sur la fiche aliment.
        value = onePerFood(all, { it.id }, { container.foodCatalogue.variantsOf(it.id) }) { it.verified }
    }
    val list = foods ?: return
    if (list.isEmpty()) return
    val cs = MaterialTheme.colorScheme
    val parts = remember(list) { list.map { it.part }.distinct().sortedBy { PlantNutritionRepository.PART_ORDER.indexOf(it) } }
    var part by rememberSaveable(scientific) { mutableStateOf(parts.first()) }
    if (part !in parts) part = parts.first()
    val inPart = remember(list, part) {
        list.filter { it.part == part }.sortedBy { PlantNutritionRepository.ETAT_ORDER.indexOf(it.etat).let { i -> if (i < 0) 99 else i } }
    }
    var selId by rememberSaveable(scientific, part) { mutableStateOf(inPart.first().id) }
    val sel = inPart.firstOrNull { it.id == selId } ?: inPart.first()
    val sources by produceState<Map<String, com.worldgreen.app.data.nutrition.NutritionSource>>(emptyMap(), Unit) { value = repo.sources() }

    Section(stringResource(R.string.pnut_title), WgIcons.Eat, Modifier.animateContentSize()) {
        Muted(stringResource(R.string.pnut_intro, list.size), small = true)
        if (parts.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                parts.forEach { p ->
                    FilterChip(selected = p == part, onClick = { part = p }, label = { Text(partLabel(p)) }, shape = RoundedCornerShape(8.dp))
                }
            }
        } else {
            Text(stringResource(R.string.pnut_part, partLabel(part)), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
        }
        // Aliments de cette partie (préparations).
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            inPart.forEach { f ->
                val on = f.id == sel.id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (on) cs.secondaryContainer else cs.surfaceContainerHigh)
                        .clickable { selId = f.id }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(f.name(fr), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (on) cs.onSecondaryContainer else cs.onSurface, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(6.dp))
                    Pill(etatLabel(f.etat), cs.surface, cs.onSurfaceVariant, small = true)
                }
            }
        }
        // Valeurs pour 100 g de l'aliment choisi.
        Text(stringResource(R.string.pnut_per100), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
        val rows = FOOD_NUTRIENTS.filter { sel.values[it.key] != null }
        if (rows.isEmpty()) Muted(stringResource(R.string.pnut_no_values), small = true)
        rows.forEach { n ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text((if (n.sub) "   " else "") + nutLabel(n.key), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Text("${formatFood(sel.values[n.key]!!)} ${n.unit}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
        }
        val s = sources[if (sel.src == "wafct") "wafct" else sel.src]
        Spacer(Modifier.height(6.dp))
        Muted(
            stringResource(R.string.pnut_source, s?.title ?: sel.src, s?.license.orEmpty()) + " · " + when (sel.method) {
                "sr28" -> stringResource(R.string.pnut_link_sr28, sel.sourceScientific.orEmpty())
                "wafct" -> stringResource(R.string.pnut_link_wafct, sel.sourceScientific.orEmpty())
                else -> stringResource(R.string.pnut_link_wikidata, sel.sourceScientific.orEmpty())
            },
            small = true,
        )
        if (!sel.verified) {
            Pill(stringResource(R.string.pnut_to_verify), WgTheme.colors.warnBg, WgTheme.colors.warnFg, icon = WgIcons.Warn, small = true,
                modifier = Modifier.padding(top = 4.dp))
        }
        if (sel.hasFoodPage) {
            TextButton(onClick = { onOpenFood(sel.id) }) {
                Icon(WgIcons.Open, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.pnut_open_food))
            }
        }
    }
    NutritionComparator(scientific, fr)
}

/** Comparateur : meilleures valeurs (crues, sinon cuites) de deux plantes, nutriment par nutriment. */
@Composable
private fun NutritionComparator(scientific: String, fr: Boolean) {
    val container = appContainer()
    val repo = container.plantNutrition
    val names = container.localNames
    val mine by produceState<Map<String, RichPlant>>(emptyMap(), scientific) { value = repo.best(scientific) }
    if (mine.isEmpty()) return
    var other by rememberSaveable(scientific) { mutableStateOf<String?>(null) }
    var query by rememberSaveable(scientific) { mutableStateOf("") }
    val candidates by produceState<List<Pair<String, String?>>>(emptyList(), Unit) {
        value = repo.species().map { it to names.vernacular(it, fr) }
    }
    val theirs by produceState<Map<String, RichPlant>>(emptyMap(), other) { value = other?.let { repo.best(it) }.orEmpty() }
    val cs = MaterialTheme.colorScheme
    Section(stringResource(R.string.pnut_compare_title), WgIcons.Compare, Modifier.animateContentSize()) {
        if (other == null) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text(stringResource(R.string.pnut_compare_pick)) }, modifier = Modifier.fillMaxWidth(),
            )
            val q = LocalNamesRepository.fold(query)
            if (q.length >= 2) {
                val found = candidates.filter { (s, v) -> s != scientific && (LocalNamesRepository.fold(s).contains(q) || v?.let { LocalNamesRepository.fold(it).contains(q) } == true) }.take(8)
                if (found.isEmpty()) Muted(stringResource(R.string.pnut_compare_none), Modifier.padding(top = 4.dp), small = true)
                found.forEach { (s, v) ->
                    Column(Modifier.fillMaxWidth().clickable { other = s; query = "" }.padding(vertical = 6.dp)) {
                        if (v != null) Text(v, style = MaterialTheme.typography.bodyMedium)
                        Text(s, style = ScientificStyle.copy(fontSize = 13.sp), color = cs.onSurfaceVariant)
                    }
                }
            } else Muted(stringResource(R.string.pnut_compare_hint), Modifier.padding(top = 4.dp), small = true)
        } else {
            val o = other!!
            val myName = names.cachedVernacular(scientific, fr) ?: scientific
            val otherName = candidates.firstOrNull { it.first == o }?.second ?: o
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(cs.primary, RoundedCornerShape(2.dp))); Spacer(Modifier.width(4.dp))
                Text(myName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(Modifier.size(10.dp).background(cs.tertiary, RoundedCornerShape(2.dp))); Spacer(Modifier.width(4.dp))
                Text(otherName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            MAIN.forEach { k ->
                val a = mine[k]?.value
                val b = theirs[k]?.value
                if (a == null && b == null) return@forEach
                val unit = FOOD_NUTRIENTS.first { it.key == k }.unit
                val mx = maxOf(a ?: 0.0, b ?: 0.0).takeIf { it > 0 } ?: 1.0
                Column(Modifier.padding(vertical = 3.dp)) {
                    Text(nutShort(k) + " ($unit / 100 g)", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    Bar(a, mx, cs.primary)
                    Bar(b, mx, cs.tertiary)
                }
            }
            Muted(stringResource(R.string.pnut_compare_note), Modifier.padding(top = 6.dp), small = true)
            TextButton(onClick = { other = null }) { Text(stringResource(R.string.pnut_compare_change)) }
        }
    }
}

@Composable
private fun Bar(v: Double?, max: Double, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            if (v != null) Box(Modifier.fillMaxWidth((v / max).toFloat().coerceIn(0.01f, 1f)).height(10.dp).background(color, RoundedCornerShape(5.dp)))
        }
        Text(v?.let { formatFood(it) } ?: "—", fontSize = 11.sp, modifier = Modifier.width(56.dp).padding(start = 6.dp))
    }
}
