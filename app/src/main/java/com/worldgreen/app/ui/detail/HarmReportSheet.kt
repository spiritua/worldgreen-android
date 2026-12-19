package com.worldgreen.app.ui.detail

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.domain.HarmCountry
import com.worldgreen.app.domain.defaultHarmCountry
import com.worldgreen.app.ui.components.DemoFlag
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.ScientificStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.math.abs

private const val MAX_PHOTOS = 4

/** Types d'atteinte (prototype ATTYPES). */
private val HARM_TYPES = listOf(
    "abattage" to R.string.harm_type_felling,
    "arrachage" to R.string.harm_type_uprooting,
    "ecorcage" to R.string.harm_type_bark,
    "incendie" to R.string.harm_type_fire,
    "commerce" to R.string.harm_type_trade,
    "autre" to R.string.harm_type_other,
)

private fun destRes(c: HarmCountry) = when (c) {
    HarmCountry.FR -> R.string.harm_dest_fr
    HarmCountry.CM -> R.string.harm_dest_cm
    HarmCountry.OTHER -> R.string.harm_dest_other
}

/** Position simulée de la démo (prototype ATPOS). */
private fun demoPosition(c: HarmCountry) = when (c) {
    HarmCountry.FR -> "48,8462° N · 2,3371° E"
    HarmCountry.CM -> "4,0511° N · 9,7679° E"
    HarmCountry.OTHER -> "0,3901° N · 9,4544° E"
}

/**
 * « Signaler une atteinte » à une espèce protégée (abattage, arrachage, trafic…) — DÉMO, rien n'est envoyé.
 * Même formulaire que le prototype : type, pays -> destinataire (OFB / MINFOF / service de l'environnement),
 * photos (sélecteur de photos Android, aperçu local uniquement), date et heure, position (simulée),
 * description, garde-fous et case de sincérité obligatoire, puis confirmation avec n° de suivi fictif.
 * Pas de publicité ici (règle).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HarmReportSheet(plant: PlantItem, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    var type by rememberSaveable { mutableStateOf<String?>(null) }
    var country by rememberSaveable { mutableStateOf(defaultHarmCountry(plant.plante)) }
    var photos by rememberSaveable { mutableStateOf(listOf<String>()) }
    var whenMillis by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var posAdded by rememberSaveable { mutableStateOf(false) }
    var desc by rememberSaveable { mutableStateOf("") }
    var ack by rememberSaveable { mutableStateOf(false) }
    var tracking by rememberSaveable { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        photos = (photos + uris.map { it.toString() }).distinct().take(MAX_PHOTOS)
    }
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        AnimatedContent(
            targetState = tracking,
            transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(120)) },
            label = "harm",
        ) { trk ->
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
                if (trk != null) {
                    HarmDone(plant, type, country, trk, onDone = close)
                    return@Column
                }
                Text(stringResource(R.string.harm_title), style = MaterialTheme.typography.titleLarge)
                DemoFlag(stringResource(R.string.report_demo_flag), Modifier.padding(top = 8.dp, bottom = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))) { PlantPhoto(plant.id, plant.plante.famille, Modifier.fillMaxSize()) }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(plant.name, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(plant.plante.nomScientifique.orEmpty(), style = ScientificStyle.copy(fontSize = 14.sp), color = cs.onSurfaceVariant)
                        Muted(stringResource(R.string.harm_protected), small = true)
                    }
                }
                SafetyBox(stringResource(R.string.harm_safety_t), stringResource(R.string.harm_safety_d))

                FieldLabel(stringResource(R.string.harm_type))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HARM_TYPES.forEach { (k, res) ->
                        val on = type == k
                        FilterChip(
                            selected = on,
                            onClick = { type = k },
                            label = { Text(stringResource(res)) },
                            leadingIcon = if (on) ({ Icon(WgIcons.Check, null, Modifier.size(18.dp)) }) else null,
                            shape = RoundedCornerShape(8.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = cs.secondaryContainer,
                                selectedLabelColor = cs.onSecondaryContainer,
                                selectedLeadingIconColor = cs.onSecondaryContainer,
                            ),
                        )
                    }
                }

                FieldLabel(stringResource(R.string.harm_country))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        HarmCountry.CM to stringResource(R.string.harm_country_cm),
                        HarmCountry.FR to "France",
                        HarmCountry.OTHER to stringResource(R.string.harm_country_other),
                    ).forEach { (c, label) ->
                        FilterChip(
                            selected = country == c,
                            onClick = { country = c },
                            label = { Text(label) },
                            shape = RoundedCornerShape(8.dp),
                        )
                    }
                }
                Row(
                    Modifier.padding(top = 8.dp).fillMaxWidth().background(cs.surfaceContainerHigh, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(WgIcons.Bank, null, Modifier.size(22.dp), tint = cs.primary)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(stringResource(R.string.harm_recipient), fontSize = 11.5.sp, color = cs.onSurfaceVariant)
                        Text(stringResource(destRes(country)), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }

                FieldLabel(stringResource(R.string.harm_photos))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    photos.forEach { u -> PhotoThumb(u) { photos = photos - u } }
                    if (photos.size < MAX_PHOTOS) {
                        Box(
                            Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))
                                .border(BorderStroke(1.5.dp, cs.outline), RoundedCornerShape(12.dp))
                                .clickable(onClickLabel = stringResource(R.string.harm_add_photos)) {
                                    picker.launch(
                                        PickVisualMediaRequest.Builder()
                                            .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            .build(),
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) { Icon(WgIcons.Camera, stringResource(R.string.harm_add_photos), Modifier.size(28.dp), tint = cs.primary) }
                    }
                }
                Muted(stringResource(R.string.harm_photos_note), Modifier.padding(top = 6.dp), small = true)

                FieldLabel(stringResource(R.string.harm_datetime))
                OutlinedButtonRow(WgIcons.Calendar, formatDateTime(context, whenMillis)) {
                    pickDateTime(context, whenMillis) { whenMillis = it }
                }

                FieldLabel(stringResource(R.string.harm_position))
                if (!posAdded) {
                    FilledTonalButton(onClick = { posAdded = true }) {
                        Icon(WgIcons.Gps, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.harm_use_position))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(WgIcons.Pin, null, Modifier.size(20.dp), tint = cs.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(demoPosition(country) + " ± 5 m ", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.harm_position_demo), fontSize = 13.sp, color = cs.onSurfaceVariant)
                    }
                }
                Row(Modifier.padding(top = 8.dp)) {
                    Icon(WgIcons.Lock, null, Modifier.size(16.dp).padding(top = 1.dp), tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Muted(stringResource(R.string.harm_position_note), small = true)
                }

                FieldLabel(stringResource(R.string.harm_description))
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it.take(1000) },
                    placeholder = { Text(stringResource(R.string.harm_description_hint)) },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GuardRow(WgIcons.Check, stringResource(R.string.harm_guard_account))
                    GuardRow(WgIcons.Lock, stringResource(R.string.harm_guard_privacy))
                    GuardRow(WgIcons.Gavel, stringResource(R.string.harm_guard_false))
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp)
                        .toggleable(value = ack, role = Role.Checkbox, onValueChange = { ack = it })
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = ack, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.harm_ack), fontSize = 14.sp)
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = ack && type != null,
                        onClick = { tracking = demoTracking(plant.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                    ) {
                        Icon(WgIcons.Flag, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.report_send_demo))
                    }
                }
            }
        }
    }
}

/** N° de suivi FICTIF (prototype) : DÉMO-ATT-AAAAMMJJ-NNNN. */
private fun demoTracking(id: String): String {
    val c = Calendar.getInstance()
    val ymd = "%04d%02d%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    val n = abs((System.currentTimeMillis().toString() + id).hashCode()) % 10000
    return "-ATT-$ymd-" + "%04d".format(n)
}

@Composable
private fun HarmDone(plant: PlantItem, type: String?, country: HarmCountry, trackingSuffix: String, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(WgIcons.Check, null, Modifier.size(34.dp), tint = cs.onPrimaryContainer)
        }
        Text(stringResource(R.string.harm_sent_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
        val typeLabel = HARM_TYPES.firstOrNull { it.first == type }?.let { stringResource(it.second) }.orEmpty()
        Muted("$typeLabel · ${plant.name}", Modifier.padding(top = 6.dp))
        Text(
            stringResource(R.string.harm_sent_recipient, stringResource(destRes(country))),
            fontSize = 14.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Column(
            Modifier.padding(top = 14.dp).background(cs.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.harm_tracking_label), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = .6.sp, color = cs.onSurfaceVariant)
            Text(stringResource(R.string.demo) + trackingSuffix, fontFamily = FontFamily.Monospace, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
    SafetyBox(stringResource(R.string.harm_keep_distance_t), stringResource(R.string.harm_keep_distance_d))
    Muted(stringResource(R.string.harm_sent_demo_note), Modifier.padding(top = 10.dp), small = true)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp), horizontalArrangement = Arrangement.End) {
        Button(onClick = onDone) { Text(stringResource(R.string.harm_done)) }
    }
}

@Composable
private fun SafetyBox(title: String, body: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).background(cs.errorContainer, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Icon(WgIcons.Warn, null, Modifier.size(20.dp), tint = cs.onErrorContainer)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, fontWeight = FontWeight.SemiBold, color = cs.onErrorContainer, fontSize = 14.sp)
            Text(body, color = cs.onErrorContainer, fontSize = 13.sp)
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .4.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

@Composable
private fun GuardRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row {
        Icon(icon, null, Modifier.size(18.dp).padding(top = 1.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 13.5.sp)
    }
}

@Composable
private fun OutlinedButtonRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .border(BorderStroke(1.dp, cs.outline), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = cs.primary)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 14.5.sp)
    }
}

private fun formatDateTime(context: Context, millis: Long): String {
    val d = java.util.Date(millis)
    return DateFormat.getMediumDateFormat(context).format(d) + " · " + DateFormat.getTimeFormat(context).format(d)
}

/** Sélecteurs système de date puis d'heure. */
private fun pickDateTime(context: Context, initial: Long, onPicked: (Long) -> Unit) {
    val c = Calendar.getInstance().apply { timeInMillis = initial }
    DatePickerDialog(context, { _, y, m, d ->
        c.set(y, m, d)
        TimePickerDialog(context, { _, h, min ->
            c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, min)
            onPicked(c.timeInMillis)
        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), DateFormat.is24HourFormat(context)).show()
    }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply {
        datePicker.maxDate = System.currentTimeMillis()
    }.show()
}

/** Miniature d'une photo choisie (aperçu local, rien n'est envoyé) ; toucher = retirer. */
@Composable
private fun PhotoThumb(uri: String, onRemove: () -> Unit) {
    val context = LocalContext.current
    val img by produceState<ImageBitmap?>(null, uri) { value = loadThumb(context, Uri.parse(uri)) }
    Box(
        Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = stringResource(R.string.harm_remove_photo), onClick = onRemove),
    ) {
        img?.let { Image(it, stringResource(R.string.harm_photo_preview), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = .85f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(WgIcons.Close, null, Modifier.size(14.dp)) }
    }
}

private suspend fun loadThumb(context: Context, uri: Uri): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val s = info.size
                val f = maxOf(1, minOf(s.width, s.height) / 216)
                decoder.setTargetSize(maxOf(1, s.width / f), maxOf(1, s.height / f))
            }
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= 216) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
        bmp?.asImageBitmap()
    }.getOrNull()
}
