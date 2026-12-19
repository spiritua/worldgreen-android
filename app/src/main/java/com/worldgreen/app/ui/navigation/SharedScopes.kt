package com.worldgreen.app.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import com.worldgreen.app.ui.theme.Motion

/** Portées de la transition à élément partagé (photo grille -> fiche), fournies par WorldGreenNavHost. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

fun photoKey(id: String) = "plant-photo-$id"

fun foodPhotoKey(id: String) = "food-photo-$id"

/** Même transition pour la photo d'aliment (grille Aliments -> fiche aliment). */
@Composable
fun Modifier.sharedFoodPhoto(id: String): Modifier = sharedPhoto(foodPhotoKey(id))

/**
 * Applique `sharedElement` si les portées sont disponibles (sinon no-op : aperçus, tests).
 * À placer APRÈS les modificateurs de taille, AVANT le clip (cf. doc Compose).
 */
@Composable
fun Modifier.sharedPlantPhoto(id: String): Modifier = sharedPhoto(photoKey(id))

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.sharedPhoto(key: String): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalNavAnimatedVisibilityScope.current ?: return this
    return with(shared) {
        this@sharedPhoto.sharedElement(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = visibility,
            boundsTransform = { _, _ -> tween(Motion.LONG, easing = Motion.Emphasized) },
        )
    }
}
