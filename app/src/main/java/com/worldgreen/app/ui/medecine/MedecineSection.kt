package com.worldgreen.app.ui.medecine

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.medecine.MedFiche
import com.worldgreen.app.data.medecine.MedGuard
import com.worldgreen.app.data.medecine.MedResearch
import com.worldgreen.app.data.medecine.MedSource
import com.worldgreen.app.data.medecine.MedUsage
import com.worldgreen.app.data.medecine.MedecineRepository
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.components.safeUrl
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.WgTheme

/** État de chargement de la fiche santé. */
private sealed interface MedLoad {
    data object Loading : MedLoad
    data object Unavailable : MedLoad
    data object Empty : MedLoad
    data class Ready(val fiche: MedFiche) : MedLoad
}

/**
 * Section « Médecine traditionnelle » d'une fiche plante (catalogue ou fiche complète).
 * Ordre fixe : avertissement, garde-fous (toujours en tête), recherche publiée, usages par région, sources.
 * Aucune publicité, aucune posologie : seuls des usages rapportés et sourcés sont affichés.
 */
@Composable
fun MedecineSection(scientificName: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val load by produceState<MedLoad>(MedLoad.Loading, scientificName) {
        val repo = MedecineRepository.get(context)
        value = when {
            !repo.available() -> MedLoad.Unavailable
            else -> repo.fiche(scientificName)?.let { MedLoad.Ready(it) } ?: MedLoad.Empty
        }
    }
    when (val l = load) {
        MedLoad.Loading, MedLoad.Unavailable -> Unit
        MedLoad.Empty -> Section(stringResource(R.string.mt_title), WgIcons.Med, modifier) {
            Disclaimer()
            Muted(stringResource(R.string.mt_none), Modifier.padding(top = 8.dp), small = true)
        }
        is MedLoad.Ready -> MedecineContent(l.fiche, modifier)
    }
}

@Composable
private fun Disclaimer() {
    val w = WgTheme.colors
    Column(
        Modifier.fillMaxWidth().background(w.warnBg, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(WgIcons.Warn, null, Modifier.size(18.dp), tint = w.warnFg)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.mt_disclaimer), color = w.warnFg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
        Text(stringResource(R.string.mt_not_reviewed), color = w.warnFg, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.mt_no_posology), color = w.warnFg, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MedecineContent(f: MedFiche, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val fr = LocalConfiguration.current.locales[0].language != "en"
    Column(modifier) {
        Section(stringResource(R.string.mt_title), WgIcons.Med) {
            Disclaimer()
            Spacer(Modifier.size(10.dp))
            Guards(f.guards, fr, com.worldgreen.app.ui.securite.rememberPartRule(f.name))
            Spacer(Modifier.size(10.dp))
            Research(f.research)
        }
        if (f.usages.isNotEmpty()) {
            Section(stringResource(R.string.mt_uses_title), WgIcons.Book) {
                val groups = f.usages.groupBy { it.region }.toList().sortedBy { f.regions[it.first]?.order ?: 99 }
                groups.forEachIndexed { gi, (code, list) ->
                    if (gi > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = cs.outlineVariant)
                    val reg = f.regions[code]
                    Text(
                        "${(if (fr) reg?.fr else reg?.en) ?: code} · ${list.size}",
                        style = MaterialTheme.typography.titleSmall, color = cs.primary,
                    )
                    var open by rememberSaveable(f.name, code) { mutableStateOf(false) }
                    val shown = if (open || list.size <= 6) list else list.take(6)
                    shown.forEach { UsageRow(it, fr) }
                    if (list.size > 6) {
                        TextButton(onClick = { open = !open }) {
                            Text(if (open) stringResource(R.string.mt_show_less) else stringResource(R.string.mt_show_all, list.size))
                        }
                    }
                }
            }
        }
        Section(stringResource(R.string.mt_sources_title), WgIcons.Book) {
            Muted(stringResource(R.string.mt_sources_note), small = true)
        }
    }
}

@Composable
private fun Guards(guards: List<MedGuard>, fr: Boolean, food: com.worldgreen.app.domain.PartRule?) {
    val w = WgTheme.colors
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val fg = MaterialTheme.colorScheme.onErrorContainer
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Shield, null, Modifier.size(18.dp), tint = fg)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.mt_guards_title), color = fg, style = MaterialTheme.typography.titleSmall)
        }
        if (guards.isEmpty()) {
            Text(stringResource(R.string.mt_guards_none), color = fg, style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        guards.groupBy { it.kind }.toSortedMap().forEach { (kind, list) ->
            Text(stringResource(guardTitle(kind)), color = fg, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
            if (kind == 1) {
                Text(stringResource(R.string.mt_guard_tox_note), color = fg.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic)
                if (food != null) {
                    food.eaten?.let { Text(it.of(fr), color = fg, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold) }
                    Text(stringResource(R.string.sfty_guard_note), color = fg, style = MaterialTheme.typography.bodySmall)
                    if (food.common) food.sources.firstOrNull()?.let { Text(stringResource(R.string.sfty_source, it.title(fr)), color = fg, style = MaterialTheme.typography.bodySmall) }
                }
                // Signaux Duke : un libellé par ligne, avec pays et source.
                list.forEach { g ->
                    val label = if (fr) g.textFr ?: g.text else g.text
                    Column(Modifier.padding(start = 6.dp)) {
                        Text("• " + label + (g.country?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""), color = fg, style = MaterialTheme.typography.bodyMedium)
                        SourceLink(g.source, fg)
                    }
                }
            } else {
                list.forEach { g ->
                    if (g.lang == "en" && fr) Text(stringResource(R.string.mt_original_en), color = fg.copy(alpha = .8f), style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic)
                    Text(g.text, color = fg, style = MaterialTheme.typography.bodySmall)
                    SourceLink(g.source, fg)
                }
            }
        }
        Spacer(Modifier.size(2.dp))
        Text(stringResource(R.string.mt_guards_partial), color = fg.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall)
    }
}

private fun guardTitle(kind: Int): Int = when (kind) {
    1 -> R.string.mt_guard_1
    2 -> R.string.mt_guard_2
    3 -> R.string.mt_guard_3
    4 -> R.string.mt_guard_4
    else -> R.string.mt_guard_5
}

@Composable
private fun Research(r: MedResearch) {
    val uri = LocalUriHandler.current
    Column {
        Text(stringResource(R.string.mt_research_title), style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.size(4.dp))
        ResearchBadge(r)
        if (r.level >= 0) {
            Muted(stringResource(R.string.mt_research_note, r.date ?: "—"), Modifier.padding(top = 4.dp), small = true)
            TextButton(onClick = { uri.openUri(r.pubmedUrl) }) { Text(stringResource(R.string.mt_open_pubmed), fontSize = 13.sp) }
        }
    }
}

@Composable
fun ResearchBadge(r: MedResearch, small: Boolean = false) {
    val w = WgTheme.colors
    val cs = MaterialTheme.colorScheme
    when (r.level) {
        2 -> Pill(stringResource(R.string.mt_research_2, r.trials ?: 0), w.okBg, w.okFg, icon = WgIcons.Check, small = small)
        1 -> Pill(stringResource(R.string.mt_research_1, r.lab ?: 0), w.labBg, w.labFg, icon = WgIcons.Info, small = small)
        0 -> Pill(stringResource(R.string.mt_research_0), cs.surfaceContainerHigh, cs.onSurfaceVariant, small = small)
        else -> Pill(stringResource(R.string.mt_research_m1), cs.surfaceContainerHigh, cs.onSurfaceVariant, small = small)
    }
}

@Composable
fun LevelBadge(level: Int, small: Boolean = true) {
    val w = WgTheme.colors
    val cs = MaterialTheme.colorScheme
    when (level) {
        2 -> Pill(stringResource(R.string.mt_level_2), w.okBg, w.okFg, small = small)
        1 -> Pill(stringResource(R.string.mt_level_1), w.labBg, w.labFg, small = small)
        else -> Pill(stringResource(R.string.mt_level_0), cs.surfaceContainerHigh, cs.onSurfaceVariant, small = small)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageRow(u: MedUsage, fr: Boolean) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(indicationLabel(u.indicationEn, u.indicationFr, fr), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface,
                modifier = Modifier.align(Alignment.CenterVertically))
            LevelBadge(u.level)
        }
        val facts = buildList {
            u.country?.takeIf { it.isNotBlank() && u.region != "EMA" }?.let { add(it) }
            u.localName?.let { add(stringResource(R.string.mt_local_name, it)) }
            u.part?.let { add(stringResource(R.string.mt_part, it)) }
            u.prep?.let { add(stringResource(R.string.mt_prep, it)) }
            u.origName?.let { add(stringResource(R.string.mt_as_name, it)) }
        }
        if (facts.isNotEmpty()) Muted(facts.joinToString(" · "), small = true)
        u.detail?.let {
            Text(
                (if (fr) stringResource(R.string.mt_detail_en) + " " else "") + it,
                style = MaterialTheme.typography.bodySmall, color = cs.onSurface, modifier = Modifier.padding(top = 2.dp),
            )
        }
        SourceLink(u.source, cs.primary)
    }
}

@Composable
fun indicationLabel(en: String, frLabel: String?, fr: Boolean): String =
    if (fr) frLabel ?: "$en (${stringResource(R.string.mt_label_en)})" else en

@Composable
private fun SourceLink(s: MedSource, color: Color) {
    val uri = LocalUriHandler.current
    val url = safeUrl(s.url)
    val text = if (s.isEma) "${s.title} — EMA/HMPC" + (s.year?.let { ", $it" } ?: "")
    else "Duke/USDA-ARS (${s.license}) — " + s.title
    Text(
        stringResource(R.string.mt_source_prefix) + " " + text,
        style = MaterialTheme.typography.bodySmall, color = color, maxLines = 3,
        modifier = Modifier.fillMaxWidth().clickable(enabled = url != null) { url?.let(uri::openUri) }.padding(vertical = 2.dp),
    )
}
