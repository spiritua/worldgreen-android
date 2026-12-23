package com.worldgreen.app.ui.catalogue

import com.worldgreen.app.ui.scrollnudge.rememberNudgeController
import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import com.worldgreen.app.ui.scrollnudge.NudgeWeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableIntStateOf
import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.data.images.WebPhoto
import com.worldgreen.app.ui.components.WebImage
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.CatalogueSpecies
import com.worldgreen.app.data.catalogue.Enrichment
import com.worldgreen.app.data.catalogue.OnlineEnrichment
import com.worldgreen.app.data.catalogue.Region
import com.worldgreen.app.data.chimie.ChimieRepository
import com.worldgreen.app.data.medecine.MedecineRepository
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.components.safeUrl
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.ScatterText
import com.worldgreen.app.ui.motion.liquidReveal
import com.worldgreen.app.ui.motion.touchRipple
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** État des compléments en ligne. */
sealed interface OnlineState {
    data object Loading : OnlineState
    data object Offline : OnlineState
    data object NoData : OnlineState
    data class Done(val data: Enrichment) : OnlineState
}

data class CatalogueDetailState(
    val loading: Boolean = true,
    val species: CatalogueSpecies? = null,
    val enrichedId: String? = null,
    val online: OnlineState = OnlineState.Loading,
    /** Photos en ligne (iNaturalist puis Wikipédia/Commons) ; null = recherche en cours ou hors ligne. */
    val photos: List<WebPhoto> = emptyList(),
    val photosLoading: Boolean = true,
)

class CatalogueDetailViewModel(
    private val id: Long,
    private val repo: CatalogueRepository,
    private val plants: PlantRepository,
    private val online: OnlineEnrichment,
    private val photoRepo: PhotoRepository,
    private val lang: String,
) : ViewModel() {
    private val _state = MutableStateFlow(CatalogueDetailState())
    val state: StateFlow<CatalogueDetailState> = _state

    init { load() }

    private fun load() = viewModelScope.launch {
        repo.prepare()
        val sp = repo.species(id)
        _state.value = _state.value.copy(loading = false, species = sp)
        if (sp == null) return@launch
        // Fiche complète (vérifiée) de la même espèce, si elle existe.
        launch {
            val list = plants.observePlants().first()
            val match = list.firstOrNull { p -> p.plante.nomScientifique?.let { repo.idOfName(it) } == id }
            _state.value = _state.value.copy(enrichedId = match?.id)
        }
        launch { loadPhotos(sp) }
        online.cached(sp.name)?.let { _state.value = _state.value.copy(online = OnlineState.Done(it)) }
        refreshOnline(sp)
    }

    private suspend fun refreshOnline(sp: CatalogueSpecies) {
        val res = online.get(sp.name, lang)
        _state.value = _state.value.copy(
            online = when {
                res != null && !res.isEmpty -> OnlineState.Done(res)
                res == null && !online.isOnline() -> (_state.value.online as? OnlineState.Done) ?: OnlineState.Offline
                else -> OnlineState.NoData
            },
        )
    }

    private suspend fun loadPhotos(sp: CatalogueSpecies) {
        // Photos précalculées dans le catalogue (iNaturalist Open Data, Wikidata, Commons, GBIF) : immédiates.
        val pre = repo.photos(sp.id)
        if (pre.isNotEmpty()) {
            _state.value = _state.value.copy(photos = pre, photosLoading = false)
            return
        }
        // Dernier recours (espèce sans photo précalculée) : recherche en ligne iNaturalist puis Wikipédia.
        photoRepo.peek(PhotoRepository.Kind.PLANT, sp.name)?.let { _state.value = _state.value.copy(photos = it.photos) }
        val set = photoRepo.gallery(PhotoRepository.Kind.PLANT, sp.name)
        _state.value = _state.value.copy(photos = set?.photos ?: _state.value.photos, photosLoading = false)
    }

    fun retry() {
        val sp = _state.value.species ?: return
        _state.value = _state.value.copy(online = OnlineState.Loading, photosLoading = true)
        viewModelScope.launch { refreshOnline(sp) }
        viewModelScope.launch { loadPhotos(sp) }
    }
}

/** Fiche de base d'une espèce du catalogue mondial (WCVP), enrichie en ligne quand c'est possible. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CatalogueDetailScreen(
    id: Long,
    onBack: () -> Unit,
    onOpenComplete: (String) -> Unit,
    onOpenFamily: (Long, String) -> Unit,
    onOpenFood: (String) -> Unit = {},
) {
    val container = appContainer()
    val lang = LocalConfiguration.current.locales[0].language
    val vm: CatalogueDetailViewModel = viewModel(key = "cat-$id") {
        CatalogueDetailViewModel(id, container.catalogue, container.plants, container.enrichment, container.photos, lang)
    }
    val st by vm.state.collectAsStateWithLifecycle()
    val sp = st.species
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    val fr = lang != "en"
    val data = (st.online as? OnlineState.Done)?.data
    // « Fiche de base » seulement quand rien n'existe : ni nutrition, ni chimie, ni usages, ni noms, ni fiche complète, ni résumé en ligne.
    val context = LocalContext.current
    val hasData by produceState<Boolean?>(null, sp?.name) {
        value = sp?.name?.let { n ->
            container.localNames.names(n).isNotEmpty() || container.plantNutrition.foods(n).isNotEmpty() ||
                MedecineRepository.get(context).fiche(n) != null || ChimieRepository.get(context).compoundsOf(n).isNotEmpty()
        }
    }
    val basic = hasData == false && st.enrichedId == null && data == null && st.online != OnlineState.Loading

    // Signature 8 : ride au toucher sur toute la fiche.
    LazyColumn(Modifier.fillMaxSize().touchRipple(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "hero") {
            // Photos : galerie en ligne, sinon la photo Commons de l'article Wikipédia (enrichissement).
            val photos = st.photos.ifEmpty { commonsFallback(data) }
            var sel by rememberSaveable(id) { mutableIntStateOf(0) }
            val cur = photos.getOrNull(sel) ?: photos.firstOrNull()
            val thumbs = rememberLazyListState()
            // Bouton de défilement : photo précédente / suivante (la vignette suit).
            val galleryNudge = rememberNudgeController(
                canBack = photos.size > 1 && sel > 0,
                canForward = sel < photos.size - 1,
            ) { dir ->
                val n = (sel + dir).coerceIn(0, (photos.size - 1).coerceAtLeast(0))
                if (n == sel) false
                else {
                    sel = n
                    thumbs.animateScrollToItem((n - 1).coerceAtLeast(0))
                    true
                }
            }
            Column(if (photos.size > 1) Modifier.horizontalNudgeTarget(galleryNudge, NudgeWeight.GALLERY) else Modifier) {
                Box(Modifier.fillMaxWidth().height(260.dp)) {
                    // Signature 2 : liquéfaction à l'arrivée sur la fiche (photo ou illustration).
                    Box(Modifier.fillMaxSize().liquidReveal("cat-$id")) {
                        LeafArt(sp?.family, Modifier.fillMaxSize())
                        Crossfade(cur?.url, animationSpec = tween(260), label = "catphoto") { u ->
                            if (u != null) WebImage(u, sp?.name, Modifier.fillMaxSize())
                        }
                    }
                    if (cur != null) {
                        Text(
                            stringResource(R.string.cat_photo_credit, cur.credit), fontSize = 10.5.sp, color = Color.White, maxLines = 2,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(6.dp))
                                .clickable(enabled = safeUrl(cur.pageUrl) != null) { safeUrl(cur.pageUrl)?.let(uri::openUri) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    } else if (st.photosLoading && sp != null) {
                        Muted(
                            stringResource(R.string.cat_photo_loading),
                            Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                .background(cs.surface.copy(alpha = .8f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                            small = true,
                        )
                    }
                    IconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = cs.surface.copy(alpha = .8f), contentColor = cs.onSurface),
                        modifier = Modifier.padding(6.dp),
                    ) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
                }
                if (photos.size > 1) {
                    LazyRow(
                        state = thumbs,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        itemsIndexed(photos, key = { _, p -> p.url }) { i, p ->
                            val on = p == cur
                            Box(
                                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
                                    .border(if (on) 2.dp else 1.dp, if (on) cs.primary else cs.outlineVariant, RoundedCornerShape(12.dp))
                                    .clickable { sel = i },
                            ) {
                                LeafArt(sp?.family, Modifier.fillMaxSize())
                                WebImage(p.thumbUrl, null, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
        if (sp == null) {
            item(key = "empty") {
                Muted(stringResource(if (st.loading) R.string.catalogue_loading else R.string.catalogue_unavailable), Modifier.padding(20.dp))
            }
            return@LazyColumn
        }
        item(key = "head") {
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp)) {
                // Dans la langue de l'appli d'abord : Wikidata, puis la base des noms locaux (« Mangue » et non « Mangoso »).
                val offlineVern = rememberVernacular(sp.name)
                val (own, other) = data?.let { if (fr) it.vernacularFr to it.vernacularEn else it.vernacularEn to it.vernacularFr } ?: (emptyList<String>() to emptyList())
                (own.firstOrNull() ?: offlineVern ?: if (fr) null else other.firstOrNull())?.let {
                    Text(it.replaceFirstChar { c -> c.uppercase() }, style = MaterialTheme.typography.headlineSmall, color = cs.onSurface)
                }
                ScatterText(sp.name, style = ScientificStyle.copy(fontSize = 22.sp), color = cs.onSurface, delayMs = 160L, spreadDp = 34f)
                sp.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Normal), color = cs.onSurfaceVariant) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    Pill(sp.family, cs.surfaceContainerHigh, cs.onSurfaceVariant, icon = WgIcons.Leaf,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onOpenFamily(sp.familyId, sp.family) })
                    if (basic) Pill(stringResource(R.string.badge_basic), WgTheme.colors.warnBg, WgTheme.colors.warnFg, icon = WgIcons.Info)
                }
            }
        }
        if (basic || st.enrichedId != null) item(key = "notice") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Section(null, null) {
                    if (basic) Row(verticalAlignment = Alignment.Top) {
                        Icon(WgIcons.Info, null, Modifier.size(20.dp), tint = cs.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.cat_basic_notice), style = MaterialTheme.typography.bodyMedium)
                    }
                    st.enrichedId?.let { eid ->
                        Button(onClick = { onOpenComplete(eid) }) {
                            Icon(WgIcons.Book, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.cat_open_complete))
                        }
                    }
                }
            }
        }
        item(key = "securite") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                com.worldgreen.app.ui.securite.SafetyCard(com.worldgreen.app.ui.securite.rememberPartRule(sp.name), Modifier.padding(top = 8.dp))
            }
        }
        item(key = "identity") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Section(stringResource(R.string.cat_identity), WgIcons.Leaf) {
                    KeyValues(listOf(
                        stringResource(R.string.cat_sci_name) to sp.name,
                        stringResource(R.string.cat_author) to sp.author,
                        stringResource(R.string.cat_family) to sp.family,
                        stringResource(R.string.cat_genus) to sp.genus,
                        stringResource(R.string.cat_year) to sp.year?.toString(),
                        stringResource(R.string.cat_lifeform) to sp.lifeform,
                        stringResource(R.string.cat_climate) to sp.climate,
                    ))
                }
            }
        }
        item(key = "online") {
            Column(Modifier.padding(horizontal = 16.dp)) { OnlinePart(st.online, fr, onRetry = vm::retry) }
        }
        item(key = "noms-locaux") {
            Column(Modifier.padding(horizontal = 16.dp)) { com.worldgreen.app.ui.noms.LocalNamesSection(sp, fr) }
        }
        item(key = "nutrition") {
            Column(Modifier.padding(horizontal = 16.dp)) { com.worldgreen.app.ui.nutrition.PlantNutritionSection(sp.name, fr, onOpenFood) }
        }
        item(key = "dist") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                com.worldgreen.app.ui.map.PlantMapCard(sp.name, sp.synonyms)
                Section(stringResource(R.string.cat_native), WgIcons.Map) {
                    if (sp.native.isEmpty()) Muted(stringResource(R.string.cat_native_none), small = true)
                    else RegionGroups(sp.native, fr)
                }
                if (sp.introduced.isNotEmpty()) {
                    var open by rememberSaveable(id) { mutableStateOf(false) }
                    Section(stringResource(R.string.cat_introduced, sp.introduced.size), WgIcons.Pin) {
                        AnimatedVisibility(open) { RegionGroups(sp.introduced, fr) }
                        TextButton(onClick = { open = !open }) {
                            Text(stringResource(if (open) R.string.cat_hide else R.string.cat_show))
                        }
                    }
                }
            }
        }
        item(key = "medecine") {
            Column(Modifier.padding(horizontal = 16.dp)) { com.worldgreen.app.ui.medecine.MedecineSection(sp.name) }
        }
        item(key = "chimie") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                com.worldgreen.app.ui.chimie.ChimieSection(sp.name, com.worldgreen.app.ui.chimie.LocalOpenCompound.current)
            }
        }
        if (sp.synonyms.isNotEmpty()) {
            item(key = "syn") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Section(stringResource(R.string.cat_synonyms), WgIcons.Label) {
                        sp.synonyms.forEach { Text(it, style = ScientificStyle.copy(fontSize = 14.sp), color = cs.onSurface) }
                    }
                }
            }
        }
        val shown = st.photos.ifEmpty { commonsFallback(data) }
        if (shown.isNotEmpty()) {
            item(key = "photo-credits") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Section(stringResource(R.string.sec_photo_credits), WgIcons.Camera) {
                        shown.forEachIndexed { i, p ->
                            val note = when (p.kind) {
                                1 -> " · " + stringResource(R.string.photo_kind_herbarium)
                                2 -> " · " + stringResource(R.string.photo_kind_illustration)
                                else -> ""
                            }
                            Text(
                                "${i + 1}. ${p.credit}$note", style = MaterialTheme.typography.bodySmall,
                                color = if (safeUrl(p.pageUrl) != null) cs.primary else cs.onSurface,
                                modifier = Modifier.fillMaxWidth()
                                    .clickable(enabled = safeUrl(p.pageUrl) != null) { safeUrl(p.pageUrl)?.let(uri::openUri) }
                                    .padding(vertical = 4.dp),
                            )
                        }
                        Muted(stringResource(R.string.cat_photo_note), Modifier.padding(top = 6.dp), small = true)
                    }
                }
            }
        }
        item(key = "sources") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Section(stringResource(R.string.cat_sources), WgIcons.Book) {
                    Text(stringResource(R.string.cat_source_wcvp), style = MaterialTheme.typography.bodySmall)
                    sp.powoUrl?.let { u ->
                        TextButton(onClick = { uri.openUri(u) }) { Text(stringResource(R.string.cat_open_powo)) }
                    }
                    sp.wcvpId?.let { Muted("WCVP : $it" + (sp.ipniId?.let { i -> " · IPNI : $i" } ?: ""), small = true) }
                    if (data?.summary != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.cat_source_wiki), style = MaterialTheme.typography.bodySmall)
                    }
                    if (data?.vernacularFr?.isNotEmpty() == true || data?.vernacularEn?.isNotEmpty() == true) {
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.cat_source_wikidata), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** Photo Commons de l'article Wikipédia (enrichissement), utilisée si aucune galerie n'a été trouvée. */
private fun commonsFallback(d: Enrichment?): List<WebPhoto> {
    val u = d?.imageUrl ?: return emptyList()
    return listOf(WebPhoto(u, u, d.imageArtist.orEmpty(), d.imageLicense.orEmpty(), d.imagePageUrl, PhotoRepository.COMMONS))
}

@Composable
private fun OnlinePart(online: OnlineState, fr: Boolean, onRetry: () -> Unit) {
    val uri = LocalUriHandler.current
    when (online) {
        OnlineState.Loading -> Muted(stringResource(R.string.cat_online_loading), Modifier.padding(4.dp, 0.dp, 4.dp, 12.dp), small = true)
        OnlineState.Offline -> Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Cloud, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Muted(stringResource(R.string.cat_offline), Modifier.weight(1f), small = true)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.cat_retry)) }
        }
        OnlineState.NoData -> Muted(stringResource(R.string.cat_online_none), Modifier.padding(4.dp, 0.dp, 4.dp, 12.dp), small = true)
        is OnlineState.Done -> {
            val d = online.data
            val names = (if (fr) listOf("fr" to d.vernacularFr, "en" to d.vernacularEn) else listOf("en" to d.vernacularEn, "fr" to d.vernacularFr))
                .filter { it.second.isNotEmpty() }
            if (names.isNotEmpty()) {
                Section(stringResource(R.string.cat_vernacular), WgIcons.Label) {
                    names.forEach { (l, list) ->
                        Text(l.uppercase() + " : " + list.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                    }
                    Muted(stringResource(R.string.cat_vernacular_src), small = true)
                }
            }
            d.summary?.let { text ->
                Section(stringResource(R.string.cat_summary), WgIcons.Book) {
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                    val label = stringResource(R.string.cat_summary_credit, d.summaryLang.orEmpty(), d.pageTitle.orEmpty())
                    TextButton(onClick = { safeUrl(d.pageUrl)?.let(uri::openUri) }, enabled = safeUrl(d.pageUrl) != null) {
                        Text(label, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Régions WGSRPD groupées par continent (niveau 1). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegionGroups(regions: List<Region>, fr: Boolean) {
    val cs = MaterialTheme.colorScheme
    val groups = regions.groupBy { it.continent }.toSortedMap()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEach { (cont, list) ->
            Column {
                Text(stringResource(continentRes(cont)), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    list.sortedBy { if (fr) it.nameFr else it.nameEn }.forEach { r ->
                        Pill(if (fr) r.nameFr else r.nameEn, cs.surfaceContainerHigh, cs.onSurface, small = true)
                    }
                }
            }
        }
    }
}

private fun continentRes(l1: Int): Int = when (l1) {
    1 -> R.string.cont_1
    2 -> R.string.cont_2
    3 -> R.string.cont_3
    4 -> R.string.cont_4
    5 -> R.string.cont_5
    6 -> R.string.cont_6
    7 -> R.string.cont_7
    8 -> R.string.cont_8
    9 -> R.string.cont_9
    else -> R.string.cont_0
}
