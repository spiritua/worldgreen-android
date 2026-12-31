package com.worldgreen.app.ui.community

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.worldgreen.app.R
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.community.DraftState
import com.worldgreen.app.domain.community.NOTE_MAX
import com.worldgreen.app.domain.community.PlaceReason
import com.worldgreen.app.domain.community.PlantKind
import com.worldgreen.app.domain.community.PublicPlace
import com.worldgreen.app.domain.community.SharedObservation
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.rememberVernacular
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.LeafBurst
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.guide.formatDistance
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.Busy
import com.worldgreen.app.ui.map.MapSearchPanel
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.navigation.AddObservationRoute
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Ajouter une plante sur la carte partagée : plante, lieu, détails, relecture de ce qui sera public. Aucune publicité. */
@Composable
fun AddScreen(route: AddObservationRoute, dark: Boolean, onClose: () -> Unit, onFixDraft: (String) -> Unit) {
    val c = appContainer()
    val lang = LocalConfiguration.current.locales[0].language
    val vm: AddViewModel = viewModel { AddViewModel(c, lang, route) }
    val st by vm.state.collectAsStateWithLifecycle()
    val search by vm.search.collectAsStateWithLifecycle()
    val calm = LocalMotion.current.calm
    var login by rememberSaveable { mutableStateOf(false) }
    val openReport = com.worldgreen.app.ui.signalement.LocalOpenReport.current

    val back: () -> Unit = {
        when {
            st.step == AddStep.REVIEW -> vm.step(AddStep.DETAILS)
            st.step == AddStep.DETAILS -> vm.step(AddStep.PLACE)
            st.step == AddStep.PLACE && st.editing == null && route.scientific == null -> vm.step(AddStep.PLANT)
            else -> onClose()
        }
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // La recherche de l'étape 1 a déjà son bouton retour.
            val searching = st.step == AddStep.PLANT && !st.loading && st.trouble == null && !st.forbidden && !st.unknown
            if (searching) Spacer(Modifier.width(16.dp))
            else IconButton(onClick = back) { Icon(if (st.step == AddStep.RESULT) WgIcons.Close else WgIcons.Back, stringResource(R.string.cd_back)) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (route.editId != null) R.string.communaute_edit_t else R.string.communaute_add_t), style = MaterialTheme.typography.titleLarge)
                if (st.step != AddStep.RESULT) Muted(stringResource(R.string.communaute_step, st.step.ordinal + 1), small = true)
            }
        }
        AnimatedContent(
            st.step, modifier = Modifier.weight(1f), label = "ajout",
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                if (calm) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                else (fadeIn(tween(Motion.MEDIUM)) + slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 * dir }) togetherWith fadeOut(tween(90))
            },
        ) { step ->
            when (step) {
                AddStep.PLANT -> when {
                    st.loading -> Busy(stringResource(R.string.communaute_loading), Modifier.padding(20.dp))
                    st.trouble != null -> Column(Modifier.padding(20.dp)) { NoticeBox(stringResource(troubleText(st.trouble!!)), WgIcons.Info) }
                    st.forbidden -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(WgIcons.Lock, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.error)
                        Text(stringResource(R.string.communaute_forbidden_t), style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.communaute_forbidden_d), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { openReport(com.worldgreen.app.domain.signalement.ReportKind.FORBIDDEN, st.forbiddenSheet?.plante?.nomScientifique) }) {
                            Icon(WgIcons.Flag, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.communaute_forbidden_report))
                        }
                        TextButton(onClick = onClose) { Text(stringResource(R.string.communaute_close)) }
                    }
                    st.unknown -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        NoticeBox(stringResource(R.string.communaute_e_unknown_plant), WgIcons.Info)
                        TextButton(onClick = onClose) { Text(stringResource(R.string.communaute_close)) }
                    }
                    else -> MapSearchPanel(search, vm::setQuery, vm::setFilter, onClose = onClose) { vm.pick(it.hit.name) }
                }
                AddStep.PLACE -> PlaceStep(st, vm, dark)
                AddStep.DETAILS -> DetailsStep(st, vm)
                AddStep.REVIEW -> ReviewStep(st, vm, dark)
                AddStep.RESULT -> ResultStep(st, vm, onClose, { st.draftId?.let(onFixDraft) }) { login = true }
            }
        }
    }
    if (login) AccountSheet(onDismiss = { login = false }, onReady = { login = false; vm.retry() })
}

@Composable
private fun PlantTitle(st: AddState) {
    val p = st.plant
    if (p == null) { Busy(stringResource(R.string.communaute_loading)); return }
    rememberVernacular(p.name)?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
    Text(p.name, style = ScientificStyle.copy(fontSize = 15.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PlaceStep(st: AddState, vm: AddViewModel, dark: Boolean) {
    val context = LocalContext.current
    var noGps by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    fun gps() {
        locating = true; noGps = false
        currentPosition(context) { l -> locating = false; if (l == null) noGps = true else vm.gps(l.latitude, l.longitude, l.accuracy) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.any { v -> v }) gps() else noGps = true }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp))) {
            PickerMap(dark, st.pin, st.place, st.focus, Modifier.fillMaxSize()) { la, lo -> vm.move(la, lo) }
            Text("© OpenStreetMap contributors", fontSize = 10.sp, color = androidx.compose.ui.graphics.Color(0xFF333333), modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = .82f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PlantTitle(st)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Muted(stringResource(R.string.communaute_place_d), Modifier.weight(1f))
                FilledTonalButton(enabled = !locating, onClick = {
                    if (hasAnyLocation(context)) gps() else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                }) { Icon(WgIcons.Gps, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.communaute_my_position)) }
            }
            if (locating) Busy(stringResource(R.string.carte_locating))
            if (noGps) Muted(stringResource(R.string.communaute_no_gps), small = true)
            if (st.fromGps) Muted(stringResource(R.string.communaute_gps_precision, formatDistance(st.accuracyM.toDouble())), small = true)
            Row(Modifier.fillMaxWidth().toggleable(st.approximate, role = Role.Switch, onValueChange = vm::approximate), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.communaute_approx), style = MaterialTheme.typography.titleMedium)
                    Muted(stringResource(R.string.communaute_approx_d), small = true)
                }
                Switch(st.approximate, null)
            }
            NoticeBox(stringResource(R.string.communaute_home_warning), WgIcons.Warn)
            Button(enabled = st.pin != null && st.plant != null, onClick = { vm.step(AddStep.DETAILS) }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.communaute_next)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailsStep(st: AddState, vm: AddViewModel) {
    val c = appContainer()
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var picking by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::photo) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) vm.photo(Uri.fromFile(c.community.store.newCapture())) }
    fun capture() = take.launch(FileProvider.getUriForFile(context, "${context.packageName}.communaute.prise", c.community.store.newCapture()))
    // L'appli déclare CAMERA : Android exige alors l'autorisation même pour ouvrir l'appareil photo du téléphone.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) capture() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PlantTitle(st)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            PlantKind.entries.forEachIndexed { i, k ->
                SegmentedButton(st.kind == k, { vm.kind(k) }, SegmentedButtonDefaults.itemShape(i, PlantKind.entries.size)) { Text(stringResource(kindText(k))) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.communaute_date, st.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))), style = MaterialTheme.typography.bodyLarge)
                Muted(stringResource(R.string.communaute_date_d), small = true)
            }
            TextButton(onClick = { picking = true }) { Text(stringResource(R.string.communaute_change)) }
        }
        val local = st.photo; val kept = st.editing?.photo?.takeIf { st.editPhotoKept }
        val shape = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        if (local != null) AsyncImage(c.community.store.photo(local), stringResource(R.string.communaute_photo_cd), shape, contentScale = ContentScale.Crop)
        else if (kept != null) SharedPhoto(kept, shape)
        if (st.preparingPhoto) Busy(stringResource(R.string.communaute_loading))
        if (st.photoFailed) NoticeBox(stringResource(R.string.communaute_photo_failed), WgIcons.Info)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (local == null && kept == null) {
                FilledTonalButton(enabled = !st.preparingPhoto, onClick = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) capture() else camera.launch(Manifest.permission.CAMERA)
                }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.communaute_photo_take)) }
                FilledTonalButton(enabled = !st.preparingPhoto, onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.communaute_photo_pick))
                }
            } else TextButton(onClick = vm::removePhoto) { Text(stringResource(R.string.communaute_photo_remove)) }
        }
        Muted(stringResource(R.string.communaute_photo_d), small = true)
        OutlinedTextField(st.note, vm::note, label = { Text(stringResource(R.string.communaute_note)) }, isError = !st.noteOk, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(if (st.noteOk) "${st.note.length} / $NOTE_MAX" else stringResource(R.string.communaute_e_note)) })
        Button(enabled = st.noteOk && !st.preparingPhoto && st.plant != null, onClick = { vm.step(AddStep.REVIEW) }, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.communaute_next)) }
    }
    if (picking) DayPickerDialog(st.day, { picking = false }) { vm.day(it); picking = false }
}

/** Choix d'un jour passé ou d'aujourd'hui. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPickerDialog(day: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val ds = rememberDatePickerState(
        initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), yearRange = 1950..today.year,
        selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today) },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { ds.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(ds) }
}

/** Aperçu de la position publique, avec la raison quand c'est une zone. */
@Composable
private fun PublicMap(dark: Boolean, place: PublicPlace) {
    PickerMap(dark, null, place, Focus(place.lat, place.lon, zoomFor(place.radiusM, place.lat)), Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp)))
}

@Composable
private fun ReviewStep(st: AddState, vm: AddViewModel, dark: Boolean) {
    val c = appContainer()
    val account by c.community.account.collectAsStateWithLifecycle()
    val place = st.place ?: return
    val plant = st.plant ?: return
    var ack by rememberSaveable { mutableStateOf(false) }
    val blurred = place.precision == Precision.BLURRED
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Open, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.communaute_review_t), style = MaterialTheme.typography.headlineMedium)
        }
        Muted(stringResource(R.string.communaute_review_d))
        PublicMap(dark, place)
        placeReasonText(place.reason)?.takeIf { blurred }?.let { NoticeBox(stringResource(it), WgIcons.Shield, warn = st.reason != PlaceReason.READING) }
        val shape = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(16.dp))
        st.photo?.let { AsyncImage(c.community.store.photo(it), stringResource(R.string.communaute_photo_cd), shape, contentScale = ContentScale.Crop) }
            ?: st.editing?.photo?.takeIf { st.editPhotoKept }?.let { SharedPhoto(it, shape) }
        val vern = rememberVernacular(plant.name)
        KeyValues(listOf(
            stringResource(R.string.communaute_f_plant) to listOfNotNull(vern, plant.name).joinToString(" · "),
            stringResource(R.string.communaute_f_place) to placeText(place.precision, place.radiusM),
            stringResource(R.string.communaute_f_month) to monthText(st.day.toString().take(7)),
            stringResource(R.string.communaute_f_kind) to stringResource(kindText(st.kind)),
            stringResource(R.string.communaute_f_note) to if (st.note.isBlank()) null else if (blurred) stringResource(R.string.communaute_note_hidden) else st.note,
            stringResource(R.string.communaute_f_author) to (account?.pseudonym ?: stringResource(R.string.communaute_f_author_later)),
            stringResource(R.string.communaute_f_state) to stringResource(if (st.editing?.status == "confirmee") R.string.communaute_confirmed else R.string.communaute_unconfirmed),
        ))
        NoticeBox(stringResource(R.string.communaute_home_warning), WgIcons.Warn)
        if (!c.community.configured) NoticeBox(stringResource(R.string.communaute_t_notconfigured) + " " + stringResource(R.string.communaute_wait_d), WgIcons.Info, warn = false)
        Row(Modifier.fillMaxWidth().toggleable(ack, role = Role.Checkbox, onValueChange = { ack = it }), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(ack, null); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.communaute_ack), style = MaterialTheme.typography.bodyMedium)
        }
        st.trouble?.let { NoticeBox(stringResource(troubleText(it)), WgIcons.Info) }
        if (st.saving) Busy(stringResource(R.string.communaute_sending))
        Button(enabled = ack && !st.saving && st.noteOk && st.policy != LocationPolicy.FORBIDDEN, onClick = vm::publish, modifier = Modifier.align(Alignment.End).padding(bottom = 16.dp)) {
            Text(stringResource(if (st.editing != null) R.string.communaute_save else if (c.community.configured) R.string.communaute_publish else R.string.communaute_save_draft))
        }
    }
}

/** Résultat réel : « publiée » seulement si le serveur a rendu l'observation. */
@Composable
private fun ResultStep(st: AddState, vm: AddViewModel, onClose: () -> Unit, onFix: () -> Unit, onLogin: () -> Unit) {
    val repo = appContainer().community
    val published by repo.published.collectAsStateWithLifecycle()
    val drafts by repo.store.drafts.collectAsStateWithLifecycle()
    val waiting by repo.waiting.collectAsStateWithLifecycle()
    val done = st.saved ?: st.draftId?.let { published[it] }
    val draft = drafts.firstOrNull { it.id == st.draftId }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            done != null -> {
                Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
                    if (!LocalMotion.current.calm) LeafBurst(Modifier.fillMaxSize())
                    Icon(WgIcons.Check, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(stringResource(if (st.saved != null) R.string.communaute_saved_t else R.string.communaute_done_t), style = MaterialTheme.typography.headlineMedium)
                if (st.saved == null) Muted(stringResource(R.string.communaute_done_d))
                Published(done)
            }
            draft?.state == DraftState.REFUSED -> {
                Text(stringResource(R.string.communaute_refused_t), style = MaterialTheme.typography.headlineMedium)
                NoticeBox(stringResource(refusalText(draft.refusal.orEmpty())), WgIcons.Info)
                Muted(stringResource(R.string.communaute_wait_d))
                Button(onClick = onFix) { Text(stringResource(R.string.communaute_fix)) }
            }
            draft != null -> {
                Text(stringResource(R.string.communaute_wait_t), style = MaterialTheme.typography.headlineMedium)
                val w = waiting
                if (w == null) Busy(stringResource(R.string.communaute_sending)) else NoticeBox(stringResource(troubleText(w)), WgIcons.Info)
                Muted(stringResource(R.string.communaute_wait_d))
                if (w == Trouble.SignedOut || w == Trouble.Refused("WG_PSEUDONYME")) Button(onClick = onLogin) {
                    Text(stringResource(if (w == Trouble.SignedOut) R.string.communaute_sign_in else R.string.communaute_continue))
                } else if (w != null && w != Trouble.NotConfigured) FilledTonalButton(onClick = vm::retry) { Text(stringResource(R.string.communaute_retry)) }
            }
            else -> Busy(stringResource(R.string.communaute_loading))
        }
        TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.communaute_close)) }
    }
}

@Composable
private fun ColumnScope.Published(o: SharedObservation) {
    KeyValues(listOf(
        stringResource(R.string.communaute_f_plant) to o.species,
        stringResource(R.string.communaute_f_place) to placeText(o.precision, o.radiusM.toDouble()),
        stringResource(R.string.communaute_f_month) to monthText(o.month),
        stringResource(R.string.communaute_f_note) to o.note,
        stringResource(R.string.communaute_f_author) to o.author,
    ))
    if (o.precision == Precision.BLURRED) placeReasonText(serverReason(o.reason))?.let { NoticeBox(stringResource(it), WgIcons.Shield, warn = o.reason != "lecture") }
}
