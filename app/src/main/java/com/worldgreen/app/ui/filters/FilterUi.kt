package com.worldgreen.app.ui.filters

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.domain.filters.Amount
import com.worldgreen.app.domain.filters.Basis
import com.worldgreen.app.domain.filters.Direction
import com.worldgreen.app.domain.filters.FoodForm
import com.worldgreen.app.domain.filters.FoodSource
import com.worldgreen.app.domain.filters.UseLevel
import com.worldgreen.app.domain.filters.parts
import com.worldgreen.app.domain.foodNutrient
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.rememberInteraction
import com.worldgreen.app.ui.components.rememberPressScale
import com.worldgreen.app.ui.food.formatFood
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.theme.Motion

/** Ouvre les filtres (true = aliments) avec le texte déjà saisi ; fourni par la navigation. */
val LocalOpenFilters = staticCompositionLocalOf<(Boolean, String) -> Unit> { { _, _ -> } }

/** Curseurs de réglage (tracé Material « tune »). */
internal val TuneIcon: ImageVector by lazy {
    ImageVector.Builder(name = "tune", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            addPathNodes("M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z"),
            fill = SolidColor(Color.Black),
        ).build()
}

/** Bouton « Filtres » de l'Accueil, avec le nombre de filtres mémorisés. */
@Composable
fun FiltersButton(foods: Boolean, query: String, modifier: Modifier = Modifier) {
    val store = appContainer().filters
    val food by store.foods.collectAsStateWithLifecycle()
    val plant by store.plants.collectAsStateWithLifecycle()
    // Le texte est repris de la loupe à l'ouverture : il ne compte pas comme filtre mémorisé.
    val n = if (foods) food.copy(query = "").parts().size else plant.copy(text = "").parts().size
    val open = LocalOpenFilters.current
    val cs = MaterialTheme.colorScheme
    val interaction = rememberInteraction()
    val label = if (n > 0) pluralStringResource(R.plurals.flt_open_active, n, n) else stringResource(R.string.flt_title)
    Surface(
        onClick = { open(foods, query) },
        shape = RoundedCornerShape(8.dp), color = cs.primary, contentColor = cs.onPrimary, interactionSource = interaction,
        modifier = modifier.then(rememberPressScale(interaction, .95f)).semantics { contentDescription = label },
    ) {
        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(TuneIcon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.flt_title), style = MaterialTheme.typography.labelLarge)
            if (n > 0) {
                Spacer(Modifier.width(6.dp))
                Box(Modifier.defaultMinSize(18.dp, 18.dp).background(cs.onPrimary, CircleShape), contentAlignment = Alignment.Center) {
                    Text(n.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = cs.primary, modifier = Modifier.padding(horizontal = 5.dp))
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ libellés */

/** Teneur telle que publiée : un nombre, « < x » ou « traces ». Une valeur minuscule n'est jamais arrondie à zéro. */
@Composable
internal fun amountText(a: Amount, unit: String): String = when (a) {
    is Amount.Exact -> "${number(a.v)} $unit"
    is Amount.Below -> "< ${number(a.limit)} $unit"
    Amount.Trace -> stringResource(R.string.flt_traces)
}

internal fun number(v: Double): String = when {
    v > 0 && v < .0005 -> "< " + formatFood(.001, pro = true)
    v > 0 && v < .01 -> formatFood(v, pro = true)
    else -> formatFood(v)
}

internal fun unitOf(key: String): String = foodNutrient(key)?.unit.orEmpty()

@Composable
internal fun dirLabel(d: Direction) = stringResource(if (d == Direction.MOST) R.string.flt_most else R.string.flt_least)

@Composable
internal fun basisLabel(b: Basis) = stringResource(
    when (b) {
        Basis.PER_100G -> R.string.flt_basis_100g
        Basis.PER_100KCAL -> R.string.flt_basis_100kcal
        Basis.PER_PORTION -> R.string.flt_basis_portion
    },
)

@Composable
internal fun formLabel(f: FoodForm) = stringResource(
    when (f) {
        FoodForm.ALL -> R.string.flt_form_all
        FoodForm.NOT_CONCENTRATED -> R.string.flt_form_light
        FoodForm.FRESH -> R.string.flt_form_fresh
    },
)

@Composable
internal fun sourceLabel(s: FoodSource) = stringResource(
    when (s) {
        FoodSource.ENRICHED -> R.string.flt_src_enriched
        FoodSource.USDA_SR -> R.string.flt_src_sr
        FoodSource.USDA_FOUNDATION -> R.string.flt_src_foundation
        FoodSource.CIQUAL -> R.string.flt_src_ciqual
    },
)

@Composable
internal fun useLabel(l: UseLevel) = stringResource(
    when (l) {
        UseLevel.REPORTED -> R.string.flt_use_reported
        UseLevel.RECOGNISED -> R.string.flt_use_recognised
        UseLevel.ESTABLISHED -> R.string.flt_use_established
    },
)

/* ---------------------------------------------------------------- composants */

@Composable
internal fun Choice(selected: Boolean, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    FilterChip(
        selected = selected, onClick = onClick, enabled = enabled, modifier = modifier,
        label = { Text(label) },
        leadingIcon = if (selected) ({ Icon(WgIcons.Check, null, Modifier.size(18.dp)) }) else null,
        shape = RoundedCornerShape(8.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = cs.secondaryContainer,
            selectedLabelColor = cs.onSecondaryContainer,
            selectedLeadingIconColor = cs.onSecondaryContainer,
        ),
    )
}

@Composable
internal fun PanelTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** Nombre qui glisse d'une valeur à l'autre ; simple remplacement en mode calme. */
@Composable
internal fun SlidingText(text: String, modifier: Modifier = Modifier) {
    val rich = LocalMotion.current.rich
    AnimatedContent(
        text, modifier,
        transitionSpec = {
            if (rich) (fadeIn(tween(Motion.SHORT)) + slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 2 }) togetherWith
                (fadeOut(tween(90)) + slideOutVertically(tween(Motion.SHORT)) { -it / 2 })
            else fadeIn(tween(90)) togetherWith fadeOut(tween(90))
        },
        label = "count",
    ) { Text(it, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface) }
}

/** Fenêtre de choix avec recherche ; [content] reçoit la saisie. */
@Composable
internal fun PickerDialog(title: String, hint: String, query: String, onQuery: (String) -> Unit, onDismiss: () -> Unit, content: LazyListScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().imePadding().fillMaxHeight(.86f),
        ) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                    IconButton(onClick = onDismiss) { Icon(WgIcons.Close, stringResource(R.string.cd_close)) }
                }
                OutlinedTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    leadingIcon = { Icon(WgIcons.Search, null) }, placeholder = { Text(hint) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.padding(top = 8.dp), content = content)
            }
        }
    }
}

@Composable
internal fun PickerRow(title: String, sub: String?, selected: Boolean, strong: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal, color = cs.onSurface)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        if (selected) Icon(WgIcons.Check, stringResource(R.string.flt_selected), Modifier.size(20.dp), tint = cs.primary)
    }
}
