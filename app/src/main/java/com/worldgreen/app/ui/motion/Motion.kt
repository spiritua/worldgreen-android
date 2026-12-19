package com.worldgreen.app.ui.motion

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Réglage « Intensité des animations » du Profil. [ix] multiplie l'amplitude de chaque signature. */
enum class MotionLevel(val key: String, val ix: Float) {
    SOFT("soft", .55f),
    SIGNATURE("signature", 1f),
    EXTREME("extreme", 1.45f);

    companion object {
        fun fromKey(key: String?): MotionLevel = entries.firstOrNull { it.key == key } ?: SIGNATURE
    }
}

/**
 * Contexte de mouvement fourni à toute l'appli.
 * [calm] = réduction des animations demandée par Android (ANIMATOR_DURATION_SCALE == 0) :
 * fondus courts uniquement, aucune distorsion.
 */
@Immutable
data class MotionSpec(val level: MotionLevel, val calm: Boolean) {
    /** Amplitude (0 en mode calme). */
    val ix: Float get() = if (calm) 0f else level.ix

    /** Animations « signature » autorisées (physique, particules, 3D). */
    val rich: Boolean get() = !calm

    /** Shaders AGSL (Android 13+) autorisés. En dessous : replis graphicsLayer / fondus. */
    val shaders: Boolean get() = !calm && Build.VERSION.SDK_INT >= 33

    /** Nombre de particules adapté au niveau. */
    fun count(soft: Int, signature: Int, extreme: Int): Int = when (level) {
        MotionLevel.SOFT -> soft
        MotionLevel.SIGNATURE -> signature
        MotionLevel.EXTREME -> extreme
    }
}

val LocalMotion = staticCompositionLocalOf { MotionSpec(MotionLevel.SIGNATURE, calm = false) }

/** true si l'utilisateur a désactivé les animations dans Android (relu à chaque reprise de l'activité). */
@Composable
fun rememberSystemAnimationsOff(): Boolean {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var off by remember { mutableStateOf(readAnimationsOff(context)) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) off = readAnimationsOff(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return off
}

private fun readAnimationsOff(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)
