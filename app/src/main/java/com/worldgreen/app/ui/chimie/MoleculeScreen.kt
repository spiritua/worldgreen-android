package com.worldgreen.app.ui.chimie

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.worldgreen.app.R
import com.worldgreen.app.data.chimie.Activity
import com.worldgreen.app.data.chimie.ChimieRepository
import com.worldgreen.app.data.chimie.Compound
import com.worldgreen.app.data.chimie.CompoundPlant
import com.worldgreen.app.data.chimie.Structure
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.icons.WgIcons
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

private const val PLANT_PAGE = 60

/**
 * Écran molécule : formule, masse, classe, identifiants PubChem, structure 3D (sinon 2D) depuis PubChem,
 * activités (Dr Duke, toxiques en évidence) et toutes les plantes qui la contiennent.
 * [onOpenSpecies] reçoit l'id catalogue (WCVP) de la plante touchée.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoleculeScreen(id: Long, onBack: () -> Unit, onOpenSpecies: (Long) -> Unit) {
    val context = LocalContext.current
    val repo = remember { ChimieRepository.get(context) }
    val catalogue = appContainer().catalogue
    val scope = rememberCoroutineScope()
    val fr = LocalConfiguration.current.locales[0].language != "en"
    var loading by remember(id) { mutableStateOf(true) }
    var comp by remember(id) { mutableStateOf<Compound?>(null) }
    var acts by remember(id) { mutableStateOf<List<Activity>>(emptyList()) }
    var plants by remember(id) { mutableStateOf<List<CompoundPlant>>(emptyList()) }
    var structure by remember(id) { mutableStateOf<Structure?>(null) }
    var structLoading by remember(id) { mutableStateOf(true) }
    var shown by rememberSaveable(id) { mutableIntStateOf(PLANT_PAGE) }
    LaunchedEffect(id) {
        val c = repo.compound(id)
        comp = c
        if (c != null) {
            acts = repo.activities(id)
            plants = repo.plantsOf(id)
        }
        loading = false
        if (c != null && (c.smiles == null || c.inchikey == null)) {
            repo.onlineIds(c)?.let { (smi, ik) -> comp = c.copy(smiles = c.smiles ?: smi, inchikey = c.inchikey ?: ik) }
        }
        structure = c?.let { repo.structure(it) }
        structLoading = false
    }
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current

    LazyColumn(Modifier.fillMaxSize().background(cs.surface), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "bar") {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
                Text(stringResource(R.string.molecule_title), style = MaterialTheme.typography.titleMedium)
            }
        }
        val c = comp
        if (c == null) {
            item(key = "empty") {
                Muted(stringResource(if (loading) R.string.chimie_loading else R.string.molecule_not_found), Modifier.padding(20.dp))
            }
            return@LazyColumn
        }
        item(key = "head") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                SelectionContainer { Text(c.name, style = MaterialTheme.typography.headlineSmall, color = cs.onSurface) }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    c.formula?.let { Pill(it, cs.surfaceContainerHigh, cs.onSurface) }
                    c.chemClass?.let { Pill(it, cs.secondaryContainer, cs.onSecondaryContainer, icon = WgIcons.Layers) }
                    if (c.toxic) Pill(stringResource(R.string.chimie_toxic), cs.errorContainer, cs.onErrorContainer, icon = WgIcons.Warn)
                }
            }
        }
        if (c.toxic) {
            item(key = "tox") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth().background(cs.errorContainer, RoundedCornerShape(12.dp)).padding(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(WgIcons.Warn, null, Modifier.size(20.dp), tint = cs.onErrorContainer)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.chimie_toxic_banner), style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer)
                    }
                }
            }
        }
        item(key = "struct") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Section(stringResource(R.string.molecule_structure), WgIcons.Cube) {
                    val s = structure
                    when {
                        s != null -> {
                            Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(12.dp)).background(cs.surfaceContainerHigh)) {
                                MoleculeViewer(s.sdf, Modifier.fillMaxSize())
                            }
                            Muted(stringResource(if (s.is3d) R.string.molecule_structure_3d else R.string.molecule_structure_2d), Modifier.padding(top = 6.dp), small = true)
                        }
                        structLoading -> Muted(stringResource(R.string.molecule_structure_loading), small = true)
                        else -> Muted(stringResource(R.string.molecule_structure_none), small = true)
                    }
                }
            }
        }
        item(key = "ids") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Section(stringResource(R.string.chimie_title), WgIcons.Info) {
                    SelectionContainer {
                        KeyValues(listOf(
                            stringResource(R.string.molecule_formula) to c.formula,
                            stringResource(R.string.molecule_mass) to c.mass?.let { stringResource(R.string.molecule_mass_value, fmt(it)) },
                            stringResource(R.string.molecule_exact_mass) to c.exactMass?.takeIf { c.mass == null }?.let { fmt(it, 5) },
                            (c.classSource?.let { stringResource(R.string.chimie_class_src, sourceLabel(it)) } ?: stringResource(R.string.chimie_class)) to c.chemClass,
                            stringResource(R.string.molecule_duke_name) to c.dukeName?.takeIf { !it.equals(c.name, ignoreCase = true) },
                            stringResource(R.string.molecule_cid) to c.cid?.toString(),
                            stringResource(R.string.molecule_inchikey) to c.inchikey,
                            stringResource(R.string.molecule_smiles) to c.smiles,
                        ))
                    }
                    Muted(stringResource(R.string.molecule_identity_src, c.sources.joinToString(" + ") { sourceLabel(it) }), Modifier.padding(top = 6.dp), small = true)
                    c.pubchemUrl?.let { u ->
                        TextButton(onClick = { uri.openUri(u) }) {
                            Icon(WgIcons.Open, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.molecule_open_pubchem))
                        }
                    }
                }
            }
        }
        item(key = "acts") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Section(stringResource(R.string.chimie_activities), WgIcons.Med) {
                    if (acts.isEmpty()) Muted(stringResource(R.string.molecule_no_activity), small = true)
                    acts.groupBy { it.name }.forEach { (name, list) ->
                        val t = list.first().toxic
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            if (t) Pill(name, cs.errorContainer, cs.onErrorContainer, icon = WgIcons.Warn, small = true)
                            else Text(name, style = MaterialTheme.typography.bodyMedium)
                            list.forEach { a ->
                                val extra = listOfNotNull(
                                    a.dosage?.let { stringResource(R.string.chimie_dosage, it) },
                                    a.ref?.label,
                                ).joinToString(" — ")
                                if (extra.isNotEmpty()) Text(extra, fontSize = 11.sp, color = cs.onSurfaceVariant, fontStyle = FontStyle.Normal)
                            }
                        }
                    }
                    if (acts.isNotEmpty()) Muted(stringResource(R.string.chimie_source) + " : Dr Duke (USDA)", Modifier.padding(top = 4.dp), small = true)
                }
            }
        }
        item(key = "plants-h") {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    stringResource(R.string.molecule_plants, plants.size), style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 6.dp),
                )
            }
        }
        items(plants.take(shown), key = { "p-" + it.name }) { p ->
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(10.dp))
                    .clickable { scope.launch { catalogue.idOfName(p.name)?.let(onOpenSpecies) } }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic), color = cs.primary)
                val line = listOfNotNull(
                    p.parts.takeIf { it.isNotEmpty() }?.joinToString(", ") { partLabel(it, fr) },
                    ppmText(p.ppmMin, p.ppmMax)?.let { stringResource(R.string.chimie_ppm, it) },
                    p.sources.joinToString(" + ") { sourceLabel(it) },
                ).joinToString(" · ")
                Text(line, fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
        }
        if (plants.size > shown) {
            item(key = "more") {
                TextButton(onClick = { shown += 200 }, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.chimie_show_more, minOf(200, plants.size - shown)))
                }
            }
        }
        item(key = "src") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) { ChimieSourcesNote() }
        }
    }
}

private fun fmt(x: Double, digits: Int = 2) = String.format(Locale.getDefault(), "%.${digits}f", x)

/* ------------------------------------------------------------------ visualiseur (WebView locale) */

private const val MOL_URL = "https://appassets.androidplatform.net/assets/viewer3d/molecule.html"
private const val MOL_BRIDGE = "WgMol"

/**
 * Structure en boules et bâtonnets : page locale assets/viewer3d/molecule.html + three.module.js (copie locale),
 * aucune requête réseau depuis la page (le SDF est téléchargé par l'appli puis transmis par evaluateJavascript).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MoleculeViewer(sdf: String, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.surface.toArgb().let { (it shr 16 and 0xFF) < 0x50 }
    var ready by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    AndroidView(
        modifier = modifier,
        factory = { ctx -> createMoleculeWebView(ctx) { if (it == "ready") ready = true }.also { web = it } },
        onRelease = { w ->
            w.removeJavascriptInterface(MOL_BRIDGE)
            w.stopLoading()
            w.destroy()
            web = null
        },
    )
    LaunchedEffect(ready, sdf, dark) {
        val w = web
        if (ready && w != null) w.evaluateJavascript("window.wgMol(" + JSONObject.quote(sdf) + "," + dark + ")", null)
    }
}

private class MolBridge(private val onMessage: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface
    fun post(message: String?) {
        val m = message?.take(16) ?: return
        main.post { onMessage(m) }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createMoleculeWebView(context: Context, onMessage: (String) -> Unit): WebView {
    val assets = WebViewAssetLoader.AssetsPathHandler(context)
    val allowed = setOf("molecule.html", "three.module.js")
    val loader = WebViewAssetLoader.Builder()
        .addPathHandler("/assets/viewer3d/", WebViewAssetLoader.PathHandler { path ->
            if (path !in allowed) null
            else assets.handle("viewer3d/$path")?.apply { if (path.endsWith(".js")) mimeType = "text/javascript" }
        })
        .build()
    return WebView(context).apply {
        // Sans MATCH_PARENT, la page se croit haute de 0 px (« height:100% ») : le cadre de la structure restait vide.
        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            builtInZoomControls = false
            setSupportZoom(false)
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse =
                loader.shouldInterceptRequest(request.url)
                    ?: WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }
        // Les gestes (tourner / zoomer) restent dans la vue : la liste parente ne les intercepte pas.
        @Suppress("ClickableViewAccessibility")
        setOnTouchListener { v, _ -> v.parent?.requestDisallowInterceptTouchEvent(true); false }
        addJavascriptInterface(MolBridge(onMessage), MOL_BRIDGE)
        loadUrl(MOL_URL)
    }
}
