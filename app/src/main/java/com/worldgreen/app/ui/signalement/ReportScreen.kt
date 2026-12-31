package com.worldgreen.app.ui.signalement

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.worldgreen.app.R
import com.worldgreen.app.data.signalement.ServiceState
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.signalement.DESCRIPTION_MAX
import com.worldgreen.app.domain.signalement.DESCRIPTION_MIN
import com.worldgreen.app.domain.signalement.PLACE_MAX
import com.worldgreen.app.domain.signalement.ReportGap
import com.worldgreen.app.domain.signalement.ReportKind
import com.worldgreen.app.domain.signalement.ReportService
import com.worldgreen.app.domain.signalement.descriptionOk
import com.worldgreen.app.domain.signalement.hasPersonalData
import com.worldgreen.app.domain.signalement.placeTextOk
import com.worldgreen.app.domain.signalement.speciesOk
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.CatalogueListRow
import com.worldgreen.app.ui.community.AccountSheet
import com.worldgreen.app.ui.community.DayPickerDialog
import com.worldgreen.app.ui.community.NoticeBox
import com.worldgreen.app.ui.community.PickerMap
import com.worldgreen.app.ui.community.currentPosition
import com.worldgreen.app.ui.community.hasAnyLocation
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.guide.formatDistance
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.Busy
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.navigation.ReportRoute
import com.worldgreen.app.ui.theme.Motion
import java.time.LocalDate

/**
 * Signaler une plante interdite ou la destruction d'une espèce protégée : faits, lieu, description, relecture avec accord.
 * Aucune publicité, aucun champ sur une personne, et jamais l'impression qu'une autorité est prévenue.
 */
@Composable
fun ReportScreen(route: ReportRoute, dark: Boolean, onClose: () -> Unit, onMine: () -> Unit) {
    val c = appContainer()
    val context = LocalContext.current
    val lang = LocalConfiguration.current.locales[0].language
    val vm: ReportViewModel = viewModel { ReportViewModel(c, lang, route) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val calm = LocalMotion.current.calm
    val back: () -> Unit = {
        if (ui.step == ReportStep.FACTS || ui.step == ReportStep.RESULT) {
            if (vm.persist()) Toast.makeText(context, R.string.sig_draft_kept, Toast.LENGTH_SHORT).show()
            onClose()
        } else if (!ui.sending) vm.step(ReportStep.entries[ui.step.ordinal - 1])
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().imePadding()) {
        val done = ui.step == ReportStep.RESULT
        ReportTopBar(stringResource(R.string.sig_title), back, close = done || ui.step == ReportStep.FACTS, sub = if (done) null else stringResource(R.string.communaute_step, ui.step.ordinal + 1))
        if (!done) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 10.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(4) { i ->
                val col by animateColorAsState(if (i <= ui.step.ordinal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, tween(300), label = "etape")
                Box(Modifier.weight(1f).height(4.dp).background(col, RoundedCornerShape(2.dp)))
            }
        }
        AnimatedContent(
            ui.step, modifier = Modifier.weight(1f), label = "signalement",
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                if (calm) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                else (fadeIn(tween(Motion.MEDIUM)) + slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 * dir }) togetherWith fadeOut(tween(90))
            },
        ) { step ->
            when (step) {
                ReportStep.FACTS -> FactsStep(ui, vm)
                ReportStep.PLACE -> PlaceStep(ui, vm, dark)
                ReportStep.DETAILS -> DetailsStep(ui, vm)
                ReportStep.REVIEW -> ReviewStep(ui, vm, back = { if (vm.persist()) Toast.makeText(context, R.string.sig_draft_kept, Toast.LENGTH_SHORT).show(); onClose() })
                ReportStep.RESULT -> ResultStep(onMine, onClose)
            }
        }
    }
}

/** Étape défilante avec le bouton « Suivant » toujours visible sous le contenu : rien ne le recouvre. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepPage(action: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { action() }
    }
}

@Composable
private fun NextButton(enabled: Boolean, onClick: () -> Unit) = Button(enabled = enabled, onClick = onClick) { Text(stringResource(R.string.communaute_next)) }

/* ------------------------------------------------------------------ 1. faits */

@Composable
private fun KindCard(k: ReportKind, icon: ImageVector, text: Int, on: Boolean, onPick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (on) cs.primaryContainer else cs.surfaceContainerLow, tween(200), label = "type")
    val fg = if (on) cs.onPrimaryContainer else cs.onSurface
    Surface(shape = RoundedCornerShape(18.dp), color = bg, border = BorderStroke(if (on) 2.dp else 1.dp, if (on) cs.primary else cs.outlineVariant),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).selectable(on, role = Role.RadioButton, onClick = onPick)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).background(if (on) cs.primary else cs.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint = if (on) cs.onPrimary else cs.onSurfaceVariant)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(kindTitle(k)), style = MaterialTheme.typography.titleMedium, color = fg)
                Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = if (on) fg else cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun FactsStep(ui: ReportUi, vm: ReportViewModel) {
    val service by appContainer().reports.service.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    val d = ui.draft
    val gaps = ui.gaps
    StepPage({ NextButton(ReportGap.KIND !in gaps && ReportGap.SPECIES !in gaps && ReportGap.DATE !in gaps) { vm.step(ReportStep.PLACE) } }) {
        EmergencyCard()
        ServiceNotice(service)
        Text(stringResource(R.string.sig_what), style = MaterialTheme.typography.headlineMedium)
        KindCard(ReportKind.FORBIDDEN, WgIcons.Gavel, R.string.sig_kind_forbidden_d, d.kind == ReportKind.FORBIDDEN) { vm.kind(ReportKind.FORBIDDEN) }
        KindCard(ReportKind.DESTRUCTION, WgIcons.Tree, R.string.sig_kind_destruction_d, d.kind == ReportKind.DESTRUCTION) { vm.kind(ReportKind.DESTRUCTION) }
        val ok = speciesOk(d.species)
        OutlinedTextField(d.species, vm::species, label = { Text(stringResource(R.string.sig_species)) }, singleLine = true, isError = !ok, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(stringResource(if (ok) R.string.sig_species_d else R.string.sig_e_species)) })
        ui.suggestions.forEach { h -> CatalogueListRow(h, complete = false) { vm.pickSpecies(h) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Calendar, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.sig_seen_on, dayText(d.day)), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { picking = true }) { Text(stringResource(R.string.communaute_change)) }
        }
        NoAuthorityCard()
    }
    if (picking) DayPickerDialog(LocalDate.parse(d.day), { picking = false }) { vm.day(it); picking = false }
}

/* ------------------------------------------------------------------ 2. lieu */

@Composable
private fun PlaceStep(ui: ReportUi, vm: ReportViewModel, dark: Boolean) {
    val context = LocalContext.current
    val d = ui.draft
    var noGps by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    fun gps() {
        locating = true; noGps = false
        currentPosition(context) { l -> locating = false; if (l == null) noGps = true else vm.gps(l.latitude, l.longitude, l.accuracy) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.any { v -> v }) gps() else noGps = true }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            listOf(true to R.string.sig_place_map, false to R.string.sig_place_words).forEachIndexed { i, (map, label) ->
                SegmentedButton(ui.onMap == map, { vm.onMap(map) }, SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text(stringResource(label)) }
            }
        }
        if (ui.onMap) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(22.dp))) {
                PickerMap(dark, if (d.hasPin) d.lat!! to d.lon!! else null, null, ui.focus, Modifier.fillMaxSize()) { la, lo -> vm.pin(la, lo) }
                OsmCredit(Modifier.align(Alignment.BottomStart))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted(stringResource(R.string.sig_place_d), Modifier.weight(1f).padding(end = 12.dp))
                    FilledTonalButton(enabled = !locating, onClick = {
                        if (hasAnyLocation(context)) gps() else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
                    }) { Icon(WgIcons.Gps, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.communaute_my_position)) }
                }
                if (locating) Busy(stringResource(R.string.carte_locating))
                if (noGps) Muted(stringResource(R.string.sig_no_gps), small = true)
                if (d.hasPin) Row(verticalAlignment = Alignment.CenterVertically) {
                    Muted(pinText(d.lat!!, d.lon!!, d.accuracyM), Modifier.weight(1f), small = true)
                    TextButton(onClick = vm::unpin) { Text(stringResource(R.string.sig_unpin)) }
                }
            }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val ok = placeTextOk(d.place)
            OutlinedTextField(d.place, vm::place, label = { Text(stringResource(R.string.sig_place_label)) }, minLines = 3, isError = !ok, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(if (ok) stringResource(R.string.sig_place_hint) + " ${d.place.length} / $PLACE_MAX" else stringResource(R.string.sig_e_place)) })
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(WgIcons.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Muted(stringResource(R.string.sig_place_private), Modifier.weight(1f), small = true)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { NextButton(ReportGap.PLACE !in ui.gaps) { vm.step(ReportStep.DETAILS) } }
        }
    }
}

@Composable
fun OsmCredit(modifier: Modifier) = Text("© OpenStreetMap contributors", fontSize = 10.sp, color = Color(0xFF333333),
    modifier = modifier.padding(8.dp).background(Color.White.copy(alpha = .82f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp))

@Composable
fun pinText(lat: Double, lon: Double, accuracyM: Int?): String {
    val la = "%.5f".format(java.util.Locale.ROOT, lat); val lo = "%.5f".format(java.util.Locale.ROOT, lon)
    return if (accuracyM == null) stringResource(R.string.sig_pin_hand, la, lo) else stringResource(R.string.sig_pin, la, lo, formatDistance(accuracyM.toDouble()))
}

/* ------------------------------------------------------------------ 3. description et photo */

@Composable
private fun DetailsStep(ui: ReportUi, vm: ReportViewModel) {
    val c = appContainer()
    val context = LocalContext.current
    val d = ui.draft
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(vm::photo) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) vm.photo(Uri.fromFile(c.community.store.newCapture())) }
    fun capture() = take.launch(FileProvider.getUriForFile(context, "${context.packageName}.communaute.prise", c.community.store.newCapture()))
    // L'appli déclare CAMERA : Android exige alors l'autorisation même pour ouvrir l'appareil photo du téléphone.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) capture() }
    StepPage({ NextButton(ReportGap.DESCRIPTION !in ui.gaps && !ui.preparingPhoto) { vm.step(ReportStep.REVIEW) } }) {
        NoticeBox(stringResource(R.string.sig_nobody), WgIcons.Person)
        val started = d.description.isNotBlank()
        val bad = hasPersonalData(d.description)
        OutlinedTextField(d.description, vm::description, label = { Text(stringResource(R.string.sig_description)) }, minLines = 5, isError = bad, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.sig_description_hint)) },
            supportingText = {
                Text(when {
                    bad -> stringResource(R.string.sig_e_description)
                    started && !descriptionOk(d.description) -> stringResource(R.string.sig_description_short, DESCRIPTION_MIN)
                    else -> "${d.description.length} / $DESCRIPTION_MAX"
                })
            })
        Text(stringResource(R.string.sig_photo), style = MaterialTheme.typography.titleMedium)
        d.photoFile?.let { ReportPhoto(it) }
        if (ui.preparingPhoto) Busy(stringResource(R.string.sig_photo_preparing))
        if (ui.photoFailed) NoticeBox(stringResource(R.string.communaute_photo_failed), WgIcons.Info)
        if (d.photoFile == null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = !ui.preparingPhoto, modifier = Modifier.fillMaxWidth(), onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) capture() else camera.launch(Manifest.permission.CAMERA)
            }) { Icon(WgIcons.Camera, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.communaute_photo_take)) }
            FilledTonalButton(enabled = !ui.preparingPhoto, modifier = Modifier.fillMaxWidth(), onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Text(stringResource(R.string.communaute_photo_pick))
            }
        } else TextButton(onClick = vm::removePhoto) { Text(stringResource(R.string.communaute_photo_remove)) }
        Muted(stringResource(R.string.sig_photo_d), small = true)
    }
}

@Composable
private fun ReportPhoto(name: String) = AsyncImage(
    appContainer().reports.photo(name), stringResource(R.string.sig_photo), contentScale = ContentScale.Crop,
    modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
)

/* ------------------------------------------------------------------ 4. relecture et accord */

@Composable
private fun CheckRow(on: Boolean, text: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, null); Spacer(Modifier.width(12.dp)); Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun retentionText(s: ReportService) = stringResource(R.string.sig_keep_d, s.daysPending, s.daysVerified, s.daysRejected, s.daysWithdrawn)

@Composable
private fun ReviewStep(ui: ReportUi, vm: ReportViewModel, back: () -> Unit) {
    val c = appContainer()
    val d = ui.draft
    val service by c.reports.service.collectAsStateWithLifecycle()
    val account by c.community.account.collectAsStateWithLifecycle()
    var consent by rememberSaveable { mutableStateOf(false) }
    var sincere by rememberSaveable { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf(false) }
    val open = (service as? ServiceState.Open)?.service
    StepPage({
        TextButton(enabled = !ui.sending, onClick = back) { Text(stringResource(R.string.sig_keep_draft)) }
        if (open != null && account == null) Button(onClick = { login = true }) { Text(stringResource(R.string.communaute_sign_in)) }
        else Button(enabled = open != null && consent && sincere && !ui.sending && ui.gaps.isEmpty(), onClick = vm::send) { Text(stringResource(R.string.sig_send)) }
    }) {
        Text(stringResource(R.string.sig_review_t), style = MaterialTheme.typography.headlineMedium)
        KeyValues(listOf(
            stringResource(R.string.sig_f_kind) to stringResource(kindTitle(d.kind)),
            stringResource(R.string.communaute_f_plant) to d.species,
            stringResource(R.string.sig_f_date) to dayText(d.day),
            stringResource(R.string.sig_f_place) to listOfNotNull(if (d.hasPin) pinText(d.lat!!, d.lon!!, d.accuracyM) else null, d.place.ifBlank { null }).joinToString("\n"),
            stringResource(R.string.sig_f_description) to d.description,
        ))
        d.photoFile?.let { ReportPhoto(it) }
        NoAuthorityCard()
        InfoCard(stringResource(R.string.sig_contact_t), stringResource(R.string.sig_contact_d), WgIcons.Lock)
        if (open != null) InfoCard(stringResource(R.string.sig_keep_t), retentionText(open), WgIcons.History)
        account?.email?.let { Muted(stringResource(R.string.sig_account, it), small = true) }
        if (open != null) Column {
            com.worldgreen.app.ui.privacy.PrivacyLink(com.worldgreen.app.ui.privacy.PrivacyPage.POLICY)
            CheckRow(consent, stringResource(R.string.sig_consent)) { consent = it }
            CheckRow(sincere, stringResource(R.string.sig_sincere)) { sincere = it }
        }
        ServiceNotice(service)
        if (service == ServiceState.Loading) Busy(stringResource(R.string.communaute_loading))
        if (service is ServiceState.Unknown) TextButton(onClick = vm::refresh) { Text(stringResource(R.string.communaute_retry)) }
        if (open != null && account == null) Muted(stringResource(R.string.sig_need_account))
        ui.trouble?.let { t ->
            NoticeBox(stringResource(reportTrouble(t)) + " " + stringResource(R.string.sig_not_sent), WgIcons.Info)
            if (t == Trouble.Refused("WG_GOOGLE")) TextButton(onClick = { vm.leaveAccount { login = true } }) { Text(stringResource(R.string.sig_change_account)) }
        }
        if (ui.sending) Busy(stringResource(R.string.communaute_sending))
    }
    if (login) AccountSheet(forReport = true, onDismiss = { login = false }, onReady = { login = false })
}

/* ------------------------------------------------------------------ résultat : seulement si le serveur l'a enregistré */

@Composable
private fun ResultStep(onMine: () -> Unit, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    StepPage({
        TextButton(onClick = onClose) { Text(stringResource(R.string.communaute_close)) }
        Button(onClick = onMine) { Text(stringResource(R.string.sig_mine)) }
    }) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(72.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) { Icon(WgIcons.Check, null, Modifier.size(38.dp), tint = cs.onPrimaryContainer) }
            Text(stringResource(R.string.sig_done_t), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(stringResource(R.string.sig_done_d), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        NoAuthorityCard()
        EmergencyCard()
    }
}
