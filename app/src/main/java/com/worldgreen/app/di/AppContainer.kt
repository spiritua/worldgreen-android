package com.worldgreen.app.di

import android.content.Context
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.SettingsRepository
import com.worldgreen.app.data.local.AppDatabase
import com.worldgreen.app.data.remote.PlantNetClient

/** Injection manuelle : un seul conteneur créé par l'Application. */
class AppContainer(context: Context) {
    private val app = context.applicationContext
    val settings = SettingsRepository(app)
    private val database: AppDatabase by lazy { AppDatabase.create(app) }
    val plants: PlantRepository by lazy { PlantRepository(app, database.plantDao(), settings) }
    val plantNet: PlantNetClient by lazy { PlantNetClient() }
}
