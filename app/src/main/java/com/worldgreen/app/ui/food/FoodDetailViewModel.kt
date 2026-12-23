package com.worldgreen.app.ui.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.data.foods.FoodCatalogueRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class FoodDetailState(
    val loading: Boolean = true,
    val food: FoodItem? = null,
    /** Fiche plante liée (id_fiche_plante), si elle existe dans l'encyclopédie. */
    val plant: PlantItem? = null,
    /** Le même aliment dans chaque table où il figure, celle-ci comprise (au moins 2 fiches, sinon vide). */
    val variants: List<FoodItem> = emptyList(),
    /** Tous les aliments (comparateur). */
    val all: List<FoodItem> = emptyList(),
)

class FoodDetailViewModel(
    repo: PlantRepository,
    private val settings: SettingsRepository,
    catalogue: FoodCatalogueRepository,
    id: String,
    lang: String,
) : ViewModel() {
    init { viewModelScope.launch { catalogue.load(lang) } }

    /** Fiche enrichie (Room) ou fiche du catalogue complet (USDA / Ciqual) ; comparateur sur l'ensemble. */
    val state: StateFlow<FoodDetailState> =
        combine(repo.observeFood(id), repo.observeFoods(), repo.observePlants(), catalogue.items) { food, enriched, plants, cat ->
            val all = catalogue.withCatalogue(enriched, cat.orEmpty())
            val f = all.firstOrNull { it.id == id } ?: food
            val variants = f?.variants.orEmpty().mapNotNull { v -> all.firstOrNull { it.id == v } }.takeIf { it.size > 1 }.orEmpty()
            FoodDetailState(
                loading = f == null && cat == null,
                food = f,
                variants = variants,
                plant = (f?.plantId ?: variants.firstNotNullOfOrNull { it.plantId })?.let { pid -> plants.firstOrNull { it.id == pid } },
                all = all,
            )
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodDetailState())

    val pro: StateFlow<Boolean> = settings.foodPro
    fun setPro(on: Boolean) = settings.setFoodPro(on)
}
