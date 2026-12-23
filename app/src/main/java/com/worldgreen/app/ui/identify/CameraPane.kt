package com.worldgreen.app.ui.identify

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ZoomState
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.TapToFocusInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.identify.ViewFrame
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import java.util.Locale

/** Part de la largeur occupée par le cadre, et hauteur de son centre dans l'aperçu. */
private const val FRAME_W = .78f
private const val FRAME_CY = .385f

/** Appareil photo en direct : cadre de visée, choix plante / fruit, flash, zoom, mise au point au toucher, galerie. */
@Composable
internal fun CameraPane(ui: IdentifyUi, vm: IdentifyViewModel, onHistory: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun has() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var granted by remember { mutableStateOf(has()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    // Permission accordée depuis les réglages : prise en compte au retour.
    DisposableEffect(owner) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) granted = has() }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) }
    }
    // Sélecteur de photos du système : aucune permission de stockage.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::picked) }
    val openPicker = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    val controller = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            isTapToFocusEnabled = true
            isPinchToZoomEnabled = true
        }
    }
    DisposableEffect(granted, owner) {
        if (granted) controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }
    var flash by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(flash) { controller.imageCaptureFlashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }
    var shooting by remember { mutableStateOf(false) }
    var place by rememberSaveable { mutableStateOf(false) }
    if (place) PlaceSheet(vm) { place = false }

    BoxWithConstraints(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(28.dp)).background(CameraBlack),
    ) {
        val dens = LocalDensity.current
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val side = minOf(w * FRAME_W, h * .47f)
        // Petit écran ou grande police : la consigne et le zoom recouvraient le cadre. Le pincement reste disponible pour zoomer.
        val compact = with(dens) { h.toDp() } < 430.dp
        val frame = ViewFrame(w, h, w / 2f, h * FRAME_CY, side)

        if (granted) {
            AndroidView(
                factory = { ctx -> PreviewView(ctx).apply { this.controller = controller; scaleType = PreviewView.ScaleType.FILL_CENTER } },
                modifier = Modifier.fillMaxSize(),
            )
            FocusRing(controller)
            with(dens) {
                Viewfinder(Modifier.offset((frame.cx - side / 2).toDp(), (frame.cy - side / 2).toDp()).size(side.toDp()))
            }
        } else {
            NoCamera(
                refused = asked && !canAskAgain(context),
                onAsk = { askCamera.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.align(Alignment.Center),
            )
        }

        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            GlassButton(
                if (flash) IdIcons.FlashOn else IdIcons.FlashOff,
                stringResource(if (flash) R.string.idn_flash_on else R.string.idn_flash_off), enabled = granted,
            ) { flash = !flash }
            ModeSwitch(ui.mode, enabled = ui.photos.isEmpty(), narrow = with(dens) { w.toDp() } < 350.dp, onMode = vm::setMode)
            GlassButton(WgIcons.History, stringResource(R.string.idn_history), onClick = onHistory)
        }

        // Lieu pris en compte : visible dès l'appareil photo quand il reste de la place au-dessus du cadre (sinon, sur la page de résultat).
        if (ui.mode == IdMode.PLANT && with(dens) { (frame.cy - side / 2).toDp() } >= 104.dp) {
            val choice by vm.place.choice.collectAsStateWithLifecycle()
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 60.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = .45f))
                    .clickable(role = Role.Button) { place = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(WgIcons.Pin, null, Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.idn_place_line, placeLabel(choice)), color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = if (compact) 8.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (granted && !compact) { ZoomRow(controller); Spacer(Modifier.height(10.dp)) }
            Text(
                if (ui.photos.isNotEmpty()) stringResource(R.string.idn_add_hint, ui.photos.size + 1, IdRules.MAX_PHOTOS)
                else stringResource(if (ui.mode == IdMode.PLANT) R.string.idn_hint_plant else R.string.idn_hint_produce),
                color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 20.dp).background(Color.Black.copy(alpha = .45f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
            )
            Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    GlassButton(IdIcons.Gallery, stringResource(R.string.idn_gallery), onClick = openPicker)
                }
                Shutter(enabled = granted && !shooting) {
                    shooting = true
                    val raw = vm.newCapture()
                    runCatching {
                        controller.takePicture(
                            ImageCapture.OutputFileOptions.Builder(raw).build(), ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) { shooting = false; vm.captured(raw, frame) }
                                override fun onError(exception: ImageCaptureException) { shooting = false; raw.delete(); vm.captureFailed() }
                            },
                        )
                    }.onFailure { shooting = false; vm.captureFailed() }
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (ui.previous != null) TextButton(onClick = vm::backToResults) { Text(stringResource(R.string.idn_back_results), color = Color.White, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}

/** false après un refus définitif : il ne reste que les réglages du téléphone. */
private fun canAskAgain(context: Context): Boolean {
    var c: Context? = context
    while (c is ContextWrapper) { if (c is Activity) return ActivityCompat.shouldShowRequestPermissionRationale(c, Manifest.permission.CAMERA); c = c.baseContext }
    return true
}

@Composable
private fun NoCamera(refused: Boolean, onAsk: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    Column(modifier.padding(horizontal = 28.dp).padding(bottom = 90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(WgIcons.Camera, null, Modifier.size(48.dp), tint = Color.White.copy(alpha = .8f))
        Text(
            stringResource(if (refused) R.string.idn_permission_refused else R.string.idn_permission),
            color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp),
        )
        if (refused) {
            FilledTonalButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
            }) { Text(stringResource(R.string.idn_open_settings)) }
        } else {
            FilledTonalButton(onClick = onAsk) { Text(stringResource(R.string.id_allow_camera)) }
        }
    }
}

@Composable
private fun ModeSwitch(mode: IdMode, enabled: Boolean, narrow: Boolean, onMode: (IdMode) -> Unit) {
    Row(Modifier.background(Color.Black.copy(alpha = .45f), RoundedCornerShape(24.dp)).padding(4.dp).selectableGroup()) {
        listOf(IdMode.PLANT to R.string.idn_mode_plant, IdMode.PRODUCE to R.string.idn_mode_produce).forEach { (m, label) ->
            val on = m == mode
            Text(
                stringResource(label), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                color = if (on) Color(0xFF00210B) else Color.White.copy(alpha = if (enabled) 1f else .5f),
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (on) Color(0xFFB4F1BE) else Color.Transparent)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton) { onMode(m) }
                    .padding(horizontal = if (narrow) 7.dp else 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun GlassButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).background(Color.Black.copy(alpha = .45f), CircleShape)) {
        Icon(icon, label, Modifier.size(22.dp), tint = Color.White.copy(alpha = if (enabled) 1f else .4f))
    }
}

@Composable
private fun Shutter(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.idn_shutter)
    Box(
        Modifier.size(76.dp).border(4.dp, Color.White.copy(alpha = if (enabled) 1f else .4f), CircleShape).padding(8.dp)
            .clip(CircleShape).background(Color.White.copy(alpha = if (enabled) 1f else .35f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    )
}

/** Raccourcis de zoom ; le pincement reste possible sur l'aperçu. */
@Composable
private fun ZoomRow(controller: LifecycleCameraController) {
    val owner = LocalLifecycleOwner.current
    var zoom by remember { mutableStateOf<ZoomState?>(null) }
    DisposableEffect(controller, owner) {
        val o = Observer<ZoomState> { zoom = it }
        controller.zoomState.observe(owner, o); onDispose { controller.zoomState.removeObserver(o) }
    }
    val z = zoom ?: return
    val steps = listOf(1f, 2f, 4f).filter { it >= z.minZoomRatio && it <= z.maxZoomRatio }
    if (steps.size < 2) return
    val active = steps.lastOrNull { z.zoomRatio >= it - .05f } ?: steps.first()
    Row(Modifier.background(Color.Black.copy(alpha = .45f), RoundedCornerShape(24.dp)).padding(3.dp)) {
        steps.forEach { s ->
            val on = s == active
            val text = if (on) String.format(Locale.getDefault(), if (z.zoomRatio % 1f < .05f) "%.0f×" else "%.1f×", z.zoomRatio) else "${s.toInt()}×"
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(if (on) Color.White.copy(alpha = .22f) else Color.Transparent)
                    .clickable(role = Role.Button) { controller.setZoomRatio(s) },
                contentAlignment = Alignment.Center,
            ) { Text(text, color = Color.White, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal) }
        }
    }
}

/** Anneau de mise au point : se resserre avec un ressort là où l'on touche. */
@Composable
private fun FocusRing(controller: LifecycleCameraController) {
    val owner = LocalLifecycleOwner.current
    val calm = LocalMotion.current.calm
    var info by remember { mutableStateOf<TapToFocusInfo?>(null) }
    DisposableEffect(controller, owner) {
        val o = Observer<TapToFocusInfo> { info = it }
        controller.tapToFocusInfoState.observe(owner, o); onDispose { controller.tapToFocusInfoState.removeObserver(o) }
    }
    val p = info?.tapPoint ?: return
    val scale = remember(p) { Animatable(if (calm) 1f else 1.6f) }
    LaunchedEffect(p) { scale.animateTo(1f, spring(dampingRatio = .55f, stiffness = 320f)) }
    val done = info?.focusState == CameraController.TAP_TO_FOCUS_FOCUSED
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(
            if (done) Color(0xFFB4F1BE) else Color.White, radius = 34.dp.toPx() * scale.value,
            center = Offset(p.x, p.y), style = Stroke(2.dp.toPx()),
        )
    }
}

/** Coins du cadre : seule cette zone est analysée. Légère respiration, immobile en mode calme. */
@Composable
private fun Viewfinder(modifier: Modifier) {
    val motion = LocalMotion.current
    val breath = remember { mutableFloatStateOf(0f) }
    if (motion.rich) LaunchedEffect(Unit) {
        val t0 = androidx.compose.runtime.withFrameNanos { it }
        while (true) androidx.compose.runtime.withFrameNanos {
            val t = (it - t0) / 1e9f
            breath.floatValue = (kotlin.math.sin(t * 1.3f) * .6f + kotlin.math.sin(t * .53f) * .4f) * motion.ix
        }
    }
    Canvas(modifier) {
        val l = size.minDimension * .13f
        val r = 22.dp.toPx()
        val sw = 3.5.dp.toPx()
        val d = breath.floatValue * 2.5.dp.toPx()
        val a = -d; val b = size.width + d; val c = size.height + d
        fun corner(x: Float, y: Float, sx: Float, sy: Float, start: Float) {
            drawLine(Color.White, Offset(x + sx * r, y), Offset(x + sx * (r + l), y), sw, StrokeCap.Round)
            drawLine(Color.White, Offset(x, y + sy * r), Offset(x, y + sy * (r + l)), sw, StrokeCap.Round)
            drawArc(
                Color.White, start, 90f, false, Offset(if (sx > 0) x else x - 2 * r, if (sy > 0) y else y - 2 * r),
                androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
        corner(a, a, 1f, 1f, 180f); corner(b, a, -1f, 1f, 270f); corner(a, c, 1f, -1f, 90f); corner(b, c, -1f, -1f, 0f)
    }
}
