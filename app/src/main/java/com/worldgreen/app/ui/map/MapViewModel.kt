package com.worldgreen.app.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.catalogue.CatalogueSpecies
import com.worldgreen.app.data.geo.GbifResult
import com.worldgreen.app.data.geo.LocatableSpecies
import com.worldgreen.app.data.geo.MapFilter
import com.worldgreen.app.data.geo.MapSearchResult
import com.worldgreen.app.data.noms.RegionShape
import com.worldgreen.app.di.AppContainer
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.GeoBox
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.GuideDecision
import com.worldgreen.app.domain.GuideRefusal
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.ObservationGuard
import com.worldgreen.app.domain.SafeObservation
import com.worldgreen.app.domain.distanceTo
import com.worldgreen.app.domain.guideDecision
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

/** Zoom à partir duquel les observations individuelles remplacent la densité. */
const val POINTS_ZOOM = 8.0

data class Viewport(val box: GeoBox, val zoom: Double)

/** Ce qui est demandé : espèce acceptée du catalogue, et l'aliment d'où l'on vient le cas échéant. */
data class MapRequest(val scientific: String, val food: String? = null, val foodVerified: Boolean = true)

sealed interface TargetState {
    data object None : TargetState
    data class Loading(val request: MapRequest) : TargetState
    /** Plante interdite : aucune donnée de position n'est chargée. */
    data class Forbidden(val request: MapRequest) : TargetState
    data class NotFound(val request: MapRequest) : TargetState
    data class Ready(
        val request: MapRequest,
        val species: CatalogueSpecies,
        val sheet: PlantItem?,
        val native: Set<String>,
        val introduced: Set<String>,
        val online: OnlineTarget,
    ) : TargetState
}

sealed interface OnlineTarget {
    data object Loading : OnlineTarget
    data object Offline : OnlineTarget
    data object Failed : OnlineTarget
    /** Aucune correspondance exacte dans GBIF. */
    data object Unknown : OnlineTarget
    data class Ready(val species: LocatableSpecies) : OnlineTarget
}

enum class Load { IDLE, LOADING, READY, OFFLINE, FAILED }

data class PointsState(val load: Load = Load.IDLE, val items: List<SafeObservation> = emptyList(), val total: Int = 0, val examined: Int = 0)

data class NearbySpecies(
    val name: String, val hit: CatalogueHit?, val foods: Set<FoodCat>, val nearest: SafeObservation, val distanceM: Double, val count: Int,
)

data class NearbyState(
    val active: Boolean = false, val load: Load = Load.IDLE, val lat: Double = 0.0, val lon: Double = 0.0,
    /** true : position de l'appareil ; false : centre de la carte choisi par l'utilisateur. */
    val fromDevice: Boolean = true,
    val species: List<NearbySpecies> = emptyList(), val examined: Int = 0, val total: Int = 0,
)

data class SearchState(val query: String = "", val filter: MapFilter = MapFilter.ALL, val searching: Boolean = false, val result: MapSearchResult? = null)

class MapViewModel(private val c: AppContainer, private val lang: String) : ViewModel() {
    private val _target = MutableStateFlow<TargetState>(TargetState.None)
    val target: StateFlow<TargetState> = _target
    private val _points = MutableStateFlow(PointsState())
    val points: StateFlow<PointsState> = _points
    private val _nearby = MutableStateFlow(NearbyState())
    val nearby: StateFlow<NearbyState> = _nearby
    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search
    private val _shapes = MutableStateFlow<List<RegionShape>>(emptyList())
    val shapes: StateFlow<List<RegionShape>> = _shapes

    private val viewport = MutableStateFlow<Viewport?>(null)
    private val reload = MutableStateFlow(0)
    private var guard: GuardContext? = null
    private var targetJob: Job? = null
    private var nearbyJob: Job? = null
    private var searchJob: Job? = null

    init {
        c.settings.markVisitedMap() // badge « Explorateur »
        viewModelScope.launch { _shapes.value = c.localNames.shapes() }
        viewModelScope.launch {
            val species = _target.map { ((it as? TargetState.Ready)?.online as? OnlineTarget.Ready)?.species }.distinctUntilChanged()
            combine(species, viewport, reload) { s, v, _ -> s to v }.collectLatest { (s, v) -> loadPoints(s, v) }
        }
    }

    private suspend fun ctx(): GuardContext = guard ?: c.mapIndex.guard().also { guard = it }

    /* ---------------------------------------------------------------- espèce */

    fun show(req: MapRequest) {
        val cur = _target.value
        if (cur is TargetState.Ready && cur.request == req) return
        closeNearby()
        targetJob?.cancel()
        _points.value = PointsState()
        _target.value = TargetState.Loading(req)
        targetJob = viewModelScope.launch {
            val ctx = ctx()
            // Premier contrôle, avant toute lecture ou requête.
            if (LocationGuard.isForbidden(listOf(req.scientific), ctx)) { _target.value = TargetState.Forbidden(req); return@launch }
            c.catalogue.prepare()
            val sp = c.catalogue.idOfName(req.scientific)?.let { c.catalogue.species(it) }
                ?: c.catalogue.hitsForNames(listOf(req.scientific)).firstOrNull()?.let { c.catalogue.species(it.id) }
            if (sp == null) { _target.value = TargetState.NotFound(req); return@launch }
            // Second contrôle avec le nom accepté et tous ses synonymes.
            if (LocationGuard.isForbidden(listOf(sp.name) + sp.synonyms, ctx)) { _target.value = TargetState.Forbidden(req); return@launch }
            val sheet = c.mapIndex.sheetOf(listOf(sp.name) + sp.synonyms)
            _target.value = TargetState.Ready(
                req, sp, sheet, sp.native.map { it.code }.toSet(), sp.introduced.map { it.code }.toSet(), OnlineTarget.Loading,
            )
            resolveOnline(sp, sheet, ctx)
        }
    }

    private suspend fun resolveOnline(sp: CatalogueSpecies, sheet: PlantItem?, ctx: GuardContext) {
        val online = when (val r = c.gbif.resolve(sp.name, sp.synonyms, sp.family, sheet?.plante?.conservation?.statutUicn, ctx)) {
            is GbifResult.Ok -> r.value?.let { OnlineTarget.Ready(it) } ?: OnlineTarget.Unknown
            GbifResult.Offline -> OnlineTarget.Offline
            GbifResult.Failed -> OnlineTarget.Failed
        }
        _target.update { t -> if (t is TargetState.Ready && t.species.id == sp.id) t.copy(online = online) else t }
    }

    fun clearTarget() {
        targetJob?.cancel()
        fitted = null
        _target.value = TargetState.None
        _points.value = PointsState()
    }

    /** Nouvel essai après une coupure : espèce, observations ou « Autour de moi » selon ce qui a échoué. */
    fun retry() {
        val t = _target.value as? TargetState.Ready
        when {
            _nearby.value.active -> _nearby.value.let { searchAround(it.lat, it.lon, it.fromDevice) }
            t != null && t.online !is OnlineTarget.Ready -> {
                _target.value = t.copy(online = OnlineTarget.Loading)
                targetJob = viewModelScope.launch { resolveOnline(t.species, t.sheet, ctx()) }
            }
            else -> reload.update { it + 1 }
        }
    }

    /* ---------------------------------------------------------------- observations de la vue */

    fun onViewport(v: Viewport) { viewport.value = v }

    /** Dernier cadrage, rétabli au retour d'une fiche. */
    val lastViewport: Viewport? get() = viewport.value
    /** Espèce déjà cadrée : on ne recadre pas la carte à chaque retour. */
    var fitted: Long? = null

    /** collectLatest annule la requête précédente ; l'attente évite de charger pendant un déplacement. */
    private suspend fun loadPoints(s: LocatableSpecies?, v: Viewport?) {
        if (s == null || v == null || v.zoom < POINTS_ZOOM) { _points.value = PointsState(); return }
        delay(450)
        _points.update { it.copy(load = Load.LOADING) }
        _points.value = when (val r = c.gbif.observations(s, v.box, ctx())) {
            is GbifResult.Ok -> PointsState(Load.READY, r.value.items, r.value.total, r.value.examined)
            GbifResult.Offline -> _points.value.copy(load = Load.OFFLINE)
            GbifResult.Failed -> _points.value.copy(load = Load.FAILED)
        }
    }

    /* ---------------------------------------------------------------- autour de moi */

    fun locating() {
        clearTarget()
        _nearby.value = NearbyState(active = true, load = Load.LOADING)
    }

    fun searchAround(lat: Double, lon: Double, fromDevice: Boolean) {
        clearTarget()
        nearbyJob?.cancel()
        _nearby.value = NearbyState(active = true, load = Load.LOADING, lat = lat, lon = lon, fromDevice = fromDevice)
        nearbyJob = viewModelScope.launch {
            val ctx = ctx()
            when (val r = c.gbif.nearby(lat, lon, ctx)) {
                is GbifResult.Ok -> {
                    val (wide, close) = r.value
                    val list = nearbySpecies(wide.items + close?.items.orEmpty(), lat, lon, ctx)
                    _nearby.update { it.copy(load = Load.READY, species = list, examined = wide.examined + (close?.examined ?: 0), total = wide.total) }
                }
                GbifResult.Offline -> _nearby.update { it.copy(load = Load.OFFLINE) }
                GbifResult.Failed -> _nearby.update { it.copy(load = Load.FAILED) }
            }
        }
    }

    private suspend fun nearbySpecies(all: List<SafeObservation>, lat: Double, lon: Double, ctx: GuardContext): List<NearbySpecies> {
        val hits = c.mapIndex.hitsForGbif(all.map { it.species }.distinct())
        return all.groupBy { hits[it.species]?.name ?: it.species }.mapNotNull { (name, group) ->
            val hit = hits[group.first().species]
            val names = group.map { it.species } + name
            // Le nom accepté du catalogue peut révéler une plante interdite ou protégée que GBIF nomme autrement.
            if (LocationGuard.isForbidden(names, ctx)) return@mapNotNull null
            val sensitive = LocationGuard.isSensitive(names, hit?.family, ctx)
            val obs = ObservationGuard.mergeZones(if (sensitive) group.map(ObservationGuard::blur) else group.distinctBy { it.id })
            val near = obs.minBy { distanceTo(it, lat, lon) }
            NearbySpecies(name, hit, c.mapIndex.categories(name), near, distanceTo(near, lat, lon), obs.sumOf { it.count })
        }.sortedWith(compareBy({ it.distanceM }, { it.name }))
    }

    fun closeNearby() { nearbyJob?.cancel(); _nearby.value = NearbyState() }

    /** Guidage permis ou refusé ; refusé tant que les règles des fiches ne sont pas lues. */
    fun guide(o: SafeObservation, distance: Double?): GuideDecision =
        guard?.let { guideDecision(o, distance, Calendar.getInstance().get(Calendar.YEAR), it) } ?: GuideDecision.Refused(GuideRefusal.FORBIDDEN)

    /* ---------------------------------------------------------------- recherche */

    fun setQuery(q: String) { _search.update { it.copy(query = q) }; runSearch(300) }
    fun setFilter(f: MapFilter) { _search.update { it.copy(filter = f) }; runSearch(0) }

    private fun runSearch(wait: Long) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _search.update { it.copy(searching = true) }
            delay(wait)
            val s = _search.value
            val r = c.mapIndex.search(s.query, s.filter, lang, ctx())
            _search.update { it.copy(searching = false, result = r) }
        }
    }
}
