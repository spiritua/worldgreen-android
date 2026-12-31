package com.worldgreen.app.ui.identify

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.identify.ResolvedCandidate
import com.worldgreen.app.data.model.Plante
import com.worldgreen.app.data.model.StatutLegal
import com.worldgreen.app.domain.Certainty
import com.worldgreen.app.domain.IdMethod
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.domain.PhotoFlaw
import com.worldgreen.app.domain.PlantNetError
import com.worldgreen.app.domain.PlantOrgan
import com.worldgreen.app.domain.ToxLevel
import com.worldgreen.app.domain.flagsOf
import com.worldgreen.app.ui.components.FoodPhoto
import com.worldgreen.app.ui.components.LeafArt
import com.worldgreen.app.ui.components.Muted
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.WebImage
import com.worldgreen.app.ui.detail.ReportSheet
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.rememberSpringPop
import com.worldgreen.app.ui.motion.springPop
import com.worldgreen.app.ui.precision.PrecisionLine
import com.worldgreen.app.ui.privacy.PrivacyLink
import com.worldgreen.app.ui.privacy.PrivacyPage
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import java.io.File
import kotlin.math.roundToInt

/**
 * Résultats. Ordre fixe : dangers, plante interdite, degré de confiance, candidats, vérification en ligne,
 * « rien ne correspond », méthode utilisée.
 */
@Composable
internal fun ResultsPane(
    ui: IdentifyUi,
    phase: IdPhase.Results,
    vm: IdentifyViewModel,
    onOpen: (String) -> Unit,
    onOpenCatalogue: (Long) -> Unit,
    onOpenFood: (String) -> Unit,
    onNewPlant: () -> Unit,
    onReported: () -> Unit,
) {
    val o = phase.outcome
    val canAdd = !o.fromHistory && ui.photos.size < IdRules.MAX_PHOTOS
    val open: (ResolvedCandidate) -> Unit = { c ->
        when { c.plant != null -> onOpen(c.plant.id); c.hit != null -> onOpenCatalogue(c.hit.id) }
    }
    var report by remember { mutableStateOf<ResolvedCandidate?>(null) }
    var expanded by remember(o.run) { mutableIntStateOf(0) }
    var more by remember(o.run) { mutableStateOf(false) }
    var place by remember { mutableStateOf(false) }
    val pop = rememberSpringPop(o.run)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        // Petit écran ou grande police : alerte repliée sur deux lignes, conseils sous le premier résultat, pour voir celui-ci sans défiler.
        val compact = LocalConfiguration.current.let { it.screenHeightDp < 720 || it.fontScale > 1.15f } && o.candidates.isNotEmpty()
        // Rien de reconnu, champignon, photo sans plante : le message complet reste avant les candidats.
        val split = compact && o.certainty != Certainty.NONE
        if (o.alerts.isNotEmpty()) ToxicPanel(o.alerts, compact, open)
        o.candidates.filter { it.controlled }.forEach { c -> BannedPanel(c) { report = c } }

        if (o.refining) RefiningNote(o.checking)
        if (!split) PrecisionLine(o, vm.precision)
        CertaintyHeader(o, canAdd, secondPhoto = canAdd && o.mode == IdMode.PLANT && ui.photos.size == 1, if (split) HeaderPart.VERDICT else HeaderPart.ALL, vm::addPhoto)
        if (!split) PlaceRow(o, vm) { place = true }

        val visible = if (more) o.candidates else o.candidates.take(IdRules.SHOWN)
        visible.forEachIndexed { i, c ->
            CandidateCard(
                c, rank = i + 1, best = i == 0 && o.certainty != Certainty.NONE, expanded = expanded == i, photo = phase.photo,
                onToggle = { expanded = if (expanded == i) -1 else i },
                onPlant = { open(c) }, onFood = { c.food?.let { onOpenFood(it.id) } },
                modifier = if (i == 0) Modifier.springPop(pop) else Modifier,
            )
            if (i == 0 && split) {
                CertaintyHeader(o, canAdd, secondPhoto = canAdd && o.mode == IdMode.PLANT && ui.photos.size == 1, HeaderPart.ADVICE, vm::addPhoto)
                PrecisionLine(o, vm.precision)
                PlaceRow(o, vm) { place = true }
            }
        }

        if (visible.size < o.candidates.size) TextButton(onClick = { more = true }, modifier = Modifier.padding(bottom = 8.dp)) {
            Text(pluralStringResource(R.plurals.idn_more, o.candidates.size - visible.size, o.candidates.size - visible.size))
        }

        if (o.mode == IdMode.PLANT && !o.fromHistory && vm.plantNetAvailable && o.flaw == null) PlantNetPanel(ui, o, vm, canAdd)

        if (o.mode == IdMode.PLANT && o.flaw == null) NoMatch(strong = o.certainty == Certainty.NONE, onNewPlant)

        if (canAdd && o.certainty == Certainty.LIKELY && !(o.mode == IdMode.PLANT && vm.plantNetAvailable)) {
            TextButton(onClick = vm::addPhoto) { Icon(WgIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.idn_add_photo)) }
        }
        OutlinedButton(onClick = vm::reset, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Icon(WgIcons.Camera, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.idn_new_photo))
        }
        MethodNote(o)
    }
    if (place) PlaceSheet(vm) { place = false }
    val r = report
    if (r != null) {
        // Espèce sans fiche complète : le parcours de signalement ne reçoit que son nom.
        val plant = r.plant ?: Plante(id = "identification", nomCourant = r.title, nomScientifique = r.scientific).let { PlantItem(it, flagsOf(it), null, false, null) }
        val law = r.ban ?: StatutLegal(pays = stringResource(R.string.idn_ban_countries), statut = stringResource(R.string.idn_ban_status))
        ReportSheet(plant = plant, law = law, onDismiss = { report = null }, onSent = { report = null; onReported() })
    }
}

/* ------------------------------------------------------------------ dangers */

/**
 * Toujours en premier et toujours visible. [compact] : repliée sur deux lignes (titre, espèces, signaux) ; un toucher montre
 * tout le détail, sans rien retirer.
 */
@Composable
private fun ToxicPanel(alerts: List<ResolvedCandidate>, compact: Boolean, onOpen: (ResolvedCandidate) -> Unit) {
    val top = alerts.maxOf { it.tox }
    val severe = top >= ToxLevel.FOOD
    val fr = LocalConfiguration.current.locales[0].language != "en"
    val cs = MaterialTheme.colorScheme
    val w = WgTheme.colors
    val bg = if (severe) cs.errorContainer else w.warnBg
    val fg = if (severe) cs.onErrorContainer else w.warnFg
    var open by rememberSaveable { mutableStateOf(false) }
    val title = stringResource(
        when (top) {
            ToxLevel.SEVERE -> R.string.idn_tox_title_severe
            ToxLevel.FOOD -> R.string.sfty_title_food
            ToxLevel.PARTS -> R.string.sfty_title_parts
            else -> R.string.idn_tox_title
        },
    )
    val unknown = stringResource(R.string.sfty_unknown_short)
    val action = stringResource(if (open) R.string.cat_hide else R.string.cat_show)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .then(if (compact) Modifier.clickable(role = Role.Button, onClickLabel = action) { open = !open } else Modifier)
            .padding(horizontal = 14.dp, vertical = if (compact && !open) 10.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Warn, null, Modifier.size(22.dp), tint = fg)
            Spacer(Modifier.width(8.dp))
            if (compact && !open) {
                val list = alerts.joinToString(" ; ") { c ->
                    // Plante alimentaire : la partie et le risque, jamais l'usage rapporté (« mort-aux-rats »), qui reste dans la fiche.
                    val risk = c.part?.risk?.of(fr)
                    when {
                        risk != null -> c.title + (if (fr) " : " else ": ") + risk.trimEnd('.').replaceFirstChar { it.lowercase() }
                        c.part != null -> "${c.title} ($unknown)"
                        c.toxLabels.isEmpty() -> c.title
                        else -> c.title + " (" + c.toxLabels.joinToString(", ") + ")"
                    }
                }
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(title) }
                        append(" · "); append(list)
                    },
                    color = fg, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            } else Text(
                title, color = fg, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (compact) Icon(WgIcons.Back, action, Modifier.padding(start = 8.dp).size(20.dp).graphicsLayer { rotationZ = if (open) 90f else -90f }, tint = fg)
        }
        if (compact && !open) return@Column
        alerts.forEach { c ->
            val link = c.plant != null || c.hit != null
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(fg.copy(alpha = .07f))
                    .then(if (link) Modifier.clickable(role = Role.Button) { onOpen(c) } else Modifier).padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    stringResource(if (c.lookalike) R.string.idn_tox_lookalike else R.string.idn_tox_candidate, c.title, percent(c.score)),
                    color = fg, style = MaterialTheme.typography.titleSmall,
                )
                c.scientific?.takeIf { it != c.title }?.let { Text(it, color = fg, style = ScientificStyle.copy(fontSize = 13.sp)) }
                val part = c.part
                if (part != null) {
                    val small = MaterialTheme.typography.bodySmall
                    Text(part.risk?.of(fr) ?: stringResource(R.string.sfty_unknown_part), color = fg, style = small, fontWeight = FontWeight.SemiBold)
                    part.eaten?.let { Text(it.of(fr), color = fg, style = small) }
                    part.allergy?.let { Text(it.of(fr), color = fg, style = small) }
                    part.animals?.let { Text(stringResource(R.string.sfty_animals, it.of(fr)), color = fg, style = small) }
                    if (part.sources.isNotEmpty()) Text(
                        stringResource(R.string.sfty_source, part.sources.joinToString(if (fr) " ; " else "; ") { it.short(fr) }),
                        color = fg.copy(alpha = .85f), style = small,
                    )
                } else if (c.toxLabels.isNotEmpty()) Text(c.toxLabels.joinToString(" · "), color = fg, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (alerts.any { it.part != null }) Text(stringResource(R.string.sfty_id_note), color = fg, style = MaterialTheme.typography.bodySmall)
        if (alerts.any { it.part?.known != true }) Text(stringResource(R.string.idn_tox_note), color = fg, style = MaterialTheme.typography.bodySmall)
    }
}

/** Plante interdite : aucune position, parcours de signalement existant. */
@Composable
private fun BannedPanel(c: ResolvedCandidate, onReport: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(cs.errorContainer, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(WgIcons.Gavel, null, Modifier.size(20.dp), tint = cs.onErrorContainer)
            Spacer(Modifier.width(8.dp))
            Text(
                if (c.ban != null) stringResource(R.string.idn_ban_title, c.title, c.ban.pays.orEmpty()) else stringResource(R.string.idn_ban_title_controlled, c.title), color = cs.onErrorContainer, style = MaterialTheme.typography.titleSmall)
        }
        Text(stringResource(R.string.idn_ban_text), color = cs.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        TextButton(onClick = onReport) {
            Icon(WgIcons.Flag, null, Modifier.size(18.dp), tint = cs.onErrorContainer); Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.idn_ban_report), color = cs.onErrorContainer)
        }
    }
}

/* ------------------------------------------------------------------ confiance */

/** Sur petit écran, le degré de confiance passe avant le premier résultat et les conseils après lui. */
private enum class HeaderPart { ALL, VERDICT, ADVICE }

@Composable
private fun CertaintyHeader(o: IdOutcome, canAdd: Boolean, secondPhoto: Boolean, part: HeaderPart, onAdd: () -> Unit) {
    val w = WgTheme.colors
    val cs = MaterialTheme.colorScheme
    val (title, text) = when (o.certainty) {
        Certainty.LIKELY -> R.string.idn_likely to R.string.idn_likely_known
        Certainty.POSSIBLE -> R.string.idn_possible to if (o.mode == IdMode.PLANT) R.string.idn_possible_text else R.string.idn_possible_text_produce
        Certainty.UNCERTAIN -> R.string.idn_uncertain to if (o.mode == IdMode.PLANT) R.string.idn_uncertain_text_plant else R.string.idn_uncertain_text_produce
        Certainty.GENUS -> R.string.idn_genus to R.string.idn_genus_text
        Certainty.NONE -> if (o.flaw != null) when (o.flaw) {
            PhotoFlaw.BLURRED -> R.string.idn_flaw_blurred to R.string.idn_flaw_blurred_text
            PhotoFlaw.DARK -> R.string.idn_flaw_dark to R.string.idn_flaw_dark_text
            PhotoFlaw.OVEREXPOSED -> R.string.idn_flaw_bright to R.string.idn_flaw_bright_text
        } else if (o.mushroom) R.string.idn_mushroom to R.string.idn_mushroom_text else (if (o.nothingSeen) if (o.mode == IdMode.PLANT) R.string.idn_not_plant else R.string.idn_not_produce else R.string.idn_none) to
            if (o.mode == IdMode.PLANT) R.string.idn_uncertain_text_plant else R.string.idn_uncertain_text_produce
    }
    val doubt = o.certainty == Certainty.UNCERTAIN || o.certainty == Certainty.NONE
    val bg = if (doubt) w.warnBg else cs.surfaceContainerLow
    val fg = if (doubt) w.warnFg else cs.onSurface
    val verdict = part != HeaderPart.ADVICE
    val advice = part != HeaderPart.VERDICT
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(bg, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = if (verdict && !advice) 10.dp else 14.dp)) {
        if (verdict) Row(verticalAlignment = Alignment.CenterVertically) {
            if (doubt) { Icon(WgIcons.Info, null, Modifier.size(20.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
            Text(if (o.certainty == Certainty.GENUS) stringResource(title, o.genus.orEmpty()) else stringResource(title), color = fg, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        }
        if (advice) Text(stringResource(text), color = fg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = if (verdict) 4.dp else 0.dp))
        if (verdict && doubt && o.mode == IdMode.PLANT && !o.nothingSeen && !o.refining && o.flaw == null) Text(stringResource(R.string.idn_maybe_absent), color = fg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        // Les autres candidats sont plus bas dans la page : ils sont nommés dès ici tant que le premier n'est pas « probable ».
        if (verdict && (o.certainty == Certainty.GENUS || o.certainty == Certainty.POSSIBLE || o.certainty == Certainty.UNCERTAIN)) {
            val others = o.candidates.drop(1).take(3)
            if (others.isNotEmpty()) {
                val list = others.map { it.title + " " + stringResource(R.string.idn_percent, percent(it.score)) }.joinToString(" · ")
                Text(stringResource(R.string.idn_others, list), color = fg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (advice && secondPhoto && !o.refining && !o.nothingSeen && o.flaw == null && o.certainty != Certainty.LIKELY)
            Text(stringResource(R.string.idn_second_photo), color = fg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        if (advice && canAdd && o.certainty != Certainty.LIKELY) {
            FilledTonalButton(onClick = onAdd, modifier = Modifier.padding(top = 10.dp)) {
                Icon(WgIcons.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.idn_add_photo))
            }
        }
    }
}

/* ------------------------------------------------------------------ candidats */

@Composable
private fun CandidateCard(
    c: ResolvedCandidate, rank: Int, best: Boolean, expanded: Boolean, photo: File,
    onToggle: () -> Unit, onPlant: () -> Unit, onFood: () -> Unit, modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium, color = if (best) cs.surfaceContainerLow else cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant), modifier = modifier.fillMaxWidth().padding(bottom = 10.dp),
    ) {
        Column(Modifier.clickable(onClickLabel = stringResource(R.string.idn_compare), role = Role.Button, onClick = onToggle).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!expanded) {
                    CandidatePhoto(c, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    if (best) Muted(stringResource(R.string.id_best), small = true)
                    Text("$rank. ${c.title}", style = MaterialTheme.typography.titleMedium)
                    c.scientific?.takeIf { it != c.title }?.let { Text(it, style = ScientificStyle.copy(fontSize = 14.sp), color = cs.onSurfaceVariant) }
                    if (c.fragile) Text(stringResource(R.string.idn_fragile), color = WgTheme.colors.warnFg, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 2.dp).background(WgTheme.colors.warnBg, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                    if (c.outside) Text(stringResource(if (c.cultivated) R.string.idn_outside_cultivated else R.string.idn_outside), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 2.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                    c.hit?.family?.takeIf { it.isNotBlank() }?.let { Muted(it, small = true) }
                }
                if (c.tox != ToxLevel.NONE) Icon(WgIcons.Warn, stringResource(R.string.idn_tox_title), Modifier.size(20.dp), tint = if (c.tox >= ToxLevel.FOOD) cs.error else WgTheme.colors.warnFg)
            }
            ScoreBar(c.score, animate = rank == 1)
            // Allergie sourcée : une ligne sous le résultat, même quand l'aliment n'a aucune alerte de toxicité.
            c.part?.allergy?.let { a ->
                val fr = LocalConfiguration.current.locales[0].language != "en"
                Text(stringResource(R.string.sfty_title_allergy), color = cs.onSurface, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                if (expanded) Text(a.of(fr), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            AnimatedVisibility(expanded) {
                Column {
                    // La photo prise à côté de celle du catalogue : c'est l'utilisateur qui compare.
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            WorkPhoto(photo, stringResource(R.string.idn_your_photo), Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)))
                            Muted(stringResource(R.string.idn_your_photo), Modifier.padding(top = 4.dp), small = true)
                        }
                        Column(Modifier.weight(1f)) {
                            CandidatePhoto(c, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)), big = true)
                            Muted(photoCredit(c) ?: stringResource(R.string.idn_no_catalogue_photo), Modifier.padding(top = 4.dp), small = true)
                        }
                    }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (c.food != null) Button(onClick = onFood) { Text(stringResource(R.string.idn_open_food)) }
                        if (c.plant != null || c.hit != null) {
                            if (c.food != null) OutlinedButton(onClick = onPlant) { Text(stringResource(R.string.idn_open_plant)) }
                            else Button(onClick = onPlant) { Text(stringResource(R.string.idn_open_plant)) }
                        }
                    }
                    if (c.food == null && c.plant == null && c.hit == null) Muted(stringResource(R.string.id_no_local_sheet), Modifier.padding(top = 8.dp), small = true)
                }
            }
        }
    }
}

@Composable
private fun CandidatePhoto(c: ResolvedCandidate, modifier: Modifier, big: Boolean = false) {
    val p = c.hit?.photo
    when {
        c.food != null -> FoodPhoto(c.food, modifier, big = big, contentDescription = c.title)
        c.plant != null -> PlantPhoto(c.plant.id, c.plant.plante.famille, modifier, big = big, contentDescription = c.title)
        else -> Box(modifier) {
            LeafArt(c.hit?.family, Modifier.fillMaxSize())
            if (p != null) WebImage(if (big) p.url else p.thumbUrl, c.title, Modifier.fillMaxSize())
        }
    }
}

/** Crédit de la photo du catalogue (obligatoire : CC BY). */
@Composable
private fun photoCredit(c: ResolvedCandidate): String? = when {
    c.food != null -> c.food.photo?.let { "${it.attribution} · ${it.license}" } ?: c.food.credit?.let { listOfNotNull(it.photographe, it.licence).joinToString(" · ") }
    c.plant != null -> c.plant.credit?.let { listOfNotNull(it.photographe, it.licence).joinToString(" · ") }
    else -> c.hit?.photo?.attribution
}

private fun percent(s: Float): Int = (s * 100).roundToInt().coerceIn(0, 99) // jamais « 100 % »

@Composable
private fun ScoreBar(score: Float, animate: Boolean) {
    val target = score.coerceIn(0f, 1f)
    val calm = LocalMotion.current.calm
    val anim = remember { Animatable(if (animate && !calm) 0f else target) }
    LaunchedEffect(score) { anim.animateTo(target, tween(760, easing = Motion.EmphasizedDecelerate)) }
    val cs = MaterialTheme.colorScheme
    val color = when { score >= .8f -> cs.primary; score >= IdRules.POSSIBLE -> cs.tertiary; else -> cs.outline }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(6.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(3.dp))) {
            Box(Modifier.fillMaxWidth(anim.value).height(6.dp).background(color, RoundedCornerShape(3.dp)))
        }
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.idn_percent, percent(score)), fontWeight = FontWeight.Medium, fontSize = 13.sp)
    }
}

/* ------------------------------------------------------------------ Pl@ntNet */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlantNetPanel(ui: IdentifyUi, o: IdOutcome, vm: IdentifyViewModel, canAdd: Boolean) {
    val cs = MaterialTheme.colorScheme
    val done = o.method == IdMethod.PLANTNET
    Surface(shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerLow, border = BorderStroke(1.dp, cs.outlineVariant), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(WgIcons.Cloud, null, Modifier.size(20.dp), tint = cs.primary); Spacer(Modifier.width(8.dp))
                Text(stringResource(if (done) R.string.idn_pn_again else R.string.idn_pn_title), style = MaterialTheme.typography.titleSmall)
            }
            Muted(stringResource(R.string.idn_pn_info), Modifier.padding(top = 6.dp), small = true)
            Muted(stringResource(R.string.confid_plantnet), Modifier.padding(top = 4.dp), small = true)
            val uri = LocalUriHandler.current
            FlowRow {
                PrivacyLink(PrivacyPage.POLICY)
                TextButton(onClick = { runCatching { uri.openUri("https://my.plantnet.org/terms_of_use") } }) { Text(stringResource(R.string.confid_plantnet_terms)) }
            }
            ui.photos.forEachIndexed { i, p ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    WorkPhoto(p.file, null, Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
                    Row(Modifier.padding(start = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlantOrgan.entries.forEach { g ->
                            FilterChip(selected = p.organ == g, onClick = { vm.setOrgan(i, g) }, label = { Text(stringResource(organLabel(g)), fontSize = 12.sp) })
                        }
                    }
                }
            }
            ui.plantNetError?.let {
                Text(stringResource(errorLabel(it)), color = cs.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
            }
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = vm::sendToPlantNet, enabled = !o.refining) {
                    Text(if (ui.photos.size == 1) stringResource(R.string.idn_pn_send_one) else stringResource(R.string.idn_pn_send_many, ui.photos.size))
                }
                if (canAdd) TextButton(onClick = vm::addPhoto) { Text(stringResource(R.string.idn_add_photo_count, ui.photos.size, IdRules.MAX_PHOTOS)) }
            }
        }
    }
}

private fun organLabel(o: PlantOrgan): Int = when (o) {
    PlantOrgan.AUTO -> R.string.idn_organ_auto
    PlantOrgan.LEAF -> R.string.idn_organ_leaf
    PlantOrgan.FLOWER -> R.string.idn_organ_flower
    PlantOrgan.FRUIT -> R.string.idn_organ_fruit
    PlantOrgan.BARK -> R.string.idn_organ_bark
}

private fun errorLabel(e: PlantNetError): Int = when (e) {
    PlantNetError.NO_NETWORK -> R.string.idn_pn_err_network
    PlantNetError.QUOTA -> R.string.idn_pn_err_quota
    PlantNetError.KEY -> R.string.idn_pn_err_key
    PlantNetError.TOO_LARGE -> R.string.idn_pn_err_size
    PlantNetError.SERVER -> R.string.idn_pn_err_server
}

/* ------------------------------------------------------------------ fin de page */

/** Aucune réponse ne convient : parcours « Nouvelle plante », sans affirmer que l'espèce est nouvelle. */
@Composable
private fun NoMatch(strong: Boolean, onNewPlant: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).background(if (strong) cs.secondaryContainer else Color.Transparent, RoundedCornerShape(16.dp)).padding(if (strong) 14.dp else 0.dp)) {
        if (strong) Text(stringResource(R.string.idn_nomatch_title), style = MaterialTheme.typography.titleSmall, color = cs.onSecondaryContainer)
        Text(stringResource(R.string.idn_nomatch_text), style = MaterialTheme.typography.bodySmall, color = if (strong) cs.onSecondaryContainer else cs.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        TextButton(onClick = onNewPlant) { Icon(WgIcons.Leaf, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.new_plant_button)) }
    }
}

@Composable
private fun MethodNote(o: IdOutcome) {
    val uri = LocalUriHandler.current
    val plantNet = o.method == IdMethod.PLANTNET
    Column(Modifier.padding(top = 12.dp, bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (plantNet) WgIcons.Cloud else WgIcons.Lock, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (plantNet) R.string.idn_method_plantnet else R.string.idn_method_local), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (o.toxicityUnknown) Text(stringResource(R.string.idn_tox_unknown), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        if (plantNet) {
            TextButton(onClick = { runCatching { uri.openUri("https://my.plantnet.org/") } }) { Text(stringResource(R.string.idn_credit_plantnet), fontSize = 12.sp) }
        } else {
            Muted(stringResource(if (o.precise != null) R.string.prc_credit else if (o.mode == IdMode.PLANT) R.string.idn_credit_local_plant else R.string.idn_credit_local_produce), Modifier.padding(top = 4.dp), small = true)
        }
    }
}
