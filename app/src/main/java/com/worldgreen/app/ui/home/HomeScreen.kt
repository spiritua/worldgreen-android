package com.worldgreen.app.ui.home

import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import com.worldgreen.app.ui.scrollnudge.NudgeWeight
import androidx.compose.foundation.lazy.rememberLazyListState
import com.worldgreen.app.ui.components.PrefetchAll
import com.worldgreen.app.ui.components.PrefetchImages

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.domain.FOOD_FILTER_CATS
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.ui.food.stateLabel
import com.worldgreen.app.domain.MatchVia
import com.worldgreen.app.domain.PlantFilter
import com.worldgreen.app.domain.hasComposition
import com.worldgreen.app.domain.highlights
import com.worldgreen.app.domain.shortScientific
import com.worldgreen.app.domain.value
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.catalogue.CatalogueListRow
import com.worldgreen.app.ui.catalogue.formatInt
import com.worldgreen.app.data.catalogue.CatalogueState
import androidx.compose.material3.LinearProgressIndicator
import com.worldgreen.app.ui.components.FoodPhoto
import com.worldgreen.app.ui.components.HomeBannerAd
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.accent
import com.worldgreen.app.ui.components.icon
import com.worldgreen.app.ui.components.loadPlantPhoto
import com.worldgreen.app.ui.components.rememberInteraction
import com.worldgreen.app.ui.components.rememberPressScale
import com.worldgreen.app.ui.food.CompareSheet
import com.worldgreen.app.ui.food.RankSheet
import com.worldgreen.app.ui.food.catLabel
import com.worldgreen.app.ui.food.formatFood
import com.worldgreen.app.ui.food.moreSources
import com.worldgreen.app.ui.food.nutShort
import com.worldgreen.app.ui.food.originLabel
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.HerbariumCard
import com.worldgreen.app.ui.motion.HerbariumCarousel
import com.worldgreen.app.ui.motion.IntroController
import com.worldgreen.app.ui.motion.IntroGate
import com.worldgreen.app.ui.motion.LeafFallOverlay
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.VortexBlur
import com.worldgreen.app.ui.motion.VortexFinger
import com.worldgreen.app.ui.motion.VortexOverlay
import com.worldgreen.app.ui.motion.WindState
import com.worldgreen.app.ui.motion.applyVortexPage
import com.worldgreen.app.ui.motion.rememberWindState
import com.worldgreen.app.ui.motion.touchRipple
import com.worldgreen.app.ui.motion.trackFinger
import com.worldgreen.app.ui.motion.vortexIntensity
import com.worldgreen.app.ui.motion.windCard
import com.worldgreen.app.ui.navigation.sharedFoodPhoto
import com.worldgreen.app.ui.navigation.sharedPlantPhoto
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private val FILTERS = listOf(
    Triple(PlantFilter.COMESTIBLE, R.string.filter_edible, WgIcons.Eat),
    Triple(PlantFilter.MEDICINALE, R.string.filter_medicinal, WgIcons.Med),
    Triple(PlantFilter.TOXIQUE, R.string.filter_toxic, WgIcons.Warn),
    Triple(PlantFilter.RARE, R.string.filter_rare, WgIcons.Star),
    Triple(PlantFilter.REGLEMENTEE, R.string.filter_regulated, WgIcons.Gavel),
)

private const val SHEET_COMPARE = 1
private const val SHEET_RANK = 2

/**
 * Accueil : bascule « Plantes | Aliments » façon TikTok (« Suivis | Pour toi »), glissement entre les deux vues,
 * loupe flottante déplaçable pour la recherche. Seul écran avec une bannière publicitaire.
 */
@Composable
fun HomeScreen(
    dark: Boolean,
    onToggleDark: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenFood: (String) -> Unit,
    onOpenCatalogue: (Long) -> Unit = {},
    onOpenFamilies: () -> Unit = {},
    onOpenReverse: (String?, String?, String?) -> Unit = { _, _, _ -> },
) {
    val container = appContainer()
    val lang = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val vm: HomeViewModel = viewModel { HomeViewModel(container.plants, container.settings, container.catalogue, container.foodCatalogue, lang, container.localNames) }
    LaunchedEffect(lang) { vm.setLang(lang) }
    val state by vm.state.collectAsStateWithLifecycle()
    val query by vm.queryText.collectAsStateWithLifecycle()
    val food by vm.foodState.collectAsStateWithLifecycle()
    val foodQuery by vm.foodQueryText.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val pager = rememberPagerState(initialPage = vm.initialPage) { 2 }
    val plantGrid = rememberLazyGridState()
    val foodGrid = rememberLazyGridState()
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { vm.savePage(it) } }

    // Les libellés de catégorie affichés comptent dans la recherche (FR ou EN).
    val labels = FoodCat.entries.associateWith { catLabel(it) }
    LaunchedEffect(labels) { vm.setCatLabels(labels) }

    var sheet by rememberSaveable { mutableStateOf(0) }

    // Signature 1 : ouverture en feuilles, une fois par lancement, si l'Accueil s'ouvre sur les Plantes.
    val motion = LocalMotion.current
    val context = LocalContext.current
    val intro = remember {
        IntroController(enabled = !IntroGate.played && motion.rich && vm.initialPage == 0 && IntroGate.allowed(context)).also { IntroGate.played = true }
    }
    val rowsNow by rememberUpdatedState(state.rows)
    // Liste réellement dessinée : la deuxième image après son arrivée. La page voisine (Aliments) n'est préparée qu'ensuite.
    var drawn by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.rows.isNotEmpty()) {
        if (state.rows.isNotEmpty()) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; com.worldgreen.app.Demarrage.etape("liste"); com.worldgreen.app.ads.Ads.homeShown(); drawn = true }
    }
    // Signatures 3 et 6 : tourbillon de la bascule, vent des grilles.
    val finger = remember { VortexFinger() }
    val blur = remember { VortexBlur() }
    val plantWind = rememberWindState()
    val foodWind = rememberWindState()

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        HomeTabsBar(pager, dark, onToggleDark) { page ->
            scope.launch {
                if (pager.currentPage == page && !pager.isScrollInProgress) {
                    (if (page == 0) plantGrid else foodGrid).animateScrollToItem(0)
                } else pager.animateScrollToPage(page)
            }
        }
        // Signature 8 : ride au toucher (observée, jamais consommée) ; le doigt centre le tourbillon.
        Box(Modifier.weight(1f).trackFinger(finger).touchRipple()) {
            val ix = motion.ix
            HorizontalPager(
                state = pager,
                beyondViewportPageCount = if (drawn) 1 else 0,
                modifier = Modifier.fillMaxSize().horizontalNudgeTarget(pager, NudgeWeight.PAGE),
            ) { page ->
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        if (motion.rich) applyVortexPage(vortexIntensity(pager.currentPage + pager.currentPageOffsetFraction), blur, ix)
                    }.clipToBounds(), // les cartes de l'Herbier débordaient sur la page Aliments
                ) {
                    if (page == 0) PlantsPage(state, plantGrid, vm, onOpen, onOpenCatalogue, onOpenFamilies, plantWind, intro, onOpenReverse)
                    else FoodsPage(food, foodGrid, vm, onOpenFood, onCompare = { sheet = SHEET_COMPARE }, onRank = { sheet = SHEET_RANK }, wind = foodWind)
                }
            }
            VortexOverlay(
                position = { pager.currentPage + pager.currentPageOffsetFraction },
                finger = finger,
                modifier = Modifier.fillMaxSize(),
            )
            val foods = pager.currentPage == 1
            val openFilters = com.worldgreen.app.ui.filters.LocalOpenFilters.current
            FloatingLens(
                query = if (foods) foodQuery else query,
                onQueryChange = { if (foods) vm.setFoodQuery(it) else vm.setQuery(it) },
                resultCount = if (foods) food.rows.size else state.rows.size + state.catalogueRows.size,
                placeholder = stringResource(if (foods) R.string.search_hint_foods else R.string.search_hint),
                initialLeft = vm.lensLeft,
                initialYDp = vm.lensYDp,
                onSavePosition = vm::saveLens,
                onFilters = { openFilters(foods, if (foods) foodQuery else query) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        // Seul écran avec publicité (jamais sur la fiche aliment, le comparateur ni le classement).
        HomeBannerAd()
    }
    LeafFallOverlay(
        intro,
        photos = { i -> rowsNow.getOrNull(i)?.let { loadPlantPhoto(context, it.item.id, 420) } },
        modifier = Modifier.fillMaxSize(),
    )
    }

    when (sheet) {
        SHEET_COMPARE -> CompareSheet(food.all, preselect = null, onDismiss = { sheet = 0 })
        SHEET_RANK -> RankSheet(food.all, onDismiss = { sheet = 0 }, onOpen = { sheet = 0; onOpenFood(it) })
    }
}

/** Barre du haut : logo, onglets « Plantes | Aliments » avec indicateur animé, mode sombre. */
@Composable
private fun HomeTabsBar(pager: PagerState, dark: Boolean, onToggleDark: () -> Unit, onTab: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val centers = remember { mutableStateListOf(0f, 0f) }
    val progress by remember { derivedStateOf { (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, 1f) } }
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
        Box(
            Modifier.align(Alignment.CenterStart).size(30.dp).background(cs.primaryContainer, RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(WgIcons.Leaf, null, Modifier.size(20.dp), tint = cs.primary) }
        Box(
            Modifier.align(Alignment.Center).drawBehind {
                val q = progress
                val w = (24f + 22f * sin(PI * q).toFloat()).dp.toPx()
                val cx = centers[0] + (centers[1] - centers[0]) * q
                val h = 3.dp.toPx()
                drawRoundRect(
                    color = cs.primary,
                    topLeft = Offset(cx - w / 2f, size.height - 2.dp.toPx() - h),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f),
                )
            },
        ) {
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.home_tab_plants, R.string.home_tab_foods).forEachIndexed { i, res ->
                    val selected = pager.currentPage == i
                    val label = stringResource(res)
                    Box(
                        Modifier
                            .onPlaced { c -> centers[i] = c.positionInParent().x + c.size.width / 2f }
                            .clip(RoundedCornerShape(10.dp))
                            .selectable(selected = selected, role = Role.Tab, onClick = { onTab(i) })
                            .graphicsLayer { alpha = if (i == 0) 1f - .45f * progress else .55f + .45f * progress }
                            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Largeur réservée en gras : le libellé ne « saute » pas quand il devient actif.
                        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.Transparent, maxLines = 1)
                        Text(
                            label, fontSize = 17.sp, maxLines = 1, color = cs.onSurface,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
        IconButton(onClick = onToggleDark, modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(
                if (dark) WgIcons.Sun else WgIcons.Moon,
                contentDescription = stringResource(R.string.cd_toggle_dark),
                tint = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
)

/** Deux colonnes sur téléphone ; plus sur tablette, pour que les cartes gardent une taille normale. */
@Composable
private fun gridColumns(): Int = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 250).coerceIn(2, 5)

/* ----------------------------- Vue Plantes ----------------------------- */

@Composable
private fun PlantsPage(
    state: HomeUiState,
    grid: LazyGridState,
    vm: HomeViewModel,
    onOpen: (String) -> Unit,
    onOpenCatalogue: (Long) -> Unit,
    onOpenFamilies: () -> Unit,
    wind: WindState,
    intro: IntroController,
    onOpenReverse: (String?, String?, String?) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val ready = state.catalogueReady
    val catRows = state.catalogueRows
    PrefetchAll(catRows.mapNotNull { it.hit.photo?.thumbUrl })
    val searching = state.query.isNotBlank()
    Column(Modifier.fillMaxSize()) {
        CatalogueProgress(state.catalogue)
        val chipsRow = rememberLazyListState()
        Row(verticalAlignment = Alignment.CenterVertically) {
        com.worldgreen.app.ui.filters.FiltersButton(foods = false, query = state.query, modifier = Modifier.padding(start = 16.dp))
        LazyRow(
            state = chipsRow,
            contentPadding = PaddingValues(start = 8.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).padding(top = 6.dp, bottom = 6.dp).horizontalNudgeTarget(chipsRow),
        ) {
            // Portée : tout le catalogue mondial ou seulement les fiches complètes (vérifiées).
            item(key = "scope-all") {
                FilterChip(
                    selected = state.scope == PlantScope.ALL,
                    onClick = { vm.setScope(PlantScope.ALL) },
                    label = { Text(stringResource(R.string.scope_all)) },
                    leadingIcon = { Icon(if (state.scope == PlantScope.ALL) WgIcons.Check else WgIcons.Tree, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(8.dp),
                    colors = chipColors(),
                )
            }
            item(key = "scope-complete") {
                FilterChip(
                    selected = state.scope == PlantScope.COMPLETE,
                    onClick = { vm.setScope(PlantScope.COMPLETE) },
                    label = { Text(stringResource(R.string.scope_complete)) },
                    leadingIcon = { Icon(if (state.scope == PlantScope.COMPLETE) WgIcons.Check else WgIcons.Book, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(8.dp),
                    colors = chipColors(),
                )
            }
            items(FILTERS, key = { it.first }) { (f, label, icon) ->
                val on = f in state.filters
                FilterChip(
                    selected = on,
                    onClick = { vm.toggle(f) },
                    label = { Text(stringResource(label)) },
                    leadingIcon = { Icon(if (on) WgIcons.Check else icon, null, Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(8.dp),
                    colors = chipColors(),
                )
            }
        }
        }
        Box(Modifier.weight(1f)) {
            val searchBusy = state.showCatalogue && state.search?.searching == true
            when {
                state.loading -> Unit
                state.total == 0 && ready == null -> EmptyState(WgIcons.Leaf, stringResource(R.string.home_empty_title), stringResource(R.string.home_empty_msg))
                // Aucune espèce ne porte ce nom : la liste reste affichée si elle peut proposer un usage (« toux »), un nutriment ou une molécule.
                state.rows.isEmpty() && catRows.isEmpty() && !searchBusy && !(searching && state.showCatalogue && ready != null) && (searching || !state.showCatalogue) ->
                    EmptyState(WgIcons.Search, null, stringResource(R.string.home_no_match)) {
                        TextButton(onClick = vm::reset) { Text(stringResource(R.string.home_reset)) }
                    }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns()),
                    state = grid,
                    // Marge basse : la loupe ne masque jamais la dernière carte.
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize().nestedScroll(wind.connection),
                ) {
                    // Signature 9 : carrousel « Herbier » (arc ↔ éventail de tarot), toucher la carte active = fiche.
                    if (state.rows.size >= 3 && !searching) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "herbarium") {
                            val cards = state.rows.map { r ->
                                HerbariumCard(r.item.id, r.item.name, r.item.plante.nomScientifique.orEmpty())
                            }
                            val families = state.rows.associate { r -> r.item.id to r.item.plante.famille }
                            HerbariumCarousel(
                                cards = cards,
                                photo = { id, m -> PlantPhoto(id, families[id], m) },
                                onOpen = onOpen,
                                title = stringResource(R.string.herbarium_title),
                                arcLabel = stringResource(R.string.herbarium_arc),
                                tarotLabel = stringResource(R.string.herbarium_tarot),
                                openLabel = { name -> context.getString(R.string.herbarium_cd, name) },
                                modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                            )
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "count") {
                        val n = state.rows.size
                        val text = when {
                            state.showCatalogue && ready != null && !searching ->
                                pluralStringResource(R.plurals.species_count, ready.species, formatInt(ready.species)) + " · " +
                                    pluralStringResource(R.plurals.complete_count, state.total, state.total)
                            state.showCatalogue && ready != null ->
                                pluralStringResource(R.plurals.complete_count, n, n) + " · " +
                                    pluralStringResource(R.plurals.catalogue_found, catRows.size, catRows.size)
                            n == state.total -> pluralStringResource(R.plurals.home_count, n, n)
                            else -> pluralStringResource(R.plurals.home_count_of, n, n, state.total)
                        }
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 0.dp),
                        )
                    }
                    if (state.rows.isNotEmpty() && state.showCatalogue && ready != null) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "h-complete") {
                            SectionTitle(stringResource(R.string.section_complete), WgIcons.Book)
                        }
                    }
                    itemsIndexed(state.rows, key = { _, r -> r.item.id }) { i, row ->
                        PlantCard(row, i, Modifier.animateItem().windCard(wind, i), onOpen, intro)
                    }
                    if (state.showCatalogue && ready != null) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "h-catalogue") {
                            SectionTitle(stringResource(R.string.section_catalogue), WgIcons.Tree)
                        }
                        state.reverse?.let { rev ->
                            if (searching) item(span = { GridItemSpan(maxLineSpan) }, key = "reverse") {
                                com.worldgreen.app.ui.reverse.ReverseSuggestionCard(rev, onOpenReverse)
                            }
                        }
                        if (searching) item(span = { GridItemSpan(maxLineSpan) }, key = "medecine") {
                            com.worldgreen.app.ui.medecine.MedecineSearchShortcut(state.query, com.worldgreen.app.ui.medecine.LocalOpenMedecineSearch.current)
                        }
                        if (searching) item(span = { GridItemSpan(maxLineSpan) }, key = "molecules") {
                            com.worldgreen.app.ui.chimie.ChimieSearchResults(state.query, com.worldgreen.app.ui.chimie.LocalOpenCompound.current)
                        }
                        if (!searching) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "families") {
                                FamiliesCard(ready.families, ready.species, onOpenFamilies)
                            }
                        } else {
                            if (searchBusy && catRows.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "cat-busy") {
                                    Muted(stringResource(R.string.catalogue_searching), Modifier.padding(4.dp), small = true)
                                }
                            } else if (catRows.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "cat-none") {
                                    Column {
                                        Muted(stringResource(R.string.catalogue_no_match), Modifier.padding(4.dp), small = true)
                                        if (state.rows.isEmpty()) TextButton(onClick = vm::reset) { Text(stringResource(R.string.home_reset)) }
                                    }
                                }
                            }
                            itemsIndexed(catRows, key = { _, r -> "cat-${r.hit.id}" }, span = { _, _ -> GridItemSpan(maxLineSpan) }) { i, r ->
                                CatalogueListRow(
                                    hit = r.hit,
                                    complete = r.enrichedId != null,
                                    modifier = Modifier.animateItem().windCard(wind, state.rows.size + i),
                                    onClick = { r.enrichedId?.let(onOpen) ?: onOpenCatalogue(r.hit.id) },
                                )
                            }
                            if (catRows.size >= 120) {
                                item(span = { GridItemSpan(maxLineSpan) }, key = "cat-more") {
                                    Muted(stringResource(R.string.catalogue_refine), Modifier.padding(4.dp), small = true)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Décompression du catalogue au premier lancement : barre fine et discrète. */
@Composable
private fun CatalogueProgress(st: CatalogueState) {
    if (st !is CatalogueState.Preparing) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)) {
        LinearProgressIndicator(
            progress = { st.progress },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
        )
        Text(
            stringResource(R.string.catalogue_preparing, (st.progress * 100).toInt()),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun SectionTitle(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(Modifier.padding(start = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun FamiliesCard(families: Int, species: Int, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = cs.secondaryContainer,
        contentColor = cs.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Layers, null, Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.families_browse), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.families_browse_sub, families, formatInt(species)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(WgIcons.Back, null, Modifier.size(20.dp).graphicsLayer { rotationZ = 180f })
        }
    }
}

/* ----------------------------- Vue Aliments ----------------------------- */

@Composable
private fun FoodsPage(
    state: FoodUiState,
    grid: LazyGridState,
    vm: HomeViewModel,
    onOpen: (String) -> Unit,
    onCompare: () -> Unit,
    onRank: () -> Unit,
    wind: WindState,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        val catsRow = rememberLazyListState()
        Row(verticalAlignment = Alignment.CenterVertically) {
        com.worldgreen.app.ui.filters.FiltersButton(foods = true, query = state.query, modifier = Modifier.padding(start = 16.dp))
        LazyRow(
            state = catsRow,
            contentPadding = PaddingValues(start = 8.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).padding(top = 6.dp, bottom = 2.dp).horizontalNudgeTarget(catsRow),
        ) {
            items(FOOD_FILTER_CATS, key = { it.name }) { c ->
                val on = c in state.cats
                FilterChip(
                    selected = on,
                    onClick = { vm.toggleCat(c) },
                    label = { Text(stringResource(catPluralRes(c))) },
                    leadingIcon = {
                        Icon(if (on) WgIcons.Check else c.icon(), null, Modifier.size(18.dp), tint = if (on) cs.onSecondaryContainer else c.accent())
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = chipColors(),
                )
            }
        }
        }
        // États (cru, cuit, séché…) : filtre sur tout le catalogue.
        val statesRow = rememberLazyListState()
        LazyRow(
            state = statesRow,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 6.dp).horizontalNudgeTarget(statesRow),
        ) {
            items(FoodState.entries, key = { "st-" + it.name }) { st ->
                val on = st in state.states
                FilterChip(
                    selected = on,
                    onClick = { vm.toggleState(st) },
                    label = { Text(stateLabel(st), fontSize = 12.5.sp) },
                    leadingIcon = if (on) ({ Icon(WgIcons.Check, null, Modifier.size(16.dp)) }) else null,
                    shape = RoundedCornerShape(8.dp),
                    colors = chipColors(),
                )
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                state.loading -> Unit
                state.total == 0 -> EmptyState(WgIcons.Eat, stringResource(R.string.food_empty_title), stringResource(R.string.food_empty_msg))
                else -> {
                PrefetchImages(
                    // 2 en-têtes avant les cartes : l'index de grille est décalé de 2 ; préchargement 3 rangées d'avance.
                    lastVisible = { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) - 2 },
                    urlAt = { i -> state.rows.getOrNull(i)?.photo?.thumbUrl },
                    ahead = 12,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns()),
                    state = grid,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize().nestedScroll(wind.connection),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "tools") {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 2.dp)) {
                            FoodTool(
                                WgIcons.Compare, stringResource(R.string.food_tool_compare), stringResource(R.string.food_tool_compare_sub),
                                cs.secondaryContainer, cs.onSecondaryContainer, enabled = state.total >= 2, onClick = onCompare,
                                modifier = Modifier.weight(1f),
                            )
                            FoodTool(
                                WgIcons.Rank, stringResource(R.string.food_tool_rank), stringResource(R.string.food_tool_rank_sub),
                                cs.tertiaryContainer, cs.onTertiaryContainer, enabled = state.total > 0, onClick = onRank,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "count") {
                        val n = state.rows.size
                        Column(Modifier.padding(start = 4.dp, top = 2.dp)) {
                            Text(
                                if (n == state.total) pluralStringResource(R.plurals.food_count, n, n)
                                else pluralStringResource(R.plurals.food_count_of, n, n, state.total),
                                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            )
                            Text(stringResource(R.string.food_count_note), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            if (state.cataloguePreparing) {
                                Text(stringResource(R.string.food_catalogue_preparing), style = MaterialTheme.typography.bodySmall, color = cs.primary)
                            }
                        }
                    }
                    if (state.rows.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "nomatch") {
                            EmptyState(WgIcons.Search, null, stringResource(R.string.food_no_match)) {
                                TextButton(onClick = vm::resetFoods) { Text(stringResource(R.string.home_reset)) }
                            }
                        }
                    }
                    itemsIndexed(state.rows, key = { _, f -> f.id }) { i, f ->
                        FoodCard(f, i, Modifier.animateItem().windCard(wind, i), onOpen)
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun FoodTool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    sub: String,
    bg: Color,
    fg: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = rememberInteraction()
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = bg,
        contentColor = fg,
        modifier = modifier
            .then(rememberPressScale(interaction, .96f))
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else .45f },
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 11.dp)) {
            Box(Modifier.size(34.dp).background(fg.copy(alpha = .12f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(21.dp), tint = fg)
            }
            Spacer(Modifier.height(8.dp))
            Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 11.5.sp, color = fg.copy(alpha = .8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun catPluralRes(c: FoodCat): Int = when (c) {
    FoodCat.FRUIT -> R.string.fcat_fruits
    FoodCat.LEGUME -> R.string.fcat_vegetables
    FoodCat.TUBERCULE -> R.string.fcat_tubers
    FoodCat.CEREALE -> R.string.fcat_cereals
    FoodCat.LEGUMINEUSE -> R.string.fcat_pulses
    FoodCat.NOIX -> R.string.fcat_nuts
    FoodCat.EPICE -> R.string.fcat_spices
    FoodCat.CHAMPIGNON -> R.string.fcat_mushrooms
    FoodCat.AUTRE -> R.string.fcat_other
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodCard(f: FoodItem, index: Int, modifier: Modifier, onOpen: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val appear = remember(f.id) { Animatable(0f) }
    LaunchedEffect(f.id) {
        delay(minOf(index, 10) * 45L)
        appear.animateTo(1f, tween(450, easing = Motion.EmphasizedDecelerate))
    }
    val interaction = rememberInteraction()
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 18.dp.toPx()
                val s = .97f + .03f * appear.value
                scaleX = s; scaleY = s
            }
            .then(rememberPressScale(interaction))
            .clip(MaterialTheme.shapes.medium)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple()) { onOpen(f.id) },
    ) {
        Column {
            Box(Modifier.fillMaxWidth().height(108.dp)) {
                FoodPhoto(f, Modifier.fillMaxSize().sharedFoodPhoto(f.id))
                Row(
                    Modifier.align(Alignment.BottomStart).padding(8.dp)
                        .background(cs.surface.copy(alpha = .86f), RoundedCornerShape(11.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(f.cat.icon(), null, Modifier.size(13.dp), tint = f.cat.accent())
                    Spacer(Modifier.width(4.dp))
                    Text(catLabel(f.cat), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                }
            }
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
                Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sci = shortScientific(f.aliment.plante?.nomScientifique)
                if (sci.isNotEmpty()) {
                    Text(sci, style = ScientificStyle.copy(fontSize = 13.sp), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // État clairement indiqué + table source.
                Text(
                    stateLabel(f.state) + " · " + originLabel(f.origin) + moreSources(f),
                    fontSize = 11.5.sp, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                val e = f.aliment.value("energie_kcal")
                if (e != null) {
                    Row(Modifier.padding(top = 7.dp), verticalAlignment = Alignment.Bottom) {
                        Text(formatFood(e), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
                        Spacer(Modifier.width(3.dp))
                        Text(stringResource(R.string.food_kcal_100g), fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 2.dp))
                    }
                } else {
                    Text(
                        stringResource(if (f.aliment.hasComposition()) R.string.food_energy_na else R.string.food_compo_na),
                        fontSize = 11.5.sp, color = cs.onSurfaceVariant,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        modifier = Modifier.padding(top = 7.dp),
                    )
                }
                val hl = f.aliment.highlights()
                if (hl.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 7.dp),
                    ) {
                        hl.forEach { (n, v) ->
                            Text(
                                "${nutShort(n.key)} ${formatFood(v)} ${n.unit}",
                                fontSize = 10.5.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant, maxLines = 1,
                                modifier = Modifier.background(cs.surfaceContainerHigh, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlantCard(row: HomeRow, index: Int, modifier: Modifier, onOpen: (String) -> Unit, intro: IntroController) {
    val item = row.item
    val wg = WgTheme.colors
    val cs = MaterialTheme.colorScheme
    // Entrée décalée des cartes (cardIn du prototype : 450 ms, décélération, 45 ms entre cartes)
    val appear = remember(item.id) { Animatable(0f) }
    LaunchedEffect(item.id) {
        delay(minOf(index, 10) * 45L)
        appear.animateTo(1f, tween(450, easing = Motion.EmphasizedDecelerate))
    }
    val interaction = rememberInteraction()
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = modifier
            .graphicsLayer {
                // Pendant l'ouverture (signature 1), la carte n'apparaît que quand sa feuille s'est posée.
                alpha = appear.value * intro.cardAlpha(index)
                translationY = (1f - appear.value) * 18.dp.toPx()
                val s = .97f + .03f * appear.value
                scaleX = s; scaleY = s
            }
            .then(rememberPressScale(interaction))
            .clip(MaterialTheme.shapes.medium)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple()) { onOpen(item.id) },
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().height(118.dp).onGloballyPositioned { c ->
                    if (intro.active) intro.register(index, c.boundsInRoot())
                },
            ) {
                PlantPhoto(
                    item.id, item.plante.famille,
                    Modifier.fillMaxSize().sharedPlantPhoto(item.id),
                )
                if (item.favorite) {
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(8.dp)
                            .background(cs.primary, RoundedCornerShape(12.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(WgIcons.BmOn, null, Modifier.size(14.dp), tint = cs.onPrimary)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.badge_favorite), color = cs.onPrimary, fontSize = 11.sp)
                    }
                }
            }
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    item.plante.nomScientifique.orEmpty(),
                    style = ScientificStyle.copy(fontSize = 13.sp),
                    color = cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                row.via?.let { via ->
                    Text(
                        when (via) {
                            is MatchVia.Synonym -> stringResource(R.string.match_synonym, via.value)
                            is MatchVia.Local -> listOfNotNull("« ${via.nom} »", via.langue, via.zone).joinToString(" · ")
                        },
                        fontSize = 12.sp, color = cs.primary, modifier = Modifier.padding(top = 4.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                val f = item.flags
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    if (f.comestible) Pill(stringResource(R.string.filter_edible), wg.okBg, wg.okFg, small = true)
                    if (f.medicinale) Pill(stringResource(R.string.filter_medicinal), wg.labBg, wg.labFg, small = true)
                    if (f.toxique) Pill(stringResource(R.string.filter_toxic), cs.errorContainer, cs.onErrorContainer, small = true)
                    if (f.rare) Pill(stringResource(R.string.filter_rare), wg.warnBg, wg.warnFg, small = true)
                    if (f.interdit) Pill(stringResource(R.string.dot_banned), cs.errorContainer, cs.onErrorContainer, small = true)
                    else if (f.reglementee) Pill(stringResource(R.string.filter_regulated), cs.surfaceContainerHigh, cs.onSurfaceVariant, small = true)
                }
            }
        }
    }
}
