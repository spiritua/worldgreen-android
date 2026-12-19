package com.worldgreen.app.di

import android.content.Context
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.OnlineEnrichment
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
}
