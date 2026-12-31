package com.worldgreen.app.ui.signalement

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.data.geo.MapFilter
import com.worldgreen.app.di.AppContainer
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.signalement.DESCRIPTION_MAX
import com.worldgreen.app.domain.signalement.PLACE_MAX
import com.worldgreen.app.domain.signalement.ReportDraft
import com.worldgreen.app.domain.signalement.ReportGap
import com.worldgreen.app.domain.signalement.ReportKind
import com.worldgreen.app.domain.signalement.SPECIES_MAX
import com.worldgreen.app.domain.signalement.SentReport
import com.worldgreen.app.domain.signalement.gaps
import com.worldgreen.app.ui.community.Focus
import com.worldgreen.app.ui.navigation.ReportRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import kotlin.math.ceil

enum class ReportStep { FACTS, PLACE, DETAILS, REVIEW, RESULT }

data class ReportUi(
    val step: ReportStep = ReportStep.FACTS,
    val draft: ReportDraft,
    val focus: Focus = Focus(8.0, 18.0, 3.0),
    /** Lieu sur la carte, ou décrit avec des mots. */
    val onMap: Boolean = true,
    val suggestions: List<CatalogueHit> = emptyList(),
    val preparingPhoto: Boolean = false, val photoFailed: Boolean = false,
    val sending: Boolean = false, val trouble: Trouble? = null, val sent: SentReport? = null,
) {
    val gaps: List<ReportGap> get() = draft.gaps(LocalDate.now())
}

/** Formulaire de signalement. Le brouillon est écrit à chaque étape ; il ne part que par [send], après l'accord. */
class ReportViewModel(private val c: AppContainer, private val lang: String, route: ReportRoute) : ViewModel() {
    private val repo = c.reports
    private val _ui = MutableStateFlow(ReportUi(draft = ReportDraft(UUID.randomUUID().toString(), route.kind, route.species.orEmpty(), day = LocalDate.now().toString())))
    val ui: StateFlow<ReportUi> = _ui
    private var searchJob: Job? = null

    init {
        viewModelScope.launch { repo.refreshService() }
        if (route.draftId != null) viewModelScope.launch {
            repo.draft(route.draftId)?.let { d ->
                _ui.update { it.copy(draft = d, onMap = d.hasPin || d.place.isBlank(), focus = if (d.hasPin) Focus(d.lat!!, d.lon!!, 14.0) else it.focus) }
            }
        }
    }

    private fun draft(change: (ReportDraft) -> ReportDraft) = _ui.update { it.copy(draft = change(it.draft), trouble = null) }

    fun step(s: ReportStep) { _ui.update { it.copy(step = s, trouble = null, suggestions = emptyList()) }; persist() }
    fun kind(k: ReportKind) = draft { it.copy(kindCode = k.code) }
    fun day(d: LocalDate) = draft { it.copy(day = d.toString()) }
    fun place(s: String) = draft { it.copy(place = s.take(PLACE_MAX)) }
    fun description(s: String) = draft { it.copy(description = s.take(DESCRIPTION_MAX)) }
    fun onMap(yes: Boolean) = _ui.update { it.copy(onMap = yes) }

    fun species(s: String) {
        draft { it.copy(species = s.take(SPECIES_MAX)) }
        searchJob?.cancel()
        if (s.trim().length < 3) { _ui.update { it.copy(suggestions = emptyList()) }; return }
        searchJob = viewModelScope.launch {
            delay(300)
            val r = runCatching { c.mapIndex.search(s, MapFilter.ALL, lang).hits.take(3).map { it.hit } }.getOrDefault(emptyList())
            _ui.update { u -> if (u.draft.species == s) u.copy(suggestions = r) else u }
        }
    }
    fun pickSpecies(h: CatalogueHit) { searchJob?.cancel(); draft { it.copy(species = h.name) }; _ui.update { it.copy(suggestions = emptyList()) } }

    fun pin(lat: Double, lon: Double) = draft { it.copy(lat = lat, lon = lon, accuracyM = null) }
    fun gps(lat: Double, lon: Double, accuracy: Float) {
        draft { it.copy(lat = lat, lon = lon, accuracyM = ceil(accuracy).toInt().coerceIn(1, 5000)) }
        _ui.update { it.copy(focus = Focus(lat, lon, 16.0, it.focus.n + 1)) }
    }
    fun unpin() = draft { it.copy(lat = null, lon = null, accuracyM = null) }

    fun photo(uri: Uri) {
        _ui.update { it.copy(preparingPhoto = true, photoFailed = false) }
        viewModelScope.launch {
            val name = repo.importPhoto(uri)
            c.community.store.newCapture().delete()
            if (name != null) draft { it.copy(photoFile = name) }
            _ui.update { it.copy(preparingPhoto = false, photoFailed = name == null) }
        }
    }
    fun removePhoto() { draft { it.copy(photoFile = null) }; _ui.update { it.copy(photoFailed = false) } }

    /** Écrit le brouillon s'il contient quelque chose. Rend vrai s'il est gardé. */
    fun persist(): Boolean {
        val u = _ui.value
        if (u.sent != null || !u.draft.worthKeeping) return false
        repo.keep(u.draft)
        return true
    }

    fun send() {
        if (_ui.value.sending || _ui.value.gaps.isNotEmpty()) return
        _ui.update { it.copy(sending = true, trouble = null) }
        viewModelScope.launch {
            when (val r = repo.send(_ui.value.draft)) {
                is Reply.Ok -> { c.settings.markReported(); _ui.update { it.copy(sending = false, sent = r.value, step = ReportStep.RESULT) } }
                is Reply.Failed -> _ui.update { it.copy(sending = false, trouble = r.trouble) }
            }
        }
    }

    fun refresh() { viewModelScope.launch { repo.refreshService() } }
    /** Compte sans Google : il faut en changer avant d'envoyer. */
    fun leaveAccount(then: () -> Unit) { viewModelScope.launch { c.community.signOut(); _ui.update { it.copy(trouble = null) }; then() } }
}
