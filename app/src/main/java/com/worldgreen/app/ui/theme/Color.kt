package com.worldgreen.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Jetons repris à l'identique du prototype validé (variables CSS de src/template.html).

val LightColors = lightColorScheme(
    primary = Color(0xFF2E6B3F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB4F1BE),
    onPrimaryContainer = Color(0xFF00210B),
    secondary = Color(0xFF516351),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4E8D1),
    onSecondaryContainer = Color(0xFF0F1F11),
    tertiary = Color(0xFF3A656F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFBEEAF6),
    onTertiaryContainer = Color(0xFF001F25),
    background = Color(0xFFF6FBF2),
    onBackground = Color(0xFF181D18),
    surface = Color(0xFFF6FBF2),
    onSurface = Color(0xFF181D18),
    surfaceVariant = Color(0xFFDFE4DB),
    onSurfaceVariant = Color(0xFF414941),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5EC),
    surfaceContainer = Color(0xFFEAEFE6),
    surfaceContainerHigh = Color(0xFFE4EAE0),
    surfaceContainerHighest = Color(0xFFDFE4DB),
    outline = Color(0xFF717970),
    outlineVariant = Color(0xFFC1C9BF),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    scrim = Color(0xFF000000),
)

val DarkColors = darkColorScheme(
    primary = Color(0xFF98D5A3),
    onPrimary = Color(0xFF003918),
    primaryContainer = Color(0xFF135228),
    onPrimaryContainer = Color(0xFFB4F1BE),
    secondary = Color(0xFFB8CCB6),
    onSecondary = Color(0xFF243424),
    secondaryContainer = Color(0xFF3A4B3A),
    onSecondaryContainer = Color(0xFFD4E8D1),
    tertiary = Color(0xFFA2CED9),
    onTertiary = Color(0xFF02363F),
    tertiaryContainer = Color(0xFF214D56),
    onTertiaryContainer = Color(0xFFBEEAF6),
    background = Color(0xFF101510),
    onBackground = Color(0xFFDFE4DB),
    surface = Color(0xFF101510),
    onSurface = Color(0xFFDFE4DB),
    surfaceVariant = Color(0xFF313630),
    onSurfaceVariant = Color(0xFFC1C9BF),
    surfaceContainerLowest = Color(0xFF0B0F0B),
    surfaceContainerLow = Color(0xFF181D18),
    surfaceContainer = Color(0xFF1C211C),
    surfaceContainerHigh = Color(0xFF262B26),
    surfaceContainerHighest = Color(0xFF313630),
    outline = Color(0xFF8B9389),
    outlineVariant = Color(0xFF414941),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xFF000000),
)

/** Couleurs propres à WorldGreen (bandeaux d'avertissement, niveaux de preuve, carte). */
@Immutable
data class WgColors(
    val warnBg: Color,
    val warnFg: Color,
    val labBg: Color,
    val labFg: Color,
    val okBg: Color,
    val okFg: Color,
    val land: Color,
    val sea: Color,
    val rareZone: Color = Color(0xFFE3A008),
)

val LightWg = WgColors(
    warnBg = Color(0xFFFFDDB3), warnFg = Color(0xFF5C3B00),
    labBg = Color(0xFFD6E3FF), labFg = Color(0xFF00315E),
    okBg = Color(0xFFA9F2AE), okFg = Color(0xFF00390F),
    land = Color(0xFFCFE6C8), sea = Color(0xFFDCEEF0),
)

val DarkWg = WgColors(
    warnBg = Color(0xFF5C3B00), warnFg = Color(0xFFFFDDB3),
    labBg = Color(0xFF00477F), labFg = Color(0xFFD6E3FF),
    okBg = Color(0xFF00531C), okFg = Color(0xFFA9F2AE),
    land = Color(0xFF2A3A2A), sea = Color(0xFF16232A),
)

val LocalWgColors = staticCompositionLocalOf { LightWg }
