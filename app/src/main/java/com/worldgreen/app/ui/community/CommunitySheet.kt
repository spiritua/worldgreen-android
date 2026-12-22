package com.worldgreen.app.ui.community

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.domain.GuideDecision
import com.worldgreen.app.domain.GuideRefusal
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.community.NOTE_MAX
import com.worldgreen.app.domain.community.ReportReason
import com.worldgreen.app.domain.community.SharedObservation
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.distanceTo
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.catalogue.rememberVernacular
import com.worldgreen.app.ui.components.KeyValues
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.WebImage
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.distanceLabel
import com.worldgreen.app.ui.navigation.GuideRoute
import com.worldgreen.app.ui.theme.ScientificStyle
import kotlinx.coroutines.launch

private enum class Ask { REPORT, BLOCK, DELETE }

/** Détail d'une observation partagée : ce que l'auteur a publié, confirmer, signaler, bloquer, ou modifier la sienne. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CommunitySheet(
    list: List<SharedObservation>, me: Pair<Double, Double>?, vm: CommunityMapViewModel,
    onDismiss: () -> Unit, onOpenSpecies: (Long) -> Unit, onGuide: (GuideRoute) -> Unit, onEdit: (String) -> Unit,
) {
    val c = appContainer()
    val repo = c.community
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val account by repo.account.collectAsStateWithLifecycle()
    var items by remember(list) { mutableStateOf(list) }
    var id by remember(list) { mutableStateOf(list.first().id) }
    val o = items.firstOrNull { it.id == id } ?: items.first()
    var ask by remember { mutableStateOf<Ask?>(null) }
    var login by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember(o.id) { mutableStateOf<Int?>(null) }
    val hit by produceState<CatalogueHit?>(null, o.species) { value = c.mapIndex.hitsForGbif(listOf(o.species))[o.species] }

    fun <T> act(block: suspend () -> Reply<T>, done: (T) -> Unit) {
        busy = true; message = null
        scope.launch {
            val r = block(); busy = false
            when (r) {
                is Reply.Ok -> done(r.value)
                is Reply.Failed -> if (r.trouble == Trouble.SignedOut || r.trouble == Trouble.Refused("WG_PSEUDONYME")) login = true else message = troubleText(r.trouble)
            }
        }
    }
    /** Confirmer, signaler et bloquer demandent un compte ; regarder n'en demande pas. */
    fun member(f: () -> Unit) { if (account?.pseudonym == null) login = true else f() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))) {
                    LeafArt(o.family, Modifier.fillMaxSize())
                    hit?.photo?.let { WebImage(it.thumbUrl, null, Modifier.fillMaxSize()) }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    rememberVernacular(o.species)?.let { Text(it, style = MaterialTheme.typography.titleLarge) }
                    Text(o.species, style = ScientificStyle.copy(fontSize = 15.sp), color = cs.onSurfaceVariant)
                    FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusPill(o.status)
                        if (me != null) Pill(distanceLabel(o.precision, distanceTo(o.toSafe(), me.first, me.second), true), cs.secondaryContainer, cs.onSecondaryContainer, icon = WgIcons.Walk, small = true)
                    }
                }
            }
            o.photo?.let { SharedPhoto(it, Modifier.padding(top = 14.dp).fillMaxWidth().height(210.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh)) }
            if (o.precision == Precision.BLURRED) placeReasonText(serverReason(o.reason))?.let { NoticeBox(stringResource(it), WgIcons.Shield, Modifier.padding(top = 14.dp)) }
            Spacer(Modifier.height(14.dp))
            KeyValues(listOf(
                stringResource(R.string.communaute_f_author) to o.author,
                stringResource(R.string.communaute_f_month) to monthText(o.month),
                stringResource(R.string.communaute_f_kind) to stringResource(kindText(o.kind)),
                stringResource(R.string.communaute_f_place) to placeText(o.precision, o.radiusM.toDouble()),
                stringResource(R.string.communaute_f_note) to o.note,
            ))
            message?.let { NoticeBox(stringResource(it), WgIcons.Info, Modifier.padding(top = 12.dp), warn = it != R.string.communaute_report_done) }
            val decision = remember(o, me) { vm.guide(o, me) }
            FlowRow(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (o.mine) {
                    TextButton(enabled = !busy, onClick = { ask = Ask.DELETE }) { Text(stringResource(R.string.communaute_delete), color = cs.error) }
                    FilledTonalButton(enabled = !busy, onClick = { onEdit(o.id) }) { Text(stringResource(R.string.communaute_edit)) }
                } else {
                    TextButton(enabled = !busy, onClick = { member { ask = Ask.BLOCK } }) { Text(stringResource(R.string.communaute_block)) }
                    TextButton(enabled = !busy, onClick = { member { ask = Ask.REPORT } }) { Text(stringResource(R.string.communaute_report)) }
                    FilledTonalButton(enabled = !busy, onClick = {
                        member { act({ repo.confirm(o.id, !o.confirmedByMe) }) { n -> items = items.map { if (it.id == n.id) n else it } } }
                    }) {
                        Icon(WgIcons.Check, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (o.confirmedByMe) R.string.communaute_confirm_undo else R.string.communaute_confirm) + if (o.confirmations > 0) " · ${o.confirmations}" else "")
                    }
                }
                hit?.let { h -> TextButton(onClick = { onOpenSpecies(h.id) }) { Text(stringResource(R.string.carte_open_sheet)) } }
                if (decision is GuideDecision.Allowed) Button(onClick = {
                    onGuide(GuideRoute(hit?.id?.toString() ?: "0", o.species, decision.lat, decision.lon, decision.sensitive, decision.radiusM, scientific = o.species))
                }) {
                    Icon(WgIcons.Nav, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (decision.zone) R.string.carte_guide_zone else R.string.carte_guide))
                }
            }
            if (!o.mine) Muted(stringResource(R.string.communaute_confirm_d), Modifier.padding(top = 8.dp), small = true)
            Muted(stringResource(when ((decision as? GuideDecision.Refused)?.reason) {
                GuideRefusal.OLD -> R.string.carte_noguide_old
                GuideRefusal.TOO_FAR -> R.string.carte_noguide_far
                GuideRefusal.FORBIDDEN, GuideRefusal.NOT_A_SIGHTING -> R.string.carte_guide_refused
                null -> R.string.carte_private
            }), Modifier.padding(top = 4.dp), small = true)
            if (items.size > 1) {
                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = cs.outlineVariant)
                items.take(40).forEach { x ->
                    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(10.dp)).background(if (x.id == o.id) cs.secondaryContainer else cs.surfaceContainerLow)
                        .clickable { id = x.id }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(x.species, style = ScientificStyle.copy(fontSize = 14.sp))
                        Muted("${monthText(x.month)} · ${x.author}", small = true)
                    }
                }
            }
        }
    }
    when (ask) {
        Ask.DELETE -> ConfirmDialog(stringResource(R.string.communaute_delete), stringResource(R.string.communaute_delete_d), stringResource(R.string.communaute_delete), true, { ask = null }) {
            act({ repo.delete(o.id, o.photo) }) { onDismiss() }
        }
        Ask.BLOCK -> ConfirmDialog(stringResource(R.string.communaute_block), stringResource(R.string.communaute_block_d, o.author), stringResource(R.string.communaute_block), true, { ask = null }) {
            act({ repo.block(o.id) }) { onDismiss() }
        }
        Ask.REPORT -> ReportDialog({ ask = null }) { reason, detail -> ask = null; act({ repo.report(o.id, reason, detail) }) { message = R.string.communaute_report_done } }
        null -> Unit
    }
    if (login) AccountSheet(onDismiss = { login = false }, onReady = { login = false })
}

@Composable
private fun ReportDialog(onDismiss: () -> Unit, onSend: (ReportReason, String) -> Unit) {
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var detail by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(stringResource(R.string.communaute_report)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Muted(stringResource(R.string.communaute_report_d))
                ReportReason.entries.forEach { r ->
                    Row(Modifier.fillMaxWidth().selectable(reason == r, role = Role.RadioButton) { reason = r }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(reason == r, null); Spacer(Modifier.width(10.dp)); Text(stringResource(reasonText(r)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedTextField(detail, { detail = it.take(NOTE_MAX) }, label = { Text(stringResource(R.string.communaute_report_detail)) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = reason != null, onClick = { reason?.let { onSend(it, detail) } }) { Text(stringResource(R.string.communaute_report_send)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
