package com.worldgreen.app.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.worldgreen.app.ui.icons.LEAF_PATH
import com.worldgreen.app.ui.theme.LocalWgColors
import com.worldgreen.app.ui.theme.DarkWg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min

/** Cache mémoire des photos décodées (clé : id + taille cible). */
private val photoCache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

private val SAFE_ID = Regex("^[a-z0-9][a-z0-9_-]*$", RegexOption.IGNORE_CASE)

/** Décode assets/photos/<id>.jpg sous-échantillonnée à ~maxPx. null si absente (repli illustration). */
suspend fun loadPlantPhoto(context: Context, id: String, maxPx: Int): ImageBitmap? = loadAssetPhoto(context, "photos", id, maxPx)

/** Décode assets/<dir>/<id>.jpg (dir : « photos » ou « photos_aliments »), avec cache mémoire. */
suspend fun loadAssetPhoto(context: Context, dir: String, id: String, maxPx: Int): ImageBitmap? {
    if (!SAFE_ID.matches(id)) return null
    val key = "$dir/$id@$maxPx"
    photoCache.get(key)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val path = "$dir/$id.jpg"
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (min(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
            val bmp = context.assets.open(path).use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            bmp?.asImageBitmap()?.also { photoCache.put(key, it) }
        }.getOrNull()
    }
}

/**
 * Photo réelle de la plante, avec repli sur l'illustration générée selon la famille
 * (même logique que leafArt() du prototype).
 */
@Composable
fun PlantPhoto(
    id: String,
    famille: String?,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val photo by produceState<ImageBitmap?>(initialValue = null, id, big) {
        value = loadPlantPhoto(context, id, if (big) 1080 else 420)
    }
    Box(modifier) {
        Crossfade(targetState = photo, animationSpec = tween(220), label = "photo") { img ->
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LeafArt(famille, Modifier.fillMaxSize())
            }
        }
    }
}

private fun djb2(s: String): Int {
    var h = 5381
    for (c in s) h = (h shl 5) + h + c.code
    return abs(h)
}

private val leafPath by lazy { PathParser().parsePathString(LEAF_PATH).toPath() }

/** Illustration de repli : dégradé + feuille, teinte dérivée du nom de famille botanique. */
@Composable
fun LeafArt(famille: String?, modifier: Modifier = Modifier) {
    val fam = famille?.takeIf { it.isNotBlank() } ?: "?"
    val dark = LocalWgColors.current == DarkWg
    val colors = remember(fam, dark) {
        val hv = djb2(fam)
        var hue = (hv % 140 + 60).toFloat()
        if (hv % 7 == 0) hue = (hv % 40 + 10).toFloat()
        val sat = (38 + hv % 25) / 100f
        val bg1 = Color.hsl(hue, (sat - .10f).coerceIn(0f, 1f), if (dark) .18f else .88f)
        val bg2 = Color.hsl((hue + 25) % 360, (sat - .15f).coerceIn(0f, 1f), if (dark) .12f else .78f)
        val l1 = Color.hsl(hue, sat, if (dark) .48f else .42f)
        val l2 = Color.hsl(hue, (sat + .10f).coerceIn(0f, 1f), if (dark) .34f else .28f)
        listOf(bg1, bg2, l1, l2)
    }
    Canvas(modifier) {
        drawRect(Brush.linearGradient(listOf(colors[0], colors[1]), Offset.Zero, Offset(size.width, size.height)))
        val s = min(size.width, size.height) * 0.62f / 24f
        translate(left = (size.width - 24f * s) / 2f, top = (size.height - 24f * s) / 2f) {
            scale(s, s, pivot = Offset.Zero) {
                drawPath(leafPath, Brush.linearGradient(listOf(colors[2], colors[3]), Offset.Zero, Offset(24f, 24f)))
            }
        }
    }
}
