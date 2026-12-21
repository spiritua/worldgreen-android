package com.worldgreen.app.ui.chimie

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.worldgreen.app.ui.appContainer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.chimie.ChimieRef
import com.worldgreen.app.data.chimie.ChimieRepository
import com.worldgreen.app.data.chimie.PlantCompound
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.icons.WgIcons
import kotlinx.serialization.Serializable

/** Écran molécule (pilier Chimie). */
@Serializable data class MoleculeRoute(val id: Long)

/** Ouverture de l'écran molécule, fournie une fois par la navigation (WorldGreenNavHost). */
val LocalOpenCompound = staticCompositionLocalOf<(Long) -> Unit> { {} }

/**
 * Section « Chimie » pour un nom scientifique quelconque (fiche complète) : le nom est d'abord ramené au nom
 * accepté du catalogue WCVP (synonymes compris), clé de la base chimique.
 */
@Composable
fun ChimieSectionForName(scientificName: String, modifier: Modifier = Modifier) {
    val catalogue = appContainer().catalogue
    var accepted by remember(scientificName) { mutableStateOf<String?>(null) }
    LaunchedEffect(scientificName) {
        catalogue.prepare()
        accepted = catalogue.idOfName(scientificName)?.let { catalogue.species(it)?.name }
            ?: scientificName.trim().split(Regex("\\s+")).take(2).joinToString(" ")
    }
    accepted?.let { ChimieSection(it, LocalOpenCompound.current, modifier) }
}

private const val PAGE = 25

/**
 * Section « Chimie » d'une fiche d'espèce : composés connus (Dr Duke, LOTUS), classe, partie, activités, source.
 * [plantName] = nom scientifique accepté (WCVP), clé de la base chimique.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChimieSection(plantName: String, onOpenCompound: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { ChimieRepository.get(context) }
    val fr = LocalConfiguration.current.locales[0].language != "en"
    var list by remember(plantName) { mutableStateOf<List<PlantCompound>?>(null) }
    var acts by remember(plantName) { mutableStateOf<Map<Long, List<Pair<String, Boolean>>>>(emptyMap()) }
    var refs by remember(plantName) { mutableStateOf<Map<Long, ChimieRef>>(emptyMap()) }
    var shown by rememberSaveable(plantName) { mutableIntStateOf(PAGE) }
    LaunchedEffect(plantName) { list = repo.compoundsOf(plantName) }
    LaunchedEffect(list, shown) {
        val page = list?.take(shown).orEmpty()
        val needA = page.map { it.id }.filter { it !in acts }
        if (needA.isNotEmpty()) acts = acts + repo.activityNames(needA).let { m -> needA.associateWith { m[it].orEmpty() } }
        val needR = page.flatMap { it.refIds.take(3) }.filter { it !in refs }
        if (needR.isNotEmpty()) refs = refs + repo.refs(needR)
    }
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Section(stringResource(R.string.chimie_title), WgIcons.Layers, modifier) {
        val l = list
        when {
            l == null -> Muted(stringResource(if (repo.available == false) R.string.chimie_unavailable else R.string.chimie_loading), small = true)
            l.isEmpty() -> Muted(stringResource(if (repo.available == false) R.string.chimie_unavailable else R.string.chimie_none), small = true)
            else -> {
                val tox = l.count { it.toxic }
                Text(pluralStringResource(R.plurals.chimie_count, l.size, l.size), style = MaterialTheme.typography.bodyMedium)
                if (tox > 0) {
                    Text(
                        pluralStringResource(R.plurals.chimie_toxic_count, tox, tox), style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                    )
                }
                Muted(stringResource(R.string.chimie_notice), Modifier.padding(top = 4.dp, bottom = 6.dp), small = true)
                l.take(shown).forEachIndexed { i, c ->
                    if (i > 0) HorizontalDivider(color = cs.outlineVariant.copy(alpha = .6f))
                    CompoundRow(c, acts[c.id].orEmpty(), c.refIds.take(3).mapNotNull { refs[it] }, c.refIds.size, fr,
                        onClick = { onOpenCompound(c.id) }, onRef = { it.url?.let(uri::openUri) })
                }
                if (l.size > shown) {
                    TextButton(onClick = { shown += 50 }) {
                        Text(stringResource(R.string.chimie_show_more, minOf(50, l.size - shown)))
                    }
                }
                ChimieSourcesNote(Modifier.padding(top = 6.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompoundRow(
    c: PlantCompound,
    acts: List<Pair<String, Boolean>>,
    refs: List<ChimieRef>,
    refCount: Int,
    fr: Boolean,
    onClick: () -> Unit,
    onRef: (ChimieRef) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                c.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = cs.primary,
                modifier = Modifier.weight(1f), maxLines = 2,
            )
            if (c.toxic) {
                Spacer(Modifier.width(6.dp))
                Pill(stringResource(R.string.chimie_toxic), cs.errorContainer, cs.onErrorContainer, icon = WgIcons.Warn, small = true)
            }
        }
        val line = listOfNotNull(
            c.formula,
            c.chemClass,
            c.parts.takeIf { it.isNotEmpty() }?.joinToString(", ") { partLabel(it, fr) },
            ppmText(c.ppmMin, c.ppmMax)?.let { stringResource(R.string.chimie_ppm, it) },
        ).joinToString(" · ")
        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        if (acts.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                acts.take(8).forEach { (a, t) ->
                    if (t) Pill(a, cs.errorContainer, cs.onErrorContainer, small = true)
                    else Pill(a, cs.surfaceContainerHigh, cs.onSurfaceVariant, small = true)
                }
                if (acts.size > 8) Pill("+${acts.size - 8}", cs.surfaceContainerHigh, cs.onSurfaceVariant, small = true)
            }
        }
        val src = c.sources.joinToString(" + ") { sourceLabel(it) }
        Text(
            stringResource(R.string.chimie_source) + " : " + src, fontSize = 11.sp, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp),
        )
        refs.forEach { r ->
            Text(
                "• " + r.label, fontSize = 11.sp, maxLines = 2,
                color = if (r.url != null) cs.primary else cs.onSurfaceVariant,
                modifier = Modifier.clickable(enabled = r.url != null) { onRef(r) },
            )
        }
        if (refCount > refs.size && refs.isNotEmpty()) Text("+${refCount - refs.size}", fontSize = 11.sp, color = cs.onSurfaceVariant)
    }
}

/** Bloc des sources et licences de la base chimique (repris de la table « sources »). */
@Composable
fun ChimieSourcesNote(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { ChimieRepository.get(context) }
    var text by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    LaunchedEffect(Unit) {
        text = repo.sources().values.sortedBy { listOf("duke", "lotus", "pubchem", "wcvp").indexOf(it.id) }
            .map { s -> "${s.title} — ${s.license}" + (s.version.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") to s.url }
    }
    val uri = LocalUriHandler.current
    if (text.isNotEmpty()) {
        Column(modifier) {
            Text(stringResource(R.string.chimie_sources_title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            text.forEach { (t, u) ->
                Text(
                    t, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = u.startsWith("https://")) { uri.openUri(u) }.padding(vertical = 2.dp),
                )
            }
        }
    }
}

fun sourceLabel(id: String): String = when (id) {
    "duke" -> "Dr Duke (USDA)"
    "lotus" -> "LOTUS"
    "pubchem" -> "PubChem"
    "wcvp" -> "WCVP"
    else -> id
}

fun ppmText(lo: Double?, hi: Double?): String? {
    fun f(x: Double) = if (x >= 100) "%,.0f".format(x) else "%.3g".format(x)
    return when {
        lo == null && hi == null -> null
        lo != null && hi != null && hi > lo -> "${f(lo)}–${f(hi)}"
        else -> f(lo ?: hi!!)
    }
}

/** Noms des parties de plante (Dr Duke, anglais) traduits en français ; inconnus laissés tels quels. */
fun partLabel(en: String, fr: Boolean): String {
    if (!fr) return en
    PARTS_FR[en.lowercase()]?.let { return it }
    if (en.endsWith(" Essent. Oil")) {
        val base = PARTS_FR[en.removeSuffix(" Essent. Oil").lowercase()] ?: return en
        return "huile essentielle ($base)"
    }
    return en
}

private val PARTS_FR = mapOf(
    "anther" to "anthère", "aril" to "arille", "bud" to "bourgeon", "bark" to "écorce", "bran" to "son", "branches" to "branches",
    "bulb" to "bulbe", "cob" to "rafle", "cork" to "liège", "caryopsis" to "caryopse", "calyx" to "calice", "cotyledon" to "cotylédon",
    "leaf diffusate" to "diffusat de feuille", "shoot" to "pousse", "seed" to "graine", "pericarp" to "péricarpe", "fruit" to "fruit",
    "husk" to "enveloppe", "silk" to "soies", "leaf" to "feuille", "embryo" to "embryon", "endosperm" to "albumen",
    "essential oil" to "huile essentielle", "epidermis" to "épiderme", "root" to "racine", "stem" to "tige", "exocarp" to "exocarpe",
    "rhizome" to "rhizome", "fruit juice" to "jus de fruit", "flower" to "fleur", "gum" to "gomme", "hay" to "foin",
    "herb" to "partie aérienne", "hull husk" to "balle", "heart wood" to "bois de cœur", "hypocotyl" to "hypocotyle",
    "inflorescence" to "inflorescence", "juice" to "jus", "latex exudate" to "latex", "mesocarp" to "mésocarpe", "nodule" to "nodule",
    "seed oil" to "huile de graine", "oil" to "huile", "petiole" to "pétiole", "pith" to "moelle", "plant" to "plante entière",
    "pollen or spore" to "pollen ou spore", "protoplast" to "protoplaste", "fruit epidermis" to "épiderme du fruit",
    "root bark" to "écorce de racine", "resin, exudate, sap" to "résine, exsudat, sève", "resin" to "résine",
    "stem bark" to "écorce de tige", "seed coat" to "tégument de la graine", "silk stigma style" to "stigmate",
    "sprout seedling" to "germe, plantule", "strobilus" to "cône (strobile)", "tissue culture" to "culture de tissus", "testa" to "testa",
    "tuber epidermis" to "peau du tubercule", "trichome" to "trichome", "tuber" to "tubercule", "twig" to "rameau", "wood" to "bois",
    "leaf wax" to "cire de feuille", "wax" to "cire", "spleen" to "rate",
)
