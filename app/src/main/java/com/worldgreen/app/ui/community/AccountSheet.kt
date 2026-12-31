package com.worldgreen.app.ui.community

import android.content.Context
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.R
import com.worldgreen.app.data.community.LoginState
import com.worldgreen.app.data.community.Reply
import com.worldgreen.app.domain.community.Trouble
import com.worldgreen.app.domain.community.isValidPseudonym
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.map.Busy
import com.worldgreen.app.ui.privacy.PrivacyLink
import com.worldgreen.app.ui.privacy.PrivacyPage
import kotlinx.coroutines.launch

/** Logo « G » officiel en quatre couleurs (règles de marque Google : ni recoloré, ni redessiné). */
private val GoogleG: ImageVector by lazy {
    ImageVector.Builder("google-g", 18.dp, 18.dp, 48f, 48f).apply {
        fun part(c: Long, d: String) { addPath(addPathNodes(d), fill = SolidColor(Color(c))) }
        part(0xFFEA4335, "M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z")
        part(0xFF4285F4, "M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z")
        part(0xFFFBBC05, "M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z")
        part(0xFF34A853, "M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z")
    }.build()
}

/** Bouton Google aux couleurs, contours et marges des règles de marque (thèmes clair et sombre). */
@Composable
private fun GoogleButton(enabled: Boolean, onClick: () -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        color = if (dark) Color(0xFF131314) else Color.White, contentColor = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F),
        border = BorderStroke(1.dp, if (dark) Color(0xFF8E918F) else Color(0xFF747775)),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            // Le logo garde un fond blanc, aussi en thème sombre.
            Surface(color = Color.White, shape = RoundedCornerShape(4.dp)) { Image(GoogleG, null, Modifier.padding(if (dark) 3.dp else 0.dp).size(18.dp)) }
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.communaute_google), fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        }
    }
}

private fun openTab(context: Context, url: String): Boolean = runCatching {
    CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
}.isSuccess

/**
 * Compte, demandé seulement au moment de publier : Google d'abord, code par e-mail en second choix, puis pseudonyme public
 * choisi par l'utilisateur (jamais prérempli). [changing] : simple changement de pseudonyme. [forReport] : signalement, donc
 * Google seulement et aucun pseudonyme, car rien n'est public. Aucune publicité ici.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(changing: Boolean = false, forReport: Boolean = false, onDismiss: () -> Unit, onReady: () -> Unit) {
    val repo = appContainer().community
    val account by repo.account.collectAsStateWithLifecycle()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    LaunchedEffect(account?.id, account?.pseudonym) { if (!changing && (account?.pseudonym != null || forReport && account != null)) onReady() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 20.dp)) {
            AnimatedContent(account == null, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "compte") { out ->
                if (out) SignIn(forReport) else if (!forReport) Pseudonym(account?.pseudonym.takeIf { changing }, onReady)
            }
        }
    }
}

@Composable
private fun ErrorLine(t: Trouble?) {
    if (t != null) NoticeBox(stringResource(troubleText(t)), WgIcons.Info, Modifier.padding(top = 12.dp))
}

@Composable
private fun SignIn(forReport: Boolean) {
    val repo = appContainer().community
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val login by repo.login.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<Trouble?>(null) }
    var byMail by rememberSaveable { mutableStateOf(false) }
    var mail by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    // Google refuse un compte non déclaré sur sa propre page, souvent sans retour vers l'appli : l'explication attend ici.
    var opened by rememberSaveable { mutableStateOf(false) }
    fun run(block: suspend () -> Reply<Unit>) {
        busy = true; trouble = null
        scope.launch { val r = block(); busy = false; if (r is Reply.Failed) trouble = r.trouble }
    }
    val exchanging = login == LoginState.Exchanging
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(if (forReport) R.string.sig_login_t else R.string.communaute_login_t), style = MaterialTheme.typography.titleLarge)
        Muted(stringResource(if (forReport) R.string.sig_login_d else R.string.communaute_login_d), Modifier.padding(top = 6.dp, bottom = 16.dp))
        GoogleButton(!busy && !exchanging) {
            run {
                when (val r = repo.startGoogle()) {
                    is Reply.Ok -> if (openTab(context, r.value)) { opened = true; Reply.Ok(Unit) } else Reply.Failed(Trouble.Refused("browser"))
                    is Reply.Failed -> r
                }
            }
        }
        if (busy || exchanging) Busy(stringResource(R.string.communaute_connecting), Modifier.padding(top = 14.dp))
        val failure = trouble ?: (login as? LoginState.Failed)?.trouble
        ErrorLine(failure)
        if (opened && failure == null && !busy && !exchanging) Muted(stringResource(R.string.communaute_google_test), Modifier.padding(top = 12.dp), small = true)
        if (forReport) Unit
        else if (!byMail) TextButton(onClick = { byMail = true }, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) { Text(stringResource(R.string.communaute_email_instead)) }
        else Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!sent) {
                OutlinedTextField(mail, { mail = it.take(200) }, label = { Text(stringResource(R.string.communaute_email)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                Button(enabled = !busy && Regex("\\S+@\\S+\\.\\S+").matches(mail.trim()), onClick = { run { repo.sendCode(mail).also { if (it is Reply.Ok) sent = true } } },
                    modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.communaute_send_code)) }
            } else {
                Muted(stringResource(R.string.communaute_code_sent, mail.trim()))
                OutlinedTextField(code, { v -> code = v.filter(Char::isDigit).take(10) }, label = { Text(stringResource(R.string.communaute_code)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { sent = false; code = ""; trouble = null }) { Text(stringResource(R.string.communaute_change_email)) }
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = !busy && code.length >= 6, onClick = { run { repo.verifyCode(mail, code) } }) { Text(stringResource(R.string.communaute_verify)) }
                }
            }
        }
        Muted(stringResource(R.string.confid_google), Modifier.padding(top = 14.dp), small = true)
        if (!forReport) Muted(stringResource(R.string.communaute_privacy), Modifier.padding(top = 6.dp), small = true)
        PrivacyLink(PrivacyPage.POLICY)
    }
}

@Composable
private fun Pseudonym(current: String?, onReady: () -> Unit) {
    val repo = appContainer().community
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(current.orEmpty()) }
    var accepted by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<Trouble?>(null) }
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.communaute_pseudo_t), style = MaterialTheme.typography.titleLarge)
        Muted(stringResource(R.string.communaute_pseudo_d), Modifier.padding(top = 6.dp, bottom = 12.dp))
        val bad = name.trim().length >= 3 && !isValidPseudonym(name)
        OutlinedTextField(name, { name = it.take(24); trouble = null }, label = { Text(stringResource(R.string.communaute_pseudo)) }, singleLine = true, isError = bad,
            supportingText = { if (bad) Text(stringResource(R.string.communaute_e_pseudo_bad)) }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.communaute_rules_t), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
        Text(stringResource(R.string.communaute_rules), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().toggleable(accepted, role = Role.Checkbox, onValueChange = { accepted = it }).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(accepted, null); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.communaute_rules_ok), style = MaterialTheme.typography.bodyMedium)
        }
        ErrorLine(trouble)
        if (busy) Busy(stringResource(R.string.communaute_loading), Modifier.padding(top = 8.dp))
        Button(enabled = accepted && !busy && isValidPseudonym(name), modifier = Modifier.align(Alignment.End).padding(top = 8.dp), onClick = {
            busy = true; trouble = null
            scope.launch { val r = repo.setPseudonym(name); busy = false; if (r is Reply.Failed) trouble = r.trouble else onReady() }
        }) { Text(stringResource(R.string.communaute_continue)) }
    }
}
