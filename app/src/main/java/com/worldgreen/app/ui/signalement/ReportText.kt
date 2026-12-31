package com.worldgreen.app.ui.signalement

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.worldgreen.app.R
import com.worldgreen.app.data.signalement.ServiceState
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.signalement.AccessReason
import com.worldgreen.app.domain.signalement.RejectReason
import com.worldgreen.app.domain.signalement.ReportKind
import com.worldgreen.app.domain.signalement.ReportState
import com.worldgreen.app.domain.signalement.parseInstant
import com.worldgreen.app.ui.community.NoticeBox
import com.worldgreen.app.ui.community.troubleText
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.WgTheme
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Ouvre le formulaire de signalement, avec le type et la plante d'où l'on vient (facultatifs). */
val LocalOpenReport = staticCompositionLocalOf<(ReportKind?, String?) -> Unit> { { _, _ -> } }

fun kindTitle(k: ReportKind?) = if (k == ReportKind.FORBIDDEN) R.string.sig_kind_forbidden else R.string.sig_kind_destruction

fun rejectText(r: RejectReason?) = when (r) {
    RejectReason.INCOMPLETE -> R.string.sig_rr_incomplete
    RejectReason.OFF_TOPIC -> R.string.sig_rr_offtopic
    RejectReason.DUPLICATE -> R.string.sig_rr_duplicate
    RejectReason.MISTAKEN -> R.string.sig_rr_mistaken
    RejectReason.OTHER, null -> R.string.sig_rr_other
}

fun accessText(r: AccessReason) = if (r == AccessReason.AUTHORITY) R.string.sig_ar_authority else R.string.sig_ar_abuse

/** Phrase claire pour chaque empêchement propre aux signalements ; sinon celle des observations partagées. */
fun reportTrouble(t: Trouble): Int = if (t == Trouble.NotInstalled) R.string.sig_closed_d else when ((t as? Trouble.Refused)?.code) {
    "WG_SIG_FERME" -> R.string.sig_closed_d
    "WG_SIG_DOUBLON" -> R.string.sig_e_duplicate
    "WG_SIG_SATURE" -> R.string.sig_e_full
    "WG_LIMITE" -> R.string.sig_e_limit
    "WG_GOOGLE" -> R.string.sig_e_google
    "WG_LIEU" -> R.string.sig_e_place
    "WG_DESCRIPTION" -> R.string.sig_e_description
    "WG_ESPECE" -> R.string.sig_e_species
    "WG_NOTE" -> R.string.sig_e_note
    "WG_SUPPRIMEE" -> R.string.sig_e_deleted
    "WG_INTROUVABLE" -> R.string.sig_e_gone
    "WG_RAISON", "WG_MOTIF" -> R.string.sig_e_reason
    else -> troubleText(t)
}

@Composable
fun dayText(day: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return runCatching { LocalDate.parse(day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)) }.getOrDefault(day)
}

/** Jour (et heure si [time]) d'un horodatage du serveur, dans le fuseau du téléphone. */
@Composable
fun instantText(s: String?, time: Boolean = false): String? {
    val locale = LocalConfiguration.current.locales[0]
    val f = if (time) DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT) else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    return parseInstant(s)?.atZone(ZoneId.systemDefault())?.format(f.withLocale(locale))
}

@Composable
fun ReportStatePill(s: ReportState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme; val wg = WgTheme.colors
    when (s) {
        ReportState.RECEIVED -> Pill(stringResource(R.string.sig_st_received), wg.labBg, wg.labFg, modifier, WgIcons.History, small = true)
        ReportState.VERIFIED -> Pill(stringResource(R.string.sig_st_verified), wg.okBg, wg.okFg, modifier, WgIcons.Check, small = true)
        ReportState.REJECTED -> Pill(stringResource(R.string.sig_st_rejected), cs.errorContainer, cs.onErrorContainer, modifier, WgIcons.Close, small = true)
        ReportState.WITHDRAWN -> Pill(stringResource(R.string.sig_st_withdrawn), cs.surfaceContainerHighest, cs.onSurfaceVariant, modifier, small = true)
    }
}

/** Encadré à titre ; [danger] : rouge, réservé à l'urgence. */
@Composable
fun InfoCard(title: String, body: String, icon: ImageVector, modifier: Modifier = Modifier, danger: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    val fg = if (danger) cs.onErrorContainer else cs.onSurface
    Row(modifier.fillMaxWidth().background(if (danger) cs.errorContainer else cs.surfaceContainerHigh, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (danger) cs.onErrorContainer else cs.primary)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = fg)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = if (danger) fg else cs.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** À montrer partout où l'on pourrait croire qu'une autorité est prévenue. */
@Composable
fun NoAuthorityCard(modifier: Modifier = Modifier) = InfoCard(stringResource(R.string.sig_noauth_t), stringResource(R.string.sig_noauth_d), WgIcons.Info, modifier)

@Composable
fun EmergencyCard(modifier: Modifier = Modifier) = InfoCard(stringResource(R.string.sig_urgent_t), stringResource(R.string.sig_urgent_d), WgIcons.Warn, modifier, danger = true)

/** Rien quand le service est ouvert. */
@Composable
fun ServiceNotice(s: ServiceState, modifier: Modifier = Modifier) {
    when (s) {
        ServiceState.Closed -> InfoCard(stringResource(R.string.sig_closed_t), stringResource(R.string.sig_closed_d), WgIcons.Pause, modifier)
        is ServiceState.Unknown -> NoticeBox(stringResource(reportTrouble(s.trouble)) + " " + stringResource(R.string.sig_draft_possible), WgIcons.Cloud, modifier, warn = false)
        else -> Unit
    }
}

@Composable
fun ReportTopBar(title: String, onBack: () -> Unit, close: Boolean = false, sub: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(if (close) WgIcons.Close else WgIcons.Back, stringResource(R.string.cd_back)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (sub != null) Muted(sub, small = true)
        }
    }
}
