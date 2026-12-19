package com.worldgreen.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.ui.icons.WgIcons

/** Barre de titre du prototype : logo optionnel + titre + bascule mode sombre. */
@Composable
fun WgTopBar(title: String, dark: Boolean, onToggleDark: () -> Unit, showLogo: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showLogo) {
            Box(
                Modifier.size(30.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(WgIcons.Leaf, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onToggleDark) {
            Icon(
                if (dark) WgIcons.Sun else WgIcons.Moon,
                contentDescription = stringResource(R.string.cd_toggle_dark),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Carte de section (.sec) : fond surface-low, bord outline-variant, rayon 16. */
@Composable
fun Section(
    title: String?,
    icon: ImageVector?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (title != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                    if (icon != null) {
                        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
            content()
        }
    }
}

/** Pastille (.dot / .tag / .ev). */
@Composable
fun Pill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    small: Boolean = false,
    leadingDot: Boolean = false,
) {
    Row(
        modifier
            .background(bg, RoundedCornerShape(if (small) 6.dp else 8.dp))
            .padding(horizontal = if (small) 7.dp else 10.dp, vertical = if (small) 2.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingDot) {
            Box(Modifier.size(8.dp).background(fg, RoundedCornerShape(50)))
            Spacer(Modifier.width(5.dp))
        }
        if (icon != null) {
            Icon(icon, null, Modifier.size(15.dp), tint = fg)
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text,
            color = fg,
            fontSize = if (small) 11.sp else 12.sp,
            fontWeight = if (small) FontWeight.Normal else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** Liste clé/valeur (.kv) : n'affiche que les lignes renseignées. */
@Composable
fun KeyValues(rows: List<Pair<String, String?>>, fg: Color = MaterialTheme.colorScheme.onSurface) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.filter { !it.second.isNullOrBlank() }.forEach { (k, v) ->
            Column {
                Text(k, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = .72f))
                Text(v!!.trim(), style = MaterialTheme.typography.bodyMedium, color = fg)
            }
        }
    }
}

fun hasAny(rows: List<Pair<String, String?>>) = rows.any { !it.second.isNullOrBlank() }

/** État vide (.empty) : grande icône + message centré. */
@Composable
fun EmptyState(icon: ImageVector, title: String?, message: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(10.dp))
        if (title != null) Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        action?.invoke()
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, small: Boolean = false) {
    Text(
        text,
        modifier = modifier,
        style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Micro-interaction « pression » (scale .97) des cartes et boutons du prototype. */
@Composable
fun rememberPressScale(interaction: MutableInteractionSource, pressed: Float = .97f): Modifier {
    val isPressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (isPressed) pressed else 1f, spring(stiffness = 600f), label = "press")
    return Modifier.graphicsLayer { scaleX = s; scaleY = s }
}

@Composable
fun rememberInteraction() = remember { MutableInteractionSource() }

/** Bandeau « DÉMO » (.demoflag). */
@Composable
fun DemoFlag(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(6.dp))
            .border(0.dp, Color.Transparent, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = .6.sp,
    )
}
