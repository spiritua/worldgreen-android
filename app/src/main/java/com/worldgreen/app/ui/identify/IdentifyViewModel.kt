package com.worldgreen.app.ui.identify

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.worldgreen.app.data.identify.CandidateResolver
import com.worldgreen.app.data.identify.IdentificationHistory
import com.worldgreen.app.data.identify.IdentifyPlace
import com.worldgreen.app.data.identify.LocalClassifier
import com.worldgreen.app.data.identify.LocalResult
import com.worldgreen.app.data.identify.PhotoFiles
import com.worldgreen.app.data.identify.PlaceChoice
import com.worldgreen.app.data.identify.PlaceUse
import com.worldgreen.app.data.identify.ResolvedCandidate
import com.worldgreen.app.data.identify.SavedIdentification
import com.worldgreen.app.data.identify.ViewFrame
import com.worldgreen.app.data.precision.ClassifieurPrecision
import com.worldgreen.app.data.precision.PrecisionException
import com.worldgreen.app.data.precision.PrecisionFailure
import com.worldgreen.app.data.precision.PrecisionStore
import com.worldgreen.app.data.remote.PlantNetClient
import com.worldgreen.app.data.remote.PlantNetReply
import com.worldgreen.app.domain.AnswerLevel
import com.worldgreen.app.domain.Certainty
import com.worldgreen.app.domain.IdMethod
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.domain.PhotoFlaw
import com.worldgreen.app.domain.PlantClass
import com.worldgreen.app.domain.PlantNetError
import com.worldgreen.app.domain.PlantOrgan
import com.worldgreen.app.domain.ToxRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Photo de l'analyse en cours ; [organ] ne sert qu'à Pl@ntNet. */
data class IdPhoto(val file: File, val organ: PlantOrgan = PlantOrgan.AUTO)

/** Résultat affiché. [alerts] : candidats à signal de toxicité, à montrer avant tout le reste. */
data class IdOutcome(
    val mode: IdMode,
    val method: IdMethod,
    val candidates: List<ResolvedCandidate>,
    val alerts: List<ResolvedCandidate>,
    val certainty: Certainty,
    /** Le modèle pense que la photo ne montre pas de plante (ou pas de fruit / légume connu). */
    val nothingSeen: Boolean,
    /** La base de toxicité n'a pas pu être lue : l'absence d'alerte ne veut alors rien dire. */
    val toxicityUnknown: Boolean,
    /** Entrée relue depuis l'historique. */
    val fromHistory: Boolean = false,
    /** Premier résultat : l'analyse des autres cadrages continue. */
    val refining: Boolean = false,
    /** Lieu utilisé (null : sans objet, par exemple en ligne ou pour un fruit). */
    val place: PlaceUse? = null,
    /** Numéro de l'analyse : le résultat affiné remplace le premier sans rejouer l'animation. */
    val run: Long = 0,
    /** La photo ressemble plutôt à un champignon. */
    val mushroom: Boolean = false,
    /** Mode précision : le résultat rapide est affiché, le grand modèle calcule encore. */
    val checking: Boolean = false,
    /** Le grand modèle a répondu ; null : c'est le modèle embarqué. */
    val precise: PreciseBy? = null,
    /** Le grand modèle n'a pas pu tourner : le résultat affiché est celui du modèle embarqué. */
    val preciseFailure: PrecisionFailure? = null,
    /** Genre dominant, nommé quand [certainty] vaut GENUS. */
    val genus: String? = null,
    /** Photo inexploitable : aucune proposition. */
    val flaw: PhotoFlaw? = null,
)

/** [photoMs] : temps par photo du grand modèle sur ce téléphone (null dans l'historique). */
data class PreciseBy(val photoMs: Long?)

enum class IdFailure { CAPTURE, READ, ENGINE }

sealed interface IdPhase {
    data object Camera : IdPhase
    data class Analyzing(val photo: File, val online: Boolean) : IdPhase
    data class Results(val outcome: IdOutcome, val photo: File) : IdPhase
    data class Failed(val reason: IdFailure) : IdPhase
}

data class IdentifyUi(
    val mode: IdMode = IdMode.PLANT,
    val photos: List<IdPhoto> = emptyList(),
    val phase: IdPhase = IdPhase.Camera,
    /** Dernier résultat, pour y revenir depuis l'appareil photo (« ajouter une photo »). */
    val previous: IdPhase.Results? = null,
    val plantNetError: PlantNetError? = null,
    val plantNetLeft: Int? = null,
)

class IdentifyViewModel(
    private val files: PhotoFiles,
    private val classifier: LocalClassifier,
    private val resolver: CandidateResolver,
    private val plantNet: PlantNetClient,
    val place: IdentifyPlace,
    val history: IdentificationHistory,
    private val lang: String,
    private val precise: ClassifieurPrecision,
    val precision: PrecisionStore,
) : ViewModel() {
    private val _ui = MutableStateFlow(IdentifyUi())
    val ui: StateFlow<IdentifyUi> = _ui.asStateFlow()

    /** Vérification en ligne proposée seulement si une clé ou un relais est configuré. */
    val plantNetAvailable: Boolean get() = plantNet.available

    private var session = 0L
    private var run = 0L
    /** Résultat déjà affiché, encore en cours d'affinage : une nouvelle action peut l'interrompre. */
    private val refining get() = _ui.value.previous?.outcome?.refining == true
    private var job: Job? = null

    init { viewModelScope.launch { history.load() } }

    fun setMode(m: IdMode) = _ui.update { if (it.phase == IdPhase.Camera && it.photos.isEmpty()) it.copy(mode = m) else it }

    fun newCapture(): File = files.newCapture()

    fun captured(raw: File, frame: ViewFrame?) = add { files.fromCapture(raw, frame) }

    fun captureFailed() = _ui.update { it.copy(phase = IdPhase.Failed(IdFailure.CAPTURE)) }

    fun picked(uri: Uri) = add { files.fromUri(uri) }

    private fun add(prepare: () -> File) {
        if (_ui.value.photos.size >= IdRules.MAX_PHOTOS) return
        if (job?.isActive == true) { if (refining) job?.cancel() else return }
        job = viewModelScope.launch {
            val f = try { withContext(Dispatchers.IO) { prepare() } } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                Log.w(TAG, "photo illisible", e)
                _ui.update { it.copy(phase = IdPhase.Failed(IdFailure.READ)) }
                return@launch
            }
            if (_ui.value.photos.isEmpty()) session = System.currentTimeMillis()
            _ui.update { it.copy(photos = it.photos + IdPhoto(f), phase = IdPhase.Analyzing(f, online = false), plantNetError = null) }
            analyse()
        }
    }

    /** Analyse sur le téléphone. L'animation dure exactement le temps du calcul. */
    private suspend fun analyse() {
        val s = _ui.value
        run++
        try {
            val where = if (s.mode == IdMode.PLANT) place.current() else null
            var quick: LocalResult? = null
            classifier.classify(s.photos.map { it.file }, s.mode, where?.zones.orEmpty()) { place.prior }.collect {
                quick = it
                present(s, it, where, checking = !it.partial && it.flaw == null && precise.handles(s.mode))
            }
            quick?.let { if (it.flaw == null && precise.handles(s.mode)) check(s, it, where) }
        } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            Log.e(TAG, "analyse impossible", e)
            _ui.update { it.copy(phase = IdPhase.Failed(IdFailure.ENGINE)) }
        }
    }

    /** Mode précision, après le résultat rapide. En cas d'échec, le résultat rapide devient le résultat. */
    private suspend fun check(s: IdentifyUi, quick: LocalResult, where: PlaceUse?) {
        val r = try { precise.read(quick.read, quick.byPhoto) } catch (e: PrecisionException) {
            present(s, quick, where, failure = e.reason); return
        }
        // Une plante que seul le résultat rapide évoquait nettement garde son alerte de toxicité.
        val sure = classifier.rank(r, s.mode, where?.zones.orEmpty()) { place.prior }
        present(s, sure, where, by = PreciseBy(r.photoMs), also = quick.plants.filter { q -> q.second >= LOOKALIKE && sure.plants.none { it.first == q.first } })
    }

    private suspend fun present(
        s: IdentifyUi, r: LocalResult, where: PlaceUse?, checking: Boolean = false, by: PreciseBy? = null, failure: PrecisionFailure? = null, also: List<Pair<PlantClass, Float>> = emptyList(),
    ) {
        val list = if (s.mode == IdMode.PLANT) resolver.plants(r.plants.map { it.first.key to it.second }, lang, fragile = r.plants.filter { it.first.fragile }.map { it.first.key }.toSet())
            .map { c -> if (c.saved.name in r.outside) c.copy(outside = true, cultivated = place.prior.cultivated(c.saved.name)) else c }
            else resolver.produce(r.produce.filter { it.second >= IdRules.MIN_SHOWN }, lang)
        // Mode fruit ou légume : une plante dangereuse que la photo évoque aussi est signalée.
        val lookalikes = if (s.mode == IdMode.PRODUCE) {
            val known = list.mapNotNull { it.scientific }.toSet()
            resolver.plants((r.plants.filter { it.second >= LOOKALIKE } + also).distinctBy { it.first.key }.filter { it.first.key !in known }.map { it.first.key to it.second }, lang)
                .map { it.copy(lookalike = true) }
        } else resolver.plants((r.setAside.filter { it.second >= SET_ASIDE } + also).distinctBy { it.first.key }.map { it.first.key to it.second }, lang).map { it.copy(lookalike = true) }
        val nothing = if (s.mode == IdMode.PLANT) r.notPlant >= IdRules.NOT_PLANT else r.notProduce >= .5f && r.notProduce > (list.firstOrNull()?.score ?: 0f)
        show(list, lookalikes, IdMethod.ON_DEVICE, nothingSeen = nothing, refining = r.partial || checking, where = where, mushroom = nothing && s.mode == IdMode.PLANT && r.mushroom, level = r.level, genus = r.genus, flaw = r.flaw,
            checking = checking, by = by, failure = failure)
    }

    /** Lieu changé : le résultat du téléphone affiché est recalculé (les photos, elles, ne sont pas relues). */
    fun choosePlace(c: PlaceChoice) {
        place.choose(c)
        val o = (_ui.value.phase as? IdPhase.Results)?.outcome ?: _ui.value.previous?.outcome ?: return
        if (o.fromHistory || o.method != IdMethod.ON_DEVICE || o.mode != IdMode.PLANT || _ui.value.photos.isEmpty()) return
        if (job?.isActive == true && !refining) return
        job?.cancel()
        job = viewModelScope.launch { analyse() }
    }

    private suspend fun show(list: List<ResolvedCandidate>, lookalikes: List<ResolvedCandidate>, method: IdMethod, nothingSeen: Boolean, refining: Boolean = false, where: PlaceUse? = null, mushroom: Boolean = false,
        level: AnswerLevel = AnswerLevel.UNSURE, genus: String? = null, flaw: PhotoFlaw? = null,
        checking: Boolean = false, by: PreciseBy? = null, failure: PrecisionFailure? = null,
    ) {
        val s = _ui.value
        val cert = when {
            nothingSeen || flaw != null -> Certainty.NONE
            // Le grand modèle calcule encore : rien n'est affirmé avant sa réponse.
            checking -> IdRules.unsure(list.firstOrNull()?.score)
            level == AnswerLevel.SPECIES -> Certainty.LIKELY
            level == AnswerLevel.GENUS -> Certainty.GENUS
            else -> IdRules.unsure(list.firstOrNull()?.score)
        }
        val out = IdOutcome(s.mode, method, list, ToxRules.alerts(list.filter { it.score >= IdRules.MIN_SHOWN } + lookalikes, { it.tox }, { it.score }), cert, nothingSeen, !resolver.toxicityAvailable(), refining = refining, place = where, run = run, mushroom = mushroom, genus = genus, flaw = flaw,
            checking = checking, precise = by, preciseFailure = failure)
        val photo = s.photos.first().file
        val res = IdPhase.Results(out, photo)
        // L'utilisateur a pu repasser à l'appareil photo pendant l'affinage : il n'en est pas chassé.
        _ui.update { it.copy(phase = if (it.phase == IdPhase.Camera) it.phase else res, previous = res) }
        if (list.isNotEmpty() && !refining) history.save(SavedIdentification(session, s.mode.name, method.name, list.map { it.saved }, nothingSeen, level, genus, by != null), photo)
    }

    fun setOrgan(index: Int, organ: PlantOrgan) =
        _ui.update { s -> s.copy(photos = s.photos.mapIndexed { i, p -> if (i == index) p.copy(organ = organ) else p }) }

    /** Envoi à Pl@ntNet : uniquement sur ce geste, après l'information affichée à l'écran. */
    fun sendToPlantNet() {
        val s = _ui.value
        if (job?.isActive == true || s.photos.isEmpty() || !plantNet.available || s.phase !is IdPhase.Results) return
        val before = s.phase
        job = viewModelScope.launch {
            run++
            _ui.update { it.copy(phase = IdPhase.Analyzing(s.photos.first().file, online = true), plantNetError = null) }
            when (val r = plantNet.identify(s.photos.map { it.file to it.organ }, lang)) {
                is PlantNetReply.Failed -> _ui.update { it.copy(phase = before, plantNetError = r.error) }
                is PlantNetReply.Ok -> {
                    _ui.update { it.copy(plantNetLeft = r.remaining) }
                    val names = r.matches.filter { it.score >= IdRules.MIN_SHOWN }.take(IdRules.SHOWN)
                    val list = resolver.plants(names.map { it.scientificName to it.score.toFloat() }, lang, names.associate { it.scientificName to it.commonName })
                    show(list, emptyList(), IdMethod.PLANTNET, nothingSeen = list.isEmpty())
                }
            }
        }
    }

    /** Retour à l'appareil photo en gardant les photos déjà prises (même plante). */
    fun addPhoto() = _ui.update { it.copy(phase = IdPhase.Camera, plantNetError = null) }

    fun backToResults() = _ui.update { s -> s.previous?.let { s.copy(phase = it) } ?: s }

    fun reset() {
        job?.cancel()
        val mode = _ui.value.mode
        _ui.value = IdentifyUi(mode = mode)
        viewModelScope.launch(Dispatchers.IO) { if (_ui.value.photos.isEmpty()) files.clear() }
    }

    fun openSaved(item: SavedIdentification) {
        job?.cancel()
        job = viewModelScope.launch {
            val list = resolver.saved(item.candidates, lang)
            val c = when {
                item.nothingSeen -> Certainty.NONE
                item.level == AnswerLevel.SPECIES -> Certainty.LIKELY
                item.level == AnswerLevel.GENUS -> Certainty.GENUS
                else -> IdRules.unsure(list.firstOrNull()?.score)
            }
            val out = IdOutcome(item.idMode, item.idMethod, list, ToxRules.alerts(list.filter { it.score >= IdRules.MIN_SHOWN }, { it.tox }, { it.score }), c, item.nothingSeen, !resolver.toxicityAvailable(), fromHistory = true, genus = item.genus, precise = if (item.precise) PreciseBy(null) else null)
            _ui.value = IdentifyUi(mode = item.idMode, phase = IdPhase.Results(out, history.photo(item.id)))
        }
    }

    fun deleteSaved(id: Long) { viewModelScope.launch { history.delete(id) } }
    fun clearHistory() { viewModelScope.launch { history.clear() } }

    override fun onCleared() {
        CoroutineScope(Dispatchers.IO).launch { files.clear(); classifier.close(); precise.close() }
    }

    private companion object {
        const val TAG = "Identify"
        /** Plante évoquée par la photo en mode fruit ou légume : à partir de ce score, on regarde sa toxicité. */
        const val LOOKALIKE = .15f
        /** Plante écartée de la liste par le lieu : au-dessus de ce score d'origine, sa toxicité est tout de même signalée. */
        const val SET_ASIDE = .05f
    }
}
