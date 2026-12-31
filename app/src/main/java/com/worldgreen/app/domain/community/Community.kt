package com.worldgreen.app.domain.community

import com.worldgreen.app.domain.BlurGrid
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.ObservationGuard
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.SafeObservation
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.floor

/**
 * Observations partagées par les utilisateurs : modèles et règles sans dépendance Android (testés par CommunityTest).
 * Le SERVEUR décide seul du floutage et des refus (supabase/migrations) ; ces règles servent à prévenir l'utilisateur
 * avant l'envoi et à ne jamais afficher plus que permis.
 */

enum class PlantKind(val code: String) {
    WILD("sauvage"), CULTIVATED("cultivee");
    companion object { fun of(code: String?) = entries.firstOrNull { it.code == code } ?: WILD }
}

enum class ReportReason(val code: String) {
    WRONG_PLANT("mauvaise_plante"), WRONG_PLACE("mauvais_lieu"), PRIVATE_PLACE("lieu_prive"), OFFENSIVE("contenu_deplace"), OTHER("autre")
}

/** Observation telle que publiée par le serveur. Aucun champ ne contient de compte, d'e-mail ni de date exacte. */
@Serializable
data class SharedObservation(
    val id: String,
    @SerialName("nom") val species: String,
    @SerialName("famille") val family: String = "",
    val lat: Double,
    val lon: Double,
    @SerialName("rayon_m") val radiusM: Int,
    @SerialName("precision") val precisionCode: String,
    @SerialName("motif") val reason: String = "",
    @SerialName("mois") val month: String,
    @SerialName("genre") val kindCode: String,
    val note: String = "",
    val photo: String? = null,
    @SerialName("pseudonyme") val author: String,
    @SerialName("statut") val status: String,
    val confirmations: Int = 0,
    @SerialName("a_moi") val mine: Boolean = false,
    @SerialName("confirmee_par_moi") val confirmedByMe: Boolean = false,
) {
    val precision: Precision get() = when (precisionCode) {
        "exacte" -> Precision.EXACT
        "approximative" -> Precision.APPROXIMATE
        else -> Precision.BLURRED // code inconnu : le plus prudent
    }
    val kind get() = PlantKind.of(kindCode)
    val confirmed get() = status == "confirmee"
    val year: Int? get() = month.take(4).toIntOrNull()

    /** Forme commune à la carte et au guidage à pied (guideDecision). */
    fun toSafe() = SafeObservation(
        id = "wg:$id", species = species, lat = lat, lon = lon, radiusM = radiusM.toDouble(), precision = precision,
        licenses = emptyList(), basis = "HUMAN_OBSERVATION", year = year, date = month,
    )
}

@Serializable
data class SharedPage(val observations: List<SharedObservation> = emptyList(), @SerialName("tronque") val truncated: Boolean = false)

/** Observation de l'utilisateur, avec la position qu'il a donnée (visible de lui seul) et sa version publique. */
@Serializable
data class MyObservation(
    val id: String,
    @SerialName("nom") val species: String,
    @SerialName("jour") val day: String,
    @SerialName("genre") val kindCode: String,
    val note: String = "",
    val photo: String? = null,
    @SerialName("statut") val status: String,
    val lat: Double,
    val lon: Double,
    @SerialName("precision_m") val accuracyM: Int,
    @SerialName("approximative") val approximate: Boolean,
    @SerialName("publique") val public: SharedObservation? = null,
)

@Serializable
data class CommunityProfile(@SerialName("pseudonyme") val pseudonym: String? = null, @SerialName("moderateur") val moderator: Boolean = false)

@Serializable
data class ServerRule(@SerialName("regle") val rule: String, @SerialName("motif") val reason: String = "", @SerialName("nom") val name: String? = null)

/* ------------------------------------------------------------------ brouillons */

/** WAITING : à envoyer dès que possible. REFUSED : le serveur a refusé, l'utilisateur doit corriger. */
enum class DraftState { WAITING, REFUSED }

/** Ajout pas encore partagé. [id] est créé une fois pour toutes : le serveur s'en sert pour ne jamais créer de doublon. */
@Serializable
data class Draft(
    val id: String,
    val species: String,
    val family: String = "",
    val lat: Double,
    val lon: Double,
    val accuracyM: Int,
    val approximate: Boolean,
    val day: String,
    val kindCode: String,
    val note: String = "",
    /** Photo dans le stockage privé de l'appli (nom de fichier), déjà réduite et sans métadonnées. */
    val photoFile: String? = null,
    /** Nom de la photo une fois déposée ; gardé pour ne pas la déposer deux fois après une coupure. */
    val photoUploaded: String? = null,
    val state: DraftState = DraftState.WAITING,
    val refusal: String? = null,
    val createdAt: Long = 0,
    /** Compte destinataire, fixé au premier envoi : un brouillon ne part jamais sous un autre compte. */
    val account: String? = null,
)

/** Suite à donner après une tentative d'envoi. */
sealed interface SendOutcome {
    data class Sent(val public: SharedObservation) : SendOutcome
    /** Panne, pause, limite du jour, déconnexion : le brouillon attend, inchangé. */
    data object Later : SendOutcome
    data class Refused(val code: String) : SendOutcome
}

/** Refus définitifs : réessayer sans rien changer donnerait le même résultat. Tout autre code laisse le brouillon en attente. */
private val FINAL_REFUSALS = setOf(
    "WG_INTERDITE", "WG_HORS_CATALOGUE", "WG_POSITION", "WG_DATE", "WG_GENRE", "WG_NOTE", "WG_PHOTO", "WG_SUPPRIMEE", "WG_ID",
)
fun isFinalRefusal(code: String) = code in FINAL_REFUSALS

/** Brouillon après la tentative ; null = envoyé, à effacer. */
fun Draft.after(o: SendOutcome): Draft? = when (o) {
    is SendOutcome.Sent -> null
    SendOutcome.Later -> this
    is SendOutcome.Refused -> if (isFinalRefusal(o.code)) copy(state = DraftState.REFUSED, refusal = o.code) else this
}

/** Correction par l'utilisateur : même identifiant (l'ancien n'a rien créé), de nouveau à envoyer. */
fun Draft.corrected() = copy(state = DraftState.WAITING, refusal = null)

/* ------------------------------------------------------------------ position publique */

/** Pourquoi la zone publique est large ou non. */
enum class PlaceReason { EXACT, CHOSEN, IMPRECISE, THREATENED, PROTECTED, READING }

data class PublicPlace(val lat: Double, val lon: Double, val radiusM: Double, val precision: Precision, val reason: PlaceReason)

/** Même calcul que wg.maille du serveur (vecteurs communs : supabase/tests/mailles.csv). [scale] 1 = floutage, 10 = environ 1 km. */
fun cellCenter(lat: Double, lon: Double, scale: Int): Pair<Double, Double> {
    val stepLat = BlurGrid.LAT_STEP / scale
    val stepLon = BlurGrid.lonStep((floor(lat / BlurGrid.LAT_STEP + 1e-9) + .5) * BlurGrid.LAT_STEP) / scale
    return floor(lat / stepLat + 1e-9) * stepLat + stepLat / 2 to floor(lon / stepLon + 1e-9) * stepLon + stepLon / 2
}

/** Ce que tout le monde verra. [policy] ne vaut jamais FORBIDDEN ici : ces plantes sont refusées avant. */
fun publicPlace(policy: LocationPolicy, reason: PlaceReason, approximate: Boolean, lat: Double, lon: Double, accuracyM: Int): PublicPlace = when {
    policy != LocationPolicy.EXACT -> BlurGrid.cellOf(lat, lon).let { PublicPlace(it.centerLat, it.centerLon, it.radiusM, Precision.BLURRED, reason) }
    approximate -> cellCenter(lat, lon, 10).let { (a, o) -> PublicPlace(a, o, 1_000.0, Precision.APPROXIMATE, PlaceReason.CHOSEN) }
    accuracyM <= 250 -> PublicPlace(lat, lon, accuracyM.toDouble(), Precision.EXACT, PlaceReason.EXACT)
    else -> PublicPlace(lat, lon, accuracyM.toDouble(), Precision.APPROXIMATE, PlaceReason.IMPRECISE)
}

/** Position envoyée au serveur : en mode approximatif, le point exact ne quitte pas le téléphone. */
fun placeToSend(approximate: Boolean, lat: Double, lon: Double): Pair<Double, Double> = if (approximate) cellCenter(lat, lon, 10) else lat to lon

fun isValidPlace(lat: Double, lon: Double) = lat >= -84 && lat < 84 && lon >= -180 && lon < 180 && !(abs(lat) < 1e-9 && abs(lon) < 1e-9)

/**
 * Dernier contrôle avant affichage : une plante interdite est écartée et une espèce protégée reste en zone, même si le
 * serveur (listes plus anciennes que l'appli) avait répondu autrement.
 */
fun guardShared(list: List<SharedObservation>, ctx: GuardContext): List<SharedObservation> = list.mapNotNull { o ->
    when {
        LocationGuard.isForbidden(listOf(o.species), ctx) || !o.lat.isFinite() || !o.lon.isFinite() -> null
        o.precision != Precision.BLURRED && LocationGuard.isSensitive(listOf(o.species), o.family, ctx) ->
            ObservationGuard.blur(o.toSafe()).let { o.copy(lat = it.lat, lon = it.lon, radiusM = it.radiusM.toInt(), precisionCode = "floue", reason = "protegee", note = "") }
        else -> o
    }
}

/* ------------------------------------------------------------------ textes saisis */

const val NOTE_MAX = 280
private val UNSAFE = listOf(
    Regex("@|https?:|www\\.", RegexOption.IGNORE_CASE), Regex("\\d{1,3}\\s*[.,]\\s*\\d{3,}"), Regex("\\d\\s*(°|º|deg)", RegexOption.IGNORE_CASE),
    Regex("(\\d[ ./-]?){8,}"), Regex("[23456789CFGHJMPQRVWX]{4,8}\\+[23456789CFGHJMPQRVWX]{2,}", RegexOption.IGNORE_CASE),
)

/** Coordonnées, lien, e-mail ou téléphone : refusés aussi par le serveur (wg.texte_sur). */
fun isSafeText(s: String) = UNSAFE.none { it.containsMatchIn(s) }

private val PSEUDONYM = Regex("^[\\p{L}\\p{N}][\\p{L}\\p{N} _-]{1,22}[\\p{L}\\p{N}]$")
private val RESERVED = Regex("world ?green|moderat|modérat|admin", RegexOption.IGNORE_CASE)
fun isValidPseudonym(s: String) = s.trim().let { PSEUDONYM.matches(it) && !RESERVED.containsMatchIn(it) && isSafeText(it) }

/* ------------------------------------------------------------------ photo */

/**
 * true si le JPEG contient encore des métadonnées (EXIF/XMP, IPTC, commentaire). La photo est réencodée avant l'envoi ;
 * ce contrôle arrête l'envoi si un fabricant en rajoutait. Un fichier illisible compte comme non sûr.
 */
fun jpegHasMetadata(b: ByteArray): Boolean {
    fun u(i: Int) = b[i].toInt() and 0xFF
    if (b.size < 4 || u(0) != 0xFF || u(1) != 0xD8) return true
    var i = 2
    while (i + 3 < b.size) {
        if (u(i) != 0xFF) return true
        val marker = u(i + 1)
        if (marker == 0xFF) { i++; continue }
        if (marker == 0xDA) return false // début de l'image
        if (marker == 0xE1 || marker == 0xED || marker == 0xFE) return true
        i += 2 + (u(i + 2) shl 8) + u(i + 3)
    }
    return true
}

/* ------------------------------------------------------------------ réponses du serveur */

/** Ce qui peut empêcher un échange avec le serveur. */
sealed interface Trouble {
    data object NotConfigured : Trouble
    data object Offline : Trouble
    /** Projet gratuit mis en pause après une semaine sans activité. */
    data object Paused : Trouble
    /** Serveur en panne. */
    data object Unavailable : Trouble
    /** La base répond, mais cette fonction n'y est pas encore installée. */
    data object NotInstalled : Trouble
    data object SignedOut : Trouble
    /** Refus expliqué : code WG_… de la base ou error_code de la connexion. */
    data class Refused(val code: String) : Trouble
}

object CommunityParsing {
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Serializable private class ErrorBody(
        val message: String? = null, val code: kotlinx.serialization.json.JsonPrimitive? = null, @SerialName("error_code") val errorCode: String? = null,
        val msg: String? = null, val statusCode: String? = null, val error: String? = null,
    )

    private val WG = Regex("^WG_[A-Z_]+$")

    /** Traduit une réponse en échec. [body] n'est jamais montré tel quel à l'utilisateur. */
    fun trouble(http: Int, body: String): Trouble {
        if (http == 540) return Trouble.Paused
        val e = runCatching { json.decodeFromString(ErrorBody.serializer(), body) }.getOrNull()
        val wg = e?.message?.takeIf { WG.matches(it) }
        return when {
            wg == "WG_CONNEXION" -> Trouble.SignedOut
            wg == "WG_INDISPONIBLE" -> Trouble.Unavailable
            wg != null -> Trouble.Refused(wg)
            e?.errorCode != null -> Trouble.Refused(e.errorCode)
            e?.statusCode == "409" || e?.error == "Duplicate" -> Trouble.Refused("duplicate")
            http == 401 -> Trouble.SignedOut
            e?.code?.content == "PGRST202" -> Trouble.NotInstalled
            http == 429 -> Trouble.Refused("over_request_rate_limit")
            http == 413 -> Trouble.Refused("WG_PHOTO")
            else -> Trouble.Unavailable
        }
    }

    fun page(text: String): SharedPage? = runCatching { json.decodeFromString(SharedPage.serializer(), text) }.getOrNull()
    fun shared(text: String): SharedObservation? = runCatching { json.decodeFromString(SharedObservation.serializer(), text) }.getOrNull()
}
