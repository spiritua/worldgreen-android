package com.worldgreen.app.domain

import kotlin.math.max
import kotlinx.serialization.Serializable

/** Précision affichée d'une observation. */
enum class Precision {
    /** Incertitude connue et faible : point. */
    EXACT,
    /** Donnée imprécise ou d'incertitude inconnue : cercle d'incertitude. */
    APPROXIMATE,
    /** Espèce sensible, statut inconnu ou position masquée par la source : maille de plusieurs kilomètres. */
    BLURRED,
}

/** Occurrence telle que publiée par GBIF. Reste en mémoire le temps du contrôle : ni affichée, ni enregistrée. */
class RawOccurrence(
    val key: Long,
    /** Tous les noms portés par l'enregistrement (espèce, nom accepté, nom d'origine). */
    val names: List<String?>,
    val species: String?,
    val family: String?,
    val lat: Double?,
    val lon: Double?,
    val uncertaintyM: Double?,
    val informationWithheld: String?,
    val dataGeneralizations: String?,
    val issues: List<String>,
    val iucn: String?,
    val license: String?,
    val basis: String?,
    val status: String?,
    val date: String?,
    val year: Int?,
    val observer: String?,
    val datasetKey: String?,
    val datasetName: String?,
)

/**
 * Observation contrôlée, seule forme qui circule dans l'appli. Pour [Precision.BLURRED], (lat, lon) est le centre
 * d'une maille fixe et le lien GBIF, l'observateur et la date exacte sont retirés, car la page GBIF donne le point.
 */
@Serializable
data class SafeObservation(
    val id: String,
    val species: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double,
    val precision: Precision,
    val licenses: List<String>,
    val basis: String,
    val year: Int? = null,
    val date: String? = null,
    val observer: String? = null,
    val datasetKeys: List<String> = emptyList(),
    val datasetName: String? = null,
    val count: Int = 1,
) {
    val gbifUrl: String? get() = if (precision == Precision.BLURRED) null else "https://www.gbif.org/occurrence/$id"
}

/** Licence GBIF reconnue (CC0, CC BY 4.0, CC BY-NC 4.0), sinon null : l'observation est alors écartée. */
fun gbifLicense(raw: String?): String? {
    val s = raw?.trim()?.lowercase()?.replace('_', '-') ?: return null
    return when {
        "publicdomain/zero" in s || s == "cc0-1-0" || s == "cc0" -> "CC0 1.0"
        "licenses/by-nc/4.0" in s || s == "cc-by-nc-4-0" -> "CC BY-NC 4.0"
        "licenses/by/4.0" in s || s == "cc-by-4-0" -> "CC BY 4.0"
        else -> null
    }
}

object ObservationGuard {
    private const val EXACT_MAX_M = 250.0
    private const val APPROX_MIN_M = 1_000.0
    /** Au-delà, l'enregistrement situe un pays ou une province, pas une plante. */
    private const val USELESS_M = 50_000.0
    private val BAD_ISSUES = setOf(
        "ZERO_COORDINATE", "COORDINATE_INVALID", "COORDINATE_OUT_OF_RANGE", "COUNTRY_COORDINATE_MISMATCH",
        "PRESUMED_SWAPPED_COORDINATE", "PRESUMED_NEGATED_LATITUDE", "PRESUMED_NEGATED_LONGITUDE",
    )

    /**
     * Contrôle d'un enregistrement ; null = ne jamais afficher. [expected] est la règle déjà calculée pour l'espèce
     * demandée (null pour « Autour de moi », où l'espèce n'est pas connue d'avance) : la plus stricte l'emporte.
     */
    fun sanitize(r: RawOccurrence, expected: LocationPolicy?, ctx: GuardContext = GuardContext()): SafeObservation? {
        if (expected == LocationPolicy.FORBIDDEN) return null
        val names = r.names + r.species
        if (LocationGuard.isForbidden(names, ctx)) return null
        val species = r.species?.takeIf { it.isNotBlank() } ?: return null
        val lat = r.lat?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
        val lon = r.lon?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
        if (lat == 0.0 && lon == 0.0) return null
        if (r.issues.any { it in BAD_ISSUES }) return null
        // GBIF renvoie « DETECTED » (constaté le 22/12/2026) même quand on filtre sur PRESENT ; toute autre valeur est rejetée.
        if (r.status != null && !r.status.equals("PRESENT", true) && !r.status.equals("DETECTED", true)) return null
        if (r.basis == "FOSSIL_SPECIMEN") return null
        val license = gbifLicense(r.license) ?: return null
        val unc = r.uncertaintyM?.takeIf { it.isFinite() && it >= 0 }
        if (unc != null && unc > USELESS_M) return null

        // Statut : celui de l'enregistrement s'il existe, sinon celui déjà vérifié pour l'espèce demandée.
        val own = if (r.iucn.isNullOrBlank() && expected == LocationPolicy.EXACT) {
            if (LocationGuard.isSensitive(names, r.family, ctx)) LocationPolicy.BLURRED else LocationPolicy.EXACT
        } else LocationGuard.policy(names, r.family, listOf(r.iucn), ctx)
        val masked = !r.informationWithheld.isNullOrBlank() || !r.dataGeneralizations.isNullOrBlank()

        val base = SafeObservation(
            id = r.key.toString(), species = species, lat = lat, lon = lon, radiusM = unc ?: 0.0, precision = Precision.EXACT,
            licenses = listOf(license), basis = r.basis.orEmpty(), year = r.year,
            date = r.date?.substringBefore('T')?.substringBefore('/')?.takeIf { it.isNotBlank() },
            observer = r.observer?.trim()?.takeIf { it.isNotEmpty() },
            datasetKeys = listOfNotNull(r.datasetKey), datasetName = r.datasetName?.trim()?.takeIf { it.isNotEmpty() },
        )
        return when {
            masked || own != LocationPolicy.EXACT || expected == LocationPolicy.BLURRED -> blur(base)
            unc != null && unc <= EXACT_MAX_M -> base
            else -> base.copy(precision = Precision.APPROXIMATE, radiusM = max(unc ?: 0.0, APPROX_MIN_M))
        }
    }

    /** Remplace la position par sa maille et retire tout ce qui permettrait de retrouver le point. */
    fun blur(o: SafeObservation): SafeObservation {
        if (o.precision == Precision.BLURRED) return o
        val c = BlurGrid.cellOf(o.lat, o.lon)
        return o.copy(
            id = "z${c.row}_${c.col}_${LocationGuard.binomial(o.species)}",
            lat = c.centerLat, lon = c.centerLon,
            radiusM = if (o.radiusM > c.radiusM) o.radiusM + c.radiusM else c.radiusM,
            precision = Precision.BLURRED, date = null, observer = null,
        )
    }

    /** Une seule zone par maille et par espèce, avec le nombre d'observations. */
    fun mergeZones(list: List<SafeObservation>): List<SafeObservation> {
        val (zones, points) = list.partition { it.precision == Precision.BLURRED }
        return points.distinctBy { it.id } + zones.groupBy { it.id }.values.map { g ->
            g.first().copy(
                radiusM = g.maxOf { it.radiusM }, count = g.sumOf { it.count }, year = g.mapNotNull { it.year }.maxOrNull(),
                licenses = g.flatMap { it.licenses }.distinct().sorted(), datasetKeys = g.flatMap { it.datasetKeys }.distinct(),
                datasetName = g.mapNotNull { it.datasetName }.distinct().singleOrNull(),
                basis = if (g.any { isSighting(it.basis) }) "HUMAN_OBSERVATION" else g.first().basis,
            )
        }
    }

    /** Observation de terrain, par opposition à un herbier, un jardin botanique ou une citation. */
    fun isSighting(basis: String) = basis == "HUMAN_OBSERVATION" || basis == "OBSERVATION" || basis == "MACHINE_OBSERVATION"
}

/** Distance jusqu'à l'observation, ou jusqu'au bord de la zone si elle n'est pas exacte. */
fun distanceTo(o: SafeObservation, lat: Double, lon: Double): Double =
    (distanceM(lat, lon, o.lat, o.lon) - if (o.precision == Precision.EXACT) 0.0 else o.radiusM).coerceAtLeast(0.0)

enum class GuideRefusal { FORBIDDEN, NOT_A_SIGHTING, OLD, TOO_FAR }

sealed interface GuideDecision {
    /** [zone] : le guidage s'arrête au bord du cercle de [radiusM] mètres. */
    data class Allowed(val lat: Double, val lon: Double, val radiusM: Double, val zone: Boolean, val sensitive: Boolean) : GuideDecision
    data class Refused(val reason: GuideRefusal) : GuideDecision
}

private const val GUIDE_MAX_M = 25_000.0
private const val GUIDE_MAX_YEARS = 20

/** Guidage à pied : observation de terrain récente et à portée de marche seulement. [distance] null = inconnue. */
fun guideDecision(o: SafeObservation, distance: Double?, currentYear: Int, ctx: GuardContext = GuardContext()): GuideDecision {
    val year = o.year
    return when {
        LocationGuard.isForbidden(listOf(o.species), ctx) -> GuideDecision.Refused(GuideRefusal.FORBIDDEN)
        !ObservationGuard.isSighting(o.basis) -> GuideDecision.Refused(GuideRefusal.NOT_A_SIGHTING)
        year == null || currentYear - year > GUIDE_MAX_YEARS -> GuideDecision.Refused(GuideRefusal.OLD)
        distance != null && distance > GUIDE_MAX_M -> GuideDecision.Refused(GuideRefusal.TOO_FAR)
        else -> GuideDecision.Allowed(
            o.lat, o.lon, if (o.precision == Precision.EXACT) 0.0 else o.radiusM,
            zone = o.precision != Precision.EXACT, sensitive = o.precision == Precision.BLURRED,
        )
    }
}
