package com.worldgreen.app.ui.identify

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.worldgreen.app.R
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.WgTopBar
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.ScanWave
import com.worldgreen.app.ui.profile.NewPlantSheet
import com.worldgreen.app.ui.theme.WgTheme
import java.io.File

/**
 * Identifier : appareil photo ou galerie -> analyse sur le téléphone -> candidats comparables, puis vérification
 * facultative par Pl@ntNet. Pas de publicité sur cet écran (règle).
 */
@Composable
fun IdentifyScreen(
    dark: Boolean,
    onToggleDark: () -> Unit,
    onOpen: (String) -> Unit,
    onOpenCatalogue: (Long) -> Unit,
    onOpenFood: (String) -> Unit,
) {
    val c = appContainer()
    val lang = if (LocalConfiguration.current.locales[0].language == "en") "en" else "fr"
    val vm: IdentifyViewModel = viewModel(key = "identify-$lang") {
        IdentifyViewModel(c.idPhotos, c.classifier, c.idResolver, c.plantNet, c.idPlace, c.idHistory, lang, c.precise, c.precision)
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(false) }
    var newPlant by rememberSaveable { mutableStateOf(false) }

    BackHandler(ui.phase !is IdPhase.Camera) { vm.reset() }
    BackHandler(ui.phase is IdPhase.Camera && ui.previous != null) { vm.backToResults() }

    Column(Modifier.fillMaxSize()) {
        WgTopBar(stringResource(R.string.tab_identify), dark, onToggleDark)
        AnimatedContent(
            targetState = ui.phase,
            contentKey = { it::class },
            transitionSpec = { (fadeIn(tween(220, 90)) + scaleIn(tween(220, 90), initialScale = .97f)) togetherWith fadeOut(tween(120)) },
            label = "identify",
            modifier = Modifier.weight(1f),
        ) { phase ->
            when (phase) {
                IdPhase.Camera -> CameraPane(ui, vm, onHistory = { history = true })
                is IdPhase.Analyzing -> AnalyzingPane(phase)
                is IdPhase.Results -> ResultsPane(
                    ui, phase, vm, onOpen, onOpenCatalogue, onOpenFood,
                    onNewPlant = { newPlant = true }, onReported = { c.settings.markReported() },
                )
                is IdPhase.Failed -> FailedPane(phase.reason, vm::reset)
            }
        }
        // Avertissement permanent, visible à toutes les étapes.
        SafetyStrip()
    }
    if (history) HistorySheet(vm, onDismiss = { history = false }, onOpen = { history = false; vm.openSaved(it) })
    if (newPlant) NewPlantSheet(onDismiss = { newPlant = false }, onDone = { c.settings.markReported(); newPlant = false })
}

@Composable
private fun SafetyStrip() {
    val w = WgTheme.colors
    Row(
        Modifier.fillMaxWidth().background(w.warnBg).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(WgIcons.Warn, null, Modifier.size(18.dp), tint = w.warnFg)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.idn_never_eat), color = w.warnFg, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

/** La photo figée, parcourue par l'onde de scan : l'animation s'arrête dès que le calcul (ou la réponse) est là. */
@Composable
private fun AnalyzingPane(phase: IdPhase.Analyzing) {
    Box(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(28.dp)).background(CameraBlack),
    ) {
        WorkPhoto(phase.photo, null, Modifier.fillMaxSize())
        val wave = ScanWave(active = true, color = Color(0xFFB4F1BE), modifier = Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                .background(Color.Black.copy(alpha = .55f), RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Sans shader (Android 12 et moins, mode calme) : indicateur sobre.
            if (!wave && LocalMotion.current.rich) {
                CircularProgressIndicator(Modifier.padding(bottom = 8.dp).size(22.dp), color = Color.White, strokeWidth = 2.dp)
            }
            Text(
                stringResource(if (phase.online) R.string.idn_analyzing_online else R.string.idn_analyzing_local),
                color = Color.White, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun FailedPane(reason: IdFailure, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(WgIcons.Warn, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
        Text(
            stringResource(
                when (reason) {
                    IdFailure.CAPTURE -> R.string.idn_fail_capture
                    IdFailure.READ -> R.string.idn_fail_read
                    IdFailure.ENGINE -> R.string.idn_fail_engine
                },
            ),
            textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp),
        )
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.idn_restart)) }
    }
}

/** Photo de travail (fichier local). */
@Composable
internal fun WorkPhoto(file: File, description: String?, modifier: Modifier = Modifier) {
    AsyncImage(model = file, contentDescription = description, contentScale = ContentScale.Crop, modifier = modifier)
}

internal val CameraBlack = Color(0xFF0E140E)
