package com.worldgreen.app.ui.identify

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.identify.CandidateResolver
import com.worldgreen.app.data.identify.SavedIdentification
import com.worldgreen.app.domain.IdMethod
import com.worldgreen.app.ui.catalogue.rememberVernacular
import com.worldgreen.app.ui.components.EmptyState
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Historique des identifications (sur ce téléphone seulement), supprimable ligne par ligne ou en entier. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HistorySheet(vm: IdentifyViewModel, onDismiss: () -> Unit, onOpen: (SavedIdentification) -> Unit) {
    val items by vm.history.items.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val en = LocalConfiguration.current.locales[0].language == "en"
    val table = remember { CandidateResolver.produceTable(context).associateBy { it.key } }
    var confirm by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.idn_history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (items.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.idn_history_clear)) }
            }
            Muted(stringResource(R.string.idn_history_note), Modifier.padding(bottom = 10.dp), small = true)
            if (items.isEmpty()) EmptyState(WgIcons.History, null, stringResource(R.string.idn_history_empty))
            LazyColumn(Modifier.fillMaxWidth()) {
                items(items, key = { it.id }) { it ->
                    val top = it.candidates.firstOrNull()
                    val produce = top?.takeIf { c -> c.produce }?.let { c -> table[c.name] }
                    val name = when {
                        top == null -> ""
                        top.produce -> (if (en) produce?.en else produce?.fr) ?: top.name
                        else -> top.common?.replaceFirstChar { c -> c.uppercase() } ?: rememberVernacular(top.name) ?: top.name
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onOpen(it) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))) { WorkPhoto(vm.history.photo(it.id), null, Modifier.size(56.dp)) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Muted(
                                stringResource(
                                    if (it.idMethod == IdMethod.PLANTNET) R.string.idn_history_line_plantnet else R.string.idn_history_line_local,
                                    ((top?.score ?: 0f) * 100).roundToInt(), DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it.id)),
                                ),
                                small = true,
                            )
                        }
                        IconButton(onClick = { vm.deleteSaved(it.id) }) {
                            Icon(IdIcons.Delete, stringResource(R.string.idn_history_delete), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.idn_history_clear_title)) },
        text = { Text(stringResource(R.string.idn_history_clear_text)) },
        confirmButton = { TextButton(onClick = { confirm = false; vm.clearHistory() }) { Text(stringResource(R.string.idn_history_clear)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
