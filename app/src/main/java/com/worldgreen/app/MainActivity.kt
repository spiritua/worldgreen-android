package com.worldgreen.app

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.MotionLevel
import com.worldgreen.app.ui.motion.MotionSpec
import com.worldgreen.app.ui.motion.rememberSystemAnimationsOff
import com.worldgreen.app.ui.navigation.WorldGreenNavHost
import com.worldgreen.app.ui.theme.WorldGreenTheme

/**
 * Activité unique. Hérite d'AppCompatActivity (qui est une ComponentActivity) uniquement pour
 * le changement de langue dans l'appli (AppCompatDelegate.setApplicationLocales) sur Android < 13.
 */
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Téléphone : portrait seulement (Identifier et Carte ne tiennent pas en paysage). Tablette et pliable ouvert : libres.
        requestedOrientation = if (resources.configuration.smallestScreenWidthDp < 600) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val container = (application as WorldGreenApp).container
        setContent {
            val darkPref by container.settings.dark.collectAsStateWithLifecycle()
            val dark = darkPref ?: isSystemInDarkTheme()
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LaunchedEffect(Unit) { container.plants.importIfNeeded() }
            // Intensité des animations (Profil) + réduction des animations d'Android (versions calmes).
            val levelKey by container.settings.motionLevel.collectAsStateWithLifecycle()
            val calm = rememberSystemAnimationsOff()
            val motion = MotionSpec(MotionLevel.fromKey(levelKey), calm)
            WorldGreenTheme(darkOverride = dark) {
                CompositionLocalProvider(LocalMotion provides motion) {
                    WorldGreenNavHost(dark = dark, onToggleDark = { container.settings.setDark(!dark) })
                }
            }
        }
    }
}
