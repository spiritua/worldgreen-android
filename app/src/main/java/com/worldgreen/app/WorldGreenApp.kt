package com.worldgreen.app

import android.app.Application
import com.worldgreen.app.ads.Ads
import com.worldgreen.app.di.AppContainer
import org.osmdroid.config.Configuration

class WorldGreenApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // osmdroid : configuration + User-Agent identifiant l'appli (exigé par les serveurs de tuiles OSM).
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID

        // TODO RGPD : appeler Ads.gatherConsent() depuis MainActivity puis initialiser seulement si consentement.
        Ads.initialize(this)
    }
}
