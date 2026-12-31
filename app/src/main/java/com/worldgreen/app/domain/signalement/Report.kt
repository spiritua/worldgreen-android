package com.worldgreen.app.domain.signalement

import com.worldgreen.app.domain.community.isValidPlace
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate

/**
 * Signalement d'une plante interdite ou de la destruction d'une espèce protégée : modèles et règles sans dépendance Android
 * (ReportTest). Rien n'est public et aucune autorité n'est prévenue. Le SERVEUR contrôle tout de nouveau
 * (supabase/migrations/…_signalements.sql) ; ces règles servent à prévenir l'utilisateur avant l'envoi.
 */
enum class ReportKind(val code: String) {
    FORBIDDEN("plante_interdite"), DESTRUCTION("espece_protegee");
    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } }
}

/** Version du texte d'accord affiché avant l'envoi (sig_consent dans strings_signalements.xml). À augmenter s'il change de sens. */
const val CONSENT_VERSION = 1
const val DESCRIPTION_MIN = 20
const val DESCRIPTION_MAX = 1000
const val PLACE_MIN = 3
const val PLACE_MAX = 200
const val SPECIES_MAX = 120
const val REPORT_PHOTO_BYTES = 400_000

/** Brouillon, sur le téléphone seulement. [id] est créé une fois pour toutes : un envoi répété ne crée pas de doublon. */
@Serializable
data class ReportDraft(
    val id: String,
    val kindCode: String? = null,
    val species: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    /** Précision du GPS ; null : repère posé à la main. */
    val accuracyM: Int? = null,
    val place: String = "",
    val day: String,
    val description: String = "",
    /** Photo dans le stockage privé de l'appli, déjà réduite et sans métadonnées. */
    val photoFile: String? = null,
    val updatedAt: Long = 0,
) {
    val kind get() = ReportKind.of(kindCode)
    val hasPin get() = lat != null && lon != null
    /** Quelque chose a été saisi : mérite d'être gardé. Le type et la plante peuvent venir de la fiche d'où l'on arrive. */
    val worthKeeping get() = hasPin || place.isNotBlank() || description.isNotBlank() || photoFile != null
}

enum class ReportGap { KIND, SPECIES, PLACE, DATE, DESCRIPTION }

private val PERSONAL = listOf(Regex("@|https?:|www\\.", RegexOption.IGNORE_CASE), Regex("\\d([ .-]?\\d){8,}"))

/** E-mail, lien ou numéro de téléphone : refusés aussi par le serveur (wg.sig_texte_sur). Une date ou un nombre passe. */
fun hasPersonalData(s: String) = PERSONAL.any { it.containsMatchIn(s) }

fun speciesOk(s: String) = s.isBlank() || s.trim().length in 2..SPECIES_MAX && !hasPersonalData(s)
fun placeTextOk(s: String) = s.isBlank() || s.trim().length in PLACE_MIN..PLACE_MAX && !hasPersonalData(s)
fun descriptionOk(s: String) = s.trim().length in DESCRIPTION_MIN..DESCRIPTION_MAX && !hasPersonalData(s)

/** Ce qui manque ou ne va pas, dans l'ordre du formulaire. Vide : prêt à relire et à envoyer. */
fun ReportDraft.gaps(today: LocalDate): List<ReportGap> = buildList {
    if (kind == null) add(ReportGap.KIND)
    if (!speciesOk(species)) add(ReportGap.SPECIES)
    val d = runCatching { LocalDate.parse(day) }.getOrNull()
    if (d == null || d.isAfter(today) || d.year < 1950) add(ReportGap.DATE)
    val la = lat; val lo = lon
    val pinOk = la != null && lo != null && isValidPlace(la, lo)
    if (hasPin && !pinOk || !hasPin && place.isBlank() || !placeTextOk(place)) add(ReportGap.PLACE)
    if (!descriptionOk(description)) add(ReportGap.DESCRIPTION)
}

/** Réponse de wg_sig_etat : ouverture, limite et durées réglées sur le serveur. */
@Serializable
data class ReportService(
    @SerialName("ouvert") val open: Boolean = false,
    @SerialName("max_jour") val maxPerDay: Int = 5,
    @SerialName("jours_non_examine") val daysPending: Int = 365,
    @SerialName("jours_verifie") val daysVerified: Int = 365,
    @SerialName("jours_rejete") val daysRejected: Int = 90,
    @SerialName("jours_supprime") val daysWithdrawn: Int = 30,
    @SerialName("jours_journal") val daysJournal: Int = 730,
)

enum class ReportState { RECEIVED, VERIFIED, REJECTED, WITHDRAWN }

enum class RejectReason(val code: String) {
    INCOMPLETE("insuffisant"), OFF_TOPIC("hors_sujet"), DUPLICATE("doublon"), MISTAKEN("errone"), OTHER("autre");
    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } }
}

/** Seules raisons qui permettent à l'administrateur de voir les coordonnées ou de prolonger la conservation. */
enum class AccessReason(val code: String) {
    AUTHORITY("demande_autorite"), ABUSE("abus_avere");
    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } }
}

@Serializable data class SameAuthor(val total: Int = 0, @SerialName("rejetes") val rejected: Int = 0)
@Serializable data class JournalLine(val action: String, @SerialName("raison") val reason: String = "", @SerialName("precision") val detail: String = "", @SerialName("le") val at: String)

/** Signalement tel que le serveur le rend à son auteur ; les trois derniers champs n'existent que pour l'administrateur. */
@Serializable
data class SentReport(
    val id: String,
    @SerialName("type") val kindCode: String,
    @SerialName("espece") val species: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    @SerialName("precision_m") val accuracyM: Int? = null,
    @SerialName("lieu") val place: String? = null,
    @SerialName("jour") val day: String,
    val description: String = "",
    @SerialName("photo") val hasPhoto: Boolean = false,
    @SerialName("etat") val stateCode: String,
    @SerialName("motif") val reason: String? = null,
    val note: String = "",
    @SerialName("cree_le") val sentAt: String,
    @SerialName("decide_le") val decidedAt: String? = null,
    @SerialName("suppression_demandee_le") val withdrawnAt: String? = null,
    @SerialName("effacement_le") val erasedAt: String? = null,
    @SerialName("conserve_jusquau") val keptUntil: String? = null,
    @SerialName("meme_auteur") val sameAuthor: SameAuthor? = null,
    val journal: List<JournalLine> = emptyList(),
) {
    val kind get() = ReportKind.of(kindCode)
    val state get() = if (withdrawnAt != null) ReportState.WITHDRAWN else when (stateCode) {
        "verifie" -> ReportState.VERIFIED
        "rejete" -> ReportState.REJECTED
        else -> ReportState.RECEIVED
    }
}

/** Filtres de la file de vérification. */
enum class QueueFilter(val code: String) { RECEIVED("recu"), VERIFIED("verifie"), REJECTED("rejete"), WITHDRAWN("retire") }

@Serializable
data class QueueRow(
    val id: String,
    @SerialName("type") val kindCode: String,
    @SerialName("espece") val species: String? = null,
    @SerialName("lieu") val place: String? = null,
    @SerialName("position") val hasPosition: Boolean = false,
    @SerialName("jour") val day: String,
    @SerialName("cree_le") val sentAt: String,
    @SerialName("photo") val hasPhoto: Boolean = false,
) { val kind get() = ReportKind.of(kindCode) }

@Serializable
data class Queue(@SerialName("nombres") val counts: Map<String, Int> = emptyMap(), @SerialName("signalements") val rows: List<QueueRow> = emptyList())

/** Coordonnées de l'auteur : e-mail seulement, jamais gardées sur le téléphone de l'administrateur. */
@Serializable data class ReporterContact(val email: String, @SerialName("accord_le") val consentAt: String)

/** Horodatage de la base (« 2026-12-31T10:00:00.12+00:00 ») ; null s'il est illisible. */
fun parseInstant(s: String?): Instant? = s?.let { runCatching { java.time.OffsetDateTime.parse(it.replace(' ', 'T')).toInstant() }.getOrNull() }
