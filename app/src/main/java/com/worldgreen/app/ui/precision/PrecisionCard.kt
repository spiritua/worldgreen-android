package com.worldgreen.app.ui.precision

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.precision.ClassifieurPrecision
import com.worldgreen.app.data.precision.PackError
import com.worldgreen.app.data.precision.PackState
import com.worldgreen.app.data.precision.PrecisionFailure
import com.worldgreen.app.data.precision.PrecisionStore
import com.worldgreen.app.domain.IdMethod
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.PrecisionLimit
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.identify.IdOutcome
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil

@Composable
private fun mega(bytes: Long): String = stringResource(R.string.prc_mb, ceil(bytes / 1e6).toInt())

@Composable
private fun seconds(ms: Long): String = String.format(LocalConfiguration.current.locales[0] ?: Locale.getDefault(), "%.1f", ms / 1000.0)

@Composable
private fun Problem(s: PackState.Absent) {
    val e = s.error ?: return
    Text(
        when (e) {
            PackError.NETWORK -> stringResource(R.string.prc_err_network)
            PackError.MOBILE_DATA -> stringResource(R.string.prc_err_mobile)
            PackError.SPACE -> stringResource(R.string.prc_err_space, mega(s.missing))
            PackError.CORRUPT -> stringResource(R.string.prc_err_corrupt)
            PackError.SERVER -> stringResource(R.string.prc_err_server)
        },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Mise à jour partielle : seuls les fichiers changés, pendant que le pack en service continue de répondre. */
@Composable
private fun UpdatePanel(u: PackState, remaining: Long, onStart: () -> Unit, onPause: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(cs.secondaryContainer, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.prc_update_title), style = MaterialTheme.typography.titleSmall, color = cs.onSecondaryContainer)
        when (u) {
            is PackState.Absent -> {
                Text(stringResource(R.string.prc_update_text), style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer)
                Problem(u)
                Button(onClick = onStart) { Text(stringResource(R.string.prc_update_start, mega(remaining))) }
            }
            is PackState.Downloading -> {
                Text(stringResource(R.string.prc_downloading, mega(u.done), mega(u.total)), style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer)
                LinearProgressIndicator(progress = { if (u.total > 0) u.done.toFloat() / u.total else 0f }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = onPause) { Text(stringResource(R.string.prc_pause)) }
            }
            else -> Text(stringResource(R.string.prc_verifying), style = MaterialTheme.typography.bodyMedium, color = cs.onSecondaryContainer)
        }
    }
}

/** Mode précision : installer, suivre, mettre en pause, activer, supprimer. Affiché dans Profil et depuis Identifier. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrecisionCard(store: PrecisionStore, classifier: ClassifieurPrecision) {
    val state by store.state.collectAsStateWithLifecycle()
    val update by store.update.collectAsStateWithLifecycle()
    val enabled by store.enabled.collectAsStateWithLifecycle()
    val stopped by store.stopped.collectAsStateWithLifecycle()
    val timing by store.timing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var mobile by rememberSaveable { mutableStateOf(false) }
    var delete by rememberSaveable { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val body = MaterialTheme.typography.bodyMedium
    val start = { if (store.onMobileData()) mobile = true else store.download(mobileData = false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.prc_text), style = body)
        val limit = store.limit
        if (limit != null) {
            Text(stringResource(if (limit == PrecisionLimit.ABI) R.string.prc_limit_abi else R.string.prc_limit_memory), style = body, color = cs.onSurfaceVariant)
            return@Column
        }
        when (val s = state) {
            is PackState.Absent -> {
                Problem(s)
                Muted(stringResource(R.string.prc_size, mega(store.manifest.bytes)), small = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = start) {
                        Text(if (s.partial > 0) stringResource(R.string.prc_resume, mega(s.partial), mega(store.manifest.bytes)) else stringResource(R.string.prc_install, mega(store.manifest.bytes)))
                    }
                    if (s.partial > 0) TextButton(onClick = { store.delete() }) { Text(stringResource(R.string.prc_abandon)) }
                }
            }
            is PackState.Downloading -> {
                Text(stringResource(R.string.prc_downloading, mega(s.done), mega(s.total)), style = body)
                LinearProgressIndicator(progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f }, modifier = Modifier.fillMaxWidth())
                Muted(stringResource(R.string.prc_downloading_note), small = true)
                OutlinedButton(onClick = store::pause) { Icon(WgIcons.Pause, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.prc_pause)) }
            }
            PackState.Checking -> { Text(stringResource(R.string.prc_verifying), style = body); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            PackState.Ready -> {
                update?.let { UpdatePanel(it, store.remaining, start, store::pause) }
                val on = enabled && !stopped
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .toggleable(on, role = Role.Switch) { v -> store.setEnabled(v); if (!v) scope.launch { classifier.close() } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(if (on) R.string.prc_on else R.string.prc_off), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(checked = on, onCheckedChange = null)
                }
                if (stopped) Text(stringResource(R.string.prc_stopped), style = body, color = cs.error)
                timing?.let { t ->
                    Text(stringResource(R.string.prc_timing, seconds(t.photoMs)), style = body)
                    Muted(stringResource(R.string.prc_timing_load, seconds(t.loadMs)), small = true)
                } ?: Muted(stringResource(R.string.prc_timing_none), small = true)
                TextButton(onClick = { delete = true }) { Text(stringResource(R.string.prc_delete, mega(store.installed?.bytes ?: store.manifest.bytes))) }
            }
        }
        Muted(stringResource(R.string.prc_credit), small = true)
    }
    if (mobile) AlertDialog(
        onDismissRequest = { mobile = false },
        title = { Text(stringResource(R.string.prc_mobile_title)) },
        text = { Text(stringResource(R.string.prc_mobile_text, mega(store.remaining))) },
        confirmButton = { TextButton(onClick = { mobile = false; store.download(mobileData = true) }) { Text(stringResource(R.string.prc_mobile_yes)) } },
        dismissButton = { TextButton(onClick = { mobile = false }) { Text(stringResource(R.string.prc_mobile_no)) } },
    )
    if (delete) AlertDialog(
        onDismissRequest = { delete = false },
        title = { Text(stringResource(R.string.prc_delete_title)) },
        text = { Text(stringResource(R.string.prc_delete_text)) },
        // La mémoire est rendue avant d'effacer le fichier.
        confirmButton = { TextButton(onClick = { delete = false; scope.launch { classifier.close(); store.delete() } }) { Text(stringResource(R.string.prc_delete_yes)) } },
        dismissButton = { TextButton(onClick = { delete = false }) { Text(stringResource(R.string.prc_cancel)) } },
    )
}

/** Page de résultat : quel modèle a répondu, et accès au mode précision. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PrecisionLine(o: IdOutcome, store: PrecisionStore) {
    // Fruits et légumes : la première version du pack ne les connaît pas, rien à proposer.
    if ((o.mode != IdMode.PLANT && o.precise == null && o.preciseFailure == null && store.update.value == null) || o.method != IdMethod.ON_DEVICE || o.checking) return
    val c = appContainer()
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val by = o.precise
    val (title, note) = when {
        by != null -> stringResource(R.string.prc_line_precise) to by.photoMs?.takeIf { it > 0 }?.let { stringResource(R.string.prc_timing, seconds(it)) }
        o.preciseFailure != null -> stringResource(R.string.prc_line_quick) to stringResource(if (o.preciseFailure == PrecisionFailure.MEMORY) R.string.prc_failed_memory else R.string.prc_failed_engine)
        o.refining -> return
        else -> stringResource(R.string.prc_line_quick) to if (o.mode != IdMode.PLANT && store.usable) stringResource(R.string.prc_line_update) else if (o.fromHistory || store.limit != null || store.usable) null else stringResource(if (store.stopped.value) R.string.prc_line_stopped else R.string.prc_line_offer)
    }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.prc_title)) { open = true }.padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (by != null) WgIcons.Check else WgIcons.Leaf, null, Modifier.size(20.dp), tint = cs.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (note != null) Muted(note, small = true)
        }
        Text(stringResource(R.string.prc_settings), style = MaterialTheme.typography.labelLarge, color = cs.primary, modifier = Modifier.padding(start = 8.dp))
    }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.prc_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
            PrecisionCard(store, c.precise)
        }
    }
}
