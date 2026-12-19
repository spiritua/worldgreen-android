package com.worldgreen.app.data.images

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Client HTTP partagé (API Wikimedia / iNaturalist et chargeur d'images Coil).
 * Les API Wikimedia exigent un User-Agent explicite avec un moyen de contact (politique User-Agent de la
 * Wikimedia Foundation) ; iNaturalist le demande aussi pour les applications.
 */
object Net {
    const val USER_AGENT = "WorldGreen/1.0 (github.com/spiritua/worldgreen-android)"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .build()
    }

    /**
     * Client des images (Coil) : même configuration, mais jusqu'à 16 téléchargements simultanés par serveur
     * (5 par défaut dans OkHttp) pour que toutes les vignettes visibles arrivent d'un coup.
     */
    val imageClient: OkHttpClient by lazy {
        client.newBuilder()
            .dispatcher(Dispatcher().apply { maxRequests = 48; maxRequestsPerHost = 16 })
            .build()
    }

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

/**
 * File d'attente à débit limité : une requête à la fois, espacées d'au moins [minGapMs].
 * Le Mutex de kotlinx.coroutines est équitable (premier arrivé, premier servi) ; une coroutine annulée
 * pendant l'attente (vignette sortie de l'écran) quitte la file sans faire de requête.
 */
class RateGate(private val minGapMs: Long) {
    private val mutex = Mutex()
    private var last = 0L

    suspend fun <T> run(block: suspend () -> T): T = mutex.withLock {
        val wait = last + minGapMs - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        try { block() } finally { last = System.currentTimeMillis() }
    }
}
