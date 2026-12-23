package com.worldgreen.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.data.foods.FoodCatalogueRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import com.worldgreen.app.domain.MatchResult
import com.worldgreen.app.domain.MatchVia
import com.worldgreen.app.domain.PlantFilter
import com.worldgreen.app.domain.has
import com.worldgreen.app.domain.matchFood
import com.worldgreen.app.domain.onePerFood
import com.worldgreen.app.domain.matchPlant
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.CatalogueState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.text.Collator
import java.util.Locale

data class HomeRow(val item: PlantItem, val via: MatchVia?)

/** Portée de l'Accueil Plantes : tout le catalogue mondial, ou seulement les fiches complètes. */
enum class PlantScope { ALL, COMPLETE }

/** Résultat catalogue ; [enrichedId] = fiche complète correspondante (même espèce), si elle existe. */
data class CatalogueRow(val hit: CatalogueHit, val enrichedId: String?)

/** Recherche dans le catalogue : null = pas de recherche en cours. */
data class CatalogueSearch(val query: String, val rows: List<CatalogueRow>, val searching: Boolean)

data class HomeUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filters: Set<PlantFilter> = emptySet(),
    val total: Int = 0,
    val rows: List<HomeRow> = emptyList(),
    val scope: PlantScope = PlantScope.ALL,
    val catalogue: CatalogueState = CatalogueState.Preparing(0f),
    val search: CatalogueSearch? = null,
    /** Recherche inverse détectée dans la saisie (nutriment / zone), sinon null. */
    val reverse: com.worldgreen.app.ui.reverse.ReverseSuggestion? = null,
) {
    /** Le catalogue mondial est affiché (portée « Toutes » et aucun filtre propre aux fiches complètes). */
    val showCatalogue: Boolean get() = scope == PlantScope.ALL && filters.isEmpty()
    val catalogueRows: List<CatalogueRow> get() = if (showCatalogue) search?.rows.orEmpty() else emptyList()
    val catalogueReady: CatalogueState.Ready? get() = catalogue as? CatalogueState.Ready
}

data class FoodUiState(
    val loading: Boolean = true,
    val query: String = "",
    val cats: Set<FoodCat> = emptySet(),
    val states: Set<FoodState> = emptySet(),
    /** Fiches enrichies (en tête) puis catalogue complet (USDA + Ciqual). */
    val all: List<FoodItem> = emptyList(),
    val rows: List<FoodItem> = emptyList(),
    /** Le catalogue complet est encore en préparation (premier lancement). */
    val cataloguePreparing: Boolean = false,
    /** Nombre d'aliments, chacun compté une fois même s'il est dans plusieurs tables. */
    val total: Int = 0,
)

private fun oneEach(foods: List<FoodItem>) = onePerFood(foods, { it.id }, { it.variants })

private class AllFoods(val items: List<FoodItem>, val total: Int, val loading: Boolean, val preparing: Boolean)

private fun frenchCollator(): Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }
private val collator: Collator = frenchCollator()
/** À part : un Collator ne se partage pas entre deux fils d'exécution. */
private val plantCollator: Collator = frenchCollator()

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    repo: PlantRepository,
    private val settings: SettingsRepository,
    private val catalogue: CatalogueRepository,
    private val foodCatalogue: FoodCatalogueRepository,
    lang: String,
    private val localNames: com.worldgreen.app.data.noms.LocalNamesRepository? = null,
) : ViewModel() {
    private val fr = lang != "en"
    private val query = MutableStateFlow("")
    private val scope = MutableStateFlow(PlantScope.ALL)
    /** Texte de recherche Plantes (exposé directement pour le champ, sans latence). */
    val queryText: StateFlow<String> = query
    private val filters = MutableStateFlow<Set<PlantFilter>>(emptySet())

    private val foodQuery = MutableStateFlow("")
    /** Texte de recherche Aliments (chaque vue garde sa propre recherche, comme dans le prototype). */
    val foodQueryText: StateFlow<String> = foodQuery
    private val foodCats = MutableStateFlow<Set<FoodCat>>(emptySet())
    private val foodStates = MutableStateFlow<Set<FoodState>>(emptySet())
    /** Libellés affichés des catégories (FR/EN), fournis par l'écran : ils comptent aussi dans la recherche. */
    private val catLabels = MutableStateFlow<Map<FoodCat, String>>(emptyMap())

    /** Page de l'Accueil au lancement (0 = Plantes, 1 = Aliments). */
    val initialPage: Int = settings.homePage

    /** Fiche complète -> id catalogue de la même espèce (nom accepté ou synonyme WCVP). */
    private val enrichedByCatalogueId = combine(repo.observePlants(), catalogue.state) { plants, st -> plants to st }
        .mapLatest { (plants, st) ->
            if (st !is CatalogueState.Ready) emptyMap()
            else plants.mapNotNull { p -> p.plante.nomScientifique?.let { catalogue.idOfName(it) }?.let { it to p.id } }.toMap()
        }
        // La liste ne doit pas attendre ces rapprochements.
        .onStart { emit(emptyMap()) }

    /** Recherche catalogue (anti-rebond 250 ms), relancée quand le catalogue devient prêt. */
    private val catalogueSearch = combine(query, catalogue.state.map { it is CatalogueState.Ready }.distinctUntilChanged()) { q, ready -> q.trim() to ready }
        .transformLatest { (q, ready) ->
            if (!ready || CatalogueRepository.normalize(q).length < 2) { emit(null); return@transformLatest }
            emit(CatalogueSearch(q, emptyList(), searching = true))
            delay(250)
            val sci = catalogue.search(q)
            // Noms locaux (toutes langues, hors ligne) : espèces trouvées par un nom vernaculaire.
            val local = localNames?.let { ln ->
                val hits = ln.search(q)
                val known = sci.map { it.id }.toHashSet()
                val byName = catalogue.hitsForNames(hits.map { it.scientific }).associateBy { it.name.lowercase() }
                hits.mapNotNull { h -> byName[h.scientific.lowercase()]?.takeIf { it.id !in known }?.copy(viaLocal = h.matched) }
            }.orEmpty()
            // Un nom local exact passe devant les noms scientifiques approchants.
            val nq = com.worldgreen.app.data.noms.LocalNamesRepository.fold(q)
            val (exact, rest) = local.partition { com.worldgreen.app.data.noms.LocalNamesRepository.fold(it.viaLocal.orEmpty()) == nq }
            emit(CatalogueSearch(q, (exact + sci + rest).map { CatalogueRow(it, null) }, searching = false))
        }

    /** Recherche inverse : nutriment (« riche en fer », « vitamin C ») et/ou zone (« Cameroun »). */
    private val reverseSuggestion = combine(query, catalogue.state.map { it is CatalogueState.Ready }.distinctUntilChanged()) { q, ready -> q.trim() to ready }
        .mapLatest { (q, ready) ->
            if (!ready || q.length < 3) return@mapLatest null
            val n = com.worldgreen.app.ui.reverse.ReverseSearch.nutrient(q)
            val r = com.worldgreen.app.ui.reverse.ReverseSearch.region(
                q, catalogue.allRegions(), localNames?.countryRegions().orEmpty(), fr,
            )
            if (n == null && r == null) null else com.worldgreen.app.ui.reverse.ReverseSuggestion(n, r?.first, r?.second)
        }

    private val plantRows = combine(repo.observePlants(), repo.ready, query, filters) { plants, ready, q, f ->
        val rows = plants.mapNotNull { item ->
            val m = matchPlant(item.plante, q)
            if (m !is MatchResult.Match) return@mapNotNull null
            if (f.any { !item.flags.has(it) }) return@mapNotNull null
            HomeRow(item, m.via)
        }.sortedWith(compareBy(plantCollator) { it.item.name })
        HomeUiState(loading = !ready && plants.isEmpty(), query = q, filters = f, total = plants.size, rows = rows)
    }

    val state: StateFlow<HomeUiState> =
        combine(plantRows, scope, catalogue.state, catalogueSearch, enrichedByCatalogueId) { base, sc, cs, search, links ->
            base.copy(
                scope = sc,
                catalogue = cs,
                search = search?.copy(rows = search.rows.map { it.copy(enrichedId = links[it.hit.id]) }),
            )
        }.combine(reverseSuggestion) { st, rev -> st.copy(reverse = rev) }
            // Hors du fil principal : chaque étape y attendait la fin du dessin en cours, et la liste arrivait plusieurs secondes après.
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    init {
        // Les fiches se chargent dès la création de l'écran, sans attendre son premier dessin.
        viewModelScope.launch(Dispatchers.Default) {
            state.first { it.rows.isNotEmpty() }
            com.worldgreen.app.Demarrage.etape("fiches")
        }
        setLang(lang)
        // Noms locaux : décompression en tâche de fond une fois le catalogue prêt (la 1re recherche reste rapide).
        viewModelScope.launch {
            catalogue.state.first { it is CatalogueState.Ready }
            localNames?.open()
        }
    }

    /** Langue des noms du catalogue (rappelée après un changement de langue : le ViewModel survit). */
    fun setLang(lang: String) { viewModelScope.launch { foodCatalogue.load(lang) } }

    private data class FoodFilters(val q: String, val cats: Set<FoodCat>, val states: Set<FoodState>, val labels: Map<FoodCat, String>)

    /** Fiches enrichies (vérifiées) en tête, puis le catalogue complet, déjà trié par la base. */
    private val allFoods = combine(repo.observeFoods(), repo.ready, foodCatalogue.items) { foods, ready, cat ->
        val all = foodCatalogue.withCatalogue(foods.sortedWith(compareBy(collator) { it.name }), cat.orEmpty())
        AllFoods(all, oneEach(all).size, !ready && foods.isEmpty(), cat == null)
    }

    val foodState: StateFlow<FoodUiState> =
        combine(allFoods, combine(foodQuery, foodCats, foodStates, catLabels) { q, c, st, l -> FoodFilters(q, c, st, l) }) { a, f ->
            val words = CatalogueRepository.normalize(f.q).split(' ')
            // Une entrée par aliment, choisie après les filtres : on trouve la fiche par le nom français comme par le nom anglais.
            val rows = oneEach(a.items.filter { item ->
                (f.cats.isEmpty() || item.cat in f.cats) &&
                    (f.states.isEmpty() || item.state in f.states) &&
                    (f.q.isBlank() || item.searchText?.let { t -> words.all { it in t } } ?: matchFood(item.aliment, f.labels[item.cat].orEmpty(), f.q))
            })
            FoodUiState(loading = a.loading, query = f.q, cats = f.cats, states = f.states, all = a.items, rows = rows, cataloguePreparing = a.preparing, total = a.total)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodUiState())

    fun setQuery(q: String) { query.value = q }
    fun toggle(f: PlantFilter) = filters.update { if (f in it) it - f else it + f }
    fun reset() { query.value = ""; filters.value = emptySet() }
    fun setScope(s: PlantScope) { scope.value = s }

    fun setFoodQuery(q: String) { foodQuery.value = q }
    fun toggleCat(c: FoodCat) = foodCats.update { if (c in it) it - c else it + c }
    fun toggleState(s: FoodState) = foodStates.update { if (s in it) it - s else it + s }
    fun resetFoods() { foodQuery.value = ""; foodCats.value = emptySet(); foodStates.value = emptySet() }
    fun setCatLabels(labels: Map<FoodCat, String>) { catLabels.value = labels }

    fun savePage(page: Int) { settings.homePage = page }

    val lensLeft: Boolean get() = settings.lensLeft
    val lensYDp: Float? get() = settings.lensYDp
    fun saveLens(left: Boolean, yDp: Float) { settings.lensLeft = left; settings.lensYDp = yDp }
}
