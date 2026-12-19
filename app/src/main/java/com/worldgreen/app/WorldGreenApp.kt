package com.worldgreen.app

import android.app.Application
import com.worldgreen.app.ads.Ads
import com.worldgreen.app.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration

class WorldGreenApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Catalogue mondial : décompression en tâche de fond (une seule fois par version), progression sur l'Accueil.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { container.catalogue.prepare() }

        // osmdroid : configuration + User-Agent identifiant l'appli (exigé par les serveurs de tuiles OSM).
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID

        // TODO RGPD : appeler Ads.gatherConsent() depuis MainActivity puis initialiser seulement si consentement.
        Ads.initialize(this)
    }
}
