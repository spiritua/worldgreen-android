package com.worldgreen.app.ui.viewer3d

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewAssetLoader
import com.worldgreen.app.data.model.Plante
import com.worldgreen.app.ui.appContainer
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

/** Adresse locale servie par WebViewAssetLoader (assets/viewer3d/ uniquement, jamais le réseau). */
private const val VIEWER_URL = "https://appassets.androidplatform.net/assets/viewer3d/index.html" // WebViewAssetLoader.DEFAULT_DOMAIN
private const val VIEWER_PREFIX = "/assets/viewer3d/"

/** Onglets de la fiche que la vue 3D peut demander (« Voir dans la fiche »). */
private val ALLOWED_TABS = setOf("id", "nut", "chem", "med")

private val payloadJson = Json { encodeDefaults = false; explicitNulls = false }

/**
 * Vue 3D annotée d'une plante : WebView plein écran qui exécute le code three.js du prototype
 * (assets/viewer3d/index.html + copie locale de three.module.js).
 * - JavaScript activé pour CETTE WebView seulement ; accès fichiers et contenus désactivés ;
 * - seules les ressources de assets/viewer3d/ sont servies, toute autre requête est refusée, aucune navigation ;
 * - pont JS minimal « WgBridge.post(message) » (ready / close / tab:<onglet>), sans accès fichier ;
 * - la fiche est transmise en JSON via evaluateJavascript (window.wgOpen).
 * Pas de publicité ici (règle).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Viewer3DScreen(plantId: String, dark: Boolean, onClose: () -> Unit, onGotoTab: (String) -> Unit) {
    val c = appContainer()
    val plantFlow = remember(plantId) { c.plants.observePlant(plantId) }
    val plant by plantFlow.collectAsStateWithLifecycle(initialValue = null)
    val lang = if (Locale.getDefault().language == "en") "en" else "fr"
    val payload = remember(plant, dark, lang) { plant?.let { buildPayload(it.plante, dark, lang) } }
    val close by rememberUpdatedState(onClose)
    val goto by rememberUpdatedState(onGotoTab)
    var ready by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    val bg = MaterialTheme.colorScheme.surface.toArgb()

    // Retour : ferme d'abord la carte d'une partie ouverte dans la vue, sinon quitte la vue 3D.
    BackHandler {
        val w = web
        if (w == null || !ready) close()
        else w.evaluateJavascript("(window.wgBack&&window.wgBack())===true") { r -> if (r != "true") close() }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                createViewerWebView(ctx, bg) { msg ->
                    when {
                        msg == "ready" -> ready = true
                        msg == "close" -> close()
                        msg.startsWith("tab:") -> msg.removePrefix("tab:").takeIf { it in ALLOWED_TABS }?.let(goto)
                    }
                }.also { web = it }
            },
            onRelease = { w ->
                w.removeJavascriptInterface(BRIDGE_NAME)
                w.stopLoading()
                w.destroy()
                web = null
            },
        )
    }

    LaunchedEffect(ready, payload) {
        val w = web
        if (ready && payload != null && w != null) {
            w.evaluateJavascript("window.wgOpen(" + JSONObject.quote(payload) + ")", null)
        }
    }
}

private const val BRIDGE_NAME = "WgBridge"

private fun buildPayload(p: Plante, dark: Boolean, lang: String): String {
    val plantJson = payloadJson.encodeToString(Plante.serializer(), p)
    return "{\"lang\":\"$lang\",\"dark\":$dark,\"plant\":$plantJson}"
}

/** Pont exposé au JavaScript : un seul point d'entrée, messages courts, exécutés sur le fil principal. */
private class ViewerBridge(private val onMessage: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun post(message: String?) {
        val m = message?.take(32) ?: return
        main.post { onMessage(m) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createViewerWebView(context: Context, background: Int, onMessage: (String) -> Unit): WebView {
    val assets = WebViewAssetLoader.AssetsPathHandler(context)
    val loader = WebViewAssetLoader.Builder()
        // Seul le dossier viewer3d est exposé (les autres assets restent inaccessibles à la page).
        .addPathHandler(VIEWER_PREFIX, WebViewAssetLoader.PathHandler { path ->
            if (path.contains("..")) null
            else assets.handle("viewer3d/$path")?.apply {
                // Les modules ES exigent un type MIME JavaScript.
                if (path.endsWith(".js")) mimeType = "text/javascript"
            }
        })
        .build()

    return WebView(context).apply {
        setBackgroundColor(background)
        settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            builtInZoomControls = false
            setSupportZoom(false)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                loader.shouldInterceptRequest(request.url)
                    // Tout le reste (réseau, autres assets) est refusé.
                    ?: WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))

            // Aucune navigation : la page reste sur la vue 3D.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
        addJavascriptInterface(ViewerBridge(onMessage), BRIDGE_NAME)
        loadUrl(VIEWER_URL)
    }
}
