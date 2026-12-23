package com.worldgreen.app.ui.food

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.model.PhotoCredit
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.GiLevel
import com.worldgreen.app.domain.MACROS
import com.worldgreen.app.domain.NutGroup
import com.worldgreen.app.domain.giLevel
import com.worldgreen.app.domain.hasComposition
import com.worldgreen.app.domain.portionGrams
import com.worldgreen.app.domain.value
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.FoodPhoto
import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.data.images.WebPhoto
import androidx.compose.runtime.produceState
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.components.accent
import com.worldgreen.app.ui.components.hasAny
import com.worldgreen.app.ui.components.hostOf
import com.worldgreen.app.ui.components.icon
import com.worldgreen.app.ui.components.linkified
import com.worldgreen.app.ui.components.safeUrl
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.navigation.sharedFoodPhoto
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Couleurs des macronutriments (prototype --mp, --mg, --ml). */
@Composable
internal fun macroColors(): List<Color> {
    val dark = WgTheme.colors == com.worldgreen.app.ui.theme.DarkWg
    return if (dark) listOf(Color(0xFF8EC5E6), Color(0xFFF2C36B), Color(0xFFF0998E))
    else listOf(Color(0xFF3F86B5), Color(0xFFD99A2B), Color(0xFFC9584C))
}

private fun isEnglish(): Boolean = Locale.getDefault().language == "en"

/** Crédit photo : « (fruit immature) » si le fichier Wikimedia l'indique (prototype fCredNote). */
@Composable
internal fun creditNote(c: PhotoCredit?): String =
    if (c?.fichier?.contains("unripe", ignoreCase = true) == true) stringResource(R.string.food_unripe) else ""

/** Photo en ligne d'une fiche du catalogue (même recherche que la vignette ; cache partagé). */
@Composable
private fun webFoodPhoto(f: FoodItem): WebPhoto? {
    if (f.photoAsset != null) return null
    f.photo?.let { return it }
    val repo = appContainer().photos
    val q = f.photoQuery.orEmpty()
    val p by produceState(repo.peek(PhotoRepository.Kind.FOOD, q)?.first, q) {
        if (q.length >= 2) value = repo.thumb(PhotoRepository.Kind.FOOD, q, q)
    }
    return p
}

/**
 * Fiche aliment (prototype renderFood). Aucune publicité sur cet écran.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FoodDetailScreen(id: String, onBack: () -> Unit, onOpenPlant: (String) -> Unit, onOpenFood: (String) -> Unit) {
    val c = appContainer()
    val lang = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val vm: FoodDetailViewModel = viewModel(key = "food-$id") { FoodDetailViewModel(c.plants, c.settings, c.foodCatalogue, id, lang) }
    val state by vm.state.collectAsStateWithLifecycle()
    val pro by vm.pro.collectAsStateWithLifecycle()
    var portion by rememberSaveable { mutableStateOf(false) }
    var compare by rememberSaveable { mutableStateOf(false) }
    // Table choisie quand l'aliment figure dans plusieurs sources : ses valeurs seulement, jamais un mélange.
    var source by rememberSaveable(id) { mutableStateOf(id) }
    val f = state.variants.firstOrNull { it.id == source } ?: state.food
    val cs = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "hero") { FoodHero(id, f, canCompare = state.all.size >= 2, onBack = onBack, onCompare = { compare = true }) }
            if (f == null) {
                if (!state.loading) item(key = "missing") { EmptyState(WgIcons.Eat, null, stringResource(R.string.food_missing)) }
                return@LazyColumn
            }
            item(key = "head") { FoodHead(f, state.variants) { source = it } }
            item(key = "body") {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp)) {
                    FoodBody(f, state.variants, state.plant, portion, { portion = it }, pro, vm::setPro, onOpenPlant)
                }
            }
        }
    }
    if (compare && f != null) {
        CompareSheet(state.all, preselect = f.id, onDismiss = { compare = false })
    }
}

@Composable
private fun FoodHero(id: String, f: FoodItem?, canCompare: Boolean, onBack: () -> Unit, onCompare: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Box(Modifier.fillMaxWidth().height(240.dp)) {
        if (f != null) {
            FoodPhoto(
                f, Modifier.fillMaxSize().sharedFoodPhoto(id), big = true,
                contentDescription = stringResource(R.string.cd_photo_of, f.name),
            )
            if (f.isCatalogue) {
                webFoodPhoto(f)?.let { p ->
                    Text(
                        stringResource(R.string.cat_photo_credit, p.credit), fontSize = 10.5.sp, color = Color.White, maxLines = 2,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                            .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(6.dp))
                            .clickable(enabled = safeUrl(p.pageUrl) != null) { safeUrl(p.pageUrl)?.let(uri::openUri) }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            f.credit?.let { cr ->
                val txt = stringResource(R.string.photo_credit_short, cr.photographe.orEmpty(), cr.licence.orEmpty()) + creditNote(cr)
                Text(
                    txt, fontSize = 10.5.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                        .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(6.dp))
                        .clickable(enabled = safeUrl(cr.urlPhoto) != null) { safeUrl(cr.urlPhoto)?.let(uri::openUri) }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        } else {
            Box(Modifier.fillMaxSize().background(cs.surfaceContainerHigh).sharedFoodPhoto(id))
        }
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val btnColors = IconButtonDefaults.iconButtonColors(containerColor = cs.surface.copy(alpha = .8f), contentColor = cs.onSurface)
            IconButton(onClick = onBack, colors = btnColors) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
            if (f != null && canCompare) {
                Surface(
                    onClick = onCompare,
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surface.copy(alpha = .86f),
                    contentColor = cs.onSurface,
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(WgIcons.Compare, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.food_tool_compare), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodHead(f: FoodItem, variants: List<FoodItem>, onSource: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val a = f.aliment
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp)) {
        Text(f.name, style = MaterialTheme.typography.headlineMedium)
        f.originalName?.let {
            Text(stringResource(R.string.food_original_name, it), fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
        val sci = a.plante?.nomScientifique?.trim().orEmpty()
        if (sci.isNotEmpty()) {
            Row(Modifier.padding(top = 4.dp)) {
                Text(sci, style = ScientificStyle.copy(fontSize = 16.sp), color = cs.onSurface)
                a.plante?.partie?.takeIf { it.isNotBlank() }?.let {
                    Text(" · ${it.trim()}", fontSize = 15.sp, color = cs.onSurfaceVariant)
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 10.dp),
        ) {
            val accent = f.cat.accent()
            Row(
                Modifier.background(lerp(cs.surface, accent, .18f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(f.cat.icon(), null, Modifier.size(15.dp), tint = accent)
                Spacer(Modifier.width(4.dp))
                Text(catLabel(f.cat), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = cs.onSurface)
            }
            a.etat?.takeIf { it.isNotBlank() }?.let {
                Row(
                    Modifier.background(cs.surfaceContainerHigh, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(WgIcons.Leaf, null, Modifier.size(15.dp), tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(it.trim(), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = cs.onSurfaceVariant)
                }
            }
        }
        if (variants.size > 1) {
            Text(
                stringResource(R.string.food_pick_source), style = MaterialTheme.typography.labelLarge, color = cs.onSurface,
                modifier = Modifier.padding(top = 14.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val seen = variants.groupingBy { it.origin }.eachCount()
                variants.forEach { v ->
                    val on = v.id == f.id
                    // Deux fiches de la même table : le code les distingue.
                    val code = if ((seen[v.origin] ?: 0) > 1) " · " + v.id.substringAfterLast('-') else ""
                    FilterChip(
                        selected = on, onClick = { onSource(v.id) }, label = { Text(originLabel(v.origin) + code) },
                        leadingIcon = if (on) ({ Icon(WgIcons.Check, null, Modifier.size(18.dp)) }) else null,
                        shape = RoundedCornerShape(8.dp),
                    )
                }
            }
            Muted(stringResource(R.string.food_pick_source_note), small = true)
        }
    }
}

/** Bandeau « contenu en français uniquement » (interface en anglais). */
@Composable
internal fun FrenchOnlyNote(text: String) {
    if (!isEnglish()) return
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(bottom = 14.dp).background(cs.tertiaryContainer, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(WgIcons.Info, null, Modifier.size(16.dp), tint = cs.onTertiaryContainer)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.5.sp, color = cs.onTertiaryContainer)
    }
}

/** Carte-lien vers une autre fiche (plante <-> aliment), prototype .linkcard. */
@Composable
internal fun LinkCard(kicker: String, name: String, sub: String?, onClick: () -> Unit, thumb: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))) { thumb() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(kicker.uppercase(), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .4.sp, color = cs.primary)
                Text(name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!sub.isNullOrBlank()) {
                    Text(sub, style = ScientificStyle.copy(fontSize = 12.5.sp), color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Icon(WgIcons.Back, null, Modifier.size(22.dp).graphicsLayer { rotationZ = 180f }, tint = cs.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.FoodBody(
    f: FoodItem,
    variants: List<FoodItem>,
    plant: PlantItem?,
    portion: Boolean,
    onPortion: (Boolean) -> Unit,
    pro: Boolean,
    onPro: (Boolean) -> Unit,
    onOpenPlant: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val wg = WgTheme.colors
    val uri = LocalUriHandler.current
    val a = f.aliment
    // Les fiches du catalogue (USDA / Ciqual) ont des libellés officiels anglais : pas de bandeau « français seulement ».
    if (!f.isCatalogue) FrenchOnlyNote(stringResource(R.string.food_fr_only))

    // Parties à risque de la plante d'où vient l'aliment.
    val c = appContainer()
    val species by androidx.compose.runtime.produceState<String?>(null, f.id) {
        value = a.plante?.nomScientifique?.trim()?.takeIf { it.isNotEmpty() } ?: c.plantNutrition.speciesOfFood(f.id)?.first
    }
    com.worldgreen.app.ui.securite.SafetyCard(com.worldgreen.app.ui.securite.rememberPartRule(species), general = false)

    // Allergènes
    val al = a.allergenes.map { it.trim() }.filter { it.isNotEmpty() }
    if (al.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).background(wg.warnBg, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Icon(WgIcons.Warn, null, Modifier.size(24.dp), tint = wg.warnFg)
            Spacer(Modifier.width(12.dp))
            Column {
                Text(stringResource(R.string.food_allergens).uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = wg.warnFg)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    al.forEach {
                        Text(
                            it, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = wg.warnFg,
                            modifier = Modifier.background(wg.warnFg.copy(alpha = .14f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }

    // Lien vers la fiche plante
    if (plant != null) {
        LinkCard(stringResource(R.string.food_view_plant), plant.name, plant.plante.nomScientifique, onClick = { onOpenPlant(plant.id) }) {
            PlantPhoto(plant.id, plant.plante.famille, Modifier.fillMaxSize())
        }
    }

    // Carte de la plante d'où vient l'aliment (ou absence de localisation connue)
    com.worldgreen.app.ui.map.FoodMapCard(f, variants)

    val grams = a.portionGrams()
    val usePortion = portion && grams != null
    val k = if (usePortion) grams!! / 100.0 else 1.0
    val basisLabel = if (usePortion) {
        listOfNotNull(a.portionCourante?.libelle?.trim()?.takeIf { it.isNotEmpty() }, "${formatFood(grams!!)} g").joinToString(" — ")
    } else "100 g"

    if (a.hasComposition()) {
        Section(stringResource(R.string.food_basis), WgIcons.Eat) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = !usePortion,
                    onClick = { onPortion(false) },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    label = { Text("100 g", maxLines = 1) },
                )
                SegmentedButton(
                    selected = usePortion,
                    onClick = { onPortion(true) },
                    enabled = grams != null,
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    label = {
                        Text(
                            stringResource(R.string.food_portion) + (grams?.let { " · ${formatFood(it)} g" } ?: ""),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
            Muted(
                if (grams != null) a.portionCourante?.libelle?.trim()?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.food_portion_typical)
                else stringResource(R.string.food_portion_none),
                Modifier.padding(top = 6.dp), small = true,
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.food_pro), fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    Muted(stringResource(R.string.food_pro_sub), small = true)
                }
                Switch(checked = pro, onCheckedChange = onPro)
            }
        }
        MacroSection(f, k, basisLabel)
        if (pro) ProTable(f, k, basisLabel) else NutritionTable(f, k, basisLabel)
    } else {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 12.dp)
                .border(BorderStroke(1.5.dp, cs.outlineVariant), RoundedCornerShape(18.dp))
                .padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(60.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                Icon(WgIcons.Eat, null, Modifier.size(32.dp), tint = cs.outline)
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.food_compo_empty_t), fontSize = 15.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.food_compo_empty_d), fontSize = 13.5.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }

    // Index glycémique
    a.indexGlycemique?.valeur?.takeIf { it.isFinite() }?.let { gv -> GiSection(gv, a.indexGlycemique?.source) }

    // Saison et origine
    val so = listOf(stringResource(R.string.food_season) to a.saison, stringResource(R.string.kv_origin) to a.origine)
    if (hasAny(so)) Section(stringResource(R.string.food_season_origin), WgIcons.Map) { KeyValues(so) }

    // Bon à savoir
    val bs = a.bonASavoir.map { it.trim() }.filter { it.isNotEmpty() }
    if (bs.isNotEmpty()) Section(stringResource(R.string.food_good_to_know), WgIcons.Info) {
        bs.forEach { Text(linkified("• $it"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 6.dp)) }
    }

    // Source des valeurs nutritionnelles
    val sc = a.sourceComposition
    val scUrl = safeUrl(sc?.url)
    val scTitle = sc?.titre?.trim().orEmpty()
    if (scTitle.isNotEmpty() || scUrl != null) Section(stringResource(R.string.food_source_values), WgIcons.Book) {
        SourceRow(scTitle.ifEmpty { scUrl.orEmpty() }, scUrl, null) { scUrl?.let(uri::openUri) }
        sc?.codeAliment?.takeIf { it.isNotBlank() }?.let {
            Text(
                stringResource(R.string.food_code, it.trim()), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (a.hasComposition()) {
            Muted(
                if (f.isCatalogue) stringResource(R.string.food_source_note_catalogue, a.etat.orEmpty()) else stringResource(R.string.food_source_note),
                Modifier.padding(top = 10.dp),
            )
        }
    }

    // Crédit photo
    f.credit?.let { cr ->
        Section(stringResource(R.string.sec_photo_credits), WgIcons.Camera) {
            val url = safeUrl(cr.urlPhoto)
            SourceRow(
                stringResource(R.string.photo_credit_long, f.name + creditNote(cr), cr.photographe.orEmpty()),
                url,
                listOfNotNull(cr.licence?.takeIf { it.isNotBlank() }, "Wikimedia Commons").joinToString(" · "),
                icon = WgIcons.Camera,
            ) { url?.let(uri::openUri) }
        }
    }

    // Crédit de la photo en ligne (fiches du catalogue)
    if (f.isCatalogue) webFoodPhoto(f)?.let { p ->
        Section(stringResource(R.string.sec_photo_credits), WgIcons.Camera) {
            val url = safeUrl(p.pageUrl)
            SourceRow(p.credit, url, null, icon = WgIcons.Camera) { url?.let(uri::openUri) }
            Muted(stringResource(R.string.food_photo_web_note, f.photoQuery.orEmpty()), Modifier.padding(top = 6.dp), small = true)
        }
    }

    // Autres sources
    val src = a.sources.filter { !it.titre.isNullOrBlank() || safeUrl(it.url) != null }
    if (src.isNotEmpty()) Section(stringResource(R.string.food_other_sources), WgIcons.Book) {
        src.forEach { s ->
            val u = safeUrl(s.url)
            SourceRow(s.titre?.takeIf { it.isNotBlank() } ?: u.orEmpty(), u, if (u == null) stringResource(R.string.food_no_link) else null) {
                u?.let(uri::openUri)
            }
        }
        if (!f.isCatalogue) Muted(stringResource(R.string.food_paraphrased), Modifier.padding(top = 8.dp), small = true)
    }
}

@Composable
private fun SourceRow(
    title: String,
    url: String?,
    sub: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(enabled = url != null, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon ?: if (url != null) WgIcons.Open else WgIcons.Book, null, Modifier.size(18.dp).padding(top = 1.dp), tint = if (url != null) cs.primary else cs.outline)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, fontSize = 14.sp, color = if (url != null) cs.onSurface else cs.onSurface)
            val s = sub ?: url?.let { hostOf(it) }
            if (!s.isNullOrBlank()) Text(s, fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
    }
}

/* ----------------------------- Macronutriments ----------------------------- */

@Composable
private fun MacroSection(f: FoodItem, k: Double, basis: String) {
    val a = f.aliment
    val colors = macroColors()
    val names = listOf(stringResource(R.string.nutf_proteines_g), stringResource(R.string.nutf_glucides_g), stringResource(R.string.nutf_lipides_g))
    val parts = MACROS.mapIndexed { i, (key, factor) ->
        val v = a.value(key)
        Triple(i, v, (v ?: 0.0) * factor)
    }
    if (parts.none { it.second != null }) return
    val tot = parts.sumOf { it.third }
    val energy = a.value("energie_kcal")
    val cs = MaterialTheme.colorScheme
    val legend = parts.joinToString(", ") { (i, _, kc) -> names[i] + " " + formatPercent(if (tot > 0) (kc / tot * 100).roundToInt() else 0) }
    val bigText = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
    Section(stringResource(R.string.food_macro_title), WgIcons.Eat) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(128.dp).semantics { contentDescription = legend }, contentAlignment = Alignment.Center) {
                val anims = remember(f.id) { List(3) { Animatable(0f) } }
                parts.forEach { (i, _, _) ->
                    LaunchedEffect(f.id, i) {
                        kotlinx.coroutines.delay(150L + i * 120L)
                        anims[i].animateTo(1f, tween(900, easing = Motion.EmphasizedDecelerate))
                    }
                }
                val track = cs.surfaceContainerHighest
                Canvas(Modifier.fillMaxSize()) {
                    // Même géométrie que le SVG du prototype : viewBox 128, rayon 50, trait 15.
                    val u = size.minDimension / 128f
                    val sw = 15f * u
                    val d = 100f * u
                    val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                    drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(sw))
                    if (tot > 0) {
                        val nz = parts.count { it.third > 0 }
                        val gapDeg = if (nz > 1) 2.865f else 0f // 2,5 unités sur un cercle de rayon 50
                        var start = -90f
                        parts.forEach { (i, _, kc) ->
                            if (kc <= 0) return@forEach
                            val sweep = (kc / tot * 360.0).toFloat()
                            val shown = max(.1f, sweep - gapDeg) * anims[i].value
                            drawArc(colors[i], start, shown, false, tl, Size(d, d), style = Stroke(sw))
                            start += sweep
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(energy?.let { formatFood(it * k) } ?: "—", fontSize = 26.sp, fontWeight = FontWeight.Medium)
                    Text("kcal", fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                parts.forEach { (i, v, kc) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(colors[i], RoundedCornerShape(3.dp)))
                        Spacer(Modifier.width(8.dp))
                        val grams = if (v != null) "${formatFood(v * k)} g" else stringResource(R.string.food_na)
                        // Grande police : la teneur passe sous le nom, qui n'est plus coupé.
                        if (bigText) Column(Modifier.weight(1f)) {
                            Text(names[i], fontSize = 13.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(grams, fontSize = 12.5.sp, lineHeight = 16.sp, color = cs.onSurfaceVariant)
                        } else {
                            Text(names[i], fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(grams, fontSize = 12.5.sp, color = cs.onSurfaceVariant)
                        }
                        Text(
                            if (tot > 0 && v != null) formatPercent((kc / tot * 100).roundToInt()) else "",
                            fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End,
                            modifier = Modifier.width(44.dp),
                        )
                    }
                }
            }
        }
        Muted(stringResource(R.string.food_macro_note, basis), Modifier.padding(top = 12.dp), small = true)
    }
}

/* ----------------------------- Tableaux ----------------------------- */

private val GROUPS = listOf(NutGroup.MACRO, NutGroup.FATTY_ACIDS, NutGroup.MINERALS, NutGroup.VITAMINS)

@Composable
private fun NutritionTable(f: FoodItem, k: Double, basis: String) {
    val a = f.aliment
    val cs = MaterialTheme.colorScheme
    // Grande police : barres plus courtes, pour que « alimentaires » ou « riboflavine » tiennent sans être coupés.
    val bigText = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f
    val riWidth = if (bigText) 74.dp else 108.dp
    Section(stringResource(R.string.food_table_title, basis), WgIcons.Eat) {
        var missing = 0
        var barIndex = 0
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Text(stringResource(R.string.nut_col_nutrient), Modifier.weight(if (bigText) 1.6f else 1.3f), fontSize = 12.sp, color = cs.onSurfaceVariant)
            Text(stringResource(R.string.nut_col_amount), Modifier.weight(1f).padding(end = 10.dp), fontSize = 12.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.End)
            Text(stringResource(R.string.food_col_ri), Modifier.width(riWidth), fontSize = 12.sp, color = cs.onSurfaceVariant)
        }
        GROUPS.forEach { g ->
            val rows = FOOD_NUTRIENTS.filter { it.group == g }
            val present = rows.filter { a.value(it.key) != null }
            missing += rows.size - present.size
            if (present.isEmpty()) return@forEach
            Text(
                groupLabel(g).uppercase(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = cs.primary,
                modifier = Modifier.padding(top = if (g == NutGroup.MACRO) 2.dp else 14.dp, bottom = 6.dp),
            )
            present.forEach { n ->
                val v = a.value(n.key)!! * k
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nutLabel(n.key), Modifier.weight(if (bigText) 1.6f else 1.3f).padding(start = if (n.sub) 14.dp else 0.dp), fontSize = 14.sp, lineHeight = 19.sp,
                        color = if (n.sub) cs.onSurfaceVariant else cs.onSurface,
                    )
                    Text(
                        "${formatFood(v)} ${n.unit}", Modifier.weight(1f).padding(end = 10.dp),
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End,
                    )
                    Row(Modifier.width(riWidth), verticalAlignment = Alignment.CenterVertically) {
                        val ri = n.ri
                        if (ri != null) {
                            RiBar((v / ri).toFloat().coerceIn(.02f, 1f), barIndex++, Modifier.width(if (bigText) 28.dp else 64.dp))
                            Text(formatRi(v, ri), fontSize = 12.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (missing > 0) {
            Muted(androidx.compose.ui.res.pluralStringResource(R.plurals.food_nd_count, missing, missing), Modifier.padding(top = 10.dp), small = true)
        }
        Muted(stringResource(R.string.food_ri_note), Modifier.padding(top = 10.dp), small = true)
    }
}

@Composable
private fun RiBar(target: Float, index: Int, modifier: Modifier) {
    var go by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { go = true }
    val f by animateFloatAsState(
        if (go) target else 0f,
        tween(700, delayMillis = 120 + index * 30, easing = Motion.EmphasizedDecelerate),
        label = "ri",
    )
    Box(modifier.height(8.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(4.dp))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)))
    }
}

/** Nombre « brut » à 4 décimales max, séparateur local (copie vers tableur, prototype fProText). */
private fun rawNumber(v: Double, decimals: Int): String {
    val s = BigDecimal(v).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    return if (isEnglish()) s else s.replace('.', ',')
}

@Composable
private fun ProTable(f: FoodItem, k: Double, basis: String) {
    val a = f.aliment
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sc = a.sourceComposition
    val hasSrc = !sc?.titre.isNullOrBlank() || safeUrl(sc?.url) != null
    val na = stringResource(R.string.food_na)

    // Texte tabulé copié dans le presse-papiers (mêmes colonnes que le prototype).
    val tab = "\t"
    val header = listOf(
        stringResource(R.string.food_pro_col_group), stringResource(R.string.nut_col_nutrient), stringResource(R.string.food_pro_col_value),
        stringResource(R.string.food_pro_col_unit), stringResource(R.string.food_pro_col_ri_full), "Source",
    ).joinToString(tab)
    val lines = mutableListOf(
        "WorldGreen — ${f.name}" + (a.etat?.takeIf { it.isNotBlank() }?.let { " (${it.trim()})" } ?: ""),
        stringResource(R.string.food_pro_basis, basis),
        header,
    )
    GROUPS.forEach { g ->
        val gl = groupLabel(g)
        FOOD_NUTRIENTS.filter { it.group == g }.forEach { n ->
            val v = a.value(n.key)
            val ri = n.ri
            lines += listOf(
                gl, nutLabel(n.key),
                if (v == null) na else rawNumber(v * k, 4),
                n.unit,
                if (v != null && ri != null) rawNumber(v * k / ri * 100, 1) else "",
                if (v != null) (sc?.codeAliment?.takeIf { it.isNotBlank() } ?: sc?.titre.orEmpty()) else "",
            ).joinToString(tab)
        }
    }
    lines += ""
    lines += "Source : " + listOfNotNull(
        sc?.titre?.takeIf { it.isNotBlank() }, safeUrl(sc?.url),
        sc?.codeAliment?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.food_code_inline, it) },
    ).joinToString(" — ")
    val text = lines.joinToString("\n")
    val copiedMsg = stringResource(R.string.food_copied)
    val failMsg = stringResource(R.string.food_copy_failed)

    Section(stringResource(R.string.food_full_table, basis), WgIcons.Book) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = {
                val ok = runCatching {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("WorldGreen — ${f.name}", text))
                }.isSuccess
                Toast.makeText(context, if (ok) copiedMsg else failMsg, Toast.LENGTH_SHORT).show()
            }) {
                Icon(WgIcons.Copy, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.food_copy))
            }
            Spacer(Modifier.width(8.dp))
            Muted(stringResource(R.string.food_copy_sub), Modifier.weight(1f), small = true)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            ProCell(stringResource(R.string.nut_col_nutrient), Modifier.weight(1.6f), header = true)
            ProCell(stringResource(R.string.food_pro_col_value), Modifier.weight(1f), header = true, end = true)
            ProCell(stringResource(R.string.food_pro_col_unit), Modifier.width(40.dp), header = true)
            ProCell(stringResource(R.string.food_pro_col_ri), Modifier.width(56.dp), header = true, end = true)
            ProCell("Src", Modifier.width(30.dp), header = true)
        }
        GROUPS.forEach { g ->
            Text(
                groupLabel(g).uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = .5.sp, color = cs.primary,
                modifier = Modifier.fillMaxWidth().background(cs.surfaceContainerHigh).padding(horizontal = 6.dp, vertical = 6.dp),
            )
            FOOD_NUTRIENTS.filter { it.group == g }.forEach { n ->
                val v = a.value(n.key)?.times(k)
                val ri = n.ri
                Column {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant))
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        ProCell(nutLabel(n.key), Modifier.weight(1.6f))
                        ProCell(v?.let { formatFood(it, pro = true) } ?: na, Modifier.weight(1f), end = true, muted = v == null, italic = v == null)
                        ProCell(n.unit, Modifier.width(40.dp), muted = true)
                        ProCell(if (v != null && ri != null) formatRiPro(v, ri) else "—", Modifier.width(56.dp), end = true, muted = v == null || ri == null)
                        ProCell(if (v != null && hasSrc) "[1]" else "", Modifier.width(30.dp), accent = true)
                    }
                }
            }
        }
        if (hasSrc) {
            Text(
                "[1] " + sc?.titre.orEmpty() + (sc?.codeAliment?.takeIf { it.isNotBlank() }?.let { " · " + stringResource(R.string.food_code_inline, it) } ?: ""),
                fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp),
            )
        }
        Muted(
            (if (f.isCatalogue) stringResource(R.string.food_pro_note_catalogue, f.aliment.etat.orEmpty()) else stringResource(R.string.food_pro_note)) +
                " " + stringResource(R.string.food_ri_note),
            Modifier.padding(top = 6.dp), small = true,
        )
    }
}

@Composable
private fun ProCell(
    text: String,
    modifier: Modifier,
    header: Boolean = false,
    end: Boolean = false,
    muted: Boolean = false,
    accent: Boolean = false,
    italic: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    Text(
        text, modifier.padding(horizontal = 4.dp),
        fontSize = if (header) 11.sp else 12.5.sp,
        fontWeight = if (header || accent) FontWeight.SemiBold else FontWeight.Normal,
        color = when { accent -> cs.primary; header || muted -> cs.onSurfaceVariant; else -> cs.onSurface },
        textAlign = when { end -> TextAlign.End; accent -> TextAlign.Center; else -> TextAlign.Start },
        fontStyle = if (italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
    )
}

/* ----------------------------- Index glycémique ----------------------------- */

@Composable
private fun GiSection(gv: Double, source: String?) {
    val cs = MaterialTheme.colorScheme
    val level = stringResource(
        when (giLevel(gv)) {
            GiLevel.LOW -> R.string.food_gi_low
            GiLevel.MEDIUM -> R.string.food_gi_medium
            GiLevel.HIGH -> R.string.food_gi_high
        },
    )
    Section(stringResource(R.string.food_gi), WgIcons.Info) {
        val frac = (min(98.0, max(2.0, gv)) / 100.0).toFloat()
        Spacer(Modifier.height(30.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val w = maxWidth
            Box(
                Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(
                    Brush.horizontalGradient(
                        0f to Color(0xFF5BB974), .55f to Color(0xFF5BB974), .55f to Color(0xFFE3A008),
                        .70f to Color(0xFFE3A008), .70f to Color(0xFFD9534F), 1f to Color(0xFFD9534F),
                    ),
                ),
            )
            // Repère : valeur + trait, centré sur la position
            Layout(
                content = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            formatFood(gv), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.surface,
                            modifier = Modifier.background(cs.onSurface, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                        Box(Modifier.padding(top = 1.dp).width(2.dp).height(18.dp).background(cs.onSurface))
                    }
                },
                modifier = Modifier.offset(y = (-28).dp),
            ) { measurables, constraints ->
                val p = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
                val total = w.roundToPx()
                layout(total, p.height) { p.place((total * frac - p.width / 2f).roundToInt(), 0) }
            }
        }
        FractionLabels(
            listOf(.275f to stringResource(R.string.food_gi_low_lbl), .625f to "56–69", .85f to stringResource(R.string.food_gi_high_lbl)),
            Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        Text(
            stringResource(R.string.food_gi_value, formatFood(gv), level), fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp),
        )
        source?.takeIf { it.isNotBlank() }?.let {
            Text(linkified(stringResource(R.string.source_prefix, it)), fontSize = 12.5.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
        Muted(stringResource(R.string.food_gi_note), Modifier.padding(top = 6.dp), small = true)
    }
}

/** Libellés centrés sur une fraction de la largeur (graduations de l'IG). */
@Composable
private fun FractionLabels(items: List<Pair<Float, String>>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Layout(
        content = { items.forEach { (_, t) -> Text(t, fontSize = 11.sp, color = cs.onSurfaceVariant, maxLines = 1) } },
        modifier = modifier,
    ) { measurables, constraints ->
        val ps = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val w = constraints.maxWidth
        val h = ps.maxOfOrNull { it.height } ?: 0
        layout(w, h) {
            ps.forEachIndexed { i, p ->
                val x = (w * items[i].first - p.width / 2f).roundToInt().coerceIn(0, max(0, w - p.width))
                p.place(x, 0)
            }
        }
    }
}
