package com.worldgreen.app.ui.community

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.worldgreen.app.R
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.community.PlaceReason
import com.worldgreen.app.domain.community.PlantKind
import com.worldgreen.app.domain.community.ReportReason
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.guide.formatDistance
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.theme.WgTheme
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Phrase claire pour chaque empêchement ; le texte technique du serveur n'est jamais montré. */
fun troubleText(t: Trouble): Int = when (t) {
    Trouble.NotConfigured -> R.string.communaute_t_notconfigured
    Trouble.Offline -> R.string.communaute_t_offline
    Trouble.Paused -> R.string.communaute_t_paused
    Trouble.Unavailable, Trouble.NotInstalled -> R.string.communaute_t_unavailable
    Trouble.SignedOut -> R.string.communaute_t_signedout
    is Trouble.Refused -> refusalText(t.code)
}

fun refusalText(code: String): Int = when (code) {
    "google_disabled", "provider_disabled", "oauth_provider_not_supported" -> R.string.communaute_e_google_disabled
    "browser" -> R.string.communaute_e_browser
    "access_denied" -> R.string.communaute_e_denied
    "keystore" -> R.string.communaute_e_keystore
    "email_address_not_authorized" -> R.string.communaute_e_mail_not_allowed
    "email_address_invalid", "validation_failed" -> R.string.communaute_e_mail_invalid
    "over_email_send_rate_limit" -> R.string.communaute_e_mail_limit
    "otp_expired", "otp_disabled" -> R.string.communaute_e_code
    "signup_disabled", "email_provider_disabled" -> R.string.communaute_e_signup
    "over_request_rate_limit" -> R.string.communaute_e_busy
    "bad_oauth_callback", "bad_oauth_state", "bad_code_verifier", "flow_state_expired", "flow_state_not_found", "server_error", "unexpected_failure" -> R.string.communaute_e_login
    "WG_LIMITE" -> R.string.communaute_e_limit
    "WG_PSEUDONYME" -> R.string.communaute_e_pseudonym
    "WG_PSEUDO_PRIS" -> R.string.communaute_e_pseudo_taken
    "WG_PSEUDO_INVALIDE" -> R.string.communaute_e_pseudo_bad
    "WG_INTERDITE" -> R.string.communaute_e_forbidden
    "WG_HORS_CATALOGUE" -> R.string.communaute_e_unknown_plant
    "WG_POSITION" -> R.string.communaute_e_position
    "WG_DATE" -> R.string.communaute_e_date
    "WG_NOTE" -> R.string.communaute_e_note
    "WG_PHOTO" -> R.string.communaute_e_photo
    "WG_SUPPRIMEE" -> R.string.communaute_e_deleted
    "WG_INTROUVABLE" -> R.string.communaute_e_gone
    "WG_AUTEUR" -> R.string.communaute_e_own
    "WG_PHOTOS_RESTANTES" -> R.string.communaute_e_photos_left
    "autre_compte" -> R.string.communaute_e_other_account
    else -> R.string.communaute_e_other
}

fun kindText(k: PlantKind) = if (k == PlantKind.WILD) R.string.communaute_kind_wild else R.string.communaute_kind_cultivated

fun reasonText(r: ReportReason) = when (r) {
    ReportReason.WRONG_PLANT -> R.string.communaute_rr_plant
    ReportReason.WRONG_PLACE -> R.string.communaute_rr_place
    ReportReason.PRIVATE_PLACE -> R.string.communaute_rr_private
    ReportReason.OFFENSIVE -> R.string.communaute_rr_offensive
    ReportReason.OTHER -> R.string.communaute_rr_other
}

fun placeReasonText(r: PlaceReason): Int? = when (r) {
    PlaceReason.THREATENED -> R.string.communaute_r_threatened
    PlaceReason.PROTECTED -> R.string.communaute_r_protected
    PlaceReason.READING -> R.string.communaute_r_reading
    else -> null
}

/** Raison donnée par le serveur (« motif ») pour une position en zone. */
fun serverReason(motif: String): PlaceReason = when (motif) {
    "protegee" -> PlaceReason.PROTECTED
    "lecture" -> PlaceReason.READING
    "NT", "VU", "EN", "CR", "EW", "EX" -> PlaceReason.THREATENED
    else -> PlaceReason.EXACT
}

@Composable
fun placeText(p: Precision, radiusM: Double): String = stringResource(
    when (p) {
        Precision.EXACT -> R.string.communaute_p_exact
        Precision.APPROXIMATE -> R.string.communaute_p_approx
        Precision.BLURRED -> R.string.communaute_p_blurred
    }, formatDistance(radiusM),
)

/** « 2026-05 » → « mai 2026 ». */
@Composable
fun monthText(month: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return runCatching { YearMonth.parse(month).format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)) }.getOrDefault(month)
}

@Composable
fun StatusPill(status: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme; val wg = WgTheme.colors
    when (status) {
        "confirmee" -> Pill(stringResource(R.string.communaute_confirmed), wg.okBg, wg.okFg, modifier, WgIcons.Check, small = true)
        "masquee" -> Pill(stringResource(R.string.communaute_hidden), wg.warnBg, wg.warnFg, modifier, small = true)
        "retiree" -> Pill(stringResource(R.string.communaute_removed), cs.errorContainer, cs.onErrorContainer, modifier, small = true)
        else -> Pill(stringResource(R.string.communaute_unconfirmed), cs.surfaceContainerHighest, cs.onSurfaceVariant, modifier, small = true)
    }
}

@Composable
fun NoticeBox(text: String, icon: ImageVector, modifier: Modifier = Modifier, warn: Boolean = true) {
    val cs = MaterialTheme.colorScheme; val wg = WgTheme.colors
    val fg = if (warn) wg.warnFg else cs.onSurfaceVariant
    Row(modifier.fillMaxWidth().background(if (warn) wg.warnBg else cs.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = fg)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = fg)
    }
}

/** Photo partagée : le dossier est privé, l'image se demande avec la clé publique et seulement si l'observation est visible. */
@Composable
fun SharedPhoto(name: String, modifier: Modifier = Modifier) {
    val repo = appContainer().community
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context).data(repo.photoUrl(name))
            .httpHeaders(NetworkHeaders.Builder().set("apikey", repo.apiKey).build()).crossfade(true).build(),
        contentDescription = stringResource(R.string.communaute_photo_cd), contentScale = ContentScale.Crop, modifier = modifier,
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, action: String, danger: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(action, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
