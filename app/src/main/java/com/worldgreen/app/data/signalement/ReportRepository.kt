package com.worldgreen.app.data.signalement

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.worldgreen.app.data.community.CommunityRepository
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.data.community.preparePhoto
import com.worldgreen.app.data.community.then
import com.worldgreen.app.domain.community.CommunityParsing
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.signalement.AccessReason
import com.worldgreen.app.domain.signalement.CONSENT_VERSION
import com.worldgreen.app.domain.signalement.Queue
import com.worldgreen.app.domain.signalement.QueueFilter
import com.worldgreen.app.domain.signalement.REPORT_PHOTO_BYTES
import com.worldgreen.app.domain.signalement.RejectReason
import com.worldgreen.app.domain.signalement.ReportDraft
import com.worldgreen.app.domain.signalement.ReportService
import com.worldgreen.app.domain.signalement.ReporterContact
import com.worldgreen.app.domain.signalement.SentReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/** Ce que l'on sait du service. Tant que le serveur n'a pas répondu « ouvert », rien ne peut être envoyé. */
sealed interface ServiceState {
    data object Loading : ServiceState
    data class Open(val service: ReportService) : ServiceState
    /** Base pas encore installée, envois fermés, ou personne pour vérifier. */
    data object Closed : ServiceState
    data class Unknown(val trouble: Trouble) : ServiceState
}

/**
 * Signalements d'une plante interdite ou de la destruction d'une espèce protégée. À la différence des observations de la
 * carte, un brouillon n'est JAMAIS envoyé tout seul : [send] n'est appelé qu'après la confirmation de l'utilisateur.
 */
class ReportRepository(private val context: Context, private val community: CommunityRepository) {
    private val json = CommunityParsing.json
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _service = MutableStateFlow<ServiceState>(ServiceState.Loading)
    val service: StateFlow<ServiceState> = _service

    private fun <T> decode(s: KSerializer<T>, text: String): Reply<T> =
        runCatching { json.decodeFromString(s, text) }.fold({ Reply.Ok(it) }, { Reply.Failed(Trouble.Unavailable) })

    suspend fun refreshService() {
        _service.value = when (val r = community.anyone("wg_sig_etat") {}.then { decode(ReportService.serializer(), it) }) {
            is Reply.Ok -> if (r.value.open) ServiceState.Open(r.value) else ServiceState.Closed
            is Reply.Failed -> if (r.trouble == Trouble.NotInstalled || r.trouble == Trouble.NotConfigured) ServiceState.Closed else ServiceState.Unknown(r.trouble)
        }
    }

    /* ---------------------------------------------------------------- brouillons */

    /** Fichier privé, hors sauvegarde Android : un brouillon peut contenir une position exacte. */
    private val dir get() = File(context.noBackupFilesDir, "signalements").apply { mkdirs() }
    private val file get() = File(dir, "brouillons.json")
    private val serializer = ListSerializer(ReportDraft.serializer())
    private val lock = Mutex()
    private var loaded = false
    private val _drafts = MutableStateFlow<List<ReportDraft>>(emptyList())
    val drafts: StateFlow<List<ReportDraft>> = _drafts

    private suspend fun edit(change: (List<ReportDraft>) -> List<ReportDraft>) = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!loaded) {
                _drafts.value = runCatching { json.decodeFromString(serializer, file.readText()) }.getOrElse {
                    if (file.exists()) file.renameTo(File(dir, "brouillons.illisible.json")) // jamais effacé en silence
                    emptyList()
                }
                loaded = true
            }
            val next = change(_drafts.value)
            if (next != _drafts.value) {
                val tmp = File(dir, "brouillons.tmp")
                tmp.writeText(json.encodeToString(serializer, next))
                check(tmp.renameTo(file)) { "écriture du brouillon impossible" }
                _drafts.value = next
            }
            // Photos remplacées ou abandonnées : aucune ne reste sur le téléphone sans son brouillon.
            val used = next.mapNotNull { it.photoFile }.toSet() + pendingPhotos
            dir.listFiles { f -> f.extension == "jpg" && f.name !in used }?.forEach { it.delete() }
        }
    }

    /** Photos préparées par un formulaire ouvert dont le brouillon n'est pas encore écrit. */
    @Volatile private var pendingPhotos = emptySet<String>()

    suspend fun draft(id: String): ReportDraft? { edit { it }; return _drafts.value.firstOrNull { it.id == id } }
    suspend fun loadDrafts() = edit { it }
    /** Survit à la fermeture de l'écran. */
    fun keep(d: ReportDraft) { scope.launch { save(d) } }
    suspend fun save(d: ReportDraft) = edit { l -> l.filter { it.id != d.id } + d.copy(updatedAt = System.currentTimeMillis()) }.also { pendingPhotos = pendingPhotos - setOfNotNull(d.photoFile) }
    suspend fun drop(id: String) = edit { l -> l.filter { it.id != id } }

    fun photo(name: String) = File(dir, name)
    suspend fun importPhoto(uri: Uri): String? {
        val jpeg = preparePhoto(context, uri, REPORT_PHOTO_BYTES) ?: return null
        val name = "${UUID.randomUUID()}.jpg"
        pendingPhotos = pendingPhotos + name
        return withContext(Dispatchers.IO) { runCatching { photo(name).writeBytes(jpeg); name }.getOrNull() }
    }

    /* ---------------------------------------------------------------- auteur */

    /** Envoi confirmé par l'utilisateur. Le brouillon n'est effacé que lorsque le serveur a rendu le signalement enregistré. */
    suspend fun send(d: ReportDraft): Reply<SentReport> {
        save(d)
        val photo = d.photoFile?.let { f ->
            withContext(Dispatchers.IO) { runCatching { Base64.encodeToString(photo(f).readBytes(), Base64.NO_WRAP) }.getOrNull() } ?: return Reply.Failed(Trouble.Refused("WG_PHOTO"))
        }
        val r = community.call("wg_sig_envoyer") {
            put("p_id_client", d.id); put("p_type", d.kindCode); put("p_jour", d.day); put("p_description", d.description.trim()); put("p_accord_version", CONSENT_VERSION)
            put("p_espece", d.species.trim().ifEmpty { null }); put("p_lieu", d.place.trim().ifEmpty { null })
            if (d.hasPin) { put("p_lat", d.lat); put("p_lon", d.lon); put("p_precision_m", d.accuracyM?.coerceIn(1, 5000)) }
            put("p_photo", photo)
        }.then { decode(SentReport.serializer(), it) }
        if (r is Reply.Ok) drop(d.id)
        if (r is Reply.Failed && r.trouble == Trouble.Refused("WG_SIG_FERME")) _service.value = ServiceState.Closed
        return r
    }

    suspend fun mine(): Reply<List<SentReport>> = community.call("wg_sig_miens").then { decode(ListSerializer(SentReport.serializer()), it) }
    suspend fun withdraw(id: String): Reply<SentReport> = community.call("wg_sig_supprimer") { put("p_id", id) }.then { decode(SentReport.serializer(), it) }

    /* ---------------------------------------------------------------- administrateur (rôle contrôlé par le serveur à chaque appel) */

    /** Vrai seulement si le serveur le confirme ; toute panne vaut non. */
    suspend fun isAdmin(): Boolean = (community.call("wg_sig_role").then { decode(Boolean.serializer(), it) } as? Reply.Ok)?.value == true

    suspend fun queue(f: QueueFilter, after: String?): Reply<Queue> = community.call("wg_sig_admin_liste") { put("p_filtre", f.code); put("p_apres", after) }.then { decode(Queue.serializer(), it) }
    suspend fun detail(id: String): Reply<SentReport> = community.call("wg_sig_admin_detail") { put("p_id", id) }.then { decode(SentReport.serializer(), it) }
    suspend fun adminPhoto(id: String): Reply<ByteArray?> = community.call("wg_sig_admin_photo") { put("p_id", id) }.then { decode(String.serializer().nullable, it) }
        .then { b -> runCatching { b?.let { Base64.decode(it, Base64.DEFAULT) } }.fold({ Reply.Ok(it) }, { Reply.Failed(Trouble.Unavailable) }) }

    suspend fun verify(id: String, note: String) = decide(id, "verifier", null, note)
    suspend fun reject(id: String, reason: RejectReason, note: String) = decide(id, "rejeter", reason.code, note)
    private suspend fun decide(id: String, decision: String, reason: String?, note: String): Reply<SentReport> =
        community.call("wg_sig_admin_decider") { put("p_id", id); put("p_decision", decision); put("p_motif", reason); put("p_note", note.trim()) }.then { decode(SentReport.serializer(), it) }

    /** Inscrit au journal par le serveur. Le résultat n'est ni enregistré, ni mis en cache. */
    suspend fun contact(id: String, reason: AccessReason, why: String): Reply<ReporterContact> =
        community.call("wg_sig_admin_contact") { put("p_id", id); put("p_raison", reason.code); put("p_precision", why.trim()) }.then { decode(ReporterContact.serializer(), it) }
    suspend fun extend(id: String, days: Int, reason: AccessReason, why: String): Reply<SentReport> =
        community.call("wg_sig_admin_prolonger") { put("p_id", id); put("p_jours", days); put("p_raison", reason.code); put("p_precision", why.trim()) }.then { decode(SentReport.serializer(), it) }
}
