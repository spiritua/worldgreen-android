package com.worldgreen.app.ui.community

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.data.geo.GbifResult
import com.worldgreen.app.di.AppContainer
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.community.Draft
import com.worldgreen.app.domain.community.MyObservation
import com.worldgreen.app.domain.community.PlaceReason
import com.worldgreen.app.domain.community.PlantKind
import com.worldgreen.app.domain.community.PublicPlace
import com.worldgreen.app.domain.community.SharedObservation
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.community.corrected
import com.worldgreen.app.domain.community.isSafeText
import com.worldgreen.app.domain.community.isValidPlace
import com.worldgreen.app.domain.community.publicPlace
import com.worldgreen.app.ui.map.SearchState
import com.worldgreen.app.ui.navigation.AddObservationRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import kotlin.math.ceil

enum class AddStep { PLANT, PLACE, DETAILS, REVIEW, RESULT }

data class PickedPlant(val name: String, val family: String)

data class AddState(
    val step: AddStep = AddStep.PLANT,
    val loading: Boolean = false,
    val plant: PickedPlant? = null,
    /** Plante refusée, avec sa fiche si l'appli en a une (parcours de signalement). */
    val forbidden: Boolean = false, val forbiddenSheet: PlantItem? = null, val unknown: Boolean = false,
    val pin: Pair<Double, Double>? = null, val accuracyM: Int = 50, val fromGps: Boolean = false, val approximate: Boolean = false,
    val focus: Focus = Focus(8.0, 18.0, 3.0),
    val day: LocalDate = LocalDate.now(), val kind: PlantKind = PlantKind.WILD, val note: String = "",
    val photo: String? = null, val preparingPhoto: Boolean = false, val photoFailed: Boolean = false,
    /** Règle de position : prudente tant que rien n'est lu. */
    val policy: LocationPolicy = LocationPolicy.BLURRED, val reason: PlaceReason = PlaceReason.READING,
    val draftId: String? = null, val editing: MyObservation? = null, val editPhotoKept: Boolean = false,
    val saving: Boolean = false, val trouble: Trouble? = null, val saved: SharedObservation? = null,
) {
    val place: PublicPlace? get() = pin?.let { (la, lo) -> publicPlace(policy, reason, approximate, la, lo, accuracyM) }
    val noteOk get() = isSafeText(note)
}

/** Ajout ou modification d'une observation partagée. */
class AddViewModel(private val c: AppContainer, private val lang: String, private val route: AddObservationRoute) : ViewModel() {
    private val repo = c.community
    private val _state = MutableStateFlow(AddState())
    val state: StateFlow<AddState> = _state
    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search
    private var searchJob: Job? = null
    private var ruleJob: Job? = null

    init {
        val la = route.latText?.toDoubleOrNull(); val lo = route.lonText?.toDoubleOrNull()
        if (la != null && lo != null && isValidPlace(la, lo)) _state.update { it.copy(pin = la to lo, focus = Focus(la, lo, 15.0)) }
        when {
            route.editId != null -> edit(route.editId)
            route.draftId != null -> resume(route.draftId)
            route.scientific != null -> pick(route.scientific, AddStep.PLACE)
        }
    }

    /* ---------------------------------------------------------------- plante */

    fun setQuery(q: String) { _search.update { it.copy(query = q) }; runSearch(300) }
    fun setFilter(f: com.worldgreen.app.data.geo.MapFilter) { _search.update { it.copy(filter = f) }; runSearch(0) }
    private fun runSearch(wait: Long) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _search.update { it.copy(searching = true) }
            delay(wait)
            val r = c.mapIndex.search(_search.value.query, _search.value.filter, lang)
            _search.update { it.copy(searching = false, result = r) }
        }
    }

    fun pick(name: String, next: AddStep = AddStep.PLACE) {
        ruleJob?.cancel()
        _state.update { it.copy(loading = true, plant = null, forbidden = false, forbiddenSheet = null, unknown = false, policy = LocationPolicy.BLURRED, reason = PlaceReason.READING) }
        ruleJob = viewModelScope.launch {
            val ctx = c.mapIndex.guard()
            val sp = c.mapIndex.find(name)
            val names = listOf(name) + listOfNotNull(sp?.name) + sp?.synonyms.orEmpty()
            if (LocationGuard.isForbidden(names, ctx)) { forbid(names); return@launch }
            if (sp == null || LocationGuard.speciesNameOrNull(sp.name) != sp.name) { _state.update { it.copy(loading = false, unknown = true) }; return@launch }
            _state.update { it.copy(loading = false, plant = PickedPlant(sp.name, sp.family), step = if (it.step == AddStep.PLANT) next else it.step) }
            if (LocationGuard.isSensitive(names, sp.family, ctx)) { rule(LocationPolicy.BLURRED, PlaceReason.PROTECTED); server(sp.name, names); return@launch }
            val sheet = c.mapIndex.sheetOf(names)
            when (val r = c.gbif.resolve(sp.name, sp.synonyms, sp.family, sheet?.plante?.conservation?.statutUicn, ctx)) {
                is GbifResult.Ok -> r.value.let { l ->
                    when {
                        l == null || l.policy == LocationPolicy.EXACT -> rule(LocationPolicy.EXACT, PlaceReason.EXACT)
                        l.iucn == LocationGuard.UNREAD -> rule(LocationPolicy.BLURRED, PlaceReason.READING)
                        LocationGuard.iucnCode(l.iucn) in setOf(null, "LC", "DD", "NE") -> rule(LocationPolicy.BLURRED, PlaceReason.PROTECTED)
                        else -> rule(LocationPolicy.BLURRED, PlaceReason.THREATENED)
                    }
                }
                else -> rule(LocationPolicy.BLURRED, PlaceReason.READING)
            }
            server(sp.name, names)
        }
    }

    private fun rule(p: LocationPolicy, r: PlaceReason) = _state.update { it.copy(policy = p, reason = r) }

    private suspend fun forbid(names: List<String>) {
        val sheet = c.mapIndex.sheetOf(names)
        _state.update { it.copy(loading = false, step = AddStep.PLANT, plant = null, forbidden = true, forbiddenSheet = sheet) }
    }

    /**
     * Le serveur a le dernier mot. « lecture » : il n'a pas encore lu le statut UICN ; on redemande quelques fois, puis
     * l'aperçu annonce honnêtement la zone large qui sera publiée en premier.
     */
    private suspend fun server(name: String, names: List<String>) {
        repeat(6) { i ->
            val r = (repo.rule(name) as? Reply.Ok)?.value ?: return
            when {
                r.rule == "interdite" -> { forbid(names); return }
                r.rule == "inconnue" -> { _state.update { it.copy(plant = null, unknown = true, step = AddStep.PLANT) }; return }
                r.rule == "exacte" -> { if (_state.value.reason == PlaceReason.READING) rule(LocationPolicy.EXACT, PlaceReason.EXACT); return }
                r.reason != "lecture" -> { rule(LocationPolicy.BLURRED, serverReason(r.reason)); return }
                _state.value.policy != LocationPolicy.EXACT && _state.value.reason != PlaceReason.READING -> return
                else -> rule(LocationPolicy.BLURRED, PlaceReason.READING)
            }
            if (repo.account.value?.pseudonym == null) return // sans compte, le serveur ne lance pas la lecture
            if (i < 5) delay(2_500)
        }
    }

    /* ---------------------------------------------------------------- champs */

    fun step(s: AddStep) = _state.update { it.copy(step = s, trouble = null) }
    fun move(la: Double, lo: Double) = _state.update { it.copy(pin = la to lo, fromGps = false, accuracyM = 25) }
    fun gps(la: Double, lo: Double, accuracy: Float) = _state.update {
        val a = ceil(accuracy.toDouble()).toInt().coerceIn(5, 5000)
        it.copy(pin = la to lo, fromGps = true, accuracyM = a, focus = Focus(la, lo, if (a > 500) 14.0 else 17.0, it.focus.n + 1))
    }
    /** Le serveur n'a gardé que le centre d'une zone : la rendre « exacte » demande de replacer le repère. */
    fun approximate(v: Boolean) = _state.update { s ->
        val old = s.editing
        s.copy(approximate = v, pin = if (!v && old != null && old.approximate && s.pin == old.lat to old.lon) null else s.pin)
    }
    fun kind(k: PlantKind) = _state.update { it.copy(kind = k) }
    fun day(d: LocalDate) = _state.update { it.copy(day = d) }
    fun note(n: String) = _state.update { it.copy(note = n.replace('\n', ' ').take(com.worldgreen.app.domain.community.NOTE_MAX)) }

    fun photo(uri: Uri) {
        _state.update { it.copy(preparingPhoto = true, photoFailed = false) }
        viewModelScope.launch {
            val name = repo.store.importPhoto(uri)
            repo.store.newCapture().delete()
            val old = _state.value.photo
            if (name != null && old != null && !isDraftPhoto(old)) repo.store.photo(old).delete()
            _state.update { it.copy(preparingPhoto = false, photoFailed = name == null, photo = name ?: it.photo, editPhotoKept = it.editPhotoKept && name == null) }
        }
    }
    fun removePhoto() {
        _state.value.photo?.let { if (!isDraftPhoto(it)) repo.store.photo(it).delete() }
        _state.update { it.copy(photo = null, editPhotoKept = false) }
    }
    private fun isDraftPhoto(name: String) = repo.store.drafts.value.any { it.photoFile == name }

    /* ---------------------------------------------------------------- reprise et modification */

    private fun resume(id: String) = viewModelScope.launch {
        repo.store.load()
        val d = repo.store.drafts.first().firstOrNull { it.id == id } ?: return@launch
        _state.update {
            it.copy(step = AddStep.DETAILS, draftId = d.id, pin = d.lat to d.lon, accuracyM = d.accuracyM, approximate = d.approximate, focus = Focus(d.lat, d.lon, 15.0),
                day = LocalDate.parse(d.day), kind = PlantKind.of(d.kindCode), note = d.note, photo = d.photoFile)
        }
        pick(d.species, AddStep.DETAILS)
    }

    private fun edit(id: String) = viewModelScope.launch {
        _state.update { it.copy(loading = true) }
        when (val r = repo.mine()) {
            is Reply.Failed -> _state.update { it.copy(loading = false, trouble = r.trouble) }
            is Reply.Ok -> {
                val o = r.value.firstOrNull { it.id == id }
                if (o == null) { _state.update { it.copy(loading = false, trouble = Trouble.Refused("WG_INTROUVABLE")) }; return@launch }
                _state.update {
                    it.copy(step = AddStep.PLACE, editing = o, pin = o.lat to o.lon, accuracyM = o.accuracyM, approximate = o.approximate, focus = Focus(o.lat, o.lon, 15.0),
                        day = LocalDate.parse(o.day), kind = PlantKind.of(o.kindCode), note = o.note, editPhotoKept = o.photo != null)
                }
                pick(o.species, AddStep.PLACE)
            }
        }
    }

    private fun build(s: AddState): Draft? {
        val plant = s.plant ?: return null; val (la, lo) = s.pin ?: return null
        val old = s.draftId?.let { id -> repo.store.drafts.value.firstOrNull { it.id == id } }
        val base = Draft(old?.id ?: s.draftId ?: UUID.randomUUID().toString(), plant.name, plant.family, la, lo, s.accuracyM, s.approximate, s.day.toString(), s.kind.code,
            s.note.trim(), s.photo, createdAt = old?.createdAt ?: System.currentTimeMillis())
        return base.copy(photoUploaded = old?.photoUploaded?.takeIf { it == s.photo }, account = old?.account).corrected()
    }

    /** Ajout : toujours enregistré d'abord sur le téléphone. Modification : envoyée tout de suite, ou rien n'est changé. */
    fun publish() {
        val s = _state.value
        val d = build(s) ?: return
        _state.update { it.copy(saving = true, trouble = null) }
        viewModelScope.launch {
            if (s.editing != null) when (val r = repo.edit(s.editing, d, s.photo, s.editPhotoKept)) {
                is Reply.Ok -> _state.update { it.copy(saving = false, saved = r.value, step = AddStep.RESULT) }
                is Reply.Failed -> _state.update { it.copy(saving = false, trouble = r.trouble) }
            } else {
                val ok = runCatching { repo.submit(d) }.isSuccess
                _state.update { if (ok) it.copy(saving = false, draftId = d.id, step = AddStep.RESULT) else it.copy(saving = false, trouble = Trouble.Refused("brouillon")) }
            }
        }
    }

    fun retry() { viewModelScope.launch { repo.sync() } }

    override fun onCleared() {
        // Photo préparée mais jamais enregistrée dans un brouillon.
        _state.value.photo?.let { if (!isDraftPhoto(it)) repo.store.photo(it).delete() }
    }
}
