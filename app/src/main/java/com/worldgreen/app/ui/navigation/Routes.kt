package com.worldgreen.app.ui.navigation

import kotlinx.serialization.Serializable

/** Destinations type-safe (Navigation Compose 2.8+). */
@Serializable data object HomeRoute
@Serializable data object IdentifyRoute
@Serializable data object MapRoute
@Serializable data object ProfileRoute
@Serializable data class DetailRoute(val id: String)

/**
 * Guidage à pied vers un point. Pour une plante rare, (lat, lon) est le CENTRE DE LA ZONE FLOUTÉE
 * et [radiusM] son rayon : le guidage s'arrête à l'entrée de la zone.
 * Coordonnées transmises en texte (types d'arguments de navigation garantis : String/Int/Long/Float/Boolean).
 */
@Serializable
data class GuideRoute(
    val plantId: String,
    val label: String,
    val latText: String,
    val lonText: String,
    val rare: Boolean,
    val radiusText: String = "0",
    /** Nom scientifique, recontrôlé à l'ouverture : sans lui, ou si la plante est interdite, pas de guidage. */
    val scientific: String = "",
) {
    constructor(plantId: String, label: String, lat: Double, lon: Double, rare: Boolean, radiusM: Double, scientific: String) :
        this(plantId, label, lat.toString(), lon.toString(), rare, radiusM.toString(), scientific)

    val lat: Double get() = latText.toDouble()
    val lon: Double get() = lonText.toDouble()
    val radiusM: Double get() = radiusText.toDoubleOrNull() ?: 0.0
}

/** Carte d'une plante, ouverte depuis une fiche plante ou aliment ([food] : nom de l'aliment). */
@Serializable data class PlantMapRoute(val scientific: String, val food: String? = null, val foodVerified: Boolean = true)

/** Ajout d'une plante sur la carte, visible par tous. [draftId] : reprise d'un brouillon ; [editId] : observation publiée. */
@Serializable data class AddObservationRoute(
    val scientific: String? = null, val latText: String? = null, val lonText: String? = null, val draftId: String? = null, val editId: String? = null,
)

/** Mes observations partagées, brouillons et compte. */
@Serializable data object MyObservationsRoute

/** Signalement d'une plante interdite ou d'une espèce protégée détruite. [draftId] : reprise d'un brouillon. */
@Serializable data class ReportRoute(val kind: String? = null, val species: String? = null, val draftId: String? = null)

/** Mes signalements : brouillons, état, suppression. */
@Serializable data object MyReportsRoute

/** Vérification des signalements : proposée seulement si le serveur confirme le rôle, qu'il contrôle à chaque appel. */
@Serializable data object ReportAdminRoute

/** Fiche aliment. */
@Serializable data class FoodRoute(val id: String)

/** Vue 3D annotée (WebView plein écran) d'une plante. */
@Serializable data class Viewer3DRoute(val plantId: String)

/** Fiche de base d'une espèce du catalogue mondial (WCVP). */
@Serializable data class CatalogueRoute(val id: Long)

/** Liste des familles botaniques du catalogue. */
@Serializable data object FamiliesRoute

/** Espèces d'une famille botanique. */
@Serializable data class FamilyRoute(val id: Long, val name: String)

/** Recherche inverse : plantes riches en un nutriment et/ou d'une zone WGSRPD (codes séparés par « + »). */
@Serializable data class ReverseRoute(val nutrient: String? = null, val region: String? = null, val regionLabel: String? = null)

/** Recherche inverse par usage traditionnel (« contre la toux »), avec niveaux de preuve. */
@Serializable data class MedecineSearchRoute(val query: String = "")

/** Filtres des aliments ([foods]) ou des plantes ; [query] = texte déjà saisi dans la loupe. */
@Serializable data class FiltersRoute(val foods: Boolean = false, val query: String = "")
