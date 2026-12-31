package com.worldgreen.app.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.worldgreen.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.worldgreen.app.ui.detail.DetailScreen
import com.worldgreen.app.ui.catalogue.CatalogueDetailScreen
import com.worldgreen.app.ui.chimie.LocalOpenCompound
import com.worldgreen.app.ui.chimie.MoleculeRoute
import com.worldgreen.app.ui.chimie.MoleculeScreen
import com.worldgreen.app.ui.catalogue.FamiliesScreen
import com.worldgreen.app.ui.catalogue.FamilyScreen
import com.worldgreen.app.ui.food.FoodDetailScreen
import com.worldgreen.app.ui.viewer3d.Viewer3DScreen
import com.worldgreen.app.ui.guide.GuideScreen
import com.worldgreen.app.ui.home.HomeScreen
import com.worldgreen.app.ui.icons.WgIcons
import com.worldgreen.app.ui.identify.IdentifyScreen
import com.worldgreen.app.ui.map.MapScreen
import com.worldgreen.app.ui.motion.LocalSporeHost
import com.worldgreen.app.ui.motion.SporeHost
import com.worldgreen.app.ui.motion.SporeOverlay
import com.worldgreen.app.ui.profile.ProfileScreen
import com.worldgreen.app.ui.scrollnudge.ScrollNudgeScope
import com.worldgreen.app.ui.theme.Motion
import kotlin.reflect.KClass

/** Clé du SavedStateHandle : onglet de fiche demandé par la vue 3D. */
private const val KEY_3D_TAB = "viewer3d_tab"

private data class TopTab(val route: Any, val klass: KClass<*>, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    TopTab(HomeRoute, HomeRoute::class, R.string.tab_home, WgIcons.Home),
    TopTab(IdentifyRoute, IdentifyRoute::class, R.string.tab_identify, WgIcons.Camera),
    TopTab(MapRoute, MapRoute::class, R.string.tab_map, WgIcons.Map),
    TopTab(ProfileRoute, ProfileRoute::class, R.string.tab_profile, WgIcons.Person),
)

private fun NavBackStackEntry.tabIndex(): Int =
    TABS.indexOfFirst { t -> destination.hierarchy.any { it.hasRoute(t.klass) } }

/**
 * Retour demandé par l'écran [from]. Ignoré si cet écran est déjà parti : un double toucher sur la flèche, ou deux gestes
 * pendant l'animation, retiraient aussi l'écran précédent, jusqu'à laisser l'Accueil vide.
 */
private fun NavHostController.back(from: NavBackStackEntry) {
    if (currentBackStackEntry?.id == from.id && previousBackStackEntry != null) popBackStack()
}

/* Material Motion : « fade through » entre onglets, axe partagé X selon le sens, axe Y pour les écrans plein écran. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabEnter(): EnterTransition {
    val from = initialState.tabIndex(); val to = targetState.tabIndex()
    return if (from >= 0 && to >= 0 && from != to) {
        val dir = if (to > from) 1 else -1
        fadeIn(tween(Motion.MEDIUM, 60, Motion.EmphasizedDecelerate)) +
            slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 12 * dir }
    } else {
        fadeIn(tween(220, 90)) + scaleIn(tween(220, 90), initialScale = .96f)
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.tabExit(): ExitTransition = fadeOut(tween(90))

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun WorldGreenNavHost(
    dark: Boolean,
    onToggleDark: () -> Unit,
    navController: NavHostController = rememberNavController(),
) {
    val backStack by navController.currentBackStackEntryAsState()
    val showBar = backStack?.tabIndex()?.let { it >= 0 } ?: true
    // Signature 7 : spores « ajout à la collection » qui rejoignent l'onglet Profil.
    val spores = remember { SporeHost() }

    // Pilier Chimie : ouverture de l'écran molécule depuis n'importe quelle fiche ou la recherche.
    val openCompound = remember(navController) { { id: Long -> navController.navigate(MoleculeRoute(id)) } }
    // Pilier Médecine traditionnelle : recherche inverse par usage, ouverte depuis la recherche principale.
    val openMedecine = remember(navController) { { q: String -> navController.navigate(MedecineSearchRoute(q)) } }
    val openFilters = remember(navController) { { foods: Boolean, q: String -> navController.navigate(FiltersRoute(foods, q)) } }
    // Carte des localisations connues, ouverte depuis une fiche plante ou aliment.
    val openPlantMap = remember(navController) {
        { m: com.worldgreen.app.ui.map.MapRequest -> navController.navigate(PlantMapRoute(m.scientific, m.food, m.foodVerified)) }
    }
    // Ajout d'une observation partagée, depuis la carte ou une fiche plante.
    val addObservation = remember(navController) {
        { sci: String?, at: Pair<Double, Double>? -> navController.navigate(AddObservationRoute(sci, at?.first?.toString(), at?.second?.toString())) }
    }
    // Signalement d'une plante interdite ou d'une espèce protégée, depuis une fiche, la carte ou l'identification.
    val openReport = remember(navController) {
        { kind: com.worldgreen.app.domain.signalement.ReportKind?, sci: String? -> navController.navigate(ReportRoute(kind?.code, sci)) }
    }
    CompositionLocalProvider(
        com.worldgreen.app.ui.community.LocalAddObservation provides addObservation,
        com.worldgreen.app.ui.signalement.LocalOpenReport provides openReport,
        LocalSporeHost provides spores, LocalOpenCompound provides openCompound,
        com.worldgreen.app.ui.medecine.LocalOpenMedecineSearch provides openMedecine,
        com.worldgreen.app.ui.map.LocalOpenPlantMap provides openPlantMap,
        com.worldgreen.app.ui.filters.LocalOpenFilters provides openFilters,
    ) {
    // Bouton de défilement horizontal : registre des zones + bouton flottant par-dessus tout l'écran.
    ScrollNudgeScope {
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            AnimatedVisibility(
                visible = showBar,
                enter = slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it } + fadeIn(),
                exit = slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it } + fadeOut(),
            ) { WgNavigationBar(navController, backStack, spores) }
        },
    ) { inner ->
        SharedTransitionLayout(Modifier.fillMaxSize().padding(inner)) {
            CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    enterTransition = { tabEnter() },
                    exitTransition = { tabExit() },
                    popEnterTransition = { tabEnter() },
                    popExitTransition = { tabExit() },
                ) {
                    composable<HomeRoute> {
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            HomeScreen(
                                dark, onToggleDark,
                                onOpen = { navController.navigate(DetailRoute(it)) },
                                onOpenFood = { navController.navigate(FoodRoute(it)) },
                                onOpenCatalogue = { navController.navigate(CatalogueRoute(it)) },
                                onOpenFamilies = { navController.navigate(FamiliesRoute) },
                                onOpenReverse = { n, r, l -> navController.navigate(ReverseRoute(n, r, l)) },
                            )
                        }
                    }
                    composable<CatalogueRoute>(
                        enterTransition = { fadeIn(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) },
                        exitTransition = { fadeOut(tween(150, easing = Motion.EmphasizedAccelerate)) },
                        popEnterTransition = { fadeIn(tween(Motion.MEDIUM)) },
                        popExitTransition = {
                            fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) +
                                slideOutHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedAccelerate)) { it / 10 }
                        },
                    ) { entry ->
                        val route = entry.toRoute<CatalogueRoute>()
                        CatalogueDetailScreen(
                            id = route.id,
                            onBack = { navController.back(entry) },
                            onOpenComplete = { navController.navigate(DetailRoute(it)) },
                            onOpenFamily = { fid, name -> navController.navigate(FamilyRoute(fid, name)) },
                            onOpenFood = { navController.navigate(FoodRoute(it)) },
                        )
                    }
                    composable<MedecineSearchRoute> { entry ->
                        com.worldgreen.app.ui.medecine.MedecineSearchScreen(
                            initialQuery = entry.toRoute<MedecineSearchRoute>().query,
                            onBack = { navController.back(entry) },
                            onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                        )
                    }
                    composable<FiltersRoute>(
                        enterTransition = { slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        val route = entry.toRoute<FiltersRoute>()
                        com.worldgreen.app.ui.filters.FiltersScreen(
                            startFoods = route.foods, query = route.query,
                            onBack = { navController.back(entry) },
                            onOpenFood = { navController.navigate(FoodRoute(it)) },
                            onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                            onOpenRich = { navController.navigate(ReverseRoute(nutrient = "fer_mg")) },
                        )
                    }
                    composable<ReverseRoute> { entry ->
                        val route = entry.toRoute<ReverseRoute>()
                        com.worldgreen.app.ui.reverse.ReverseSearchScreen(
                            nutrient = route.nutrient,
                            region = route.region,
                            regionLabel = route.regionLabel,
                            onBack = { navController.back(entry) },
                            onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                        )
                    }
                    composable<FamiliesRoute>(
                        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutHorizontally(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        FamiliesScreen(
                            onBack = { navController.back(entry) },
                            onOpenFamily = { navController.navigate(FamilyRoute(it.id, it.name)) },
                        )
                    }
                    composable<FamilyRoute>(
                        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutHorizontally(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        val route = entry.toRoute<FamilyRoute>()
                        FamilyScreen(
                            id = route.id,
                            name = route.name,
                            onBack = { navController.back(entry) },
                            onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                        )
                    }
                    composable<IdentifyRoute> {
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            IdentifyScreen(
                                dark, onToggleDark,
                                onOpen = { navController.navigate(DetailRoute(it)) },
                                onOpenCatalogue = { navController.navigate(CatalogueRoute(it)) },
                                onOpenFood = { navController.navigate(FoodRoute(it)) },
                            )
                        }
                    }
                    composable<MapRoute> {
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            MapScreen(
                                dark, onToggleDark,
                                onOpenSheet = { navController.navigate(DetailRoute(it)) },
                                onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                                onGuide = { navController.navigate(it) },
                                onEditShared = { navController.navigate(AddObservationRoute(editId = it)) },
                            )
                        }
                    }
                    composable<PlantMapRoute>(
                        enterTransition = { slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        val r = entry.toRoute<PlantMapRoute>()
                        MapScreen(
                            dark, onToggleDark,
                            onOpenSheet = { navController.navigate(DetailRoute(it)) },
                            onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                            onGuide = { navController.navigate(it) },
                            request = remember(r) { com.worldgreen.app.ui.map.MapRequest(r.scientific, r.food, r.foodVerified) },
                            onBack = { navController.back(entry) },
                            onEditShared = { navController.navigate(AddObservationRoute(editId = it)) },
                        )
                    }
                    composable<ProfileRoute> {
                        LaunchedEffect(Unit) { spores.clearBadge() }
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            ProfileScreen(dark, onToggleDark, onOpen = { navController.navigate(DetailRoute(it)) }, onMine = { navController.navigate(MyObservationsRoute) }, onReports = { navController.navigate(MyReportsRoute) })
                        }
                    }
                    composable<AddObservationRoute>(
                        enterTransition = { slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        com.worldgreen.app.ui.community.AddScreen(
                            entry.toRoute<AddObservationRoute>(), dark,
                            onClose = { navController.back(entry) },
                            onFixDraft = { navController.popBackStack(); navController.navigate(AddObservationRoute(draftId = it)) },
                        )
                    }
                    composable<MyObservationsRoute>(
                        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutHorizontally(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        com.worldgreen.app.ui.community.MineScreen(
                            onBack = { navController.back(entry) }, onAdd = { navController.navigate(AddObservationRoute()) },
                            onEdit = { navController.navigate(AddObservationRoute(editId = it)) }, onFixDraft = { navController.navigate(AddObservationRoute(draftId = it)) },
                        )
                    }
                    composable<ReportRoute>(
                        enterTransition = { slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        com.worldgreen.app.ui.signalement.ReportScreen(
                            entry.toRoute<ReportRoute>(), dark,
                            onClose = { navController.back(entry) },
                            onMine = { navController.back(entry); navController.navigate(MyReportsRoute) { launchSingleTop = true } },
                        )
                    }
                    composable<MyReportsRoute>(
                        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutHorizontally(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        com.worldgreen.app.ui.signalement.MyReportsScreen(
                            onBack = { navController.back(entry) }, onNew = { navController.navigate(ReportRoute()) },
                            onDraft = { navController.navigate(ReportRoute(draftId = it)) }, onAdmin = { navController.navigate(ReportAdminRoute) },
                        )
                    }
                    composable<ReportAdminRoute>(
                        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutHorizontally(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry -> com.worldgreen.app.ui.signalement.ReportAdminScreen(dark) { navController.back(entry) } }
                    composable<DetailRoute>(
                        // La photo fait la « transformation de conteneur » (élément partagé) ; le reste glisse légèrement.
                        enterTransition = { fadeIn(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) },
                        exitTransition = { fadeOut(tween(150, easing = Motion.EmphasizedAccelerate)) },
                        popEnterTransition = { fadeIn(tween(Motion.MEDIUM)) },
                        popExitTransition = {
                            fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) +
                                slideOutHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedAccelerate)) { it / 10 }
                        },
                    ) { entry ->
                        val route = entry.toRoute<DetailRoute>()
                        // Onglet demandé par la vue 3D (« Voir dans la fiche »), transmis au retour.
                        val pendingTab by entry.savedStateHandle.getStateFlow<String?>(KEY_3D_TAB, null).collectAsStateWithLifecycle()
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            DetailScreen(
                                id = route.id,
                                onBack = { navController.back(entry) },
                                onOpenFood = { navController.navigate(FoodRoute(it)) },
                                onOpen3D = { navController.navigate(Viewer3DRoute(route.id)) },
                                pendingTab = pendingTab,
                                onTabConsumed = { entry.savedStateHandle[KEY_3D_TAB] = null },
                            )
                        }
                    }
                    composable<FoodRoute>(
                        enterTransition = { fadeIn(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) },
                        exitTransition = { fadeOut(tween(150, easing = Motion.EmphasizedAccelerate)) },
                        popEnterTransition = { fadeIn(tween(Motion.MEDIUM)) },
                        popExitTransition = {
                            fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) +
                                slideOutHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedAccelerate)) { it / 10 }
                        },
                    ) { entry ->
                        val route = entry.toRoute<FoodRoute>()
                        CompositionLocalProvider(LocalNavAnimatedVisibilityScope provides this) {
                            FoodDetailScreen(
                                id = route.id,
                                onBack = { navController.back(entry) },
                                onOpenPlant = { navController.navigate(DetailRoute(it)) },
                                onOpenFood = { navController.navigate(FoodRoute(it)) },
                            )
                        }
                    }
                    composable<Viewer3DRoute>(
                        enterTransition = { fadeIn(tween(Motion.MEDIUM)) + scaleIn(tween(Motion.MEDIUM, easing = Motion.Emphasized), initialScale = .94f) },
                        popExitTransition = { fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) },
                    ) { entry ->
                        val route = entry.toRoute<Viewer3DRoute>()
                        // Ne dépile qu'une fois, même si la page envoie plusieurs messages.
                        val leave: () -> Unit = {
                            if (navController.currentBackStackEntry?.id == entry.id) navController.popBackStack()
                        }
                        Viewer3DScreen(
                            plantId = route.plantId,
                            dark = dark,
                            onClose = leave,
                            onGotoTab = { tab ->
                                if (navController.currentBackStackEntry?.id == entry.id) {
                                    navController.previousBackStackEntry?.savedStateHandle?.set(KEY_3D_TAB, tab)
                                    navController.popBackStack()
                                }
                            },
                        )
                    }
                    composable<MoleculeRoute>(
                        enterTransition = { slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 10 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutHorizontally(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 10 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        MoleculeScreen(
                            id = entry.toRoute<MoleculeRoute>().id,
                            onBack = { navController.back(entry) },
                            onOpenSpecies = { navController.navigate(CatalogueRoute(it)) },
                        )
                    }
                    composable<GuideRoute>(
                        enterTransition = { slideInVertically(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecelerate)) { it / 8 } + fadeIn(tween(Motion.SHORT)) },
                        popExitTransition = { slideOutVertically(tween(Motion.SHORT, easing = Motion.EmphasizedAccelerate)) { it / 8 } + fadeOut(tween(Motion.SHORT)) },
                    ) { entry ->
                        GuideScreen(route = entry.toRoute<GuideRoute>(), onClose = { navController.back(entry) })
                    }
                }
            }
        }
    }
    SporeOverlay(spores, barVisible = showBar, profileIcon = WgIcons.Person, modifier = Modifier.fillMaxSize())
    }
    }
    }
}

@Composable
private fun WgNavigationBar(navController: NavHostController, backStack: NavBackStackEntry?, spores: SporeHost) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        TABS.forEach { tab ->
            val selected = backStack?.destination?.hierarchy?.any { it.hasRoute(tab.klass) } == true
            NavigationBarItem(
                selected = selected,
                onClick = {
                    navController.navigate(tab.route) {
                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = {
                    if (tab.route == ProfileRoute) {
                        // Pastille des ajouts récents + rebond quand les spores arrivent.
                        val count = spores.badge
                        BadgedBox(
                            badge = { if (count > 0) Badge { Text(count.toString()) } },
                            modifier = Modifier
                                .onGloballyPositioned { spores.profileCenter = it.boundsInRoot().center }
                                .graphicsLayer {
                                    val b = spores.bump.floatValue.coerceIn(.6f, 1.8f)
                                    scaleX = b; scaleY = b
                                },
                        ) { Icon(tab.icon, contentDescription = null) }
                    } else {
                        Icon(tab.icon, contentDescription = null)
                    }
                },
                label = { Text(stringResource(tab.label)) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                ),
            )
        }
    }
}
