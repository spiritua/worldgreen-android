package com.worldgreen.app.ui.identify

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.remote.PlantNetClient
import com.worldgreen.app.domain.sameSpecies
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.random.Random

/** Une proposition : nom renvoyé par Pl@ntNet (ou démo) + fiche locale correspondante si elle existe. */
data class Candidate(
    val scientificName: String,
    val commonName: String?,
    val score: Double,
    val local: PlantItem?,
)

sealed interface IdentifyState {
    data object Idle : IdentifyState
    data object Loading : IdentifyState
    data class Done(val candidates: List<Candidate>, val demo: Boolean) : IdentifyState
    data class Error(val network: Boolean) : IdentifyState
}

class IdentifyViewModel(
    private val repo: PlantRepository,
    private val plantNet: PlantNetClient,
) : ViewModel() {
    private val _state = MutableStateFlow<IdentifyState>(IdentifyState.Idle)
    val state: StateFlow<IdentifyState> = _state.asStateFlow()

    /** true si aucune clé Pl@ntNet n'est configurée : résultats simulés, clairement signalés. */
    val demoMode: Boolean get() = !plantNet.hasKey

    fun identify(photo: File?) {
        if (_state.value == IdentifyState.Loading) return
        _state.value = IdentifyState.Loading
        viewModelScope.launch {
            val plants = repo.observePlants().first()
            _state.value = if (demoMode || photo == null) {
                delay(1900) // même durée que l'animation d'analyse du prototype
                val pick = plants.randomOrNull()
                IdentifyState.Done(
                    listOfNotNull(pick?.let {
                        Candidate(it.plante.nomScientifique.orEmpty(), it.name, (68 + Random.nextInt(31)) / 100.0, it)
                    }),
                    demo = true,
                )
            } else {
                runCatching { plantNet.identify(photo, Locale.getDefault().language.ifBlank { "fr" }) }
                    .map { matches ->
                        IdentifyState.Done(
                            matches.map { m ->
                                Candidate(m.scientificName, m.commonName, m.score,
                                    plants.firstOrNull { sameSpecies(it.plante.nomScientifique, m.scientificName) })
                            },
                            demo = false,
                        )
                    }
                    .getOrElse { IdentifyState.Error(network = it is java.io.IOException) }
            }
            photo?.delete()
        }
    }

    fun reset() { _state.value = IdentifyState.Idle }
}
