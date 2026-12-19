package com.worldgreen.app.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.domain.Progress
import com.worldgreen.app.domain.progressOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

enum class Badge { FIRST, HERBALIST, EXPLORER, CAREFUL, GUARDIAN, BOTANIST }

data class ProfileUiState(
    val seen: List<PlantItem> = emptyList(),
    val favorites: List<PlantItem> = emptyList(),
    val progress: Progress = progressOf(0, 0, false, false),
    val badges: Map<Badge, Boolean> = Badge.entries.associateWith { false },
    val total: Int = 0,
)

class ProfileViewModel(repo: PlantRepository, private val settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<ProfileUiState> = combine(
        repo.observePlants(), settings.visitedMap, settings.readMed, settings.reported,
    ) { plants, map, med, reported ->
        val seen = plants.filter { it.seenAt != null }.sortedBy { it.seenAt }
        val favs = plants.filter { it.favorite }
        ProfileUiState(
            seen = seen,
            favorites = favs,
            progress = progressOf(seen.size, favs.size, map, med),
            badges = mapOf(
                Badge.FIRST to (seen.isNotEmpty()),
                Badge.HERBALIST to (seen.size >= 5),
                Badge.EXPLORER to map,
                Badge.CAREFUL to med,
                Badge.GUARDIAN to favs.isNotEmpty(),
                Badge.BOTANIST to reported,
            ),
            total = plants.size,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProfileUiState())

    fun markReported() = settings.markReported()
}
