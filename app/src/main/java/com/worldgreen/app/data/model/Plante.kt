package com.worldgreen.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Fiche plante telle que décrite dans SCHEMA.md (un fichier JSON par plante dans assets/plantes/).
 * Tout est nullable / avec valeur par défaut : une donnée inconnue vaut null ou liste vide.
 */
@Serializable
data class Plante(
    val id: String,
    @SerialName("nom_courant") val nomCourant: String? = null,
    @SerialName("nom_scientifique") val nomScientifique: String? = null,
    val auteur: String? = null,
    val synonymes: List<String> = emptyList(),
    val famille: String? = null,
    @SerialName("noms_locaux") val nomsLocaux: List<NomLocal> = emptyList(),
    @SerialName("description_courte") val descriptionCourte: String? = null,
    val repartition: Repartition? = null,
    val decouverte: Decouverte? = null,
    val conservation: Conservation? = null,
    val nutrition: Nutrition? = null,
    @SerialName("usages_alimentaires") val usagesAlimentaires: List<String> = emptyList(),
    val chimie: List<Molecule> = emptyList(),
    @SerialName("medecine_traditionnelle") val medecineTraditionnelle: List<UsageTraditionnel> = emptyList(),
    val securite: Securite? = null,
    @SerialName("statut_legal") val statutLegal: List<StatutLegal> = emptyList(),
    val sources: List<Source> = emptyList(),
) {
    /** Nom affiché : nom courant, sinon scientifique (même règle que le prototype). */
    val displayName: String
        get() = nomCourant?.trim().takeUnless { it.isNullOrEmpty() }
            ?: nomScientifique?.trim().takeUnless { it.isNullOrEmpty() }
            ?: "—"
}

@Serializable
data class NomLocal(val nom: String? = null, val langue: String? = null, val zone: String? = null)

@Serializable
data class Repartition(val origine: String? = null, val introduite: String? = null, val cultivee: String? = null)

@Serializable
data class Decouverte(
    val auteur: String? = null,
    val annee: Int? = null,
    @SerialName("lieu_type") val lieuType: String? = null,
)

@Serializable
data class Conservation(
    @SerialName("statut_uicn") val statutUicn: String? = null,
    @SerialName("plante_rare") val planteRare: Boolean? = null,
)

@Serializable
data class Nutrition(
    val partie: String? = null,
    val etat: String? = null,
    /** Clés : energie_kcal, proteines_g, lipides_g, glucides_g, fibres_g, calcium_mg, fer_mg, magnesium_mg, potassium_mg, vitamine_c_mg, vitamine_a_ug */
    @SerialName("pour_100g") val pour100g: Map<String, Double?> = emptyMap(),
    val source: String? = null,
)

@Serializable
data class Molecule(
    val molecule: String? = null,
    val classe: String? = null,
    @SerialName("action_connue") val actionConnue: String? = null,
    @SerialName("pubchem_cid") val pubchemCid: Long? = null,
)

@Serializable
data class UsageTraditionnel(
    val culture: String? = null,
    val usage: String? = null,
    val partie: String? = null,
    val preparation: String? = null,
    @SerialName("niveau_preuve") val niveauPreuve: String? = null,
    @SerialName("commentaire_science") val commentaireScience: String? = null,
    val source: String? = null,
)

@Serializable
data class Securite(
    val toxicite: String? = null,
    @SerialName("parties_dangereuses") val partiesDangereuses: String? = null,
    val interactions: String? = null,
    @SerialName("contre_indications") val contreIndications: String? = null,
)

@Serializable
data class StatutLegal(
    val pays: String? = null,
    val statut: String? = null,
    val detail: String? = null,
    val source: String? = null,
)

@Serializable
data class Source(val titre: String? = null, val url: String? = null)

/** Entrée de assets/photos/credits.json */
@Serializable
data class PhotoCredit(
    val photographe: String? = null,
    val licence: String? = null,
    @SerialName("url_photo") val urlPhoto: String? = null,
    /** Nom du fichier Wikimedia (sert à signaler un « fruit immature » dans le crédit). */
    val fichier: String? = null,
)
