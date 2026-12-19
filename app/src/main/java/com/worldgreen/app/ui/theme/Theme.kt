package com.worldgreen.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Courbes Material Motion (mêmes valeurs que --emph/--decel/--accel du prototype). */
object Motion {
    val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    const val SHORT = 200
    const val MEDIUM = 340
    const val LONG = 480
}

private val Base = Typography()

val WgTypography = Typography(
    headlineMedium = Base.headlineMedium.copy(fontSize = 26.sp, fontWeight = FontWeight.Normal, lineHeight = 31.sp),
    titleLarge = Base.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Medium),
    titleMedium = Base.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 19.sp),
    bodyMedium = Base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = Base.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
)

/** Noms scientifiques : serif italique (Georgia dans le prototype). */
val ScientificStyle = TextStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)

val WgShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun WorldGreenTheme(darkOverride: Boolean? = null, content: @Composable () -> Unit) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    CompositionLocalProvider(LocalWgColors provides if (dark) DarkWg else LightWg) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = WgTypography,
            shapes = WgShapes,
            content = content,
        )
    }
}

object WgTheme {
    val colors: WgColors
        @Composable get() = LocalWgColors.current
}
