package com.worldgreen.app.ui.detail

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.model.StatutLegal
import com.worldgreen.app.ui.components.DemoFlag
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import kotlinx.coroutines.launch

/**
 * Signalement aux autorités d'une plante interdite — DÉMO, rien n'est envoyé.
 * Pas de publicité ici (règle). TODO back-end : compte vérifié (e-mail + téléphone), envoi chiffré, aucune publication sur la carte.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportSheet(plant: PlantItem, law: StatutLegal?, onDismiss: () -> Unit, onSent: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var ack by rememberSaveable { mutableStateOf(false) }
    val steps = listOf(
        R.string.report_s1_t to R.string.report_s1_d,
        R.string.report_s2_t to R.string.report_s2_d,
        R.string.report_s3_t to R.string.report_s3_d,
        R.string.report_s4_t to R.string.report_s4_d,
        R.string.report_s5_t to R.string.report_s5_d,
    )
    val sentMsg = stringResource(R.string.report_sent_demo)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.report_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.size(8.dp))
            DemoFlag(stringResource(R.string.report_demo_flag))
            Muted(
                stringResource(R.string.report_intro, plant.name, law?.statut.orEmpty(), law?.pays.orEmpty()),
                Modifier.padding(top = 10.dp, bottom = 14.dp),
            )
            steps.forEachIndexed { i, (t, d) ->
                Row(Modifier.padding(bottom = 12.dp)) {
                    Box(
                        Modifier.size(26.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Text("${i + 1}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(t), style = MaterialTheme.typography.titleSmall)
                        Muted(stringResource(d), small = true)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(value = ack, role = Role.Checkbox, onValueChange = { ack = it })
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = ack, onCheckedChange = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.report_ack), fontSize = 14.sp)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }) {
                    Text(stringResource(R.string.cancel))
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = ack,
                    onClick = {
                        Toast.makeText(context, sentMsg, Toast.LENGTH_LONG).show()
                        scope.launch { sheet.hide() }.invokeOnCompletion { onSent() }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(WgIcons.Flag, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.report_send_demo))
                }
            }
        }
    }
}
