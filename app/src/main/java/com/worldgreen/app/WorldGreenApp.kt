package com.worldgreen.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.worldgreen.app.data.images.Net
import com.worldgreen.app.di.AppContainer
import okio.Path.Companion.toOkioPath
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration

class WorldGreenApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Demarrage.etape("application")
        container = AppContainer(this)
        // Base des fiches ouverte tout de suite, pendant que l'écran se crée.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { container.plants.observePlants().first() }
        // Catalogue mondial : décompression en tâche de fond (une seule fois par version), progression sur l'Accueil.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            container.catalogue.prepare()
            // Base chimique (pilier Chimie) : décompression + index, après le catalogue.
            com.worldgreen.app.data.chimie.ChimieRepository.get(this@WorldGreenApp).prepare()
        }

        // Photos dont l'effacement avait échoué : repris sans attendre l'ouverture de la carte ou du profil.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            if (com.worldgreen.app.data.community.CommunityRepository.hasPhotosToDelete(this@WorldGreenApp)) container.community
        }

        // osmdroid : configuration + User-Agent identifiant l'appli (exigé par les serveurs de tuiles OSM).
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = BuildConfig.APPLICATION_ID

        // La publicité n'est pas démarrée ici : voir Ads.awaitTurn (30 s après l'Accueil, et sur l'Accueil seulement).
    }

    /**
     * Chargeur d'images Coil unique : client OkHttp partagé (User-Agent explicite), cache mémoire et
     * cache disque de 300 Mo (vignettes et photos réutilisées hors ligne).
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.imageClient })) }
            .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.20).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(300L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}
