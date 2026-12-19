package com.worldgreen.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.material3.MaterialTheme
import com.worldgreen.app.ui.icons.LEAF_PATH
import com.worldgreen.app.ui.theme.Motion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class Shard(val angle: Float, val dist: Float, val rot: Float, val color: Int)

/** Célébration « éclats de feuilles » (burst() du prototype) : transformations + opacité uniquement. */
@Composable
fun LeafBurst(modifier: Modifier = Modifier, count: Int = 14) {
    val progress = remember { Animatable(0f) }
    val shards = remember {
        List(count) { i ->
            Shard(
                angle = (2 * PI * i / count).toFloat() + Random.nextFloat() * .5f,
                dist = 46f + Random.nextFloat() * 52f,
                rot = Random.nextFloat() * 360f - 180f,
                color = i,
            )
        }
    }
    val leaf = remember { PathParser().parsePathString(LEAF_PATH).toPath() }
    val palette = listOf(MaterialTheme.colorScheme.primary, Color(0xFFE3A008), Color(0xFF5BB974), Color(0xFF9FF0A8), MaterialTheme.colorScheme.tertiary)
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(950, delayMillis = 250, easing = Motion.EmphasizedDecelerate))
    }
    Canvas(modifier) {
        val t = progress.value
        if (t <= 0f || t >= 1f) return@Canvas
        val c = Offset(size.width / 2f, size.height / 2f)
        val unit = density
        shards.forEach { s ->
            val dx = cos(s.angle) * s.dist * unit
            val dy = (sin(s.angle) * s.dist - 18f) * unit + 26f * unit * t * t
            val alpha = if (t < .55f) 1f else 1f - (t - .55f) / .45f
            val sc = .3f + .9f * minOf(1f, t / .55f)
            translate(c.x + dx * t - 6f * unit, c.y + dy * t - 6f * unit) {
                rotate(s.rot * t, pivot = Offset(6f * unit, 6f * unit)) {
                    scale(sc * unit * .5f, sc * unit * .5f, pivot = Offset.Zero) {
                        drawPath(leaf, palette[s.color % palette.size].copy(alpha = alpha.coerceIn(0f, 1f)))
                    }
                }
            }
        }
    }
}
