package com.worldgreen.app.ui.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.ui.components.FoodPhoto
import com.worldgreen.app.ui.food.LinkCard
import com.worldgreen.app.domain.Evidence
import com.worldgreen.app.domain.LawClass
import com.worldgreen.app.domain.NUTRIENTS
import com.worldgreen.app.domain.evidenceOf
import com.worldgreen.app.domain.hasNutrition
import com.worldgreen.app.domain.isProtected
import com.worldgreen.app.domain.lawClass
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.components.hasAny
import com.worldgreen.app.ui.components.hostOf
import com.worldgreen.app.ui.components.linkified
import com.worldgreen.app.ui.components.safeUrl
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/* ----------------------------- Identité ----------------------------- */

private enum class Tone { OK, WARN, ERR, NEUTRAL }

private val UICN = mapOf(
    "LC" to (R.string.uicn_lc to Tone.OK), "NT" to (R.string.uicn_nt to Tone.WARN),
    "VU" to (R.string.uicn_vu to Tone.WARN), "EN" to (R.string.uicn_en to Tone.ERR),
    "CR" to (R.string.uicn_cr to Tone.ERR), "EW" to (R.string.uicn_ew to Tone.ERR),
    "EX" to (R.string.uicn_ex to Tone.ERR), "DD" to (R.string.uicn_dd to Tone.NEUTRAL),
    "NE" to (R.string.uicn_ne to Tone.NEUTRAL),
)

@Composable
private fun toneColors(t: Tone): Pair<Color, Color> {
    val cs = MaterialTheme.colorScheme; val wg = WgTheme.colors
    return when (t) {
        Tone.OK -> wg.okBg to wg.okFg
        Tone.WARN -> wg.warnBg to wg.warnFg
        Tone.ERR -> cs.errorContainer to cs.onErrorContainer
        Tone.NEUTRAL -> cs.surfaceContainerHigh to cs.onSurfaceVariant
    }
}

@Composable
private fun NotDocumented() = Muted(stringResource(R.string.not_documented))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaneIdentity(item: PlantItem, onReportHarm: () -> Unit = {}) {
    val p = item.plante
    val cs = MaterialTheme.colorScheme
    Section(stringResource(R.string.sec_description), WgIcons.Info) {
        if (p.descriptionCourte.isNullOrBlank()) NotDocumented() else Text(p.descriptionCourte.trim(), style = MaterialTheme.typography.bodyMedium)
    }
    val unknownZone = stringResource(R.string.zone_unknown)
    val zones = p.nomsLocaux.filter { !it.nom.isNullOrBlank() }
        .groupBy { it.zone?.takeIf { z -> z.isNotBlank() } ?: unknownZone }
    Section(stringResource(R.string.sec_local_names), WgIcons.Pin) {
        if (zones.isEmpty()) NotDocumented()
        zones.forEach { (zone, names) ->
            Text(zone, fontWeight = FontWeight.Medium, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                names.forEach { n ->
                    // Un seul texte : à la ligne entre les mots, même avec une grande police.
                    Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            append(n.nom!!.trim())
                            n.langue?.takeIf { it.isNotBlank() }?.let {
                                pushStyle(androidx.compose.ui.text.SpanStyle(color = cs.onSurfaceVariant, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
                                append(" · $it"); pop()
                            }
                        },
                        fontSize = 13.5.sp,
                        modifier = Modifier.background(cs.surfaceContainerHigh, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
    val syn = p.synonymes.map { it.trim() }.filter { it.isNotEmpty() }
    if (syn.isNotEmpty()) Section(stringResource(R.string.sec_synonyms), WgIcons.Book) {
        Text(syn.joinToString(" · "), style = ScientificStyle.copy(fontSize = 14.sp))
    }
    val rep = listOf(
        stringResource(R.string.kv_origin) to p.repartition?.origine,
        stringResource(R.string.kv_introduced) to p.repartition?.introduite,
        stringResource(R.string.kv_cultivated) to p.repartition?.cultivee,
    )
    Section(stringResource(R.string.sec_distribution), WgIcons.Map) { if (hasAny(rep)) KeyValues(rep) else NotDocumented() }
    com.worldgreen.app.ui.map.PlantMapCard(p.nomScientifique, p.synonymes)
    val dec = listOf(
        stringResource(R.string.kv_described_by) to p.decouverte?.auteur,
        stringResource(R.string.kv_year) to p.decouverte?.annee?.toString(),
        stringResource(R.string.kv_type_locality) to p.decouverte?.lieuType,
    )
    Section(stringResource(R.string.sec_discovery), WgIcons.History) { if (hasAny(dec)) KeyValues(dec) else NotDocumented() }
    Section(stringResource(R.string.sec_conservation), WgIcons.Shield) {
        val code = p.conservation?.statutUicn?.trim()?.uppercase().orEmpty()
        val u = UICN[code]
        if (code.isEmpty()) Muted(stringResource(R.string.uicn_missing)) else Row(verticalAlignment = Alignment.CenterVertically) {
            val (bg, fg) = toneColors(u?.second ?: Tone.NEUTRAL)
            Text(code, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = fg,
                modifier = Modifier.background(bg, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
            Spacer(Modifier.width(8.dp))
            Text(u?.let { stringResource(it.first) }.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            Muted(" · " + stringResource(R.string.uicn_red_list), small = true)
        }
        if (p.conservation?.planteRare == true) Muted(stringResource(R.string.rare_blurred_note), Modifier.padding(top = 8.dp))
        if (isProtected(p)) {
            Muted(stringResource(R.string.harm_witness), Modifier.padding(top = 10.dp))
            HarmButton(onReportHarm, Modifier.padding(top = 12.dp))
        }
    }
    val ua = p.usagesAlimentaires.map { it.trim() }.filter { it.isNotEmpty() }
    if (ua.isNotEmpty()) Section(stringResource(R.string.sec_food_uses), WgIcons.Eat) {
        ua.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp)) }
    }
}

/* ----------------------------- Nutrition ----------------------------- */

private val NUTRIENT_LABELS = mapOf(
    "energie_kcal" to R.string.nut_energy, "proteines_g" to R.string.nut_protein, "lipides_g" to R.string.nut_fat,
    "glucides_g" to R.string.nut_carbs, "fibres_g" to R.string.nut_fiber, "calcium_mg" to R.string.nut_calcium,
    "fer_mg" to R.string.nut_iron, "magnesium_mg" to R.string.nut_magnesium, "potassium_mg" to R.string.nut_potassium,
    "vitamine_c_mg" to R.string.nut_vitc, "vitamine_a_ug" to R.string.nut_vita,
)

/** Bouton « Signaler une atteinte » (contour rouge, prototype .btn.dangero) : fiche (Conservation) et carte. */
@Composable
fun HarmButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        border = BorderStroke(1.dp, cs.error),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
    ) {
        Icon(WgIcons.Flag, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.harm_button))
    }
}

@Composable
fun PaneNutrition(item: PlantItem, food: FoodItem? = null, onOpenFood: (String) -> Unit = {}) {
    val p = item.plante
    // Lien vers la fiche aliment correspondante (id_fiche_plante), comme le prototype (foodLink).
    if (food != null) {
        LinkCard(stringResource(R.string.plant_view_food), food.name, food.aliment.etat, onClick = { onOpenFood(food.id) }) {
            FoodPhoto(food, Modifier.fillMaxSize())
        }
    }
    if (!hasNutrition(p)) {
        EmptyState(WgIcons.Eat, stringResource(R.string.nut_none_title), stringResource(R.string.nut_none_msg)); return
    }
    val n = p.nutrition!!
    val fmt = remember { NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 1 } }
    val sub = listOfNotNull(n.partie?.takeIf { it.isNotBlank() }, n.etat?.takeIf { it.isNotBlank() }).joinToString(", ")
    val cs = MaterialTheme.colorScheme
    Section(stringResource(R.string.nut_per100) + if (sub.isNotEmpty()) " — $sub" else "", WgIcons.Eat) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(stringResource(R.string.nut_col_nutrient), Modifier.weight(1.5f), fontSize = 12.sp, color = cs.onSurfaceVariant)
            Text(stringResource(R.string.nut_col_amount), Modifier.weight(1f), fontSize = 12.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.End)
            Text(stringResource(R.string.nut_col_ri), Modifier.weight(1.1f).padding(start = 10.dp), fontSize = 12.sp, lineHeight = 15.sp, color = cs.onSurfaceVariant)
        }
        var k = 0
        NUTRIENTS.forEach { ref ->
            val v = n.pour100g[ref.key]
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(NUTRIENT_LABELS.getValue(ref.key)), Modifier.weight(1.5f), fontSize = 14.sp)
                Text(
                    if (v == null) "—" else "${fmt.format(v)} ${ref.unit}",
                    Modifier.weight(1f), fontSize = 14.sp, textAlign = TextAlign.End,
                    color = if (v == null) cs.onSurfaceVariant else cs.onSurface,
                    fontWeight = if (v == null) FontWeight.Normal else FontWeight.Medium,
                )
                Row(Modifier.weight(1.1f).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (v != null) {
                        val target = (v / ref.reference).toFloat().coerceIn(.02f, 1f)
                        NutrientBar(target, k++, Modifier.weight(1f))
                        Text("${(v / ref.reference * 100).roundToInt()} %", fontSize = 12.sp, color = cs.onSurfaceVariant,
                            modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
                    }
                }
            }
        }
        Muted(stringResource(R.string.nut_bars_note), Modifier.padding(top = 10.dp), small = true)
    }
    n.source?.takeIf { it.isNotBlank() }?.let {
        Section(stringResource(R.string.sec_source), WgIcons.Book) {
            Text(linkified(it), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun NutrientBar(target: Float, index: Int, modifier: Modifier) {
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val f by animateFloatAsState(
        if (go) target else 0f,
        tween(700, delayMillis = 120 + index * 40, easing = Motion.EmphasizedDecelerate),
        label = "bar",
    )
    Box(modifier.height(8.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(4.dp))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)))
    }
}

/* ----------------------------- Chimie ----------------------------- */

@Composable
fun PaneChemistry(item: PlantItem) {
    val mols = item.plante.chimie.filter { !it.molecule.isNullOrBlank() }
    // Base chimique ouverte (Dr Duke, LOTUS, PubChem) pour la même espèce.
    item.plante.nomScientifique?.takeIf { it.isNotBlank() }?.let { com.worldgreen.app.ui.chimie.ChimieSectionForName(it) }
    if (mols.isEmpty()) { EmptyState(WgIcons.Info, stringResource(R.string.chem_none_title), stringResource(R.string.chem_none_msg)); return }
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Muted(androidx.compose.ui.res.pluralStringResource(R.plurals.chem_count, mols.size, mols.size), Modifier.padding(bottom = 12.dp))
    mols.forEach { m ->
        Section(null, null) {
            Row {
                Box(Modifier.size(40.dp).background(cs.tertiaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    Icon(WgIcons.Layers, null, Modifier.size(22.dp), tint = cs.onTertiaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(m.molecule!!.trim(), style = MaterialTheme.typography.titleSmall)
                    m.classe?.takeIf { it.isNotBlank() }?.let {
                        Pill(it, cs.tertiaryContainer, cs.onTertiaryContainer, Modifier.padding(top = 4.dp, bottom = 6.dp), small = true)
                    }
                    if (m.actionConnue.isNullOrBlank()) Muted(stringResource(R.string.chem_action_unknown))
                    else Text(m.actionConnue.trim(), fontSize = 14.sp)
                    m.pubchemCid?.takeIf { it > 0 }?.let { cid ->
                        LinkRow(stringResource(R.string.chem_pubchem, cid)) { uri.openUri("https://pubchem.ncbi.nlm.nih.gov/compound/$cid") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LinkRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.padding(top = 6.dp).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(WgIcons.Open, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(text, color = MaterialTheme.colorScheme.primary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
    }
}

/* ----------------------------- Médecine traditionnelle ----------------------------- */

@Composable
private fun evidenceStyle(e: Evidence): Triple<Int, Color, Color> {
    val cs = MaterialTheme.colorScheme; val wg = WgTheme.colors
    return when (e) {
        Evidence.TRADITIONNEL -> Triple(R.string.ev_trad, wg.warnBg, wg.warnFg)
        Evidence.LABORATOIRE -> Triple(R.string.ev_lab, wg.labBg, wg.labFg)
        Evidence.ESSAIS_HUMAINS -> Triple(R.string.ev_human, wg.okBg, wg.okFg)
        Evidence.INCONNU -> Triple(R.string.ev_unknown, cs.surfaceContainerHigh, cs.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PaneMedicine(item: PlantItem) {
    val p = item.plante
    val cs = MaterialTheme.colorScheme
    // 1) Bandeau sécurité TOUJOURS en tête (règle métier)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 14.dp)
            .background(cs.errorContainer, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Icon(WgIcons.Warn, null, Modifier.size(20.dp), tint = cs.onErrorContainer)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.safety_title), style = MaterialTheme.typography.titleSmall, color = cs.onErrorContainer)
        }
        val s = p.securite
        val rows = listOf(
            stringResource(R.string.kv_toxicity) to s?.toxicite,
            stringResource(R.string.kv_risky_parts) to s?.partiesDangereuses,
            stringResource(R.string.kv_interactions) to s?.interactions,
            stringResource(R.string.kv_contraindications) to s?.contreIndications,
        )
        if (hasAny(rows)) KeyValues(rows, fg = cs.onErrorContainer)
        else Text(stringResource(R.string.safety_none), fontSize = 14.sp, color = cs.onErrorContainer)
        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth()
                .background(cs.onErrorContainer.copy(alpha = .08f), RoundedCornerShape(10.dp)).padding(10.dp),
        ) {
            Icon(WgIcons.Info, null, Modifier.size(18.dp), tint = cs.onErrorContainer)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.safety_remind), fontSize = 13.sp, color = cs.onErrorContainer)
        }
    }
    // 2) Légende des niveaux de preuve
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 12.dp)) {
        listOf(Evidence.TRADITIONNEL, Evidence.LABORATOIRE, Evidence.ESSAIS_HUMAINS).forEach {
            val (l, bg, fg) = evidenceStyle(it); Pill(stringResource(l), bg, fg, leadingDot = true)
        }
    }
    // 3) Usages (jamais de posologie : non présente dans les données, par construction)
    val uses = p.medecineTraditionnelle.filter { !it.usage.isNullOrBlank() }
    if (uses.isEmpty()) { EmptyState(WgIcons.Med, null, stringResource(R.string.med_none)); return }
    uses.forEach { u ->
        Section(null, null) {
            val (l, bg, fg) = evidenceStyle(evidenceOf(u.niveauPreuve))
            Row(verticalAlignment = Alignment.Top) {
                Text(u.usage!!.trim(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Pill(stringResource(l), bg, fg, leadingDot = true)
            }
            val sub = listOfNotNull(
                u.culture?.takeIf { it.isNotBlank() },
                u.partie?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.med_part, it) },
                u.preparation?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (sub.isNotEmpty()) Muted(sub, Modifier.padding(top = 4.dp), small = true)
            u.commentaireScience?.takeIf { it.isNotBlank() }?.let {
                Text(
                    buildScience(stringResource(R.string.med_science), it),
                    fontSize = 13.5.sp, lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                        .background(cs.surfaceContainerHigh, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            u.source?.takeIf { it.isNotBlank() }?.let {
                Text(linkified(stringResource(R.string.source_prefix, it)), fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

private fun buildScience(label: String, text: String) = androidx.compose.ui.text.buildAnnotatedString {
    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Medium)); append("$label "); pop(); append(text)
}

/* ----------------------------- Légal ----------------------------- */

@Composable
fun PaneLegal(item: PlantItem, onReport: (Int) -> Unit) {
    val laws = item.plante.statutLegal.withIndex().filter { !it.value.pays.isNullOrBlank() }
    if (laws.isEmpty()) { EmptyState(WgIcons.Gavel, stringResource(R.string.law_none_title), stringResource(R.string.law_none_msg)); return }
    val cs = MaterialTheme.colorScheme; val wg = WgTheme.colors
    val uri = LocalUriHandler.current
    Muted(stringResource(R.string.law_intro), Modifier.padding(bottom = 12.dp))
    laws.forEach { (i, l) ->
        val cls = lawClass(l.statut)
        val (bg, fg) = when (cls) {
            LawClass.BAN -> cs.errorContainer to cs.onErrorContainer
            LawClass.REG -> wg.warnBg to wg.warnFg
            LawClass.FREE -> wg.okBg to wg.okFg
            LawClass.UNK -> cs.surfaceContainerHigh to cs.onSurfaceVariant
        }
        Section(null, null) {
            Row {
                CircleLetters(l.pays!!.trim().take(2).uppercase())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.pays.trim(), style = MaterialTheme.typography.titleSmall)
                    val st = l.statut?.takeIf { it.isNotBlank() } ?: stringResource(R.string.law_unknown)
                    Text(
                        (if (cls == LawClass.BAN) "⛔ " else "") + st,
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = fg,
                        modifier = Modifier.padding(top = 2.dp, bottom = 6.dp).background(bg, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                    l.detail?.takeIf { it.isNotBlank() }?.let { Text(it.trim(), fontSize = 14.sp) }
                    safeUrl(l.source)?.let { url -> LinkRow(stringResource(R.string.law_reference)) { uri.openUri(url) } }
                    if (cls == LawClass.BAN) {
                        Button(
                            onClick = { onReport(i) },
                            colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                            modifier = Modifier.padding(top = 10.dp),
                        ) {
                            Icon(WgIcons.Flag, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.law_report))
                        }
                    }
                }
            }
        }
    }
}

/* ----------------------------- Sources ----------------------------- */

@Composable
fun PaneSources(item: PlantItem) {
    val uri = LocalUriHandler.current
    val cs = MaterialTheme.colorScheme
    item.credit?.let { c ->
        Section(stringResource(R.string.sec_photo_credits), WgIcons.Camera) {
            val url = safeUrl(c.urlPhoto)
            Row(
                Modifier.fillMaxWidth().clickable(enabled = url != null) { url?.let(uri::openUri) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(WgIcons.Camera, null, Modifier.size(20.dp), tint = cs.primary)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(stringResource(R.string.photo_credit_long, item.name, c.photographe.orEmpty()), fontSize = 14.sp)
                    Text(listOfNotNull(c.licence?.takeIf { it.isNotBlank() }, "Wikimedia Commons").joinToString(" · "),
                        fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
            }
        }
    }
    val sources = item.plante.sources.mapNotNull { s -> safeUrl(s.url)?.let { s.titre to it } }
    if (sources.isEmpty()) { EmptyState(WgIcons.Book, null, stringResource(R.string.src_none)); return }
    Section(null, null) {
        sources.forEach { (title, url) ->
            Row(
                Modifier.fillMaxWidth().clickable { uri.openUri(url) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(WgIcons.Open, null, Modifier.size(18.dp), tint = cs.primary)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(title?.takeIf { it.isNotBlank() } ?: url, fontSize = 14.sp)
                    Text(hostOf(url), fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
            }
        }
    }
    Muted(stringResource(R.string.src_note), small = true)
}
