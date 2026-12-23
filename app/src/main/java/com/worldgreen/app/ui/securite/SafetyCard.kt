package com.worldgreen.app.ui.securite

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.medecine.MedGuard
import com.worldgreen.app.data.medecine.MedecineRepository
import com.worldgreen.app.data.securite.FoodSafetyRepository
import com.worldgreen.app.domain.PartRule
import com.worldgreen.app.domain.ToxLevel
import com.worldgreen.app.domain.ToxRules
import com.worldgreen.app.ui.components.safeUrl
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.WgTheme

/** Règle de l'espèce (nom accepté) ; null tant qu'elle n'est pas lue, ou s'il n'y en a pas. */
@Composable
fun rememberPartRule(accepted: String?): PartRule? {
    val context = LocalContext.current
    val rule by produceState<PartRule?>(null, accepted) { value = FoodSafetyRepository.get(context).rule(accepted) }
    return rule
}

/**
 * Alerte en tête d'une fiche du catalogue : partie à risque d'une plante alimentaire, sinon signal de la base médecine,
 * pour qu'une plante dangereuse ne soit jamais moins signalée qu'un aliment.
 */
@Composable
fun SpeciesAlert(accepted: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fr = LocalConfiguration.current.locales[0].language != "en"
    val state by produceState<Pair<PartRule?, List<MedGuard>>?>(null, accepted) {
        val rule = FoodSafetyRepository.get(context).rule(accepted)
        value = rule to if (rule != null) emptyList() else MedecineRepository.get(context).fiche(accepted)?.guards.orEmpty().filter { it.kind == 1 }
    }
    val (rule, signals) = state ?: return
    if (rule != null) { SafetyCard(rule, modifier); return }
    if (signals.isEmpty()) return
    val severe = ToxRules.level(signals.map { it.text }) == ToxLevel.SEVERE
    val cs = MaterialTheme.colorScheme
    val fg = if (severe) cs.onErrorContainer else WgTheme.colors.warnFg
    Column(
        modifier.fillMaxWidth().padding(bottom = 12.dp).background(if (severe) cs.errorContainer else WgTheme.colors.warnBg, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Warn, null, Modifier.size(20.dp), tint = fg)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (severe) R.string.sfty_title_plant else R.string.sfty_title_general),
                color = fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() },
            )
        }
        Text(signals.map { if (fr) it.textFr ?: it.text else it.text }.distinct().joinToString(" · "), color = fg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.sfty_see_health), color = fg, style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Partie mangée, partie à risque, allergie, animaux et sources, dans cet ordre.
 * [general] : montre aussi l'alerte générale quand la partie en cause n'est pas connue.
 */
@Composable
fun SafetyCard(rule: PartRule?, modifier: Modifier = Modifier, general: Boolean = true) {
    if (rule == null || (!rule.known && (!general || rule.common) && rule.animals == null && rule.allergy == null)) return
    val fr = LocalConfiguration.current.locales[0].language != "en"
    val cs = MaterialTheme.colorScheme
    val w = WgTheme.colors
    val uri = LocalUriHandler.current
    val bg = if (rule.strong) cs.errorContainer else w.warnBg
    val fg = if (rule.strong) cs.onErrorContainer else w.warnFg
    Column(
        modifier.fillMaxWidth().padding(bottom = 12.dp).background(bg, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Warn, null, Modifier.size(20.dp), tint = fg)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(when {
                    rule.strong -> R.string.sfty_title_food
                    rule.known -> R.string.sfty_title_parts
                    rule.common -> if (rule.allergy != null) R.string.sfty_title_allergy else R.string.sfty_title_animals
                    else -> R.string.sfty_title_general
                }),
                color = fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() },
            )
        }
        val body = MaterialTheme.typography.bodyMedium
        rule.risk?.let { Text(it.of(fr), color = fg, style = body, fontWeight = FontWeight.SemiBold) }
        if (!rule.known && general && !rule.common) Text(stringResource(R.string.sfty_unknown_part), color = fg, style = body)
        rule.eaten?.let { Text(it.of(fr), color = fg, style = body) }
        rule.allergy?.let { Text(it.of(fr), color = fg, style = body) }
        rule.animals?.let { Text(stringResource(R.string.sfty_animals, it.of(fr)), color = fg, style = body) }
        rule.sources.forEach { s ->
            val u = safeUrl(s.url)
            Text(
                stringResource(R.string.sfty_source, s.title(fr)), color = fg, style = MaterialTheme.typography.bodySmall, textDecoration = if (u != null) TextDecoration.Underline else null,
                modifier = if (u != null) Modifier.clickable { runCatching { uri.openUri(u) } }.padding(vertical = 4.dp) else Modifier,
            )
        }
    }
}
