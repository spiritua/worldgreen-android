package com.worldgreen.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class PlantTab { IDENTITE, NUTRITION, CHIMIE, MEDECINE, LEGAL, SOURCES }

class DetailViewModel(
    private val repo: PlantRepository,
    private val settings: SettingsRepository,
    private val id: String,
) : ViewModel() {

    val plant: StateFlow<PlantItem?> = repo.observePlant(id)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Fiche aliment liée à cette plante (aliment dont id_fiche_plante = id), pour l'onglet Nutrition. */
    val food: StateFlow<FoodItem?> = repo.observeFoods()
        .map { list -> list.firstOrNull { it.plantId == id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _tab = MutableStateFlow(PlantTab.IDENTITE)
    val tab: StateFlow<PlantTab> = _tab.asStateFlow()

    /** true pendant l'annonce « Ajoutée à votre collection · +10 XP » (première consultation). */
    private val _newInCollection = MutableStateFlow(false)
    val newInCollection: StateFlow<Boolean> = _newInCollection.asStateFlow()

    init {
        viewModelScope.launch { if (repo.markSeen(id)) _newInCollection.value = true }
    }

    fun selectTab(t: PlantTab) {
        _tab.value = t
        if (t == PlantTab.MEDECINE) settings.markReadMed() // badge « Prudent »
    }

    /** Onglet demandé par la vue 3D (« Voir dans la fiche ») : id, nut, chem, med. */
    fun selectTabKey(key: String) {
        val t = when (key) {
            "nut" -> PlantTab.NUTRITION
            "chem" -> PlantTab.CHIMIE
            "med" -> PlantTab.MEDECINE
            "law" -> PlantTab.LEGAL
            "src" -> PlantTab.SOURCES
            else -> PlantTab.IDENTITE
        }
        selectTab(t)
    }

    fun dismissNew() { _newInCollection.value = false }
    fun toggleFavorite() = viewModelScope.launch { repo.toggleFavorite(id) }
    fun markReported() = settings.markReported()
}
