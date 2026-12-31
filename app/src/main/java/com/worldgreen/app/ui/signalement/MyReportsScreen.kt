package com.worldgreen.app.ui.signalement

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.data.signalement.ServiceState
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.signalement.RejectReason
import com.worldgreen.app.domain.signalement.ReportState
import com.worldgreen.app.domain.signalement.SentReport
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.community.AccountSheet
import com.worldgreen.app.ui.community.ConfirmDialog
import com.worldgreen.app.ui.community.NoticeBox
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.food.LinkCard
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.Busy
import kotlinx.coroutines.launch

/** Mes signalements : brouillons du téléphone, état de ceux envoyés, demande de suppression. Aucune publicité. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyReportsScreen(onBack: () -> Unit, onNew: () -> Unit, onDraft: (String) -> Unit, onAdmin: () -> Unit) {
    val c = appContainer()
    val repo = c.reports
    val scope = rememberCoroutineScope()
    val account by c.community.account.collectAsStateWithLifecycle()
    val service by repo.service.collectAsStateWithLifecycle()
    val drafts by repo.drafts.collectAsStateWithLifecycle()
    var mine by remember { mutableStateOf<List<SentReport>?>(null) }
    var admin by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<Trouble?>(null) }
    var info by remember { mutableStateOf<Trouble?>(null) }
    var busy by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var login by rememberSaveable { mutableStateOf(false) }
    var dropDraft by remember { mutableStateOf<String?>(null) }
    var withdraw by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { repo.loadDrafts() }
    LaunchedEffect(account?.id, attempt) {
        trouble = null; admin = false; mine = null
        repo.refreshService()
        if (account == null || repo.service.value is ServiceState.Unknown) return@LaunchedEffect
        when (val r = repo.mine()) {
            is Reply.Ok -> mine = r.value
            is Reply.Failed -> if (r.trouble == Trouble.NotInstalled) mine = emptyList() else trouble = r.trouble
        }
        admin = repo.isAdmin()
    }

    Column(Modifier.fillMaxSize()) {
        ReportTopBar(stringResource(R.string.sig_mine), onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Button(onClick = onNew, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) { Text(stringResource(R.string.sig_new)) }
            ServiceNotice(service, Modifier.padding(bottom = 12.dp))
            if (admin) LinkCard(stringResource(R.string.sig_admin_kicker), stringResource(R.string.sig_admin_t), null, onClick = onAdmin) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) { Icon(WgIcons.Shield, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer) }
            }
            info?.let { NoticeBox(stringResource(reportTrouble(it)), WgIcons.Info, Modifier.padding(bottom = 12.dp)) }
            if (busy) Busy(stringResource(R.string.communaute_loading), Modifier.padding(bottom = 12.dp))
            if (drafts.isNotEmpty()) Section(stringResource(R.string.sig_drafts), WgIcons.Lock) {
                Muted(stringResource(R.string.sig_drafts_d), Modifier.padding(bottom = 6.dp), small = true)
                drafts.sortedByDescending { it.updatedAt }.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Text(if (d.kind == null) stringResource(R.string.sig_title) else stringResource(kindTitle(d.kind)), style = MaterialTheme.typography.titleMedium)
                    Muted(listOf(d.species, dayText(d.day)).filter { it.isNotBlank() }.joinToString(" · "), small = true)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { dropDraft = d.id }) { Text(stringResource(R.string.communaute_delete)) }
                        TextButton(onClick = { onDraft(d.id) }) { Text(stringResource(R.string.sig_resume)) }
                    }
                }
            }
            Section(stringResource(R.string.sig_sent), WgIcons.Flag) {
                val t = trouble; val l = mine
                when {
                    account == null -> {
                        Muted(stringResource(R.string.sig_signed_out))
                        if (service is ServiceState.Open) TextButton(onClick = { login = true }) { Text(stringResource(R.string.communaute_sign_in)) }
                    }
                    t != null || service is ServiceState.Unknown -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Muted(stringResource(reportTrouble(t ?: (service as ServiceState.Unknown).trouble)), Modifier.weight(1f)); TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.communaute_retry)) }
                    }
                    l == null -> Busy(stringResource(R.string.communaute_loading))
                    l.isEmpty() -> Muted(stringResource(R.string.sig_none))
                    else -> l.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        SentRow(r, busy) { withdraw = r.id }
                    }
                }
            }
            (service as? ServiceState.Open)?.let { InfoCard(stringResource(R.string.sig_keep_t), retentionText(it.service), WgIcons.History, Modifier.padding(bottom = 12.dp)) }
            NoAuthorityCard(Modifier.padding(bottom = 12.dp))
            EmergencyCard(Modifier.padding(bottom = 24.dp))
        }
    }
    val del = stringResource(R.string.communaute_delete)
    dropDraft?.let { id -> ConfirmDialog(del, stringResource(R.string.sig_drop_draft_d), del, true, { dropDraft = null }) { scope.launch { repo.drop(id) } } }
    withdraw?.let { id ->
        val days = (service as? ServiceState.Open)?.service?.daysWithdrawn ?: 30
        ConfirmDialog(stringResource(R.string.sig_withdraw), stringResource(R.string.sig_withdraw_d, days), stringResource(R.string.sig_withdraw_ok), true, { withdraw = null }) {
            busy = true; info = null
            scope.launch {
                when (val r = repo.withdraw(id)) { is Reply.Ok -> mine = mine?.map { if (it.id == id) r.value else it }; is Reply.Failed -> info = r.trouble }
                busy = false
            }
        }
    }
    if (login) AccountSheet(forReport = true, onDismiss = { login = false }, onReady = { login = false })
}

@Composable
private fun SentRow(r: SentReport, busy: Boolean, onWithdraw: () -> Unit) {
    Column {
        Text(stringResource(kindTitle(r.kind)), style = MaterialTheme.typography.titleMedium)
        Muted(listOfNotNull(r.species, dayText(r.day)).joinToString(" · "), small = true)
        ReportStatePill(r.state, Modifier.padding(top = 6.dp, bottom = 4.dp))
        Text(stringResource(when (r.state) {
            ReportState.RECEIVED -> R.string.sig_st_received_d
            ReportState.VERIFIED -> R.string.sig_st_verified_d
            ReportState.REJECTED -> R.string.sig_st_rejected_d
            ReportState.WITHDRAWN -> R.string.sig_st_withdrawn_d
        }), style = MaterialTheme.typography.bodyMedium)
        if (r.state == ReportState.REJECTED) Text(stringResource(rejectText(RejectReason.of(r.reason))), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        if (r.note.isNotBlank() && r.state != ReportState.WITHDRAWN) Muted(stringResource(R.string.sig_note_from, r.note), Modifier.padding(top = 2.dp))
        Muted(listOfNotNull(instantText(r.sentAt)?.let { stringResource(R.string.sig_sent_on, it) }, instantText(r.erasedAt)?.let { stringResource(R.string.sig_erased_on, it) }).joinToString(" · "), Modifier.padding(top = 4.dp), small = true)
        if (r.state != ReportState.WITHDRAWN) TextButton(enabled = !busy, onClick = onWithdraw, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.sig_withdraw)) }
    }
}
