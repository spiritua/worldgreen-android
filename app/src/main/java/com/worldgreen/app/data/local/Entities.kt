package com.worldgreen.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Une fiche importée depuis assets/plantes/<id>.json.
 * Colonnes d'affichage + JSON complet (la fiche est décodée à la lecture).
 */
@Entity(tableName = "plants")
data class PlantEntity(
    @PrimaryKey val id: String,
    val nomCourant: String,
    val nomScientifique: String,
    val famille: String?,
    val json: String,
    val creditPhotographe: String?,
    val creditLicence: String?,
    val creditUrl: String?,
)

/** Données de l'utilisateur (conservées lors d'une mise à jour des fiches). */
@Entity(tableName = "user_plants")
data class UserPlantEntity(
    @PrimaryKey val plantId: String,
    /** Première consultation (collection). null = jamais vue. */
    val seenAt: Long? = null,
    val favorite: Boolean = false,
)

/** Une fiche aliment importée depuis assets/aliments/<id>.json (+ crédit de assets/photos_aliments/credits.json). */
@Entity(tableName = "foods")
data class FoodEntity(
    @PrimaryKey val id: String,
    val nom: String,
    val categorie: String?,
    val json: String,
    val hasPhoto: Boolean,
    val creditPhotographe: String?,
    val creditLicence: String?,
    val creditUrl: String?,
    val creditFichier: String?,
)
