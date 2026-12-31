package com.worldgreen.app.ui.signalement

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.data.signalement.ReportRepository
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.community.PlaceReason
import com.worldgreen.app.domain.community.PublicPlace
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.signalement.AccessReason
import com.worldgreen.app.domain.signalement.Queue
import com.worldgreen.app.domain.signalement.QueueFilter
import com.worldgreen.app.domain.signalement.QueueRow
import com.worldgreen.app.domain.signalement.RejectReason
import com.worldgreen.app.domain.signalement.ReportState
import com.worldgreen.app.domain.signalement.ReporterContact
import com.worldgreen.app.domain.signalement.SentReport
import com.worldgreen.app.domain.signalement.hasPersonalData
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.community.Focus
import com.worldgreen.app.ui.community.NoticeBox
import com.worldgreen.app.ui.community.PickerMap
import com.worldgreen.app.ui.community.zoomFor
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.Busy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun filterText(f: QueueFilter) = when (f) {
    QueueFilter.RECEIVED -> R.string.sig_q_received
    QueueFilter.VERIFIED -> R.string.sig_q_verified
    QueueFilter.REJECTED -> R.string.sig_q_rejected
    QueueFilter.WITHDRAWN -> R.string.sig_q_withdrawn
}

/**
 * Vérification des signalements. L'écran n'accorde rien : le serveur revérifie le rôle à chaque appel. L'auteur n'est jamais
 * nommé ; ses coordonnées demandent une action motivée, inscrite au journal, et ne restent pas à l'écran ensuite.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportAdminScreen(dark: Boolean, onBack: () -> Unit) {
    val repo = appContainer().reports
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableStateOf(QueueFilter.RECEIVED) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var queue by remember { mutableStateOf<Queue?>(null) }
    var trouble by remember { mutableStateOf<Trouble?>(null) }
    var more by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(filter, attempt) {
        queue = queue?.copy(rows = emptyList()); trouble = null; more = true
        when (val r = repo.queue(filter, null)) { is Reply.Ok -> { queue = r.value; more = r.value.rows.size == 50 }; is Reply.Failed -> { trouble = r.trouble; more = false } }
    }
    val id = open
    if (id != null) {
        val leave: () -> Unit = { open = null; attempt++ }
        BackHandler(onBack = leave)
        AdminDetail(repo, id, dark, leave)
        return
    }
    Column(Modifier.fillMaxSize()) {
        ReportTopBar(stringResource(R.string.sig_admin_t), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QueueFilter.entries.forEach { f ->
                    val n = queue?.counts?.get(f.code)
                    FilterChip(filter == f, { filter = f }, label = { Text(stringResource(filterText(f)) + if (n != null) " · $n" else "") }, shape = RoundedCornerShape(8.dp))
                }
            }
            val q = queue; val t = trouble
            when {
                t != null -> {
                    NoticeBox(stringResource(reportTrouble(t)), WgIcons.Info, Modifier.padding(top = 8.dp))
                    TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.communaute_retry)) }
                }
                q == null || q.rows.isEmpty() && more -> Busy(stringResource(R.string.communaute_loading), Modifier.padding(8.dp))
                q.rows.isEmpty() -> EmptyState(WgIcons.Check, null, stringResource(R.string.sig_q_empty))
                else -> Column(Modifier.padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    q.rows.forEach { r -> QueueCard(r) { open = r.id } }
                    if (more) TextButton(modifier = Modifier.align(Alignment.CenterHorizontally), onClick = {
                        scope.launch {
                            when (val r = repo.queue(filter, q.rows.last().sentAt)) {
                                is Reply.Ok -> { queue = r.value.copy(rows = q.rows + r.value.rows); more = r.value.rows.size == 50 }
                                is Reply.Failed -> trouble = r.trouble
                            }
                        }
                    }) { Text(stringResource(R.string.sig_q_more)) }
                }
            }
        }
    }
}

@Composable
private fun QueueCard(r: QueueRow, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(16.dp), color = cs.surfaceContainerLow, border = BorderStroke(1.dp, cs.outlineVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(kindTitle(r.kind)), style = MaterialTheme.typography.titleMedium)
            Muted(listOfNotNull(r.species, dayText(r.day)).joinToString(" · "))
            Muted(listOfNotNull(
                if (r.hasPosition) stringResource(R.string.sig_has_position) else r.place,
                if (r.hasPhoto) stringResource(R.string.sig_has_photo) else null,
                instantText(r.sentAt)?.let { stringResource(R.string.sig_sent_on, it) },
            ).joinToString(" · "), small = true)
        }
    }
}

/* ------------------------------------------------------------------ détail */

private enum class Ask { VERIFY, REJECT, CONTACT, EXTEND }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminDetail(repo: ReportRepository, id: String, dark: Boolean, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var r by remember(id) { mutableStateOf<SentReport?>(null) }
    var trouble by remember(id) { mutableStateOf<Trouble?>(null) }
    var busy by remember(id) { mutableStateOf(false) }
    var ask by remember(id) { mutableStateOf<Ask?>(null) }
    // En mémoire de cet écran seulement : disparaît dès qu'on le quitte.
    var contact by remember(id) { mutableStateOf<ReporterContact?>(null) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, attempt) { trouble = null; when (val x = repo.detail(id)) { is Reply.Ok -> r = x.value; is Reply.Failed -> trouble = x.trouble } }
    fun act(block: suspend () -> Reply<SentReport>) {
        busy = true; trouble = null
        scope.launch { when (val x = block()) { is Reply.Ok -> r = x.value; is Reply.Failed -> trouble = x.trouble }; busy = false }
    }

    Column(Modifier.fillMaxSize()) {
        ReportTopBar(stringResource(R.string.sig_detail_t), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val d = r
            trouble?.let {
                NoticeBox(stringResource(reportTrouble(it)), WgIcons.Info, Modifier.padding(bottom = 12.dp))
                if (d == null) TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.communaute_retry)) }
            }
            if (d == null) { if (trouble == null) Busy(stringResource(R.string.communaute_loading)); return@Column }
            Section(stringResource(kindTitle(d.kind)), WgIcons.Flag) {
                ReportStatePill(d.state, Modifier.padding(bottom = 10.dp))
                KeyValues(listOf(
                    stringResource(R.string.communaute_f_plant) to d.species,
                    stringResource(R.string.sig_f_date) to dayText(d.day),
                    stringResource(R.string.sig_f_sent) to instantText(d.sentAt, time = true),
                    stringResource(R.string.sig_f_description) to d.description,
                    stringResource(R.string.sig_f_reason) to if (d.state == ReportState.REJECTED) stringResource(rejectText(RejectReason.of(d.reason))) else null,
                    stringResource(R.string.sig_f_note) to d.note,
                    stringResource(R.string.sig_f_erase) to instantText(d.erasedAt),
                    stringResource(R.string.sig_f_same) to d.sameAuthor?.takeIf { it.total > 0 }?.let { stringResource(R.string.sig_same, it.total, it.rejected) },
                ))
            }
            Section(stringResource(R.string.sig_f_place), WgIcons.Pin) {
                d.place?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp)) }
                val la = d.lat; val lo = d.lon
                if (la != null && lo != null) {
                    val m = d.accuracyM
                    Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(14.dp))) {
                        PickerMap(dark, null, PublicPlace(la, lo, (m ?: 0).toDouble(), Precision.EXACT, PlaceReason.EXACT), Focus(la, lo, zoomFor((m ?: 150).coerceAtLeast(150).toDouble(), la)), Modifier.fillMaxSize())
                        OsmCredit(Modifier.align(Alignment.BottomStart))
                    }
                    SelectionContainer { Muted(pinText(la, lo, m), Modifier.padding(top = 6.dp), small = true) }
                }
            }
            if (d.hasPhoto) Section(stringResource(R.string.sig_has_photo), WgIcons.Camera) { AdminPhoto(repo, d.id) }

            if (busy) Busy(stringResource(R.string.communaute_loading), Modifier.padding(bottom = 12.dp))
            if (d.state != ReportState.WITHDRAWN) FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                OutlinedButton(enabled = !busy && d.state != ReportState.REJECTED, onClick = { ask = Ask.REJECT }) { Text(stringResource(R.string.sig_reject)) }
                Button(enabled = !busy && d.state != ReportState.VERIFIED, onClick = { ask = Ask.VERIFY }) { Text(stringResource(R.string.sig_verify)) }
            }
            Section(stringResource(R.string.sig_contact_admin_t), WgIcons.Lock) {
                val k = contact
                if (k == null) {
                    Muted(stringResource(R.string.sig_contact_admin_d))
                    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = !busy, onClick = { ask = Ask.EXTEND }) { Text(stringResource(R.string.sig_extend)) }
                        TextButton(enabled = !busy, onClick = { ask = Ask.CONTACT }) { Text(stringResource(R.string.sig_contact_show)) }
                    }
                } else {
                    SelectionContainer { Text(k.email, style = MaterialTheme.typography.titleMedium) }
                    Muted(stringResource(R.string.sig_contact_logged), Modifier.padding(top = 4.dp), small = true)
                    TextButton(onClick = { contact = null }) { Text(stringResource(R.string.sig_contact_hide)) }
                }
            }
            if (d.journal.isNotEmpty()) Section(stringResource(R.string.sig_journal), WgIcons.History) {
                d.journal.forEach { j ->
                    Text(listOfNotNull(stringResource(when (j.action) {
                        "coordonnees" -> R.string.sig_j_contact
                        "verifier" -> R.string.sig_j_verify
                        "rejeter" -> R.string.sig_j_reject
                        else -> R.string.sig_j_extend
                    }), AccessReason.of(j.reason)?.let { stringResource(accessText(it)) }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    Muted(listOfNotNull(instantText(j.at, time = true), j.detail.ifBlank { null }).joinToString(" · "), Modifier.padding(bottom = 8.dp), small = true)
                }
            }
            NoAuthorityCard(Modifier.padding(bottom = 24.dp))
        }
    }
    when (ask) {
        Ask.VERIFY -> DecisionDialog(false, { ask = null }) { _, note -> ask = null; act { repo.verify(id, note) } }
        Ask.REJECT -> DecisionDialog(true, { ask = null }) { reason, note -> ask = null; act { repo.reject(id, reason!!, note) } }
        Ask.CONTACT -> AccessDialog(false, { ask = null }) { reason, why, _ ->
            ask = null; busy = true; trouble = null
            scope.launch {
                when (val x = repo.contact(id, reason, why)) { is Reply.Ok -> { contact = x.value; attempt++ }; is Reply.Failed -> trouble = x.trouble }
                busy = false
            }
        }
        Ask.EXTEND -> AccessDialog(true, { ask = null }) { reason, why, days -> ask = null; act { repo.extend(id, days, reason, why) } }
        null -> Unit
    }
}

@Composable
private fun AdminPhoto(repo: ReportRepository, id: String) {
    var failed by remember(id) { mutableStateOf(false) }
    val img by produceState<ImageBitmap?>(null, id) {
        val b = (repo.adminPhoto(id) as? Reply.Ok)?.value
        value = b?.let { withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
        failed = value == null
    }
    val i = img
    if (i != null) Image(i, stringResource(R.string.sig_has_photo), Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.FillWidth)
    else if (failed) Muted(stringResource(R.string.sig_photo_failed)) else Busy(stringResource(R.string.communaute_loading))
}

/* ------------------------------------------------------------------ dialogues */

@Composable
private fun <T> Choice(value: T, current: T?, text: String, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(value == current, role = Role.RadioButton) { onPick(value) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(value == current, null); Spacer(Modifier.width(10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FormDialog(title: String, action: String, ready: Boolean, onDismiss: () -> Unit, onOk: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), content = content) },
        confirmButton = { TextButton(enabled = ready, onClick = onOk) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Décision motivée ; le motif et le message sont montrés à l'auteur. */
@Composable
private fun DecisionDialog(reject: Boolean, onDismiss: () -> Unit, onOk: (RejectReason?, String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf<RejectReason?>(null) }
    var note by rememberSaveable { mutableStateOf("") }
    val noteOk = !hasPersonalData(note)
    val ready = noteOk && (!reject || reason != null && (reason != RejectReason.OTHER || note.isNotBlank()))
    FormDialog(stringResource(if (reject) R.string.sig_reject_t else R.string.sig_verify_t), stringResource(if (reject) R.string.sig_reject else R.string.sig_verify), ready, onDismiss, { onOk(reason, note) }) {
        Muted(stringResource(if (reject) R.string.sig_reject_d else R.string.sig_verify_d), Modifier.padding(bottom = 6.dp))
        if (reject) RejectReason.entries.forEach { x -> Choice(x, reason, stringResource(rejectText(x))) { reason = it } }
        OutlinedTextField(note, { note = it.take(280) }, label = { Text(stringResource(R.string.sig_note)) }, isError = !noteOk, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            supportingText = { Text(if (noteOk) "${note.length} / 280" else stringResource(R.string.sig_e_note)) })
    }
}

/** Voir les coordonnées, ou garder plus longtemps : mêmes deux raisons, précision obligatoire, inscription au journal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccessDialog(extend: Boolean, onDismiss: () -> Unit, onOk: (AccessReason, String, Int) -> Unit) {
    var reason by rememberSaveable { mutableStateOf<AccessReason?>(null) }
    var why by rememberSaveable { mutableStateOf("") }
    var days by rememberSaveable { mutableIntStateOf(90) }
    FormDialog(stringResource(if (extend) R.string.sig_extend_t else R.string.sig_contact_show), stringResource(if (extend) R.string.sig_extend_ok else R.string.sig_contact_ok),
        reason != null && why.trim().length >= 10, onDismiss, { onOk(reason!!, why, days) }) {
        Muted(stringResource(if (extend) R.string.sig_extend_d else R.string.sig_contact_ask), Modifier.padding(bottom = 6.dp))
        AccessReason.entries.forEach { x -> Choice(x, reason, stringResource(accessText(x))) { reason = it } }
        if (extend) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(30, 90, 180, 365).forEach { n -> FilterChip(days == n, { days = n }, label = { Text(stringResource(R.string.sig_days, n)) }, shape = RoundedCornerShape(8.dp)) }
        }
        OutlinedTextField(why, { why = it.take(270) }, label = { Text(stringResource(R.string.sig_why)) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            supportingText = { Text(stringResource(R.string.sig_why_d)) })
    }
}
