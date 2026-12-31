package com.worldgreen.app.di

import android.content.Context
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.OnlineEnrichment
import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.data.local.AppDatabase
import com.worldgreen.app.data.remote.PlantNetClient

/** Injection manuelle : un seul conteneur créé par l'Application. */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val settings = SettingsRepository(app)
    private val database: AppDatabase by lazy { AppDatabase.create(app) }
    val plants: PlantRepository by lazy { PlantRepository(app, database.plantDao(), settings) }
    val plantNet: PlantNetClient by lazy { PlantNetClient() }
    /** Catalogue mondial (WCVP) : décompressé au premier lancement, lu en lecture seule. */
    val catalogue: CatalogueRepository by lazy { CatalogueRepository(app) }
    /** Compléments en ligne facultatifs (Wikipédia / Commons / Wikidata), mis en cache. */
    val enrichment: OnlineEnrichment by lazy { OnlineEnrichment(app) }
    /** Photos en ligne (iNaturalist puis Wikipédia/Commons), métadonnées en cache 6 semaines. */
    val photos: PhotoRepository by lazy { PhotoRepository(app) }
    /** Catalogue complet des aliments végétaux (USDA FoodData Central + Ciqual), lecture seule. */
    val foodCatalogue: com.worldgreen.app.data.foods.FoodCatalogueRepository by lazy { com.worldgreen.app.data.foods.FoodCatalogueRepository(app) }
    /** Noms locaux multilingues hors ligne (Wikidata + GBIF), carte des noms. */
    val localNames: com.worldgreen.app.data.noms.LocalNamesRepository by lazy { com.worldgreen.app.data.noms.LocalNamesRepository(app) }
    /** Nutrition des plantes (liens espèces <-> aliments USDA / Ciqual / FAO-INFOODS WAFCT). */
    val plantNutrition: com.worldgreen.app.data.nutrition.PlantNutritionRepository by lazy { com.worldgreen.app.data.nutrition.PlantNutritionRepository(app) }
    /** Filtres (aliments et plantes) : derniers choix mémorisés, index des espèces. */
    val filters: com.worldgreen.app.data.filters.FilterStore by lazy { com.worldgreen.app.data.filters.FilterStore(app) }
    val plantFilters: com.worldgreen.app.data.filters.PlantFilterRepository by lazy {
        com.worldgreen.app.data.filters.PlantFilterRepository(app, catalogue, localNames, plantNutrition)
    }
    /** Localisations GBIF (densité, observations, « Autour de moi »), derrière les garde-fous de domain/LocationGuard. */
    val gbif: com.worldgreen.app.data.geo.GbifRepository by lazy { com.worldgreen.app.data.geo.GbifRepository(app) }
    val mapIndex: com.worldgreen.app.data.geo.MapIndex by lazy {
        com.worldgreen.app.data.geo.MapIndex(plants, catalogue, localNames, plantNutrition, foodCatalogue)
    }
    /** Identification par photo : modèle embarqué (hors ligne), fiches reliées, historique local. */
    val classifier: com.worldgreen.app.data.identify.LocalClassifier by lazy { com.worldgreen.app.data.identify.LocalClassifier(app) }
    /** Mode précision (facultatif) : grand modèle téléchargé à la demande, puis utilisé sans réseau. */
    val precision: com.worldgreen.app.data.precision.PrecisionStore by lazy { com.worldgreen.app.data.precision.PrecisionStore(app) }
    val precise: com.worldgreen.app.data.precision.ClassifieurPrecision by lazy { com.worldgreen.app.data.precision.PrecisionClassifier(app, precision) }
    /** Lieu pris en compte par l'identification (désactivé par défaut), lu et utilisé sur le téléphone seulement. */
    val idPlace: com.worldgreen.app.data.identify.IdentifyPlace by lazy { com.worldgreen.app.data.identify.IdentifyPlace(app) }
    val idPhotos: com.worldgreen.app.data.identify.PhotoFiles by lazy { com.worldgreen.app.data.identify.PhotoFiles(app) }
    val idHistory: com.worldgreen.app.data.identify.IdentificationHistory by lazy { com.worldgreen.app.data.identify.IdentificationHistory(app) }
    val idResolver: com.worldgreen.app.data.identify.CandidateResolver by lazy {
        com.worldgreen.app.data.identify.CandidateResolver(plants, catalogue, foodCatalogue, localNames,
            com.worldgreen.app.data.medecine.MedecineRepository.get(app),
            com.worldgreen.app.data.securite.FoodSafetyRepository.get(app)) { com.worldgreen.app.data.identify.CandidateResolver.produceTable(app) }
    }
    /** Observations partagées par les utilisateurs (Supabase), brouillons et compte. */
    val community: com.worldgreen.app.data.community.CommunityRepository by lazy { com.worldgreen.app.data.community.CommunityRepository(app) }
    /** Signalements (plante interdite, espèce protégée) : jamais publics, envoyés seulement après confirmation. */
    val reports: com.worldgreen.app.data.signalement.ReportRepository by lazy { com.worldgreen.app.data.signalement.ReportRepository(app, community) }
}
