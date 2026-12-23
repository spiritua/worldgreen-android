package com.worldgreen.app.ui.food

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.window.Dialog
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.domain.FoodState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.NutGroup
import com.worldgreen.app.domain.RANK_NUTRIENTS
import com.worldgreen.app.domain.foodNutrient
import com.worldgreen.app.domain.hasComposition
import com.worldgreen.app.domain.onePerFood
import com.worldgreen.app.domain.value
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.FoodPhoto
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.max

/* Comparateur et classement : feuilles modales, sans publicité (règle du prototype). */

private const val RANK_TOP = 50

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FoodSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 14.dp))
            content()
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }) {
                    Text(stringResource(R.string.cd_close))
                }
            }
        }
    }
}

/** Comparer deux aliments côte à côte (pour 100 g). */
@Composable
fun CompareSheet(foods: List<FoodItem>, preselect: String?, onDismiss: () -> Unit) {
    if (foods.size < 2) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val withData = foods.filter { it.aliment.hasComposition() }
    var aSel by rememberSaveable { mutableStateOf(preselect) }
    var bSel by rememberSaveable { mutableStateOf<String?>(null) }
    // Choix par défaut (prototype openCompare) : l'aliment courant, puis un autre aliment avec des données.
    val aId = aSel?.takeIf { id -> foods.any { it.id == id } } ?: (withData.firstOrNull() ?: foods.first()).id
    val bId = bSel?.takeIf { id -> id != aId && foods.any { it.id == id } }
        ?: (withData.firstOrNull { it.id != aId } ?: foods.first { it.id != aId }).id
    val a = foods.first { it.id == aId }
    val b = foods.first { it.id == bId }
    val cs = MaterialTheme.colorScheme
    val colA = cs.primary
    val colB = macroColors()[1]

    FoodSheet(stringResource(R.string.cmp_title), onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FoodPicker(foods, a, colA, stringResource(R.string.cmp_food_a), Modifier.weight(1f)) { id ->
                if (id == bId) bSel = aId
                aSel = id
            }
            IconButton(onClick = { aSel = bId; bSel = aId }) {
                Icon(WgIcons.Swap, stringResource(R.string.cmp_swap))
            }
            FoodPicker(foods, b, colB, stringResource(R.string.cmp_food_b), Modifier.weight(1f)) { id ->
                if (id == aId) aSel = bId
                bSel = id
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(46.dp)) {
            listOf(a to colA, b to colB).forEach { (f, c) ->
                Box(
                    Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(14.dp)).border(BorderStroke(1.5.dp, c), RoundedCornerShape(14.dp)),
                ) { FoodPhoto(f, Modifier.fillMaxSize()) }
            }
        }
        var index = 0
        var any = false
        listOf(NutGroup.MACRO, NutGroup.FATTY_ACIDS, NutGroup.MINERALS, NutGroup.VITAMINS).forEach { g ->
            val rows = FOOD_NUTRIENTS.filter { it.group == g && (a.aliment.value(it.key) != null || b.aliment.value(it.key) != null) }
            if (rows.isEmpty()) return@forEach
            any = true
            Text(
                groupLabel(g).uppercase(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = cs.primary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = if (g == NutGroup.MACRO) 0.dp else 16.dp, bottom = 4.dp),
            )
            rows.forEach { n ->
                val va = a.aliment.value(n.key)
                val vb = b.aliment.value(n.key)
                val mx = max(va ?: 0.0, vb ?: 0.0).takeIf { it > 0 } ?: 1.0
                val i = index++
                Column(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant))
                    Text(nutLabel(n.key), fontSize = 12.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp))
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CmpValue(va, n.unit, win = va != null && vb != null && va > vb, Modifier.width(64.dp), TextAlign.Start)
                        CmpBar(va, mx, colA, fromEnd = true, index = i, modifier = Modifier.weight(1f).padding(end = 1.dp))
                        CmpBar(vb, mx, colB, fromEnd = false, index = i, modifier = Modifier.weight(1f).padding(start = 1.dp))
                        CmpValue(vb, n.unit, win = va != null && vb != null && vb > va, Modifier.width(64.dp), TextAlign.End)
                    }
                }
            }
        }
        if (!any) EmptyState(WgIcons.Eat, null, stringResource(R.string.cmp_empty))
        Muted(stringResource(R.string.cmp_note), Modifier.padding(top = 14.dp), small = true)
    }
}

@Composable
private fun CmpValue(v: Double?, unit: String, win: Boolean, modifier: Modifier, align: TextAlign) {
    val cs = MaterialTheme.colorScheme
    Text(
        if (v == null) stringResource(R.string.food_na) else "${formatFood(v)} $unit",
        modifier = modifier, fontSize = 12.5.sp, maxLines = 1, textAlign = align,
        color = if (win) cs.onSurface else cs.onSurfaceVariant,
        fontWeight = if (win) FontWeight.Bold else FontWeight.Normal,
    )
}

@Composable
private fun CmpBar(v: Double?, mx: Double, color: Color, fromEnd: Boolean, index: Int, modifier: Modifier) {
    val target = if (v != null && v > 0) (v / mx).toFloat().coerceIn(.03f, 1f) else 0f
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val f by animateFloatAsState(if (go) target else 0f, tween(700, delayMillis = index * 30, easing = Motion.EmphasizedDecelerate), label = "cmp")
    val shape = if (fromEnd) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp)
    Box(
        modifier.height(12.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = if (fromEnd) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        if (f > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(color))
    }
}

/** Sélecteur d'aliment (prototype .fsel) : pastille de couleur + menu déroulant. */
@Composable
private fun FoodPicker(foods: List<FoodItem>, selected: FoodItem, color: Color, label: String, modifier: Modifier, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val noData = stringResource(R.string.cmp_no_data)
    Box(modifier) {
        Surface(
            onClick = { open = true },
            shape = RoundedCornerShape(14.dp),
            color = androidx.compose.ui.graphics.lerp(cs.surfaceContainerLow, color, .10f),
            border = BorderStroke(1.5.dp, color),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Row(Modifier.padding(start = 11.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(color, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    selected.name, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(WgIcons.Back, label, Modifier.size(16.dp).graphicsLayer { rotationZ = -90f }, tint = cs.onSurfaceVariant)
            }
        }
        if (open) {
            FoodSearchDialog(foods, selected.id, noData, onDismiss = { open = false }) { id -> open = false; onPick(id) }
        }
    }
}

/**
 * Choix d'un aliment parmi tout le catalogue (plusieurs milliers de fiches) : recherche sans accents,
 * liste paresseuse limitée aux 300 premiers résultats.
 */
@Composable
private fun FoodSearchDialog(foods: List<FoodItem>, selectedId: String, noData: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    val shown = remember(foods, q) {
        val nq = CatalogueRepository.normalize(q)
        val found = if (nq.isEmpty()) foods else foods.filter { f -> (f.searchText ?: CatalogueRepository.normalize(f.name)).let { t -> nq.split(' ').all { it in t } } }
        onePerFood(found, { it.id }, { it.variants }).take(300)
    }
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(20.dp), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    leadingIcon = { Icon(WgIcons.Search, null) },
                    placeholder = { Text(stringResource(R.string.cmp_search)) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.padding(top = 8.dp)) {
                    items(shown, key = { it.id }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(f.id) }.padding(vertical = 8.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp))) { FoodPhoto(f, Modifier.fillMaxSize()) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name + if (f.aliment.hasComposition()) "" else noData, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (f.isCatalogue) {
                                    Text(stateLabel(f.state) + " · " + originLabel(f.origin) + moreSources(f), fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                                }
                            }
                            if (f.id == selectedId) Icon(WgIcons.Check, null, Modifier.size(18.dp), tint = cs.primary)
                        }
                    }
                }
            }
        }
    }
}

/** Classement « Les plus riches en… » (pour 100 g). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RankSheet(foods: List<FoodItem>, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var key by rememberSaveable { mutableStateOf(RANK_NUTRIENTS.first()) }
    var rawOnly by rememberSaveable { mutableStateOf(false) }
    val n = foodNutrient(key) ?: return
    val all = remember(foods, rawOnly) { if (rawOnly) foods.filter { it.state == FoodState.CRU } else foods }
    // Un aliment présent dans plusieurs tables est classé une fois, avec les valeurs de la table affichée sous son nom.
    val pool = remember(all, key) { onePerFood(all, { it.id }, { it.variants }) { it.aliment.value(key) != null } }
    val ranked = remember(pool, key) { pool.mapNotNull { f -> f.aliment.value(key)?.let { f to it } }.sortedByDescending { it.second } }
    // Tout le catalogue est classé ; seuls les premiers sont affichés (liste dans une feuille défilante).
    val list = ranked.take(RANK_TOP)
    val missing = pool.size - ranked.size
    val mx = list.firstOrNull()?.second?.takeIf { it > 0 } ?: 1.0
    val cs = MaterialTheme.colorScheme
    FoodSheet(stringResource(R.string.rank_title), onDismiss) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 12.dp)) {
            RANK_NUTRIENTS.forEach { k ->
                val on = k == key
                FilterChip(
                    selected = on,
                    onClick = { key = k },
                    label = { Text(if (k == "fibres_g") nutShort(k) else nutLabel(k)) },
                    leadingIcon = if (on) ({ Icon(WgIcons.Check, null, Modifier.size(18.dp)) }) else null,
                    shape = RoundedCornerShape(8.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = cs.secondaryContainer,
                        selectedLabelColor = cs.onSecondaryContainer,
                        selectedLeadingIconColor = cs.onSecondaryContainer,
                    ),
                )
            }
        }
        FilterChip(
            selected = rawOnly, onClick = { rawOnly = !rawOnly },
            label = { Text(stringResource(R.string.rank_raw_only)) },
            leadingIcon = if (rawOnly) ({ Icon(WgIcons.Check, null, Modifier.size(18.dp)) }) else null,
            shape = RoundedCornerShape(8.dp), modifier = Modifier.padding(bottom = 8.dp),
        )
        Muted(pluralStringResource(R.plurals.rank_count, ranked.size, ranked.size), Modifier.padding(bottom = 6.dp))
        if (ranked.size > list.size) Muted(stringResource(R.string.rank_top, list.size), Modifier.padding(bottom = 6.dp), small = true)
        if (list.isEmpty()) EmptyState(WgIcons.Rank, null, stringResource(R.string.rank_empty))
        list.forEachIndexed { i, (f, v) ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant))
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(f.id) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val (bg, fg) = when (i) {
                    0 -> Color(0xFFF2C94C) to Color(0xFF4A3800)
                    1 -> Color(0xFFCFD6DB) to Color(0xFF2D3438)
                    2 -> Color(0xFFE0A477) to Color(0xFF43230C)
                    else -> cs.surfaceContainerHigh to cs.onSurfaceVariant
                }
                Box(Modifier.size(26.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = fg)
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))) { FoodPhoto(f, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stateLabel(f.state) + " · " + originLabel(f.origin) + moreSources(f), fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 1)
                    var go by remember(key) { mutableStateOf(false) }
                    LaunchedEffect(key) { go = true }
                    val frac by animateFloatAsState(
                        if (go) (v / mx).toFloat().coerceIn(.03f, 1f) else 0f,
                        tween(800, delayMillis = 150 + minOf(i, 12) * 45, easing = Motion.EmphasizedDecelerate), label = "rank",
                    )
                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(6.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(3.dp))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(cs.primary, RoundedCornerShape(3.dp)))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text("${formatFood(v)} ${n.unit}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    n.ri?.let { ri ->
                        Text(stringResource(R.string.rank_ri, formatRi(v, ri)), fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        if (missing > 0) {
            Muted(
                pluralStringResource(R.plurals.rank_missing, missing, missing) + if (n.ri == null) " " + stringResource(R.string.rank_no_ri) else "",
                Modifier.padding(top = 14.dp), small = true,
            )
        }
    }
}
