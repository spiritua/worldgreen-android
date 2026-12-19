package com.worldgreen.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Fiche aliment (assets/aliments/<id>.json, schéma SCHEMA_ALIMENTS.md du prototype).
 * Valeurs pour l'aliment CRU (partie comestible). Inconnu = null.
 */
@Serializable
data class Aliment(
    val id: String,
    val nom: String? = null,
    val categorie: String? = null,
    val plante: AlimentPlante? = null,
    val etat: String? = null,
    @SerialName("portion_courante") val portionCourante: Portion? = null,
    /** Clés : voir domain/FoodRules.kt › FOOD_NUTRIENTS (energie_kcal, eau_g, proteines_g…). */
    @SerialName("pour_100g") val pour100g: Map<String, Double?> = emptyMap(),
    @SerialName("source_composition") val sourceComposition: SourceComposition? = null,
    @SerialName("index_glycemique") val indexGlycemique: IndexGlycemique? = null,
    val allergenes: List<String> = emptyList(),
    val saison: String? = null,
    val origine: String? = null,
    @SerialName("bon_a_savoir") val bonASavoir: List<String> = emptyList(),
    val sources: List<Source> = emptyList(),
) {
    val displayName: String
        get() = nom?.trim().takeUnless { it.isNullOrEmpty() } ?: "—"
}

@Serializable
data class AlimentPlante(
    @SerialName("nom_scientifique") val nomScientifique: String? = null,
    val partie: String? = null,
    @SerialName("id_fiche_plante") val idFichePlante: String? = null,
)

@Serializable
data class Portion(val libelle: String? = null, val g: Double? = null)

@Serializable
data class SourceComposition(
    val titre: String? = null,
    val url: String? = null,
    @SerialName("code_aliment") val codeAliment: String? = null,
)

@Serializable
data class IndexGlycemique(val valeur: Double? = null, val source: String? = null)
