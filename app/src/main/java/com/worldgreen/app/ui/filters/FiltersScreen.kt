package com.worldgreen.app.ui.filters

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.filters.Amount
import com.worldgreen.app.domain.filters.Criterion
import com.worldgreen.app.domain.filters.Direction
import com.worldgreen.app.domain.filters.FoodFilter
import com.worldgreen.app.domain.filters.FoodForm
import com.worldgreen.app.domain.filters.FoodPart
import com.worldgreen.app.domain.filters.FoodRow
import com.worldgreen.app.domain.filters.PlantPart
import com.worldgreen.app.domain.filters.PlantQuery
import com.worldgreen.app.domain.filters.PlantSort
import com.worldgreen.app.domain.filters.SORT_NAME
import com.worldgreen.app.domain.filters.SORT_SCORE
import com.worldgreen.app.domain.filters.UseLevel
import com.worldgreen.app.domain.filters.Zone
import com.worldgreen.app.domain.filters.parts
import com.worldgreen.app.domain.filters.without
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.CatalogueListRow
import com.worldgreen.app.ui.catalogue.formatInt
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.FoodPhoto
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.food.catLabel
import com.worldgreen.app.ui.food.moreSources
import com.worldgreen.app.ui.food.nutLabel
import com.worldgreen.app.ui.food.nutShort
import com.worldgreen.app.ui.food.stateLabel
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import com.worldgreen.app.ui.theme.Motion
import kotlinx.coroutines.launch

private class Preset<T>(val label: Int, val value: T)

private fun best(key: String, dir: Direction) =
    FoodFilter(criteria = listOf(Criterion(key, dir)), form = FoodForm.NOT_CONCENTRATED)

private val FOOD_PRESETS = listOf(
    Preset(R.string.flt_p_iron, best("fer_mg", Direction.MOST)),
    Preset(R.string.flt_p_protein, best("proteines_g", Direction.MOST)),
    Preset(R.string.flt_p_vitc, best("vitamine_c_mg", Direction.MOST)),
    Preset(R.string.flt_p_sugar, best("sucres_g", Direction.LEAST)),
    Preset(R.string.flt_p_salt, best("sodium_mg", Direction.LEAST)),
    Preset(R.string.flt_p_fibre, best("fibres_g", Direction.MOST)),
    Preset(
        R.string.flt_p_protein_sugar,
        FoodFilter(criteria = listOf(Criterion("proteines_g", Direction.MOST), Criterion("sucres_g", Direction.LEAST)), form = FoodForm.NOT_CONCENTRATED),
    ),
    Preset(R.string.flt_p_calcium, best("calcium_mg", Direction.MOST)),
    Preset(R.string.flt_p_potassium, best("potassium_mg", Direction.MOST)),
    Preset(R.string.flt_p_energy, best("energie_kcal", Direction.LEAST)),
    Preset(R.string.flt_p_saturated, best("ag_satures_g", Direction.LEAST)),
)

/** Écran des filtres : aliments (classement par nutriment) et plantes (catalogue mondial). Sans publicité. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FiltersScreen(
    startFoods: Boolean,
    query: String,
    onBack: () -> Unit,
    onOpenFood: (String) -> Unit,
    onOpenSpecies: (Long) -> Unit,
    onOpenRich: () -> Unit,
) {
    val c = appContainer()
    val lang = LocalConfiguration.current.locales[0].language
    val labels = FoodCat.entries.associateWith { catLabel(it) }
    val vm: FiltersViewModel = viewModel { FiltersViewModel(c.plants, c.foodCatalogue, c.catalogue, c.plantFilters, c.filters, labels, lang, startFoods, query) }
    val onFoods by vm.foodsTab.collectAsStateWithLifecycle()
    val filter by vm.foodFilter.collectAsStateWithLifecycle()
    val pq by vm.plantQuery.collectAsStateWithLifecycle()
    val foods by vm.foods.collectAsStateWithLifecycle()
    val plants by vm.plants.collectAsStateWithLifecycle()
    var panel by rememberSaveable { mutableStateOf(false) }
    val active = if (onFoods) filter.parts().size else pq.parts().size
    val clear: () -> Unit = { if (onFoods) vm.setFoods(FoodFilter()) else vm.setPlants(PlantQuery()) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
                Text(stringResource(R.string.flt_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                if (active > 0) TextButton(onClick = clear) { Text(stringResource(R.string.flt_clear)) }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                SegmentedButton(!onFoods, { vm.showFoods(false) }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.home_tab_plants)) }
                SegmentedButton(onFoods, { vm.showFoods(true) }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.home_tab_foods)) }
            }
            OutlinedTextField(
                value = if (onFoods) filter.query else pq.text,
                onValueChange = { if (onFoods) vm.setFoods(filter.copy(query = it)) else vm.setPlants(pq.copy(text = it)) },
                singleLine = true, shape = RoundedCornerShape(28.dp),
                leadingIcon = { Icon(WgIcons.Search, null) },
                placeholder = { Text(stringResource(if (onFoods) R.string.search_hint_foods else R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (onFoods) {
                ChipRow {
                    items(FOOD_PRESETS, key = { it.label }) { p ->
                        SuggestionChip(onClick = { vm.setFoods(p.value.copy(query = filter.query)) }, label = { Text(stringResource(p.label)) }, shape = RoundedCornerShape(8.dp))
                    }
                }
                ActiveParts(filter.parts(), { foodPartLabel(it, filter) }) { vm.setFoods(filter.without(it)) }
                FoodResults(foods, filter, Modifier.weight(1f), vm::setFoods, clear, onOpenFood)
            } else {
                PlantPresets { vm.setPlants(it.copy(text = pq.text)) }
                ActiveParts(pq.parts(), { plantPartLabel(it, pq) }) { vm.setPlants(pq.without(it)) }
                PlantResults(plants, pq, Modifier.weight(1f), vm::setPlants, vm::morePlants, clear, onOpenSpecies)
            }
        }
        val edit = if (active > 0) stringResource(R.string.flt_edit_n, active) else stringResource(R.string.flt_edit)
        ExtendedFloatingActionButton(
            onClick = { panel = true },
            // Le texte d'un bouton flottant étendu n'est pas lu par TalkBack : c'est l'icône qui porte le libellé.
            icon = { Icon(TuneIcon, edit) },
            text = { Text(edit) },
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        )
    }

    if (panel) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { panel = false } }
        ModalBottomSheet(onDismissRequest = { panel = false }, sheetState = sheet) {
            Column(Modifier.fillMaxHeight(.92f).navigationBarsPadding().imePadding()) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                    if (onFoods) foods?.let { FoodFilterPanel(filter, it.pool, vm::setFoods) } ?: Muted(stringResource(R.string.flt_preparing))
                    else PlantFilterPanel(pq, vm::setPlants, onOpenRich)
                    Spacer(Modifier.height(24.dp))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = clear, enabled = active > 0) { Text(stringResource(R.string.flt_clear)) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = close, modifier = Modifier.weight(1f)) {
                        Text(
                            when {
                                onFoods -> foods?.let { pluralStringResource(R.plurals.flt_see_foods, it.result.rows.size, formatInt(it.result.rows.size)) }
                                plants.loading -> null
                                else -> pluralStringResource(R.plurals.flt_see_plants, plants.count, formatInt(plants.count))
                            } ?: stringResource(R.string.flt_searching),
                        )
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------- rangées */

@Composable
private fun ChipRow(content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    LazyRow(
        state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.horizontalNudgeTarget(state), content = content,
    )
}

@Composable
private fun PlantPresets(onPick: (PlantQuery) -> Unit) {
    val central = ZONE_GROUPS.getValue(CENTRAL_AFRICA).let { if (LocalConfiguration.current.locales[0].language != "en") it.first else it.second }
    val zones = appContainer().plantFilters
    val scope = rememberCoroutineScope()
    val presets = listOf(
        Preset(R.string.flt_p_food, PlantQuery(food = true)),
        Preset(R.string.flt_p_recognised, PlantQuery(use = UseLevel.RECOGNISED)),
        Preset(R.string.flt_p_toxicity, PlantQuery(toxicity = true)),
        Preset(R.string.flt_p_photo_name, PlantQuery(photo = true, localName = true)),
    )
    ChipRow {
        item(key = "central") {
            SuggestionChip(
                onClick = {
                    scope.launch {
                        val codes = zones.zones().filter { it.group == CENTRAL_AFRICA }.map { it.code }.sorted()
                        if (codes.isNotEmpty()) onPick(PlantQuery(zones = listOf(Zone(codes, central))))
                    }
                },
                label = { Text(central) }, shape = RoundedCornerShape(8.dp),
            )
        }
        items(presets, key = { it.label }) { p ->
            SuggestionChip(onClick = { onPick(p.value) }, label = { Text(stringResource(p.label)) }, shape = RoundedCornerShape(8.dp))
        }
    }
}

/** Filtres actifs : chaque puce se retire seule. */
@Composable
private fun <T : Any> ActiveParts(parts: List<T>, label: @Composable (T) -> String, onRemove: (T) -> Unit) {
    if (parts.isEmpty()) return
    val rich = LocalMotion.current.rich
    ChipRow {
        items(parts, key = { it.toString() }) { p ->
            val text = label(p)
            val cd = stringResource(R.string.flt_remove, text)
            InputChip(
                selected = true, onClick = { onRemove(p) }, label = { Text(text) },
                trailingIcon = { Icon(WgIcons.Close, null, Modifier.size(16.dp)) },
                shape = RoundedCornerShape(8.dp),
                modifier = (if (rich) Modifier.animateItem() else Modifier).semantics { contentDescription = cd },
            )
        }
    }
}

@Composable
private fun foodPartLabel(p: FoodPart, f: FoodFilter): String = when (p) {
    FoodPart.Query -> "« ${f.query.trim()} »"
    is FoodPart.Crit -> stringResource(if (p.c.dir == Direction.MOST) R.string.flt_chip_most else R.string.flt_chip_least, nutShort(p.c.key))
    is FoodPart.Range -> {
        val u = unitOf(p.b.key)
        val n = nutShort(p.b.key)
        val min = p.b.min
        val max = p.b.max
        when {
            min != null && max != null -> stringResource(R.string.flt_chip_between, n, number(min), number(max), u)
            min != null -> "$n ≥ ${number(min)} $u"
            else -> "$n ≤ ${number(max ?: 0.0)} $u"
        }
    }
    is FoodPart.Cat -> catLabel(p.c)
    is FoodPart.State -> stateLabel(p.s)
    is FoodPart.Source -> sourceLabel(p.s)
    is FoodPart.Form -> formLabel(p.f)
    is FoodPart.Allergen -> stringResource(R.string.flt_chip_allergen, p.a)
    is FoodPart.Gi -> giText(p.g)
    is FoodPart.PerBasis -> basisLabel(p.b)
}

@Composable
private fun plantPartLabel(p: PlantPart, q: PlantQuery): String = when (p) {
    PlantPart.Text -> "« ${q.text.trim()} »"
    is PlantPart.Family -> p.f.name
    is PlantPart.InZone -> p.z.name
    is PlantPart.Molecule -> p.m.name
    is PlantPart.Use -> useLabel(p.level)
    PlantPart.Introduced -> stringResource(R.string.flt_introduced)
    PlantPart.Photo -> stringResource(R.string.flt_photo)
    PlantPart.LocalName -> stringResource(R.string.flt_local_name)
    PlantPart.Food -> stringResource(R.string.flt_food_linked)
    PlantPart.HumanTrials -> stringResource(R.string.flt_human_trials)
    PlantPart.Toxicity -> stringResource(R.string.flt_toxicity)
}

/** Nombre de résultats (annoncé par TalkBack) et tri. */
@Composable
private fun CountRow(text: String, sort: String, options: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        SlidingText(text, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        Box {
            val cd = stringResource(R.string.flt_sort_cd, sort)
            TextButton(onClick = { open = true }, modifier = Modifier.semantics { contentDescription = cd }) {
                Icon(WgIcons.Rank, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(sort, maxLines = 1)
            }
            DropdownMenu(open, { open = false }) {
                options.forEach { (label, pick) -> DropdownMenuItem({ Text(label) }, onClick = { open = false; pick() }) }
            }
        }
    }
}

/** État vide : propose les filtres dont le retrait redonne des résultats. */
@Composable
private fun <T> NoResult(relax: List<Pair<T, Int>>, label: @Composable (T) -> String, onRemove: (T) -> Unit, onClear: () -> Unit) {
    EmptyState(WgIcons.Search, stringResource(R.string.flt_empty_title), stringResource(if (relax.isEmpty()) R.string.flt_empty_all else R.string.flt_empty_msg)) {
        relax.take(4).forEach { (p, n) ->
            TextButton(onClick = { onRemove(p) }) { Text(stringResource(R.string.flt_empty_remove, label(p).removeSurrounding("« ", " »"), formatInt(n))) }
        }
        TextButton(onClick = onClear) { Text(stringResource(R.string.flt_clear)) }
    }
}

/* ------------------------------------------------------------------ aliments */

@Composable
private fun FoodResults(
    ui: FoodUi?, filter: FoodFilter, modifier: Modifier, onChange: (FoodFilter) -> Unit, onClear: () -> Unit, onOpen: (String) -> Unit,
) {
    if (ui == null) { Muted(stringResource(R.string.flt_preparing), modifier.padding(20.dp)); return }
    val rows = ui.result.rows
    val list = rememberLazyListState()
    // Nouveau classement : retour en haut (sauf à la première composition, pour garder la position au retour d'une fiche).
    var shown by rememberSaveable { mutableStateOf(ui.filter.toString()) }
    LaunchedEffect(ui.filter) { val now = ui.filter.toString(); if (now != shown) { shown = now; list.scrollToItem(0) } }
    Column(modifier) {
        val sorts = buildList {
            if (filter.criteria.isNotEmpty()) add(SORT_SCORE)
            if (filter.criteria.size > 1) filter.criteria.forEach { add(it.key) }
            add(SORT_NAME)
        }
        val current = if (filter.criteria.isEmpty()) SORT_NAME else filter.sort.takeIf { it in sorts } ?: SORT_SCORE
        CountRow(
            pluralStringResource(R.plurals.flt_foods, rows.size, formatInt(rows.size)), sortLabel(current, filter),
            sorts.map { s -> sortLabel(s, filter) to { onChange(filter.copy(sort = s)) } },
        )
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Choice(filter.form == FoodForm.FRESH, stringResource(R.string.flt_form_fresh)) {
                onChange(filter.copy(form = if (filter.form == FoodForm.FRESH) FoodForm.ALL else FoodForm.FRESH))
            }
            if (filter.keys.isNotEmpty()) Muted(basisLabel(ui.filter.basis), Modifier.padding(start = 12.dp), small = true)
        }
        LazyColumn(
            state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize(),
        ) {
            if (ui.result.missing.values.any { it > 0 } || ui.result.notComparable > 0) item(key = "missing") {
                Column(Modifier.padding(horizontal = 4.dp)) {
                    ui.result.missing.filterValues { it > 0 }.forEach { (k, n) ->
                        Muted(pluralStringResource(R.plurals.flt_missing, n, formatInt(n), nutLabel(k)), small = true)
                    }
                    val nc = ui.result.notComparable
                    if (nc > 0) Muted(pluralStringResource(R.plurals.flt_not_comparable, nc, formatInt(nc)), small = true)
                }
            }
            if (rows.isEmpty()) item(key = "empty") {
                NoResult(ui.relax, { foodPartLabel(it, filter) }, { onChange(filter.without(it)) }, onClear)
            }
            itemsIndexed(rows, key = { _, r -> r.food.id }) { i, r ->
                ui.pool.items[r.food.id]?.let { item ->
                    FoodResultRow(i + 1, r, item, ui, Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { onOpen(item.id) }
                }
            }
        }
    }
}

@Composable
private fun sortLabel(s: String, f: FoodFilter): String = when (s) {
    SORT_SCORE -> stringResource(R.string.flt_sort_score)
    SORT_NAME -> stringResource(R.string.flt_sort_name)
    else -> f.criteria.firstOrNull { it.key == s }
        ?.let { stringResource(if (it.dir == Direction.MOST) R.string.flt_chip_most else R.string.flt_chip_least, nutShort(it.key)) } ?: s
}

@Composable
private fun FoodResultRow(rank: Int, r: FoodRow, item: FoodItem, ui: FoodUi, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerLow, border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))) { FoodPhoto(item, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${catLabel(r.food.cat)} · ${stateLabel(r.food.state)} · ${sourceLabel(r.food.source)}${moreSources(item)}", fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (r.score != null) {
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text("$rank", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.primary)
                        // La note ne sert qu'à combiner plusieurs critères ; avec un seul, la teneur suffit.
                        if (ui.filter.criteria.size > 1) Text(stringResource(R.string.flt_score, Math.round(r.score)), fontSize = 12.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
            r.amounts.forEach { (k, a) -> AmountBar(nutLabel(k), a, unitOf(k), ui.max[k] ?: 0.0) }
        }
    }
}

@Composable
private fun AmountBar(label: String, a: Amount, unit: String, max: Double) {
    val cs = MaterialTheme.colorScheme
    val rich = LocalMotion.current.rich
    val target = if (a is Amount.Exact && a.v > 0 && max > 0) (a.v / max).toFloat().coerceIn(.01f, 1f) else 0f
    var go by remember { mutableStateOf(!rich) }
    LaunchedEffect(Unit) { go = true }
    val w by animateFloatAsState(if (go) target else 0f, if (rich) tween(600, easing = Motion.EmphasizedDecelerate) else snap(), label = "amount")
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).semantics(mergeDescendants = true) {}) {
        Row {
            Text(label, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(amountText(a, unit), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1)
        }
        Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(5.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(3.dp))) {
            if (w > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(w).background(cs.primary, RoundedCornerShape(3.dp)))
        }
    }
}

/* ------------------------------------------------------------------- plantes */

@Composable
private fun PlantResults(
    ui: PlantUi, q: PlantQuery, modifier: Modifier, onChange: (PlantQuery) -> Unit, onMore: () -> Unit, onClear: () -> Unit, onOpen: (Long) -> Unit,
) {
    if (ui.missing) { EmptyState(WgIcons.Tree, null, stringResource(R.string.flt_no_catalogue), modifier); return }
    val context = androidx.compose.ui.platform.LocalContext.current
    val rules by androidx.compose.runtime.produceState(emptyMap<String, com.worldgreen.app.domain.PartRule>()) {
        value = com.worldgreen.app.data.securite.FoodSafetyRepository.get(context).all()
    }
    val list = rememberLazyListState()
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(ui.query) { val now = ui.query?.toString(); if (now != null && now != shown) { if (shown != null) list.scrollToItem(0); shown = now } }
    // Page suivante quand il reste moins de 20 lignes à lire.
    LaunchedEffect(list, ui.rows.size, ui.count) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (it >= ui.rows.size - 20) onMore() }
    }
    Column(modifier) {
        CountRow(
            when {
                ui.query == null -> stringResource(R.string.flt_index_building)
                ui.loading -> stringResource(R.string.flt_searching)
                else -> pluralStringResource(R.plurals.flt_plants, ui.count, formatInt(ui.count))
            },
            plantSortLabel(q.sort), PlantSort.entries.map { s -> plantSortLabel(s) to { onChange(q.copy(sort = s)) } },
        )
        LazyColumn(
            state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "warn") { Muted(stringResource(R.string.flt_toxicity_note), Modifier.padding(horizontal = 4.dp), small = true) }
            if (!ui.loading && ui.count == 0) item(key = "empty") {
                NoResult(ui.relax, { plantPartLabel(it, q) }, { onChange(q.without(it)) }, onClear)
            }
            items(ui.rows, key = { it.id }) { hit ->
                Column {
                    CatalogueListRow(hit, complete = false) { onOpen(hit.id) }
                    if (hit.id in ui.toxic && rules[hit.name]?.known == true && rules[hit.name]?.strong == false) Pill(
                        stringResource(R.string.sfty_title_parts), com.worldgreen.app.ui.theme.WgTheme.colors.warnBg, com.worldgreen.app.ui.theme.WgTheme.colors.warnFg,
                        Modifier.padding(start = 8.dp, top = 4.dp), icon = WgIcons.Warn, small = true,
                    ) else if (hit.id in ui.toxic && rules[hit.name]?.common == true) Pill(
                        stringResource(R.string.sfty_pill_unknown), MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant,
                        Modifier.padding(start = 8.dp, top = 4.dp), small = true,
                    ) else if (hit.id in ui.toxic) Pill(
                        stringResource(R.string.flt_toxicity), MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
                        Modifier.padding(start = 8.dp, top = 4.dp), icon = WgIcons.Warn, small = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun plantSortLabel(s: PlantSort) = stringResource(
    when (s) {
        PlantSort.NAME -> R.string.flt_sort_name
        PlantSort.PHOTO_FIRST -> R.string.flt_sort_photo
        PlantSort.FAMILY -> R.string.flt_sort_family
    },
)
