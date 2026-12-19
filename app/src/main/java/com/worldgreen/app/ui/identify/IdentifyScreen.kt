package com.worldgreen.app.ui.identify

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.DemoFlag
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.WgTopBar
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.ScanWave
import com.worldgreen.app.ui.motion.rememberSpringPop
import com.worldgreen.app.ui.motion.springPop
import com.worldgreen.app.ui.navigation.sharedPlantPhoto
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import java.io.File
import kotlin.math.roundToInt

/** Identifier : caméra (CameraX) + Pl@ntNet. Pas de publicité sur cet écran (règle). */
@Composable
fun IdentifyScreen(dark: Boolean, onToggleDark: () -> Unit, onOpen: (String) -> Unit) {
    val c = appContainer()
    val vm: IdentifyViewModel = viewModel { IdentifyViewModel(c.plants, c.plantNet) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    Column(Modifier.fillMaxSize()) {
        WgTopBar(stringResource(R.string.tab_identify), dark, onToggleDark)
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = { (fadeIn(tween(220, 90)) + scaleIn(tween(220, 90), initialScale = .96f)) togetherWith fadeOut(tween(90)) },
            label = "identify",
            modifier = Modifier.weight(1f),
        ) { s ->
            when (s) {
                is IdentifyState.Done -> ResultView(s, onOpen, vm::reset)
                is IdentifyState.Error -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(WgIcons.Warn, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
                    Text(stringResource(if (s.network) R.string.id_error_network else R.string.id_error_generic),
                        modifier = Modifier.padding(vertical = 12.dp))
                    OutlinedButton(onClick = vm::reset) { Text(stringResource(R.string.id_retry)) }
                }
                else -> CameraView(
                    granted = granted,
                    busy = s == IdentifyState.Loading,
                    demo = vm.demoMode,
                    onAskPermission = { askCamera.launch(Manifest.permission.CAMERA) },
                    onPhoto = vm::identify,
                )
            }
        }
    }
}

@Composable
private fun CameraView(
    granted: Boolean,
    busy: Boolean,
    demo: Boolean,
    onAskPermission: () -> Unit,
    onPhoto: (File?) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        }
    }
    DisposableEffect(granted, lifecycleOwner) {
        if (granted) controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
    }

    Box(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp)).background(Color(0xFF0E140E)),
    ) {
        if (granted) {
            AndroidView(
                factory = { ctx -> PreviewView(ctx).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FILL_CENTER } },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(WgIcons.Camera, null, Modifier.size(48.dp), tint = Color.White.copy(alpha = .8f))
                Text(stringResource(R.string.id_permission), color = Color.White, modifier = Modifier.padding(vertical = 12.dp))
                FilledTonalButton(onClick = onAskPermission) { Text(stringResource(R.string.id_allow_camera)) }
            }
        }
        // Signature 4 : onde de scan organique sur l'aperçu pendant l'analyse (Android 13+), sinon ligne de balayage.
        val organic = ScanWave(active = busy, color = Color(0xFFB4F1BE), modifier = Modifier.fillMaxSize())
        Viewfinder(busy && !organic, Modifier.align(Alignment.Center).fillMaxWidth(.72f).aspectRatio(1f).padding(bottom = 60.dp))

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (busy) {
                Text(stringResource(R.string.id_analyzing), color = Color.White, fontWeight = FontWeight.Medium)
            } else {
                Text(stringResource(R.string.id_hint), color = Color.White.copy(alpha = .9f), fontSize = 13.sp,
                    modifier = Modifier.background(Color.Black.copy(alpha = .35f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Déclencheur
                    Box(
                        Modifier.size(72.dp).border(4.dp, Color.White, CircleShape).padding(6.dp)
                            .background(if (granted) Color.White else Color.White.copy(alpha = .35f), CircleShape)
                            .clickable(enabled = granted) {
                                val file = File(context.cacheDir, "wg_capture_${System.currentTimeMillis()}.jpg")
                                controller.takePicture(
                                    ImageCapture.OutputFileOptions.Builder(file).build(),
                                    ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(output: ImageCapture.OutputFileResults) = onPhoto(file)
                                        override fun onError(exception: ImageCaptureException) = onPhoto(null)
                                    },
                                )
                            },
                    )
                    if (demo) {
                        FilledTonalButton(onClick = { onPhoto(null) }) {
                            Icon(WgIcons.Camera, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.id_simulate))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(if (demo) R.string.id_credit_demo else R.string.id_credit),
                    color = Color.White.copy(alpha = .75f), fontSize = 11.5.sp,
                )
            }
        }
    }
}

/** Coins du viseur + ligne de balayage animée pendant l'analyse. */
@Composable
private fun Viewfinder(busy: Boolean, modifier: Modifier) {
    val scan = rememberInfiniteTransition(label = "scan")
    val y by scan.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse), label = "y")
    val accent = MaterialTheme.colorScheme.primaryContainer
    Canvas(modifier) {
        val l = size.minDimension * .16f
        val sw = 4.dp.toPx()
        val w = size.width; val h = size.height
        listOf(
            Offset(0f, 0f) to Offset(1f, 1f), Offset(w, 0f) to Offset(-1f, 1f),
            Offset(0f, h) to Offset(1f, -1f), Offset(w, h) to Offset(-1f, -1f),
        ).forEach { (o, d) ->
            drawLine(Color.White, o, Offset(o.x + d.x * l, o.y), sw, StrokeCap.Round)
            drawLine(Color.White, o, Offset(o.x, o.y + d.y * l), sw, StrokeCap.Round)
        }
        if (busy) {
            val yy = h * y
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = .35f)), startY = yy - 60f, endY = yy),
                topLeft = Offset(0f, (yy - 60f).coerceAtLeast(0f)), size = Size(w, minOf(60f, yy)),
            )
            drawLine(accent, Offset(0f, yy), Offset(w, yy), sw * .75f, StrokeCap.Round)
        }
    }
}

@Composable
private fun ResultView(s: IdentifyState.Done, onOpen: (String) -> Unit, onReset: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // Signature 4 : la meilleure correspondance jaillit avec un ressort sous-amorti (raideur légèrement aléatoire).
    val pop = rememberSpringPop(s)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        if (s.demo) DemoFlag(stringResource(R.string.id_demo_flag), Modifier.padding(bottom = 10.dp))
        if (s.candidates.isEmpty()) {
            Text(stringResource(R.string.id_no_result), style = MaterialTheme.typography.titleMedium)
            Muted(stringResource(R.string.id_no_result_msg), Modifier.padding(vertical = 8.dp))
        }
        s.candidates.forEachIndexed { i, cand ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (i == 0) cs.surfaceContainerLow else cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = (if (i == 0) Modifier.springPop(pop) else Modifier).fillMaxWidth().padding(bottom = 10.dp),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val local = cand.local
                        Box(Modifier.size(if (i == 0) 72.dp else 52.dp).clip(RoundedCornerShape(12.dp))) {
                            if (local != null) PlantPhoto(local.id, local.plante.famille, Modifier.fillMaxSize().sharedPlantPhoto(local.id))
                            else Box(Modifier.fillMaxSize().background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                Icon(WgIcons.Leaf, null, tint = cs.outline)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            if (i == 0) Muted(stringResource(R.string.id_best), small = true)
                            Text(local?.name ?: cand.commonName ?: cand.scientificName, style = MaterialTheme.typography.titleMedium)
                            Text(cand.scientificName, style = ScientificStyle.copy(fontSize = 14.sp), color = cs.onSurfaceVariant)
                        }
                    }
                    ConfidenceBar(cand.score, animate = i == 0)
                    if (cand.local != null) {
                        Button(onClick = { onOpen(cand.local.id) }, modifier = Modifier.padding(top = 10.dp)) {
                            Text(stringResource(R.string.id_open_sheet))
                        }
                    } else {
                        Muted(stringResource(R.string.id_no_local_sheet), Modifier.padding(top = 8.dp), small = true)
                    }
                }
            }
        }
        OutlinedButton(onClick = onReset, modifier = Modifier.padding(top = 4.dp)) {
            Icon(WgIcons.Camera, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.id_retry))
        }
        Muted(stringResource(if (s.demo) R.string.id_credit_demo else R.string.id_credit), Modifier.padding(top = 12.dp), small = true)
    }
}

@Composable
private fun ConfidenceBar(score: Double, animate: Boolean) {
    val target = score.toFloat().coerceIn(0f, 1f)
    val anim = remember { Animatable(if (animate) 0f else target) }
    LaunchedEffect(target) { anim.animateTo(target, tween(1000, delayMillis = 420, easing = Motion.EmphasizedDecelerate)) }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(8.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(4.dp))) {
            Box(Modifier.fillMaxWidth(anim.value).height(8.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)))
        }
        Spacer(Modifier.width(10.dp))
        Text("${(anim.value * 100).roundToInt()} %", fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}
