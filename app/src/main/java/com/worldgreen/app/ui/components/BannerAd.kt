package com.worldgreen.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.worldgreen.app.ads.Ads

/**
 * Bannière AdMob adaptative (ID d'unité de TEST officiel Google).
 * Règle : à n'utiliser QUE dans HomeScreen. Jamais sur Médecine, Légal, Signalement, Guidage, Identifier.
 */
@Composable
fun HomeBannerAd(modifier: Modifier = Modifier) {
    if (LocalInspectionMode.current) return // pas de pub dans les aperçus Android Studio
    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    val adView = remember(widthDp) {
        AdView(context).apply {
            adUnitId = Ads.BANNER_TEST_UNIT_ID
            setAdSize(AdSize.getLargeAnchoredAdaptiveBannerAdSize(context, widthDp))
            // TODO RGPD : ne charger qu'après consentement UMP (voir ads/AdsConsent.kt).
            loadAd(AdRequest.Builder().build())
        }
    }
    DisposableEffect(adView) { onDispose { adView.destroy() } }
    AndroidView(factory = { adView }, modifier = modifier.fillMaxWidth().wrapContentHeight())
}
