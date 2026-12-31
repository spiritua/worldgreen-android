package com.worldgreen.app.ui.community

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.domain.community.Draft
import com.worldgreen.app.domain.community.DraftState
import com.worldgreen.app.domain.community.MyObservation
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.Busy
import com.worldgreen.app.ui.privacy.PrivacyLink
import com.worldgreen.app.ui.privacy.PrivacyPage
import com.worldgreen.app.ui.theme.ScientificStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Danger {
    data class DropDraft(val d: Draft) : Danger
    data class Remove(val o: MyObservation) : Danger
    data object Account : Danger
}

/** Mes observations partagées, brouillons, auteurs bloqués et compte (export, déconnexion, suppression). Aucune publicité. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MineScreen(onBack: () -> Unit, onAdd: () -> Unit, onEdit: (String) -> Unit, onFixDraft: (String) -> Unit) {
    val repo = appContainer().community
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val account by repo.account.collectAsStateWithLifecycle()
    val drafts by repo.store.drafts.collectAsStateWithLifecycle()
    val waiting by repo.waiting.collectAsStateWithLifecycle()
    val version by repo.version.collectAsStateWithLifecycle()
    var mine by remember { mutableStateOf<List<MyObservation>?>(null) }
    var blocked by remember { mutableStateOf<List<String>>(emptyList()) }
    var trouble by remember { mutableStateOf<Trouble?>(null) }
    var info by remember { mutableStateOf<Trouble?>(null) }
    var busy by remember { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var danger by remember { mutableStateOf<Danger?>(null) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(account, version, attempt) {
        trouble = null
        if (account?.pseudonym == null) { mine = null; blocked = emptyList(); return@LaunchedEffect }
        when (val r = repo.mine()) { is Reply.Ok -> mine = r.value; is Reply.Failed -> trouble = r.trouble }
        (repo.blocked() as? Reply.Ok)?.let { blocked = it.value }
    }
    fun run(block: suspend () -> Reply<*>) {
        busy = true; info = null
        scope.launch { val r = block(); busy = false; if (r is Reply.Failed) info = r.trouble }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run {
            when (val r = repo.export()) {
                is Reply.Failed -> r
                is Reply.Ok -> {
                    val ok = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(r.value.toByteArray()) } }.isSuccess }
                    if (ok) { Toast.makeText(context, R.string.communaute_export_done, Toast.LENGTH_SHORT).show(); Reply.Ok(Unit) } else Reply.Failed(Trouble.Refused("fichier"))
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(WgIcons.Back, stringResource(R.string.cd_back)) }
            Text(stringResource(R.string.communaute_mine), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) { Text(stringResource(R.string.communaute_add_t)) }
            info?.let { NoticeBox(stringResource(troubleText(it)), WgIcons.Info, Modifier.padding(bottom = 12.dp)) }
            if (busy) Busy(stringResource(R.string.communaute_loading), Modifier.padding(bottom = 12.dp))
            if (drafts.isNotEmpty()) Section(stringResource(R.string.communaute_drafts), WgIcons.Cloud) {
                waiting?.let { Muted(stringResource(troubleText(it)), Modifier.padding(bottom = 6.dp), small = true) }
                drafts.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Text(d.species, style = ScientificStyle.copy(fontSize = 15.sp))
                    Muted(monthText(d.day.take(7)), small = true)
                    if (d.state == DraftState.REFUSED) Text(stringResource(refusalText(d.refusal.orEmpty())), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { danger = Danger.DropDraft(d) }) { Text(stringResource(R.string.communaute_delete)) }
                        if (d.state == DraftState.REFUSED) TextButton(onClick = { onFixDraft(d.id) }) { Text(stringResource(R.string.communaute_fix)) }
                    }
                }
                if (drafts.any { it.state == DraftState.WAITING } && repo.configured) {
                    if (account?.pseudonym == null) TextButton(onClick = { login = true }) { Text(stringResource(R.string.communaute_sign_in)) }
                    else TextButton(onClick = { scope.launch { repo.sync() } }) { Text(stringResource(R.string.communaute_retry)) }
                }
            }
            Section(stringResource(R.string.communaute_shared_list), WgIcons.Map) {
                val t = trouble; val l = mine
                when {
                    !repo.configured -> Muted(stringResource(R.string.communaute_t_notconfigured))
                    account?.pseudonym == null -> Muted(stringResource(R.string.communaute_none))
                    t != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Muted(stringResource(troubleText(t)), Modifier.weight(1f)); TextButton(onClick = { attempt++ }) { Text(stringResource(R.string.communaute_retry)) }
                    }
                    l == null -> Busy(stringResource(R.string.communaute_loading))
                    l.isEmpty() -> Muted(stringResource(R.string.communaute_none))
                    else -> l.forEachIndexed { i, o ->
                        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Text(o.species, style = ScientificStyle.copy(fontSize = 15.sp))
                        Muted(listOfNotNull(monthText(o.day.take(7)), o.public?.let { placeText(it.precision, it.radiusM.toDouble()) }).joinToString(" · "), small = true)
                        StatusPill(o.status, Modifier.padding(top = 4.dp))
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(enabled = !busy, onClick = { danger = Danger.Remove(o) }) { Text(stringResource(R.string.communaute_delete)) }
                            if (o.status != "retiree") TextButton(enabled = !busy, onClick = { onEdit(o.id) }) { Text(stringResource(R.string.communaute_edit)) }
                        }
                    }
                }
            }
            if (blocked.isNotEmpty()) Section(stringResource(R.string.communaute_blocked), WgIcons.Lock) {
                blocked.forEach { n ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(n, Modifier.weight(1f)); TextButton(enabled = !busy, onClick = { run { repo.unblock(n) } }) { Text(stringResource(R.string.communaute_unblock)) }
                    }
                }
            }
            if (repo.configured) Section(stringResource(R.string.communaute_account), WgIcons.Person) {
                val a = account
                if (a == null) {
                    Muted(stringResource(R.string.communaute_account_none))
                    TextButton(onClick = { login = true }) { Text(stringResource(R.string.communaute_sign_in)) }
                } else {
                    Text(stringResource(R.string.communaute_account_as, a.pseudonym ?: a.email.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                    TextButton(enabled = !busy, onClick = { if (a.pseudonym == null) login = true else rename = true }) { Text(stringResource(if (a.pseudonym == null) R.string.communaute_pseudo_t else R.string.communaute_change_pseudo)) }
                    TextButton(enabled = !busy, onClick = { save.launch("worldgreen-mes-donnees.json") }) { Text(stringResource(R.string.communaute_export)) }
                    TextButton(enabled = !busy, onClick = { run { repo.signOut(); Reply.Ok(Unit) } }) { Text(stringResource(R.string.communaute_sign_out)) }
                    TextButton(enabled = !busy, onClick = { danger = Danger.Account }) { Text(stringResource(R.string.communaute_delete_account), color = MaterialTheme.colorScheme.error) }
                }
                Muted(stringResource(R.string.communaute_privacy), Modifier.padding(top = 6.dp), small = true)
                PrivacyLink(PrivacyPage.POLICY)
            }
        }
    }
    val del = stringResource(R.string.communaute_delete)
    when (val d = danger) {
        is Danger.DropDraft -> ConfirmDialog(del, stringResource(R.string.communaute_delete_draft_d), del, true, { danger = null }) { scope.launch { repo.dropDraft(d.d) } }
        is Danger.Remove -> ConfirmDialog(del, stringResource(R.string.communaute_delete_d), del, true, { danger = null }) { run { repo.delete(d.o.id, d.o.photo) } }
        Danger.Account -> ConfirmDialog(stringResource(R.string.communaute_delete_account), stringResource(R.string.communaute_delete_account_d), del, true, { danger = null }) {
            run { repo.deleteAccount().also { if (it is Reply.Ok) Toast.makeText(context, R.string.communaute_account_deleted, Toast.LENGTH_LONG).show() } }
        }
        null -> Unit
    }
    if (login) AccountSheet(onDismiss = { login = false }, onReady = { login = false })
    if (rename) AccountSheet(changing = true, onDismiss = { rename = false }, onReady = { rename = false })
}
