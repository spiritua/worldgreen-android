package com.worldgreen.app.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.MobileAds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Publicité AdMob — règles WorldGreen :
 *  - bannière UNIQUEMENT sur l'Accueil (ui/home/HomeScreen.kt) ;
 *  - JAMAIS sur Médecine traditionnelle, Légal, Signalement, Guidage, Identifier ;
 *  - identifiants de TEST officiels Google tant que l'appli n'est pas publiée.
 */
object Ads {
    /** Bannière adaptative de test officielle Google. Remplacer par votre ID d'unité avant publication. */
    const val BANNER_TEST_UNIT_ID = "ca-app-pub-3940256099942544/9214589741"

    private val started = AtomicBoolean(false)

    fun initialize(context: Context) {
        if (!started.compareAndSet(false, true)) return
        // L'initialisation peut être longue : hors du thread principal.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            MobileAds.initialize(context.applicationContext) {}
        }
    }

    /**
     * TODO RGPD / consentement (obligatoire dans l'UE avant toute pub personnalisée) :
     *  1. Configurer un message RGPD dans la console AdMob (Confidentialité et messages).
     *  2. Au lancement, avec com.google.android.ump (déjà en dépendance) :
     *       val info = UserMessagingPlatform.getConsentInformation(activity)
     *       info.requestConsentInfoUpdate(activity, ConsentRequestParameters.Builder().build(), {
     *           UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
     *               if (info.canRequestAds()) initialize(activity)
     *           }
     *       }, { requestError -> journaliser(requestError) })
     *  3. N'appeler [initialize] / ne charger la bannière que si info.canRequestAds().
     *  4. Ajouter dans Profil un bouton « Options de confidentialité » (showPrivacyOptionsForm).
     * Tant que ce TODO n'est pas fait, l'appli ne doit pas être publiée avec de vrais ID d'unité.
     */
    @Suppress("UNUSED_PARAMETER")
    fun gatherConsent(activity: Activity, onDone: () -> Unit) {
        onDone()
    }
}
