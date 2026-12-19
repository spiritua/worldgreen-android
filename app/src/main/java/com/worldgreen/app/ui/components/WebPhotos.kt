package com.worldgreen.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import kotlinx.coroutines.flow.distinctUntilChanged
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

/**
 * Préchargement : dès que la dernière ligne visible change, télécharge (cache disque de Coil, en parallèle) les
 * vignettes des [ahead] éléments suivants, pour qu'elles s'affichent d'un coup pendant le défilement.
 */
@Composable
fun PrefetchImages(lastVisible: () -> Int, urlAt: (Int) -> String?, ahead: Int = 20) {
    val context = LocalContext.current
    val requested = remember { HashSet<String>() }
    LaunchedEffect(Unit) {
        val loader = SingletonImageLoader.get(context)
        snapshotFlow { lastVisible() }.distinctUntilChanged().collect { last ->
            for (i in last + 1..last + ahead) {
                val url = urlAt(i) ?: continue
                if (requested.add(url)) {
                    loader.enqueue(ImageRequest.Builder(context).data(url).memoryCachePolicy(CachePolicy.DISABLED).build())
                }
            }
        }
    }
}

/** Précharge d'un coup (en parallèle) toutes les vignettes d'une liste courte (résultats de recherche). */
@Composable
fun PrefetchAll(urls: List<String>) {
    val context = LocalContext.current
    LaunchedEffect(urls) {
        val loader = SingletonImageLoader.get(context)
        urls.distinct().forEach { loader.enqueue(ImageRequest.Builder(context).data(it).memoryCachePolicy(CachePolicy.DISABLED).build()) }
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
