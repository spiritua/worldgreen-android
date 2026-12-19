package com.worldgreen.app.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class ObsKind { EXACT, RARE_ZONE, PRIVATE }

/**
 * Observation affichable. Pour [ObsKind.RARE_ZONE], (lat, lon) est le centre d'une zone floutée
 * DÉCALÉE de la position réelle, de rayon [radiusM] : la position exacte n'existe pas côté appli.
 */
data class Observation(
    val index: Int,
    val zone: String,
    val lat: Double,
    val lon: Double,
    val item: PlantItem?,
    val kind: ObsKind,
    val radiusM: Double = 0.0,
)

data class MapUiState(val observations: List<Observation> = emptyList(), val hiddenBanned: Int = 0)

/**
 * DONNÉES DÉMO : les fiches n'ont pas encore d'observations géolocalisées. On place des points fictifs
 * (capitales africaines) comme dans le prototype. TODO : remplacer par les observations validées du serveur,
 * qui ne doit JAMAIS envoyer la position exacte d'une plante rare ni d'une plante interdite.
 */
private val SPOTS = listOf(
    Triple("Cameroun", 3.866, 11.516),
    Triple("Kenya", -1.292, 36.822),
    Triple("Sénégal", 14.716, -17.467),
    Triple("Zimbabwe", -17.829, 31.053),
    Triple("Ghana", 5.603, -0.187),
    Triple("Soudan", 15.500, 32.560),
    Triple("Madagascar", -18.879, 47.508),
)
private val PRIVATE_SPOT = Triple("Éthiopie", 9.030, 38.740)
private const val RARE_RADIUS_M = 15_000.0

private fun djb2(s: String): Int { var h = 5381; for (c in s) h = (h shl 5) + h + c.code; return abs(h) }

class MapViewModel(repo: PlantRepository, settings: SettingsRepository) : ViewModel() {
    init { settings.markVisitedMap() } // badge « Explorateur »

    val state: StateFlow<MapUiState> = repo.observePlants().map { plants ->
        // Règle : une plante interdite (dans au moins un pays) n'est JAMAIS affichée sur la carte.
        val ok = plants.filter { !it.flags.interdit }
        val obs = ArrayList<Observation>()
        SPOTS.forEachIndexed { i, (zone, lat, lon) ->
            if (ok.isNotEmpty() && i >= maxOf(ok.size, 4)) return@forEachIndexed
            val p = if (ok.isEmpty()) null else ok[i % ok.size]
            if (p != null && p.flags.rare) {
                // Zone floutée : centre décalé (jusqu'à ~60 % du rayon) pour ne pas trahir le point réel.
                val h = djb2(p.id + zone)
                val ang = (h % 360) * Math.PI / 180
                val d = RARE_RADIUS_M * .6 * ((h / 360) % 100) / 100.0
                val dLat = d * cos(ang) / 111_320.0
                val dLon = d * sin(ang) / (111_320.0 * cos(Math.toRadians(lat)))
                obs += Observation(i, zone, lat + dLat, lon + dLon, p, ObsKind.RARE_ZONE, RARE_RADIUS_M)
            } else {
                obs += Observation(i, zone, lat, lon, p, ObsKind.EXACT)
            }
        }
        ok.lastOrNull { !it.flags.rare }?.let {
            obs += Observation(SPOTS.size, PRIVATE_SPOT.first, PRIVATE_SPOT.second, PRIVATE_SPOT.third, it, ObsKind.PRIVATE)
        }
        MapUiState(obs, hiddenBanned = plants.size - ok.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MapUiState())
}
