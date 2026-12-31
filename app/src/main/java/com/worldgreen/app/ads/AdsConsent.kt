package com.worldgreen.app.ads

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.util.Log
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.worldgreen.app.BuildConfig
import com.worldgreen.app.domain.AdsRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/** Réponse à « Choix publicitaires » (Profil). */
enum class AdChoice { SHOWN, NOTHING, FAILED }

/**
 * Publicité AdMob — règles WorldGreen :
 *  - bannière UNIQUEMENT sur l'Accueil (ui/home/HomeScreen.kt), 30 s après son affichage ;
 *  - JAMAIS sur Médecine traditionnelle, Légal, Signalement, Guidage, Identifier ;
 *  - en Europe, aucune annonce ni démarrage d'AdMob sans accord (AdsRules). Refus, panne ou doute : aucune annonce ;
 *  - identifiants de TEST officiels Google tant que l'appli n'est pas publiée.
 *
 * L'accord est demandé par l'outil de Google (User Messaging Platform). Le message se crée dans la console AdMob, partie
 * « Confidentialité et messages » ; sans message publié, aucune annonce n'est chargée en Europe.
 * Toutes les fonctions s'appellent sur le fil principal.
 */
object Ads {
    /** Bannière adaptative de test officielle Google. Remplacer par votre ID d'unité avant publication. */
    const val BANNER_TEST_UNIT_ID = "ca-app-pub-3940256099942544/9214589741"

    /**
     * Rien n'est chargé (ni demande d'accord, ni AdMob, ni WebView) avant ce délai après le premier affichage de l'Accueil :
     * le démarrage reste rapide, et la WebView n'est plus ouverte pendant que les services Google Play se mettent à jour.
     */
    private const val DELAY_MS = 30_000L
    private const val RETRY_MS = 60_000L
    private const val TAG = "Ads"
    private val homeShownAt = MutableStateFlow(0L)

    private val _allowed = MutableStateFlow(false)
    /** Une annonce peut être chargée maintenant. */
    val allowed: StateFlow<Boolean> = _allowed

    private var asking = false
    /** Google a répondu pendant cette session : sans cela, l'état enregistré n'est pas fiable. */
    private var updated = false
    private var lastTry = 0L
    private val started = AtomicBoolean(false)

    /** L'Accueil affiche ses fiches : le délai commence. */
    fun homeShown() { homeShownAt.compareAndSet(0L, SystemClock.elapsedRealtime()) }

    /** Attend la fin du délai, puis demande l'accord s'il le faut. Appelé seulement par la bannière de l'Accueil, écran visible. */
    suspend fun awaitTurn(activity: Activity) {
        val t0 = homeShownAt.first { it > 0L }
        delay((t0 + DELAY_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        val now = SystemClock.elapsedRealtime()
        if (asking || updated || lastTry > 0L && now - lastTry < RETRY_MS) return
        lastTry = now
        gather(activity) {}
    }

    /** « Choix publicitaires » : première demande si elle n'a pas eu lieu, sinon changement ou retrait de l'accord. */
    fun choices(activity: Activity, onDone: (AdChoice) -> Unit) {
        if (asking) { onDone(AdChoice.FAILED); return }
        if (!updated) { gather(activity) { r -> if (r == AdChoice.NOTHING) options(activity, onDone) else onDone(r) }; return }
        options(activity, onDone)
    }

    private fun options(activity: Activity, onDone: (AdChoice) -> Unit) {
        if (info(activity).privacyOptionsRequirementStatus != ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED) { onDone(AdChoice.NOTHING); return }
        asking = true
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { e ->
            asking = false
            if (e != null) Log.w(TAG, "choix publicitaires : ${e.errorCode} ${e.message}")
            refresh(activity)
            onDone(if (e == null) AdChoice.SHOWN else AdChoice.FAILED)
        }
    }

    /** Interroge Google, puis montre le formulaire seulement s'il est requis et sans réponse. NOTHING : rien n'a été montré. */
    private fun gather(activity: Activity, onDone: (AdChoice) -> Unit) {
        asking = true
        val params = ConsentRequestParameters.Builder().apply {
            // Version de développement, sur émulateur : se comporte comme en Europe.
            if (BuildConfig.DEBUG) setConsentDebugSettings(
                ConsentDebugSettings.Builder(activity).setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA).build(),
            )
        }.build()
        val info = info(activity)
        info.requestConsentInfoUpdate(activity, params, {
            updated = true
            val needed = info.consentStatus == ConsentInformation.ConsentStatus.REQUIRED
            if (activity.isFinishing || activity.isDestroyed) { asking = false; updated = false; return@requestConsentInfoUpdate }
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { e ->
                asking = false
                if (e != null) { updated = false; Log.w(TAG, "formulaire d'accord : ${e.errorCode} ${e.message}") }
                refresh(activity)
                onDone(if (e != null) AdChoice.FAILED else if (needed) AdChoice.SHOWN else AdChoice.NOTHING)
            }
        }, { e ->
            asking = false
            Log.w(TAG, "demande d'accord : ${e.errorCode} ${e.message}")
            _allowed.value = false
            onDone(AdChoice.FAILED)
        })
    }

    private fun info(context: Context) = UserMessagingPlatform.getConsentInformation(context.applicationContext)

    /** Relit la réponse ; AdMob ne démarre que si elle l'autorise. */
    private fun refresh(context: Context) {
        val i = info(context)
        // Réponse écrite par UMP au format IAB, dans les préférences par défaut de l'appli.
        val p = context.getSharedPreferences(context.packageName + "_preferences", Context.MODE_PRIVATE)
        val zone = BuildConfig.DEBUG || runCatching { p.getInt("IABTCF_gdprApplies", 0) }.getOrDefault(1) == 1 || consentZone(context)
        val ok = updated && AdsRules.mayLoad(
            i.canRequestAds(), i.consentStatus == ConsentInformation.ConsentStatus.OBTAINED, zone,
            runCatching { p.getString("IABTCF_PurposeConsents", null) }.getOrNull(), runCatching { p.getString("IABTCF_VendorConsents", null) }.getOrNull(),
        )
        Log.i(TAG, "annonces ${if (ok) "autorisées" else "non chargées"} (accord requis : $zone, état ${i.consentStatus})")
        if (ok) initialize(context)
        _allowed.value = ok
    }

    private fun consentZone(context: Context): Boolean {
        val t = context.getSystemService(TelephonyManager::class.java)
        return AdsRules.consentZone(listOf(runCatching { t?.networkCountryIso }.getOrNull(), runCatching { t?.simCountryIso }.getOrNull(), Locale.getDefault().country), TimeZone.getDefault().id)
    }

    private fun initialize(context: Context) {
        if (!started.compareAndSet(false, true)) return
        // L'initialisation peut être longue : hors du thread principal.
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { MobileAds.initialize(app) {} }
    }
}
