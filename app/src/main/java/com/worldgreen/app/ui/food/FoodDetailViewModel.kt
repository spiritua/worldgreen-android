package com.worldgreen.app.ui.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class FoodDetailState(
    val loading: Boolean = true,
    val food: FoodItem? = null,
    /** Fiche plante liée (id_fiche_plante), si elle existe dans l'encyclopédie. */
    val plant: PlantItem? = null,
    /** Tous les aliments (comparateur). */
    val all: List<FoodItem> = emptyList(),
)

class FoodDetailViewModel(repo: PlantRepository, private val settings: SettingsRepository, id: String) : ViewModel() {
    val state: StateFlow<FoodDetailState> =
        combine(repo.observeFood(id), repo.observeFoods(), repo.observePlants()) { food, all, plants ->
            FoodDetailState(
                loading = false,
                food = food,
                plant = food?.plantId?.let { pid -> plants.firstOrNull { it.id == pid } },
                all = all,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FoodDetailState())

    val pro: StateFlow<Boolean> = settings.foodPro
    fun setPro(on: Boolean) = settings.setFoodPro(on)
}
