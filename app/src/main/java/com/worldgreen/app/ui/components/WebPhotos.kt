package com.worldgreen.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.ui.appContainer
import kotlinx.coroutines.delay

/**
 * Photo en ligne chargée paresseusement : la recherche démarre quand l'élément entre dans la composition
 * (ligne visible d'une liste paresseuse) après un court délai, et elle est annulée s'il en sort (défilement
 * rapide, retour). Tant que rien n'est chargé (ou hors ligne), [placeholder] reste affiché.
 */
@Composable
fun WebThumb(
    kind: PhotoRepository.Kind,
    name: String?,
    modifier: Modifier = Modifier,
    wikiTitle: String? = null,
    contentDescription: String? = null,
    placeholder: @Composable () -> Unit,
) {
    val repo = appContainer().photos
    val key = name?.trim().orEmpty()
    val photo by produceState(repo.peek(kind, key)?.first, kind, key, wikiTitle) {
        if (key.length < 2) return@produceState
        if (value == null) delay(180) // ignore les lignes qui ne font que passer pendant un défilement rapide
        value = repo.thumb(kind, key, wikiTitle)
    }
    Box(modifier) {
        placeholder()
        photo?.let { WebImage(it.thumbUrl, contentDescription, Modifier.fillMaxSize()) }
    }
}

/** Image réseau via Coil (cache mémoire + disque), recadrée, avec fondu. */
@Composable
fun WebImage(url: String, contentDescription: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context).data(url).crossfade(true).build(),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
