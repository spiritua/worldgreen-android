package com.worldgreen.app.ui.community

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.di.AppContainer
import com.worldgreen.app.domain.GeoBox
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.GuideDecision
import com.worldgreen.app.domain.GuideRefusal
import com.worldgreen.app.domain.community.SharedObservation
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.distanceTo
import com.worldgreen.app.domain.guideDecision
import com.worldgreen.app.domain.snap
import com.worldgreen.app.ui.map.Viewport
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

data class SharedLayer(
    val shown: Boolean = true, val gbif: Boolean = true, val items: List<SharedObservation> = emptyList(),
    val truncated: Boolean = false, val trouble: Trouble? = null,
)

/** Observations partagées de la vue. [species] : plante affichée sur la carte ; null = toutes. */
class CommunityMapViewModel(private val c: AppContainer) : ViewModel() {
    private val repo = c.community
    private val _state = MutableStateFlow(SharedLayer())
    val state: StateFlow<SharedLayer> = _state
    private val box = MutableStateFlow<GeoBox?>(null)
    /** « » : la plante affichée est interdite, aucune requête. */
    private val species = MutableStateFlow<String?>(null)
    private var guard: GuardContext? = null
    private var loaded: String? = null

    init {
        viewModelScope.launch {
            combine(box, species, repo.version, repo.account) { b, s, v, a -> Request(b, s, v, a?.id) }.distinctUntilChanged().collectLatest { load(it) }
        }
    }

    private data class Request(val box: GeoBox?, val species: String?, val version: Int, val account: String?)

    /** Zone arrondie : même requête pour de petits déplacements, et cadrage précis jamais envoyé. */
    fun onViewport(v: Viewport) {
        val h = v.box.north - v.box.south
        val step = when { h < .08 -> .02; h < .4 -> .1; h < 2 -> .5; h < 20 -> 5.0; else -> 30.0 }
        box.value = snap(v.box, step, step).takeIf { it.south < it.north && it.west < it.east }
    }

    fun target(name: String?, forbidden: Boolean) { species.value = if (forbidden) "" else name }
    fun toggleShared() = _state.update { it.copy(shown = !it.shown) }
    fun toggleGbif() = _state.update { it.copy(gbif = !it.gbif) }

    private suspend fun load(r: Request) {
        if (r.species == "") { _state.update { it.copy(items = emptyList(), truncated = false, trouble = null) }; return }
        if (r.box == null || !repo.configured) return
        // Une autre plante ou un autre compte : ne jamais laisser les anciens points à l'écran.
        val key = "${r.species}|${r.account}"
        if (loaded != key) _state.update { it.copy(items = emptyList(), truncated = false) }
        delay(400)
        val ctx = guard ?: c.mapIndex.guard().also { guard = it }
        when (val a = repo.map(r.box, r.species, ctx)) {
            is Reply.Ok -> { loaded = key; _state.update { it.copy(items = a.value.observations, truncated = a.value.truncated, trouble = null) } }
            is Reply.Failed -> _state.update { it.copy(trouble = a.trouble) }
        }
    }

    fun guide(o: SharedObservation, me: Pair<Double, Double>?): GuideDecision {
        val s = o.toSafe()
        return guard?.let { guideDecision(s, me?.let { (la, lo) -> distanceTo(s, la, lo) }, Calendar.getInstance().get(Calendar.YEAR), it) }
            ?: GuideDecision.Refused(GuideRefusal.FORBIDDEN)
    }
}
