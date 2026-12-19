package com.worldgreen.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.MatchResult
import com.worldgreen.app.domain.MatchVia
import com.worldgreen.app.domain.PlantFilter
import com.worldgreen.app.domain.has
import com.worldgreen.app.domain.matchFood
import com.worldgreen.app.domain.matchPlant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.text.Collator
import java.util.Locale

data class HomeRow(val item: PlantItem, val via: MatchVia?)

data class HomeUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filters: Set<PlantFilter> = emptySet(),
    val total: Int = 0,
    val rows: List<HomeRow> = emptyList(),
)

data class FoodUiState(
    val loading: Boolean = true,
    val query: String = "",
    val cats: Set<FoodCat> = emptySet(),
    val all: List<FoodItem> = emptyList(),
    val rows: List<FoodItem> = emptyList(),
) {
    val total: Int get() = all.size
}

private val collator: Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

class HomeViewModel(repo: PlantRepository, private val settings: SettingsRepository) : ViewModel() {
    private val query = MutableStateFlow("")
    /** Texte de recherche Plantes (exposé directement pour le champ, sans latence). */
    val queryText: StateFlow<String> = query
    private val filters = MutableStateFlow<Set<PlantFilter>>(emptySet())

    private val foodQuery = MutableStateFlow("")
    /** Texte de recherche Aliments (chaque vue garde sa propre recherche, comme dans le prototype). */
    val foodQueryText: StateFlow<String> = foodQuery
    private val foodCats = MutableStateFlow<Set<FoodCat>>(emptySet())
    /** Libellés affichés des catégories (FR/EN), fournis par l'écran : ils comptent aussi dans la recherche. */
    private val catLabels = MutableStateFlow<Map<FoodCat, String>>(emptyMap())

    /** Page de l'Accueil au lancement (0 = Plantes, 1 = Aliments). */
    val initialPage: Int = settings.homePage

    val state: StateFlow<HomeUiState> = combine(repo.observePlants(), repo.ready, query, filters) { plants, ready, q, f ->
        val rows = plants.mapNotNull { item ->
            val m = matchPlant(item.plante, q)
            if (m !is MatchResult.Match) return@mapNotNull null
            if (f.any { !item.flags.has(it) }) return@mapNotNull null
            HomeRow(item, m.via)
        }.sortedWith(compareBy(collator) { it.item.name })
        HomeUiState(loading = !ready && plants.isEmpty(), query = q, filters = f, total = plants.size, rows = rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    val foodState: StateFlow<FoodUiState> =
        combine(repo.observeFoods(), repo.ready, foodQuery, foodCats, catLabels) { foods, ready, q, cats, labels ->
            val all = foods.sortedWith(compareBy(collator) { it.name })
            val rows = all.filter { f ->
                matchFood(f.aliment, labels[f.cat].orEmpty(), q) && (cats.isEmpty() || f.cat in cats)
            }
            FoodUiState(loading = !ready && foods.isEmpty(), query = q, cats = cats, all = all, rows = rows)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodUiState())

    fun setQuery(q: String) { query.value = q }
    fun toggle(f: PlantFilter) = filters.update { if (f in it) it - f else it + f }
    fun reset() { query.value = ""; filters.value = emptySet() }

    fun setFoodQuery(q: String) { foodQuery.value = q }
    fun toggleCat(c: FoodCat) = foodCats.update { if (c in it) it - c else it + c }
    fun resetFoods() { foodQuery.value = ""; foodCats.value = emptySet() }
    fun setCatLabels(labels: Map<FoodCat, String>) { catLabels.value = labels }

    fun savePage(page: Int) { settings.homePage = page }

    val lensLeft: Boolean get() = settings.lensLeft
    val lensYDp: Float? get() = settings.lensYDp
    fun saveLens(left: Boolean, yDp: Float) { settings.lensLeft = left; settings.lensYDp = yDp }
}
