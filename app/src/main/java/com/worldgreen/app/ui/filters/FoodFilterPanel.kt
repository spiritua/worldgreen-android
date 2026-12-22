package com.worldgreen.app.ui.filters

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.domain.FOOD_FILTER_CATS
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.GiLevel
import com.worldgreen.app.domain.filters.Basis
import com.worldgreen.app.domain.filters.Criterion
import com.worldgreen.app.domain.filters.Direction
import com.worldgreen.app.domain.filters.FoodFilter
import com.worldgreen.app.domain.filters.FoodForm
import com.worldgreen.app.domain.filters.FoodSource
import com.worldgreen.app.domain.filters.SORT_SCORE
import com.worldgreen.app.domain.filters.toggle
import com.worldgreen.app.domain.filters.withBasis
import com.worldgreen.app.domain.filters.withBound
import com.worldgreen.app.ui.catalogue.formatInt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.food.catLabel
import com.worldgreen.app.ui.food.groupLabel
import com.worldgreen.app.ui.food.nutLabel
import com.worldgreen.app.ui.food.stateLabel
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion

private const val ENERGY = "energie_kcal"

internal fun <T> Set<T>.flip(x: T): Set<T> = if (x in this) this - x else this + x

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FoodFilterPanel(f: FoodFilter, pool: FoodPool, onChange: (FoodFilter) -> Unit) {
    // Nutriments ajoutés mais pas encore réglés (ni sens, ni borne) : visibles ici seulement.
    val pending = remember { mutableStateListOf<String>() }
    var picking by rememberSaveable { mutableStateOf(false) }
    val chips = Arrangement.spacedBy(8.dp)

    PanelTitle(stringResource(R.string.flt_sec_nutrients), Modifier.padding(top = 0.dp))
    Muted(stringResource(R.string.flt_method), Modifier.padding(bottom = 8.dp), small = true)
    val rich = LocalMotion.current.rich
    Column(if (rich) Modifier.animateContentSize() else Modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (f.keys + pending).distinct().forEach { key ->
            androidx.compose.runtime.key(key) {
                NutrientCard(key, f, pool.known[key] ?: 0, onChange) {
                    pending.remove(key)
                    onChange(f.copy(criteria = f.criteria.filter { it.key != key }, sort = if (f.sort == key) SORT_SCORE else f.sort).withBound(key, null, null))
                }
            }
        }
    }
    OutlinedButton(onClick = { picking = true }, modifier = Modifier.padding(top = 8.dp)) {
        Icon(WgIcons.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.flt_add_nutrient))
    }

    PanelTitle(stringResource(R.string.flt_sec_form))
    FlowRow(horizontalArrangement = chips) {
        FoodForm.entries.forEach { x -> Choice(f.form == x, formLabel(x)) { onChange(f.copy(form = x)) } }
    }
    Muted(
        stringResource(
            when (f.form) {
                FoodForm.ALL -> R.string.flt_form_all_note
                FoodForm.NOT_CONCENTRATED -> R.string.flt_form_light_note
                FoodForm.FRESH -> R.string.flt_form_fresh_note
            },
        ),
        small = true,
    )

    PanelTitle(stringResource(R.string.flt_sec_basis))
    FlowRow(horizontalArrangement = chips) {
        Basis.entries.forEach { b ->
            Choice(f.basis == b, basisLabel(b), enabled = b != Basis.PER_PORTION || pool.withPortion > 0 || f.basis == b) { onChange(f.withBasis(b)) }
        }
    }
    if (f.basis == Basis.PER_100KCAL) Muted(stringResource(R.string.flt_basis_kcal_note), small = true)
    if (pool.withPortion == 0) Muted(stringResource(R.string.flt_portion_none), small = true)

    PanelTitle(stringResource(R.string.flt_sec_category))
    FlowRow(horizontalArrangement = chips) {
        FOOD_FILTER_CATS.forEach { c -> Choice(c in f.cats, catLabel(c)) { onChange(f.copy(cats = f.cats.flip(c))) } }
    }

    PanelTitle(stringResource(R.string.flt_sec_state))
    FlowRow(horizontalArrangement = chips) {
        FoodState.entries.forEach { s -> Choice(s in f.states, stateLabel(s)) { onChange(f.copy(states = f.states.flip(s))) } }
    }

    PanelTitle(stringResource(R.string.flt_sec_source))
    FlowRow(horizontalArrangement = chips) {
        FoodSource.entries.forEach { s -> Choice(s in f.sources, sourceLabel(s)) { onChange(f.copy(sources = f.sources.flip(s))) } }
    }

    if (pool.withGi > 0) {
        PanelTitle(stringResource(R.string.flt_sec_gi))
        FlowRow(horizontalArrangement = chips) {
            GiLevel.entries.forEach { g -> Choice(g in f.gi, giText(g)) { onChange(f.copy(gi = f.gi.flip(g))) } }
        }
        Muted(pluralStringResource(R.plurals.flt_gi_note, pool.withGi, pool.withGi), small = true)
    }
    if (pool.allergens.isNotEmpty()) {
        PanelTitle(stringResource(R.string.flt_sec_allergens))
        FlowRow(horizontalArrangement = chips) {
            pool.allergens.forEach { a -> Choice(a in f.allergens, a.replaceFirstChar { it.uppercase() }) { onChange(f.copy(allergens = f.allergens.flip(a))) } }
        }
        Muted(stringResource(R.string.flt_allergens_note), small = true)
    }

    if (picking) NutrientPicker(f, pool, onDismiss = { picking = false }, onBounds = { if (it !in pending) pending.add(it); picking = false }, onChange = onChange)
}

@Composable
internal fun giText(g: GiLevel) = stringResource(
    when (g) {
        GiLevel.LOW -> R.string.flt_gi_low
        GiLevel.MEDIUM -> R.string.flt_gi_medium
        GiLevel.HIGH -> R.string.flt_gi_high
    },
)

/** Un nutriment : sens du classement (facultatif) et bornes (facultatives). */
@Composable
private fun NutrientCard(key: String, f: FoodFilter, known: Int, onChange: (FoodFilter) -> Unit, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val name = nutLabel(key)
    Surface(shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerLow, border = BorderStroke(1.dp, cs.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    Muted(pluralStringResource(R.plurals.flt_known, known, formatInt(known)), small = true)
                }
                IconButton(onClick = onRemove) { Icon(WgIcons.Close, stringResource(R.string.flt_remove, name), Modifier.size(20.dp)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Direction.entries.forEach { d -> Choice(Criterion(key, d) in f.criteria, dirLabel(d)) { onChange(f.toggle(Criterion(key, d))) } }
            }
            val b = f.bounds.firstOrNull { it.key == key }
            val inverted = b?.min != null && b.max != null && b.min > b.max
            Row(Modifier.padding(end = 8.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BoundField(stringResource(R.string.flt_min), unitOf(key), b?.min, inverted, Modifier.weight(1f)) { onChange(f.withBound(key, it, b?.max)) }
                BoundField(stringResource(R.string.flt_max), unitOf(key), b?.max, inverted, Modifier.weight(1f)) { onChange(f.withBound(key, b?.min, it)) }
            }
            val note = when (key) {
                "glucides_g" -> R.string.flt_note_carbs
                ENERGY -> R.string.flt_note_energy
                "vitamine_a_ug_er" -> R.string.flt_note_vita
                "sodium_mg" -> R.string.flt_note_salt
                else -> null
            }
            if (note != null) Muted(stringResource(note), Modifier.padding(top = 8.dp, end = 8.dp), small = true)
        }
    }
}

/** null = vide ; NaN = saisie illisible. */
private fun parseBound(s: String): Double? =
    if (s.isBlank()) null else s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: Double.NaN

@Composable
private fun BoundField(label: String, unit: String, value: Double?, error: Boolean, modifier: Modifier, onValue: (Double?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value?.let(::plain).orEmpty()) }
    // Borne retirée ou changée ailleurs (puce, raccourci) : le champ suit.
    LaunchedEffect(value) { if (parseBound(text)?.takeIf { !it.isNaN() } != value) text = value?.let(::plain).orEmpty() }
    OutlinedTextField(
        value = text,
        onValueChange = { t -> text = t; onValue(parseBound(t)?.takeIf { !it.isNaN() }) },
        label = { Text(label) }, suffix = { Text(unit) }, singleLine = true,
        isError = error || parseBound(text)?.isNaN() == true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(12.dp), modifier = modifier,
    )
}

private fun plain(v: Double): String = if (v == Math.rint(v) && v < 1e9) v.toLong().toString() else v.toString()

/** Tous les nutriments, groupés et cherchables ; chacun se classe « le plus », « le moins » ou se borne. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NutrientPicker(f: FoodFilter, pool: FoodPool, onDismiss: () -> Unit, onBounds: (String) -> Unit, onChange: (FoodFilter) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val names = FOOD_NUTRIENTS.associate { it.key to nutLabel(it.key) }
    val salt = stringResource(R.string.flt_salt_words)
    val nq = CatalogueRepository.normalize(q)
    // Pour 100 kcal, l'énergie est la même partout.
    val shown = FOOD_NUTRIENTS.filter { n ->
        (n.key != ENERGY || f.basis != Basis.PER_100KCAL) &&
            CatalogueRepository.normalize(names.getValue(n.key) + if (n.key == "sodium_mg") " $salt" else "").contains(nq)
    }
    PickerDialog(stringResource(R.string.flt_add_nutrient), stringResource(R.string.flt_nutrient_hint), q, { q = it }, onDismiss) {
        shown.groupBy { it.group }.forEach { (g, list) ->
            item(key = g.name) { PanelTitle(groupLabel(g)) }
            items(list, key = { it.key }) { n ->
                val known = pool.known[n.key] ?: 0
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(names.getValue(n.key), style = MaterialTheme.typography.titleMedium)
                    Muted(pluralStringResource(R.plurals.flt_known, known, formatInt(known)), small = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Direction.entries.forEach { d ->
                            Choice(Criterion(n.key, d) in f.criteria, dirLabel(d)) { onChange(f.toggle(Criterion(n.key, d))); onDismiss() }
                        }
                        Choice(f.bounds.any { it.key == n.key }, stringResource(R.string.flt_bounds)) { onBounds(n.key) }
                    }
                }
            }
        }
        if (shown.isEmpty()) item(key = "none") { Muted(stringResource(R.string.flt_nothing), Modifier.padding(16.dp)) }
    }
}
