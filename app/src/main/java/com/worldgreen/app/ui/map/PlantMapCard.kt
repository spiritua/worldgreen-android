package com.worldgreen.app.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.geo.FoodPlant
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.food.LinkCard
import com.worldgreen.app.ui.icons.WgIcons

/** Ouvre la carte d'une plante depuis n'importe quelle fiche. */
val LocalOpenPlantMap = staticCompositionLocalOf<(MapRequest) -> Unit> { {} }

private sealed interface CardState {
    data object Loading : CardState
    data object None : CardState
    data object Forbidden : CardState
    data class Open(val plant: FoodPlant) : CardState
}

@Composable
private fun MapThumb(icon: ImageVector = WgIcons.Map) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(cs.primaryContainer), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp), tint = cs.onPrimaryContainer) }
}

@Composable
private fun Notice(icon: ImageVector, title: String, body: String) = Section(title, icon) {
    Row(verticalAlignment = Alignment.Top) { Muted(body, small = true); Spacer(Modifier.width(4.dp)) }
}

/** Accès à la carte depuis une fiche plante (fiche complète ou catalogue). */
@Composable
fun PlantMapCard(scientific: String?, synonyms: List<String> = emptyList()) {
    val name = LocationGuard.speciesNameOrNull(scientific) ?: return
    val index = appContainer().mapIndex
    val open = LocalOpenPlantMap.current
    val forbidden by produceState<Boolean?>(null, name) { value = LocationGuard.isForbidden(listOf(name) + synonyms, index.guard()) }
    when (forbidden) {
        null -> Unit
        true -> Notice(WgIcons.Lock, stringResource(R.string.carte_forbidden_t), stringResource(R.string.carte_forbidden_d))
        false -> {
            val add = com.worldgreen.app.ui.community.LocalAddObservation.current
            LinkCard(stringResource(R.string.carte_card_kicker), stringResource(R.string.carte_card_plant), null, onClick = { open(MapRequest(name)) }) { MapThumb() }
            LinkCard(stringResource(R.string.communaute_add_card_kicker), stringResource(R.string.communaute_add_card), null, onClick = { add(name, null) }) { MapThumb(WgIcons.Add) }
        }
    }
}

/** Accès à la carte depuis une fiche aliment : carte de la plante reliée, ou absence de localisation dite clairement. */
@Composable
fun FoodMapCard(food: FoodItem, variants: List<FoodItem> = emptyList()) {
    val index = appContainer().mapIndex
    val open = LocalOpenPlantMap.current
    val st by produceState<CardState>(CardState.Loading, food.id, variants.size) {
        // La plante est la même quelle que soit la table choisie : une autre fiche du même aliment peut porter le lien.
        val p = index.plantOf(food) ?: variants.firstNotNullOfOrNull { index.plantOf(it) }
        value = when {
            p == null -> CardState.None
            LocationGuard.isForbidden(listOf(p.scientific, food.aliment.plante?.nomScientifique), index.guard()) -> CardState.Forbidden
            else -> CardState.Open(p)
        }
    }
    when (val s = st) {
        CardState.Loading -> Unit
        CardState.None -> Notice(WgIcons.Map, stringResource(R.string.carte_card_none_t), stringResource(R.string.carte_card_none_d))
        CardState.Forbidden -> Notice(WgIcons.Lock, stringResource(R.string.carte_forbidden_t), stringResource(R.string.carte_forbidden_d))
        is CardState.Open -> LinkCard(
            stringResource(R.string.carte_card_kicker), stringResource(R.string.carte_card_plant),
            if (s.plant.verified) s.plant.scientific else stringResource(R.string.carte_card_unverified, s.plant.scientific),
            onClick = { open(MapRequest(s.plant.scientific, food.name, s.plant.verified)) },
        ) { MapThumb() }
    }
}
