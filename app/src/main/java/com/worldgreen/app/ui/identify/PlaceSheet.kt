package com.worldgreen.app.ui.identify

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.worldgreen.app.data.identify.PlaceChoice
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

private fun countryName(iso: String, l: Locale): String = Locale("", iso).getDisplayCountry(l)
private fun plain(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

/** Lieu en clair : « Cameroun », « position approximative » ou « non pris en compte ». */
@Composable
internal fun placeLabel(c: PlaceChoice): String = when (c) {
    PlaceChoice.Off -> stringResource(R.string.idn_place_off)
    PlaceChoice.Position -> stringResource(R.string.idn_place_position)
    is PlaceChoice.Country -> countryName(c.iso, LocalConfiguration.current.locales[0])
}

/** Ligne « Lieu » de la page de résultat : toujours visible, elle ouvre le réglage. */
@Composable
internal fun PlaceRow(o: IdOutcome, vm: IdentifyViewModel, onEdit: () -> Unit) {
    val use = o.place ?: return
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.idn_place_title), onClick = onEdit).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(WgIcons.Pin, null, Modifier.size(20.dp), tint = cs.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.idn_place_line, placeLabel(use.choice)), style = MaterialTheme.typography.bodyMedium)
            when {
                use.choice != PlaceChoice.Off && use.zones.isEmpty() -> Muted(stringResource(R.string.idn_place_unknown), small = true)
                use.choice == PlaceChoice.Off && !vm.place.answered -> Muted(stringResource(R.string.idn_place_offer), small = true)
            }
        }
        Text(stringResource(R.string.idn_place_edit), style = MaterialTheme.typography.labelLarge, color = cs.primary, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Le premier résultat est là, les autres cadrages sont en cours de lecture. */
@Composable
internal fun RefiningNote(checking: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(if (checking) R.string.prc_checking else R.string.idn_refining), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!LocalMotion.current.calm) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

/** Réglage du lieu : ne pas en tenir compte, position déjà autorisée, ou pays. Aucune permission n'est demandée ici. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaceSheet(vm: IdentifyViewModel, onDismiss: () -> Unit) {
    val current by vm.place.choice.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val allowed = remember { vm.place.positionAllowed() }
    val all = remember(locale) {
        val order = Collator.getInstance(locale)
        vm.place.countries.keys.map { it to countryName(it, locale) }.filter { it.second.isNotBlank() && it.second != it.first }.sortedWith { a, b -> order.compare(a.second, b.second) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(query, all) { val q = plain(query.trim()); if (q.isEmpty()) all else all.filter { q in plain(it.second) } }
    val choose: (PlaceChoice) -> Unit = { vm.choosePlace(it); onDismiss() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 620.dp).padding(horizontal = 20.dp).navigationBarsPadding().selectableGroup()) {
            item {
                Text(stringResource(R.string.idn_place_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.idn_place_text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
                Muted(stringResource(R.string.idn_place_privacy), Modifier.padding(top = 6.dp, bottom = 8.dp), small = true)
            }
            item { Choice(stringResource(R.string.idn_place_none), null, current == PlaceChoice.Off) { choose(PlaceChoice.Off) } }
            item {
                Choice(
                    stringResource(R.string.idn_place_use_position), if (allowed) null else stringResource(R.string.idn_place_position_denied),
                    current == PlaceChoice.Position, enabled = allowed,
                ) { choose(PlaceChoice.Position) }
            }
            item {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, label = { Text(stringResource(R.string.idn_place_search)) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
            }
            items(shown, key = { it.first }) { (iso, name) -> Choice(name, null, current == PlaceChoice.Country(iso)) { choose(PlaceChoice.Country(iso)) } }
            if (shown.isEmpty()) item { Muted(stringResource(R.string.idn_place_no_country), Modifier.padding(vertical = 12.dp)) }
        }
    }
}

@Composable
private fun Choice(title: String, note: String?, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = .5f))
            if (note != null) Muted(note, small = true)
        }
    }
}
