package com.worldgreen.app.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.DarkWg
import com.worldgreen.app.ui.theme.LocalWgColors

/** Icône de catégorie d'aliment (mêmes pictogrammes que le prototype). */
fun FoodCat.icon(): ImageVector = when (this) {
    FoodCat.FRUIT -> WgIcons.Fruit
    FoodCat.LEGUME -> WgIcons.Carrot
    FoodCat.TUBERCULE -> WgIcons.Tuber
    FoodCat.CEREALE -> WgIcons.Wheat
    FoodCat.LEGUMINEUSE -> WgIcons.Pod
    FoodCat.NOIX -> WgIcons.Nut
    FoodCat.EPICE -> WgIcons.Chili
    FoodCat.CHAMPIGNON -> WgIcons.Mushroom
    FoodCat.AUTRE -> WgIcons.Leaf
}

fun FoodCat.accent(): Color = Color(color)

/**
 * Photo d'aliment (assets/photos_aliments/<id>.jpg) avec repli sur une illustration
 * (dégradé teinté par la catégorie + pictogramme) quand la photo manque.
 */
@Composable
fun FoodPhoto(food: FoodItem, modifier: Modifier = Modifier, big: Boolean = false, contentDescription: String? = null) {
    // Fiches du catalogue (USDA / Ciqual) : vignette précalculée chargée directement (pas d'API dans les listes) ;
    // sans photo précalculée, la grande photo de la fiche tente encore une recherche Wikipédia en dernier recours.
    // Fiche vérifiée, ou fiche du catalogue illustrée par la photo embarquée du même aliment.
    val asset = if (food.isCatalogue) food.photoAsset else food.id.takeIf { food.hasPhoto }
    if (food.isCatalogue && asset == null) {
        val p = food.photo
        if (p != null) {
            Box(modifier) {
                FoodArt(food.cat, Modifier.fillMaxSize())
                WebImage(if (big) p.url else p.thumbUrl, contentDescription, Modifier.fillMaxSize())
            }
        } else if (big) {
            FoodWebHero(food, modifier, contentDescription)
        } else {
            FoodArt(food.cat, modifier)
        }
        return
    }
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(initialValue = null, asset, big) {
        value = asset?.let { loadAssetPhoto(context, "photos_aliments", it, if (big) 1080 else 420) }
    }
    Box(modifier) {
        Crossfade(targetState = photo, animationSpec = tween(220), label = "foodPhoto") { img ->
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                FoodArt(food.cat, Modifier.fillMaxSize())
            }
        }
    }
}

/** Grande photo d'une fiche du catalogue (même recherche que la vignette, image plus grande). */
@Composable
private fun FoodWebHero(food: FoodItem, modifier: Modifier, contentDescription: String?) {
    val repo = com.worldgreen.app.ui.appContainer().photos
    val q = food.photoQuery.orEmpty()
    val photo by produceState(repo.peek(PhotoRepository.Kind.FOOD, q)?.first, q) {
        if (q.length >= 2) value = repo.thumb(PhotoRepository.Kind.FOOD, q, q)
    }
    Box(modifier) {
        FoodArt(food.cat, Modifier.fillMaxSize())
        photo?.let { WebImage(it.url, contentDescription, Modifier.fillMaxSize()) }
    }
}

@Composable
fun FoodArt(cat: FoodCat, modifier: Modifier = Modifier) {
    val dark = LocalWgColors.current == DarkWg
    val accent = cat.accent()
    val base = if (dark) Color(0xFF101510) else Color(0xFFF6FBF2)
    val c1 = lerp(base, accent, if (dark) .28f else .22f)
    val c2 = lerp(base, accent, if (dark) .16f else .40f)
    Box(
        modifier.background(Brush.linearGradient(listOf(c1, c2))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            cat.icon(), null,
            tint = lerp(accent, if (dark) Color.White else Color.Black, .12f),
            modifier = Modifier.fillMaxWidth(.42f).fillMaxHeight(.42f),
        )
    }
}
