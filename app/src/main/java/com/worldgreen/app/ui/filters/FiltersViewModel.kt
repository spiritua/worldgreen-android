package com.worldgreen.app.ui.filters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.filters.FilterStore
import com.worldgreen.app.data.filters.PlantFilterRepository
import com.worldgreen.app.data.foods.FoodCatalogueRepository
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.filters.Amount
import com.worldgreen.app.domain.filters.FoodFacts
import com.worldgreen.app.domain.filters.FoodFilter
import com.worldgreen.app.domain.filters.FoodPart
import com.worldgreen.app.domain.filters.FoodResult
import com.worldgreen.app.domain.filters.PlantFlag
import com.worldgreen.app.domain.filters.PlantPart
import com.worldgreen.app.domain.filters.PlantQuery
import com.worldgreen.app.domain.filters.applyFoodFilter
import com.worldgreen.app.domain.filters.foodRelaxations
import com.worldgreen.app.domain.filters.parts
import com.worldgreen.app.domain.filters.without
import com.worldgreen.app.domain.onePerFood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Collator
import java.util.Locale

/** Tous les aliments, prêts à filtrer. */
class FoodPool(
    val facts: List<FoodFacts>,
    val items: Map<String, FoodItem>,
    /** Nutriment -> nombre d'aliments pour lesquels une teneur est publiée. */
    val known: Map<String, Int>,
    val allergens: List<String>,
    val withGi: Int,
    val withPortion: Int,
)

class FoodUi(
    val filter: FoodFilter,
    val pool: FoodPool,
    val result: FoodResult,
    /** Plus grande teneur affichée par nutriment (longueur des barres). */
    val max: Map<String, Double>,
    val relax: List<Pair<FoodPart, Int>>,
)

data class PlantUi(
    val query: PlantQuery? = null,
    val loading: Boolean = true,
    /** Le catalogue mondial n'est pas disponible dans cette version. */
    val missing: Boolean = false,
    val count: Int = 0,
    val rows: List<CatalogueHit> = emptyList(),
    /** Espèces affichées ayant un signal de toxicité dans nos sources. */
    val toxic: Set<Long> = emptySet(),
    val relax: List<Pair<PlantPart, Int>> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class FiltersViewModel(
    plants: PlantRepository,
    private val foodCatalogue: FoodCatalogueRepository,
    private val catalogue: CatalogueRepository,
    private val plantFilters: PlantFilterRepository,
    private val store: FilterStore,
    catLabels: Map<FoodCat, String>,
    lang: String,
    startFoods: Boolean,
    query: String,
) : ViewModel() {
    private val _foodsTab = MutableStateFlow(startFoods)
    val foodsTab: StateFlow<Boolean> = _foodsTab.asStateFlow()

    val foodFilter: StateFlow<FoodFilter> = store.foods
    val plantQuery: StateFlow<PlantQuery> = store.plants

    private val pool = combine(plants.observeFoods(), foodCatalogue.items.filterNotNull()) { a, b -> foodCatalogue.withCatalogue(a, b) }
        .mapLatest { items ->
            val col = Collator.getInstance(if (lang == "en") Locale.ENGLISH else Locale.FRENCH).apply { strength = Collator.PRIMARY }
            val facts = store.facts(items) { catLabels[it.cat].orEmpty() }.sortedWith(compareBy(col) { it.name })
            FoodPool(
                facts, items.associateBy { it.id },
                known = FOOD_NUTRIENTS.associate { n ->
                    n.key to onePerFood(facts.filter { n.key in it.amounts }, { it.id }, { it.variants }).size
                },
                allergens = facts.flatMap { it.allergens }.distinct().sorted(),
                withGi = facts.count { it.gi != null }, withPortion = facts.count { it.portionG != null },
            )
        }

    /** null = préparation du catalogue des aliments. */
    val foods: StateFlow<FoodUi?> = combine(pool, store.foods) { p, f -> p to f }
        .mapLatest { (p, f) ->
            val q = f.copy(query = CatalogueRepository.normalize(f.query))
            val r = applyFoodFilter(p.facts, q)
            val max = f.keys.associateWith { k -> r.rows.maxOfOrNull { (it.amounts[k] as? Amount.Exact)?.v ?: 0.0 } ?: 0.0 }
            FoodUi(f, p, r, max, if (r.rows.isEmpty()) foodRelaxations(p.facts, q) else emptyList())
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _plants = MutableStateFlow(PlantUi())
    val plants: StateFlow<PlantUi> = _plants.asStateFlow()
    private var ids = IntArray(0)
    private var more: Job? = null

    private suspend fun watchPlants() {
        combine(_foodsTab, store.plants) { foods, q -> if (foods) null else q }.collectLatest { q ->
            if (q == null || q == _plants.value.query) return@collectLatest
            more?.cancel()
            _plants.value = _plants.value.copy(loading = true)
            // Saisie au clavier : on attend une courte pause.
            if (q.text != _plants.value.query?.text && _plants.value.query != null) delay(250)
            val found = plantFilters.find(q)
            if (found == null) { _plants.value = PlantUi(q, loading = false, missing = true); return@collectLatest }
            val first = page(found, 0)
            val relax = if (found.isNotEmpty()) emptyList() else q.parts()
                .map { it to (plantFilters.find(q.without(it))?.size ?: 0) }.filter { it.second > 0 }.sortedByDescending { it.second }
            ids = found
            _plants.value = PlantUi(q, loading = false, count = found.size, rows = first, toxic = toxicIn(first), relax = relax)
        }
    }

    private suspend fun page(all: IntArray, from: Int): List<CatalogueHit> =
        catalogue.hitsForIds(all.slice(from until minOf(all.size, from + PAGE)))

    private suspend fun toxicIn(rows: List<CatalogueHit>): Set<Long> {
        val flags = plantFilters.index()?.flags ?: return emptySet()
        return rows.filter { flags[it.id.toInt()].toInt() and PlantFlag.TOXICITY != 0 }.map { it.id }.toSet()
    }

    /** Page suivante (appelée quand la fin de la liste approche). */
    fun morePlants() {
        val st = _plants.value
        if (st.loading || st.rows.size >= st.count || more?.isActive == true) return
        val all = ids
        more = viewModelScope.launch {
            val next = page(all, st.rows.size)
            val toxic = toxicIn(next)
            val now = _plants.value
            // Un filtre changé entre-temps a déjà remplacé la liste.
            if (all === ids && !now.loading && now.rows.size == st.rows.size) _plants.value = now.copy(rows = now.rows + next, toxic = now.toxic + toxic)
        }
    }

    fun showFoods(on: Boolean) { _foodsTab.value = on }
    fun setFoods(f: FoodFilter) = store.setFoods(f)
    fun setPlants(q: PlantQuery) = store.setPlants(q)

    // En dernier : la collecte démarre aussitôt et utilise les propriétés ci-dessus.
    init {
        // Le texte vient toujours de la loupe : une ancienne saisie ne reste jamais active en silence.
        if (startFoods) store.setFoods(store.foods.value.copy(query = query.trim()))
        else store.setPlants(store.plants.value.copy(text = query.trim()))
        viewModelScope.launch { foodCatalogue.load(lang) }
        viewModelScope.launch { watchPlants() }
    }

    private companion object { const val PAGE = 60 }
}
