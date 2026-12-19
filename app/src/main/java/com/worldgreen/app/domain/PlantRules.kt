package com.worldgreen.app.domain

import com.worldgreen.app.data.model.Plante
import java.text.Normalizer

/** Règles métier reprises du prototype HTML validé (src/template.html). */

enum class LawClass { BAN, REG, FREE, UNK }

data class PlantFlags(
    val comestible: Boolean,
    val medicinale: Boolean,
    val toxique: Boolean,
    val rare: Boolean,
    val interdit: Boolean,
    val reglementee: Boolean,
)

enum class PlantFilter { COMESTIBLE, MEDICINALE, TOXIQUE, RARE, REGLEMENTEE }

fun PlantFlags.has(f: PlantFilter): Boolean = when (f) {
    PlantFilter.COMESTIBLE -> comestible
    PlantFilter.MEDICINALE -> medicinale
    PlantFilter.TOXIQUE -> toxique
    PlantFilter.RARE -> rare
    PlantFilter.REGLEMENTEE -> reglementee
}

private val DIACRITICS = Regex("\\p{Mn}+")

/** Minuscules sans accents (recherche insensible aux accents). */
fun norm(s: String?): String =
    Normalizer.normalize(s?.trim().orEmpty().lowercase(), Normalizer.Form.NFD).replace(DIACRITICS, "")

fun lawClass(statut: String?): LawClass {
    val st = norm(statut)
    return when {
        st.startsWith("interdit") -> LawClass.BAN
        st.startsWith("reglement") -> LawClass.REG
        st.startsWith("libre") || st.startsWith("autoris") -> LawClass.FREE
        else -> LawClass.UNK
    }
}

fun hasNutrition(p: Plante): Boolean = p.nutrition?.pour100g?.values?.any { it != null } == true

private val TOXIC = Regex(
    "(^|[.;:]\\s*)(tr[èe]s |hautement |extr[êe]mement |fortement )?toxique\\b|v[ée]n[ée]neu|poison",
    RegexOption.IGNORE_CASE,
)
private val NOT_TOXIC = Regex("non toxique|aucune toxicit", RegexOption.IGNORE_CASE)
private val RARE_UICN = setOf("VU", "EN", "CR", "EW")

fun flagsOf(p: Plante): PlantFlags {
    val tox = p.securite?.toxicite?.trim().orEmpty()
    val laws = p.statutLegal.map { lawClass(it.statut) }
    val interdit = laws.any { it == LawClass.BAN }
    return PlantFlags(
        comestible = hasNutrition(p) || p.usagesAlimentaires.any { it.isNotBlank() },
        medicinale = p.medecineTraditionnelle.isNotEmpty(),
        toxique = TOXIC.containsMatchIn(tox) && !NOT_TOXIC.containsMatchIn(tox),
        rare = p.conservation?.planteRare == true ||
            p.conservation?.statutUicn?.trim()?.uppercase() in RARE_UICN,
        interdit = interdit,
        reglementee = interdit || laws.any { it == LawClass.REG },
    )
}

/** Résultat de recherche : `matchLabel` explique pourquoi la plante sort (synonyme, nom local). */
sealed interface MatchResult {
    data object NoMatch : MatchResult
    data class Match(val via: MatchVia? = null) : MatchResult
}

sealed interface MatchVia {
    data class Synonym(val value: String) : MatchVia
    data class Local(val nom: String, val langue: String?, val zone: String?) : MatchVia
}

/** Recherche par nom courant, scientifique, synonyme ou nom local (même ordre que le prototype). */
fun matchPlant(p: Plante, rawQuery: String): MatchResult {
    val q = norm(rawQuery)
    if (q.isEmpty()) return MatchResult.Match()
    if (norm(p.nomCourant).contains(q) || norm(p.nomScientifique).contains(q)) return MatchResult.Match()
    p.synonymes.firstOrNull { norm(it).contains(q) }?.let { return MatchResult.Match(MatchVia.Synonym(it.trim())) }
    p.nomsLocaux.firstOrNull { norm(it.nom).contains(q) }?.let {
        return MatchResult.Match(MatchVia.Local(it.nom!!.trim(), it.langue?.trim(), it.zone?.trim()))
    }
    return MatchResult.NoMatch
}

enum class Evidence { TRADITIONNEL, LABORATOIRE, ESSAIS_HUMAINS, INCONNU }

fun evidenceOf(niveau: String?): Evidence {
    val x = norm(niveau)
    return when {
        "essai" in x || "human" in x -> Evidence.ESSAIS_HUMAINS
        "labo" in x -> Evidence.LABORATOIRE
        "trad" in x -> Evidence.TRADITIONNEL
        else -> Evidence.INCONNU
    }
}

/** Gamification du profil (identique au prototype). */
data class Progress(val xp: Int, val level: Int, val progress: Float)

fun progressOf(seen: Int, favorites: Int, visitedMap: Boolean, readMed: Boolean): Progress {
    val xp = seen * 10 + favorites * 5 + (if (visitedMap) 5 else 0) + (if (readMed) 5 else 0)
    return Progress(xp, 1 + xp / 30, ((xp % 30) / 30f).coerceAtLeast(0.02f))
}

/** Apports de référence d'un adulte (règlement UE 1169/2011) pour les barres de nutrition. */
data class NutrientRef(val key: String, val unit: String, val reference: Double)

val NUTRIENTS = listOf(
    NutrientRef("energie_kcal", "kcal", 2000.0),
    NutrientRef("proteines_g", "g", 50.0),
    NutrientRef("lipides_g", "g", 70.0),
    NutrientRef("glucides_g", "g", 260.0),
    NutrientRef("fibres_g", "g", 25.0),
    NutrientRef("calcium_mg", "mg", 800.0),
    NutrientRef("fer_mg", "mg", 14.0),
    NutrientRef("magnesium_mg", "mg", 375.0),
    NutrientRef("potassium_mg", "mg", 2000.0),
    NutrientRef("vitamine_c_mg", "mg", 80.0),
    NutrientRef("vitamine_a_ug", "µg", 800.0),
)

/** Compare deux noms scientifiques sur « Genre espèce » (ignore auteur et accents). */
fun sameSpecies(a: String?, b: String?): Boolean {
    fun key(s: String?) = norm(s).split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString(" ")
    val ka = key(a)
    return ka.isNotEmpty() && ka == key(b)
}

private val PROTECTED_UICN = setOf("VU", "EN", "CR", "EW")
private val CITES = Regex("cites", RegexOption.IGNORE_CASE)

/**
 * Espèce protégée ou menacée (prototype isProtected) : plante rare, statut UICN VU/EN/CR/EW,
 * ou mention CITES dans le statut légal. Affiche le bouton « Signaler une atteinte ».
 */
fun isProtected(p: Plante): Boolean =
    p.conservation?.planteRare == true ||
        p.conservation?.statutUicn?.trim()?.uppercase() in PROTECTED_UICN ||
        p.statutLegal.any { CITES.containsMatchIn(listOf(it.statut, it.detail, it.pays).joinToString(" ") { s -> s.orEmpty() }) }

/** Pays de signalement par défaut (prototype openAtteinte) : France ou Cameroun d'après le statut légal, sinon Cameroun. */
enum class HarmCountry { CM, FR, OTHER }

fun defaultHarmCountry(p: Plante): HarmCountry {
    for (l in p.statutLegal) {
        val n = norm(l.pays)
        if (n.startsWith("france")) return HarmCountry.FR
        if (n.contains("cameroun") || n.contains("cameroon")) return HarmCountry.CM
    }
    return HarmCountry.CM
}
