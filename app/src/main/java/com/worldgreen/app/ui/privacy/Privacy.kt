package com.worldgreen.app.ui.privacy

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.worldgreen.app.R
import com.worldgreen.app.ads.AdChoice
import com.worldgreen.app.ads.Ads
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons

/**
 * Pages d'information (docs/site), copiées dans l'appli à la compilation : lisibles hors ligne, et identiques à celles qui
 * seront publiées. [file] est traduit avec les autres textes.
 */
enum class PrivacyPage(@StringRes val label: Int, @StringRes val file: Int) {
    POLICY(R.string.confid_policy, R.string.confid_policy_file),
    DELETE(R.string.confid_delete, R.string.confid_delete_file),
    ABOUT(R.string.confid_about, R.string.confid_about_file),
}

private const val SITE = "file:///android_asset/site/"

/** Lien vers une page d'information, ouverte par-dessus l'écran en cours. */
@Composable
fun PrivacyLink(page: PrivacyPage, modifier: Modifier = Modifier) {
    var open by rememberSaveable(page) { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = modifier) { Text(stringResource(page.label)) }
    if (open) PrivacyDialog(page) { open = false }
}

/** Section « Confidentialité » du Profil. */
@Composable
fun PrivacyLinks() {
    Column(Modifier.fillMaxWidth()) {
        Muted(stringResource(R.string.confid_intro))
        PrivacyPage.entries.forEach { PrivacyLink(it) }
        AdChoices()
    }
}

/** Donner, changer ou retirer l'accord publicitaire. */
@Composable
private fun AdChoices() {
    val activity = LocalActivity.current ?: return
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AdChoice?>(null) }
    TextButton(enabled = !busy, onClick = { busy = true; result = null; Ads.choices(activity) { result = it; busy = false } }) { Text(stringResource(R.string.confid_ads)) }
    Muted(
        stringResource(when (result) {
            null -> R.string.confid_ads_d
            AdChoice.SHOWN -> R.string.confid_ads_done
            AdChoice.NOTHING -> R.string.confid_ads_nothing
            AdChoice.FAILED -> R.string.confid_ads_failed
        }),
        small = true,
    )
}

@Composable
private fun PrivacyDialog(page: PrivacyPage, onClose: () -> Unit) {
    val url = SITE + stringResource(page.file)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // La fenêtre du dialogue a ses propres icônes système : sombres sur fond clair.
        val view = LocalView.current
        val light = MaterialTheme.colorScheme.surface.luminance() > .5f
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
            }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
                    Text(stringResource(page.label), style = MaterialTheme.typography.titleMedium)
                }
                AndroidView(factory = { createPage(it, url) }, modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(), onRelease = { it.destroy() })
            }
        }
    }
}

/** Pages locales seulement, sans JavaScript ni réseau. Un lien extérieur s'ouvre dans le navigateur. */
@SuppressLint("SetJavaScriptEnabled")
private fun createPage(context: Context, url: String): WebView = WebView(context).apply {
    settings.javaScriptEnabled = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.blockNetworkLoads = true
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.toString().startsWith(SITE)) return false
            if (u.scheme == "https") runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u.toString()))) }
            return true
        }
    }
    loadUrl(url)
}
