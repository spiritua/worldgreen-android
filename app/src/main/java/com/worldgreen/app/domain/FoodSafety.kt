package com.worldgreen.app.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BiText(val fr: String, val en: String) {
    fun of(french: Boolean): String = if (french) fr else en
}

@Serializable
data class SafetySource(val titre: String, val url: String, @SerialName("titre_en") val titreEn: String? = null) {
    fun title(french: Boolean): String = if (french) titre else titreEn ?: titre
    /** Organisme seul, sans le titre de la page. */
    fun short(french: Boolean): String = title(french).substringBefore(if (french) " : " else ": ")
}

/**
 * Alerte d'une plante alimentaire (assets/securite/parties.json, écrit par scripts/securite/parties.py) :
 * [eaten] partie mangée, [risk] partie ou état à risque et effet, chaque fait venant de [sources].
 * Sans [risk], la partie en cause n'est pas connue : l'alerte générale reste.
 */
@Serializable
data class PartRule(
    @SerialName("niveau") val level: String,
    @SerialName("mange") val eaten: BiText? = null,
    @SerialName("risque") val risk: BiText? = null,
    @SerialName("allergie") val allergy: BiText? = null,
    @SerialName("animaux") val animals: BiText? = null,
    val sources: List<SafetySource> = emptyList(),
) {
    val strong: Boolean get() = level == "fort"
    val known: Boolean get() = risk != null
    /** Aliment courant, aucune partie signalée par la source : pas d'alerte en tête, l'usage rapporté reste dans la rubrique santé. */
    val common: Boolean get() = level == "courant"
}

object FoodSafety {
    private val json = Json { ignoreUnknownKeys = true }

    /** Clé : nom scientifique accepté. */
    fun parse(text: String): Map<String, PartRule> = json.decodeFromString(text)

    /**
     * Gravité affichée. [reported] : signal de la base médecine (déjà plafonné en mode fruit ou légume).
     * Une règle précise la partie, elle n'abaisse jamais un signal grave.
     */
    fun level(rule: PartRule?, reported: ToxLevel): ToxLevel = when {
        rule?.common == true -> if (reported == ToxLevel.SEVERE) reported else ToxLevel.NONE
        rule == null || !rule.known -> reported
        rule.strong -> maxOf(ToxLevel.FOOD, reported)
        reported == ToxLevel.SEVERE -> reported
        else -> ToxLevel.PARTS
    }
}
