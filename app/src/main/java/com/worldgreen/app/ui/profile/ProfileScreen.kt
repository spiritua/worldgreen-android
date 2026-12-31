package com.worldgreen.app.ui.profile

import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import com.worldgreen.app.ui.scrollnudge.NudgeWeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.RiveSlot
import com.worldgreen.app.ui.components.Section
import com.worldgreen.app.ui.components.WgTopBar
import com.worldgreen.app.ui.components.rememberOptionalRaw
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.MotionLevel
import com.worldgreen.app.ui.navigation.sharedPlantPhoto
import com.worldgreen.app.ui.theme.Motion
import kotlinx.coroutines.delay
import java.util.Locale

private data class BadgeUi(val title: Int, val desc: Int, val icon: ImageVector)

private val BADGES = mapOf(
    Badge.FIRST to BadgeUi(R.string.badge_first, R.string.badge_first_d, WgIcons.Leaf),
    Badge.HERBALIST to BadgeUi(R.string.badge_herbalist, R.string.badge_herbalist_d, WgIcons.Book),
    Badge.EXPLORER to BadgeUi(R.string.badge_explorer, R.string.badge_explorer_d, WgIcons.Map),
    Badge.CAREFUL to BadgeUi(R.string.badge_careful, R.string.badge_careful_d, WgIcons.Shield),
    Badge.GUARDIAN to BadgeUi(R.string.badge_guardian, R.string.badge_guardian_d, WgIcons.BmOn),
    Badge.BOTANIST to BadgeUi(R.string.badge_botanist, R.string.badge_botanist_d, WgIcons.Star),
)

@Composable
fun ProfileScreen(dark: Boolean, onToggleDark: () -> Unit, onOpen: (String) -> Unit, onMine: () -> Unit = {}, onReports: () -> Unit = {}) {
    val c = appContainer()
    val vm: ProfileViewModel = viewModel { ProfileViewModel(c.plants, c.settings) }
    val s by vm.state.collectAsStateWithLifecycle()
    var newPlant by rememberSaveable { mutableStateOf(false) }
    val motionKey by c.settings.motionLevel.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize()) {
        WgTopBar(stringResource(R.string.tab_profile), dark, onToggleDark)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // En-tête : avatar (ou animation Rive si res/raw/wg_mascotte.riv existe), niveau, XP
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val avatar: @Composable () -> Unit = {
                    Box(Modifier.size(64.dp).background(cs.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(WgIcons.Person, null, Modifier.size(34.dp), tint = cs.onPrimaryContainer)
                    }
                }
                val mascot = rememberOptionalRaw("wg_mascotte")
                if (mascot != null) RiveSlot(mascot, Modifier.size(64.dp), fallback = avatar) else avatar()
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.profile_name), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.profile_level, s.progress.level, s.progress.xp), fontSize = 13.sp, color = cs.onSurfaceVariant)
                    val xp by animateFloatAsState(s.progress.progress, tween(800, easing = Motion.EmphasizedDecelerate), label = "xp")
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(8.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(4.dp))) {
                        Box(Modifier.fillMaxWidth(xp).height(8.dp).background(cs.primary, RoundedCornerShape(4.dp)))
                    }
                }
            }
            // Statistiques
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("${s.seen.size}", stringResource(R.string.stat_seen), Modifier.weight(1f))
                Stat("${s.favorites.size}", stringResource(R.string.stat_favorites), Modifier.weight(1f))
                Stat("${s.badges.count { it.value }}/${s.badges.size}", stringResource(R.string.stat_badges), Modifier.weight(1f))
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                Button(onClick = { newPlant = true }, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Icon(WgIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.new_plant_button))
                }
                com.worldgreen.app.ui.food.LinkCard(stringResource(R.string.communaute_mine), stringResource(R.string.communaute_mine_d), null, onClick = onMine) {
                    Box(Modifier.fillMaxSize().background(cs.primaryContainer), contentAlignment = Alignment.Center) { Icon(WgIcons.Pin, null, Modifier.size(24.dp), tint = cs.onPrimaryContainer) }
                }
                com.worldgreen.app.ui.food.LinkCard(stringResource(R.string.sig_mine), stringResource(R.string.sig_mine_d), null, onClick = onReports) {
                    Box(Modifier.fillMaxSize().background(cs.errorContainer), contentAlignment = Alignment.Center) { Icon(WgIcons.Flag, null, Modifier.size(24.dp), tint = cs.onErrorContainer) }
                }
                Section(stringResource(R.string.sec_collection), WgIcons.Leaf) {
                    if (s.seen.isEmpty()) Muted(stringResource(R.string.collection_empty))
                    else {
                    val collectionRow = rememberLazyListState()
                    LazyRow(
                        state = collectionRow,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(end = 4.dp),
                        modifier = Modifier.horizontalNudgeTarget(collectionRow, NudgeWeight.GALLERY),
                    ) {
                        items(s.seen, key = { it.id }) { p ->
                            Column(Modifier.width(76.dp).clickable { onOpen(p.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                PlantPhoto(p.id, p.plante.famille, Modifier.size(76.dp).sharedPlantPhoto(p.id).clip(RoundedCornerShape(14.dp)))
                                Text(p.name, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    }
                }
                Section(stringResource(R.string.sec_favorites), WgIcons.BmOn) {
                    if (s.favorites.isEmpty()) Muted(stringResource(R.string.favorites_empty))
                    s.favorites.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(p.id) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(WgIcons.BmOn, null, Modifier.size(18.dp), tint = cs.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(p.name, Modifier.weight(1f))
                            Muted(stringResource(R.string.offline_available), small = true)
                        }
                    }
                }
                Section(stringResource(R.string.sec_badges), WgIcons.Star) {
                    val rows = Badge.entries.chunked(3)
                    var k = 0
                    rows.forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                            row.forEach { b -> BadgeCell(b, s.badges[b] == true, if (s.badges[b] == true) k++ else 0, Modifier.weight(1f)) }
                        }
                    }
                }
                Section(stringResource(R.string.prc_title), WgIcons.Leaf) { com.worldgreen.app.ui.precision.PrecisionCard(c.precision, c.precise) }
                Section(stringResource(R.string.sec_settings), WgIcons.Info) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.setting_dark), Modifier.weight(1f))
                        Switch(checked = dark, onCheckedChange = { onToggleDark() })
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.setting_language), Modifier.padding(bottom = 8.dp))
                    LanguagePicker()
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.setting_motion), Modifier.padding(bottom = 8.dp))
                    MotionPicker(MotionLevel.fromKey(motionKey), onPick = { c.settings.setMotionLevel(it.key) })
                    if (LocalMotion.current.calm) {
                        Muted(stringResource(R.string.motion_system_reduced), Modifier.padding(top = 6.dp), small = true)
                    }
                    Muted(stringResource(R.string.settings_note), Modifier.padding(top = 12.dp), small = true)
                }
                Section(stringResource(R.string.confid_title), WgIcons.Shield) { com.worldgreen.app.ui.privacy.PrivacyLinks() }
                Muted(
                    androidx.compose.ui.res.pluralStringResource(R.plurals.profile_footer, s.total, s.total),
                    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 24.dp),
                    small = true,
                )
            }
        }
    }
    if (newPlant) NewPlantSheet(onDismiss = { newPlant = false }, onDone = { vm.markReported(); newPlant = false })
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(
        modifier.background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(16.dp)).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BadgeCell(b: Badge, got: Boolean, order: Int, modifier: Modifier) {
    val ui = BADGES.getValue(b)
    val cs = MaterialTheme.colorScheme
    val pop = remember { Animatable(if (got) 0f else 1f) }
    LaunchedEffect(got) {
        if (got) { delay(200L + order * 80L); pop.animateTo(1f, tween(500, easing = Motion.Emphasized)) }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(54.dp)
                .graphicsLayer { val sc = .6f + .4f * pop.value; scaleX = sc; scaleY = sc }
                .background(if (got) cs.primaryContainer else cs.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(ui.icon, null, Modifier.size(28.dp), tint = if (got) cs.primary else cs.outline) }
        Text(stringResource(ui.title), fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            color = if (got) cs.onSurface else cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        Text(stringResource(ui.desc), fontSize = 11.sp, textAlign = TextAlign.Center, color = cs.onSurfaceVariant, lineHeight = 14.sp)
    }
}

/** Langue de l'appli (FR/EN) via AppCompat : appliquée immédiatement et mémorisée. */
@Composable
private fun LanguagePicker() {
    val current = AppCompatDelegate.getApplicationLocales().toLanguageTags().ifEmpty { Locale.getDefault().toLanguageTag() }
    val isEn = current.startsWith("en")
    val options = listOf("fr" to "Français", "en" to "English")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (tag, label) ->
            SegmentedButton(
                selected = (tag == "en") == isEn,
                onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
            ) { Text(label) }
        }
    }
}

/** Intensité des animations : douce / signature (défaut) / extrême. */
@Composable
private fun MotionPicker(current: MotionLevel, onPick: (MotionLevel) -> Unit) {
    val options = listOf(
        MotionLevel.SOFT to R.string.motion_soft,
        MotionLevel.SIGNATURE to R.string.motion_signature,
        MotionLevel.EXTREME to R.string.motion_extreme,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (level, label) ->
            SegmentedButton(
                selected = level == current,
                onClick = { onPick(level) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                // Pas de coche : à trois choix, elle coupait « Signature » sur un petit écran. La couleur et TalkBack disent le choix.
                icon = {},
            ) { Text(stringResource(label), maxLines = 1, softWrap = false, fontSize = 12.5.sp, letterSpacing = 0.sp) }
        }
    }
}
