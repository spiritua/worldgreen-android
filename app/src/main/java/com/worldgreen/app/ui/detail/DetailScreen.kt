package com.worldgreen.app.ui.detail

import com.worldgreen.app.ui.scrollnudge.rememberNudgeController
import com.worldgreen.app.ui.scrollnudge.horizontalNudgeTarget
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.worldgreen.app.R
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.ui.appContainer
import com.worldgreen.app.ui.components.LeafBurst
import com.worldgreen.app.ui.components.Pill
import com.worldgreen.app.ui.components.PlantPhoto
import com.worldgreen.app.ui.components.loadPlantPhoto
import com.worldgreen.app.ui.components.safeUrl
import com.worldgreen.app.ui.motion.LocalMotion
import com.worldgreen.app.ui.motion.LocalSporeHost
import com.worldgreen.app.ui.motion.ScatterText
import com.worldgreen.app.ui.motion.liquidReveal
import com.worldgreen.app.ui.motion.touchRipple
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.navigation.sharedPlantPhoto
import com.worldgreen.app.ui.theme.Motion
import com.worldgreen.app.ui.theme.ScientificStyle
import com.worldgreen.app.ui.theme.WgTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

private val TAB_LABELS = mapOf(
    PlantTab.IDENTITE to R.string.tab_identity,
    PlantTab.NUTRITION to R.string.tab_nutrition,
    PlantTab.CHIMIE to R.string.tab_chemistry,
    PlantTab.MEDECINE to R.string.tab_medicine,
    PlantTab.LEGAL to R.string.tab_legal,
    PlantTab.SOURCES to R.string.tab_sources,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(
    id: String,
    onBack: () -> Unit,
    onOpenFood: (String) -> Unit = {},
    onOpen3D: () -> Unit = {},
    pendingTab: String? = null,
    onTabConsumed: () -> Unit = {},
) {
    val c = appContainer()
    val vm: DetailViewModel = viewModel(key = "detail-$id") { DetailViewModel(c.plants, c.settings, id) }
    val item by vm.plant.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val isNew by vm.newInCollection.collectAsStateWithLifecycle()
    val food by vm.food.collectAsStateWithLifecycle()
    var reportIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var harm by rememberSaveable { mutableStateOf(false) }

    // Retour de la vue 3D avec « Voir dans la fiche » : ouvre l'onglet demandé.
    LaunchedEffect(pendingTab) {
        if (pendingTab != null) { vm.selectTabKey(pendingTab); onTabConsumed() }
    }

    LaunchedEffect(isNew) { if (isNew) { delay(2600); vm.dismissNew() } }

    // Signature 7 : la photo éclate en spores qui rejoignent l'onglet Profil (ajout à la collection / aux favoris).
    val motion = LocalMotion.current
    val spores = LocalSporeHost.current
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val heroRect = remember { arrayOf(Rect.Zero) }
    val burst: () -> Unit = {
        val rect = heroRect[0]
        if (spores != null && rect.width > 0f) scope.launch {
            spores.burst(loadPlantPhoto(context, id, 420), rect, motion, density)
        }
    }
    LaunchedEffect(isNew) { if (isNew) { delay(720); burst() } }
    val onFav: () -> Unit = {
        val adding = item?.favorite == false
        vm.toggleFavorite()
        if (adding) burst()
    }

    // Glisser la fiche vers le bas (liste en haut) pour la fermer, en plus du retour système.
    var pull by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    val back by rememberUpdatedState(onBack)
    val closeAt = with(LocalDensity.current) { 120.dp.toPx() }
    val pullConnection = remember(closeAt) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull > 0f && available.y < 0f && source == NestedScrollSource.UserInput) {
                    val c = max(available.y, -pull)
                    pull += c
                    return Offset(0f, c)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!closing && available.y > 0f && source == NestedScrollSource.UserInput) {
                    pull += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f) return Velocity.Zero
                if (pull > closeAt || available.y > 2200f) {
                    closing = true
                    back()
                } else {
                    animate(pull, 0f, animationSpec = spring(dampingRatio = .62f, stiffness = 420f)) { v, _ -> pull = v }
                }
                return available
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .nestedScroll(pullConnection)
            .graphicsLayer {
                val pd = pull
                if (pd > 0f) {
                    translationY = pd * .45f
                    val sc = 1f - (pd / density) * .00045f * 2f
                    scaleX = sc.coerceAtLeast(.9f); scaleY = sc.coerceAtLeast(.9f)
                    shape = RoundedCornerShape((pd / density * .12f).coerceAtMost(28f).dp)
                    clip = true
                } else {
                    translationY = 0f; scaleX = 1f; scaleY = 1f; clip = false
                }
            }
            .background(MaterialTheme.colorScheme.surface)
            .touchRipple(),
    ) {
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "hero") {
                Hero(
                    id, item, isNew, onBack, onFav, onOpen3D,
                    Modifier.onGloballyPositioned { heroRect[0] = it.boundsInRoot() },
                )
            }
            val p = item
            if (p != null) {
                item(key = "head") { Head(p) }
                stickyHeader(key = "tabs") {
                    // Bouton de défilement : onglet précédent / suivant.
                    val tabsNudge = rememberNudgeController(
                        canBack = tab.ordinal > 0,
                        canForward = tab.ordinal < PlantTab.entries.size - 1,
                    ) { dir ->
                        val next = PlantTab.entries.getOrNull(tab.ordinal + dir)
                        if (next != null) vm.selectTab(next)
                        next != null
                    }
                    PrimaryScrollableTabRow(
                        selectedTabIndex = tab.ordinal,
                        edgePadding = 8.dp,
                        modifier = Modifier.horizontalNudgeTarget(tabsNudge),
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        PlantTab.entries.forEach { t ->
                            Tab(
                                selected = tab == t,
                                onClick = { vm.selectTab(t) },
                                text = { Text(stringResource(TAB_LABELS.getValue(t))) },
                                selectedContentColor = MaterialTheme.colorScheme.primary,
                                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item(key = "pane") {
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                            (fadeIn(tween(Motion.MEDIUM - 40, easing = Motion.EmphasizedDecelerate)) +
                                slideInHorizontally(tween(Motion.MEDIUM - 40, easing = Motion.EmphasizedDecelerate)) { it / 12 * dir }) togetherWith
                                fadeOut(tween(90))
                        },
                        label = "pane",
                    ) { t ->
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp)) {
                            // Partie à risque connue et sourcée : en tête de l'identité (le bandeau Sécurité reste en tête de Médecine).
                            if (t == PlantTab.IDENTITE) com.worldgreen.app.ui.securite.SafetyCard(
                                com.worldgreen.app.ui.securite.rememberPartRule(p.plante.nomScientifique), general = false,
                            )
                            when (t) {
                                PlantTab.IDENTITE -> PaneIdentity(p) { harm = true }
                                PlantTab.NUTRITION -> PaneNutrition(p, food, onOpenFood)
                                PlantTab.CHIMIE -> PaneChemistry(p)
                                PlantTab.MEDECINE -> {
                                    PaneMedicine(p)
                                    // Compléments sourcés de la base ouverte (Duke/USDA, EMA, PubMed), sous le contenu de la fiche.
                                    com.worldgreen.app.ui.medecine.MedecineSection(p.plante.nomScientifique, Modifier.padding(top = 16.dp))
                                }
                                PlantTab.LEGAL -> PaneLegal(p) { reportIndex = it }
                                PlantTab.SOURCES -> PaneSources(p)
                            }
                        }
                    }
                }
            }
        }
    }

    val p = item
    if (p != null && harm) {
        HarmReportSheet(plant = p, onDismiss = { harm = false })
    }
    val idx = reportIndex
    if (p != null && idx != null) {
        ReportSheet(
            plant = p,
            law = p.plante.statutLegal.getOrNull(idx),
            onDismiss = { reportIndex = null },
            onSent = { vm.markReported(); reportIndex = null },
        )
    }
}

@Composable
private fun Hero(
    id: String,
    item: PlantItem?,
    isNew: Boolean,
    onBack: () -> Unit,
    onFav: () -> Unit,
    onOpen3D: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    Box(modifier.fillMaxWidth().height(240.dp)) {
        PlantPhoto(
            id, item?.plante?.famille,
            // Signature 2 : la photo se liquéfie pendant qu'elle s'étire de la carte vers l'en-tête.
            Modifier.fillMaxSize().sharedPlantPhoto(id).liquidReveal(id),
            big = true,
            contentDescription = item?.let { stringResource(R.string.cd_photo_of, it.name) },
        )
        // Crédit photo (obligatoire : licences CC BY-SA)
        item?.credit?.let { cr ->
            val txt = stringResource(R.string.photo_credit_short, cr.photographe.orEmpty(), cr.licence.orEmpty())
            Text(
                txt,
                fontSize = 10.5.sp,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(6.dp))
                    .clickable(enabled = safeUrl(cr.urlPhoto) != null) { safeUrl(cr.urlPhoto)?.let(uri::openUri) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val btnColors = IconButtonDefaults.iconButtonColors(containerColor = cs.surface.copy(alpha = .8f), contentColor = cs.onSurface)
            IconButton(onClick = onBack, colors = btnColors) {
                Icon(WgIcons.Back, stringResource(R.string.cd_back))
            }
            if (item != null) Row(verticalAlignment = Alignment.CenterVertically) {
                // « Voir en 3D » : modèle schématique annoté (WebView locale, sans réseau).
                Surface(
                    onClick = onOpen3D,
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surface.copy(alpha = .86f),
                    contentColor = cs.onSurface,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(WgIcons.Cube, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.m3d_open), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
                IconButton(onClick = onFav, colors = btnColors) {
                    AnimatedContent(item.favorite, transitionSpec = {
                        scaleIn(tween(Motion.SHORT, easing = Motion.Emphasized)) togetherWith scaleOut(tween(90))
                    }, label = "fav") { fav ->
                        Icon(
                            if (fav) WgIcons.BmOn else WgIcons.Bm,
                            stringResource(if (fav) R.string.cd_unfavorite else R.string.cd_favorite),
                            tint = if (fav) cs.primary else cs.onSurface,
                        )
                    }
                }
            }
        }
        // « Ajoutée à votre collection · +10 XP » + éclats de feuilles
        AnimatedVisibility(
            visible = isNew,
            enter = scaleIn(tween(550, easing = Motion.Emphasized), initialScale = .6f) +
                slideInVertically(tween(550, easing = Motion.Emphasized)) { it / 2 } + fadeIn(),
            exit = fadeOut(tween(300)) + slideOutVertically(tween(300)) { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                LeafBurst(Modifier.size(220.dp))
                Row(
                    Modifier.background(cs.primary, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(WgIcons.Leaf, null, Modifier.size(18.dp), tint = cs.onPrimary)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.new_in_collection), color = cs.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Head(p: PlantItem) {
    val cs = MaterialTheme.colorScheme
    val wg = WgTheme.colors
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp)) {
        // Signature 2 : nom et nom scientifique recomposés lettre par lettre (une fois par entrée).
        ScatterText(p.name, style = MaterialTheme.typography.headlineMedium, color = cs.onSurface, delayMs = 160L, spreadDp = 38f)
        Row(Modifier.padding(top = 4.dp)) {
            ScatterText(
                p.plante.nomScientifique.orEmpty(), style = ScientificStyle.copy(fontSize = 16.sp), color = cs.onSurface,
                delayMs = 240L, spreadDp = 26f,
            )
            p.plante.auteur?.takeIf { it.isNotBlank() }?.let {
                Text(" $it", style = ScientificStyle.copy(fontSize = 16.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Normal), color = cs.onSurfaceVariant)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 10.dp),
        ) {
            p.plante.famille?.takeIf { it.isNotBlank() }?.let { Pill(it, cs.surfaceContainerHigh, cs.onSurfaceVariant, icon = WgIcons.Leaf) }
            if (p.favorite) Pill(stringResource(R.string.badge_favorite), cs.primaryContainer, cs.onPrimaryContainer, icon = WgIcons.BmOn)
            if (p.flags.rare) Pill(stringResource(R.string.filter_rare), wg.warnBg, wg.warnFg, icon = WgIcons.Star)
            if (p.flags.toxique) Pill(stringResource(R.string.filter_toxic), cs.errorContainer, cs.onErrorContainer, icon = WgIcons.Warn)
        }
    }
}

@Composable
internal fun CircleLetters(text: String) {
    Box(
        Modifier.size(36.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}
