package app.slabless.ui.navigation

import app.slabless.ui.components.showUndo
import app.slabless.ui.trade.TradeSheetScreen
import app.slabless.ui.value.ValueScreen
import app.slabless.ui.sets.SetPageScreen
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import app.slabless.ui.binders.BinderCoverScreen
import app.slabless.ui.components.LocalBottomBarSpace
import app.slabless.ui.sets.SetsScreen
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slabless.ui.binders.ManageBindersScreen
import app.slabless.ui.cardpage.CardPageScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.slabless.theme.SlablessTheme
import app.slabless.ui.collection.CollectionScreen
import app.slabless.ui.grades.GradesScreen
import app.slabless.ui.grades.PhotoCheckScreen
import app.slabless.ui.grades.LinkCardScreen
import app.slabless.ui.grades.PreGradeAnalysingScreen
import app.slabless.ui.grades.PreGradeFlowScreen
import app.slabless.ui.grades.AddFlawScreen
import app.slabless.ui.grades.PreGradeAdjustScreen
import app.slabless.ui.grades.PreGradeResultScreen
import app.slabless.ui.home.HomeScreen
import app.slabless.ui.pending.PendingScanScreen
import app.slabless.ui.scan.ScanReviewScreen
import app.slabless.ui.scan.ScanScreen
import app.slabless.ui.components.LocalHaptics
import app.slabless.ui.components.rememberHaptics
import androidx.compose.runtime.CompositionLocalProvider
import app.slabless.ui.search.SearchScreen
import app.slabless.ui.settings.SettingsScreen
import app.slabless.ui.settings.RememberedSpotsScreen
import androidx.compose.runtime.getValue

/** Top-level layout: the bottom bar plus a NavHost that swaps the screen above it. */
@Composable
fun SlablessAppShell(
    navController: NavHostController = rememberNavController(),
    shellViewModel: ShellViewModel = hiltViewModel(),
    /** A pre-grade to open (from a tapped notification); [onOpenedPreGrade] once navigated. */
    openPreGrade: Long? = null,
    onOpenedPreGrade: () -> Unit = {},
) {
    LaunchedEffect(openPreGrade) {
        val id = openPreGrade ?: return@LaunchedEffect
        navController.navigate(PreGradeAnalysingRoute(id)) { launchSingleTop = true }
        onOpenedPreGrade()
    }
    val snackbar = remember { SnackbarHostState() }
    val removed by shellViewModel.removed.collectAsStateWithLifecycle()
    // A copy removed on the detail screen: offer Undo wherever the user lands.
    LaunchedEffect(removed) {
        val copy = removed ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showUndo("Removed ${copy.cardName}")
        if (result == SnackbarResult.ActionPerformed) shellViewModel.undo(copy) else shellViewModel.dismiss(copy)
    }

    LaunchedEffect(shellViewModel) {
        shellViewModel.messages.collect { message ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(message)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    // Full-screen flows (camera) hide the bottom bar; the four tabs and the Collection pages it leads to show it.
    val showBar = backStackEntry?.destination?.let { dest ->
        TopLevelDestination.entries.any { dest.hasRoute(it.route::class) } ||
            dest.hasRoute(SetsRoute::class) || dest.hasRoute(ManageBindersRoute::class)
    } ?: true
    val hazeState = rememberHazeState()

    val vibration by shellViewModel.vibration.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalHaptics provides rememberHaptics(vibration)) {
    // The bar floats over the screens (approved mockup, Dec 2026): Scaffold's padding still keeps screens clear of the
    // status bar and of Android's navigation area, but under the bar the screen runs on to the bottom edge and each
    // scrolling screen leaves LocalBottomBarSpace free at the end of its list.
    var systemNavigation by remember { mutableStateOf(0.dp) }
    val barSpace = if (showBar) FloatingBar.space(systemNavigation) else 0.dp
    Scaffold(
        containerColor = SlablessTheme.colors.background,
        snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (showBar) barSpace - systemNavigation else 0.dp)) },
    ) { padding ->
        systemNavigation = padding.calculateBottomPadding()
        Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBottomBarSpace provides barSpace) {
        NavHost(
            navController,
            startDestination = HomeRoute,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(SlablessTheme.colors.background)
                .padding(top = padding.calculateTopPadding(), bottom = if (showBar) 0.dp else systemNavigation),
        ) {
            composable<HomeRoute> {
                HomeScreen(
                    onSearch = { navController.navigate(SearchRoute()) },
                    onScan = { navController.navigate(ScanRoute) },
                    onPreGrade = { navController.navigate(PreGradeFlowRoute()) },
                    onSeeAll = { navController.navigateTopLevel(TopLevelDestination.COLLECTION) },
                    onOpenGrades = { navController.navigateTopLevel(TopLevelDestination.GRADES) },
                    onOpenValue = { navController.navigate(ValueRoute) },
                    onOpenCard = { id -> navController.navigate(CardPageRoute(id)) },
                    onOpenPreGrade = { id, inProgress ->
                        navController.navigate(if (inProgress) PreGradeAnalysingRoute(id) else PreGradeResultRoute(id))
                    },
                )
            }
            composable<CollectionRoute> {
                CollectionScreen(
                    onScan = { navController.navigate(ScanRoute) },
                    onSearch = { navController.navigate(SearchRoute()) },
                    onOpenPending = { id -> navController.navigate(PendingScanRoute(id)) },
                    onOpenCard = { id -> navController.navigate(CardPageRoute(id)) },
                    onManageBinders = { navController.navigate(ManageBindersRoute) },
                    onOpenSets = { binderId, unsorted -> navController.navigate(SetsRoute(binderId, unsorted)) },
                    onOpenTrade = { navController.navigate(TradeSheetRoute) },
                )
            }
            composable<SetsRoute> { entry ->
                val route = entry.toRoute<SetsRoute>()
                SetsScreen(
                    binderId = route.binderId,
                    unsorted = route.unsorted,
                    onBack = { navController.popBackStack() },
                    onManageBinders = { navController.navigate(ManageBindersRoute) },
                    onOpenSet = { id -> navController.navigate(SetPageRoute(id)) },
                )
            }
            composable<GradesRoute> {
                GradesScreen(
                    onNew = { navController.navigate(PreGradeFlowRoute()) },
                    onOpen = { id -> navController.navigate(PreGradeResultRoute(id)) },
                    onOpenAnalysis = { id -> navController.navigate(PreGradeAnalysingRoute(id)) },
                    onPhotoCheck = { navController.navigate(PhotoCheckRoute()) },
                )
            }
            composable<PhotoCheckRoute> {
                PhotoCheckScreen(
                    onClose = { navController.popBackStack() },
                    // like the video flow: Back from the result goes to Grades, not to the photo picker
                    onDone = { id -> navController.navigate(PreGradeResultRoute(id)) { popUpTo<PhotoCheckRoute> { inclusive = true } } },
                )
            }
            composable<PreGradeFlowRoute> { entry ->
                val cardId = entry.toRoute<PreGradeFlowRoute>().cardId
                PreGradeFlowScreen(
                    onClose = { navController.popBackStack() },
                    // the camera is swapped for the photo check (Back from it returns to where the pre-grade started)
                    onPhotos = { navController.navigate(PhotoCheckRoute(cardId)) { popUpTo<PreGradeFlowRoute> { inclusive = true } } },
                    // Replace the recording flow with its result (or its background analysis), so Back
                    // doesn't return to the camera.
                    onDone = { id, analysing ->
                        if (analysing) {
                            navController.navigate(PreGradeAnalysingRoute(id)) { popUpTo<PreGradeFlowRoute> { inclusive = true } }
                        } else {
                            navController.navigate(PreGradeResultRoute(id)) { popUpTo<PreGradeFlowRoute> { inclusive = true } }
                        }
                    },
                )
            }
            composable<PreGradeAnalysingRoute> {
                PreGradeAnalysingScreen(
                    onDone = { navController.leaveAnalysis() },
                    onResult = { id ->
                        navController.navigate(PreGradeResultRoute(id)) { popUpTo<PreGradeAnalysingRoute> { inclusive = true } }
                    },
                    onDeleted = { navController.popBackStack() },
                )
            }
            composable<PreGradeResultRoute> { entry ->
                val id = entry.toRoute<PreGradeResultRoute>().id
                PreGradeResultScreen(
                    onClose = { navController.popBackStack() },
                    onAdjust = { back -> navController.navigate(PreGradeAdjustRoute(id, back)) },
                    onAddFlaw = { navController.navigate(PreGradeAddFlawRoute(id)) },
                    onFindCard = { query -> navController.navigate(LinkCardRoute(id, query)) },
                    onOpenCard = { cardId -> navController.navigate(CardPageRoute(cardId)) },
                    onVideoCheck = { cardId -> navController.navigate(PreGradeFlowRoute(cardId)) },
                )
            }
            composable<LinkCardRoute> { LinkCardScreen(onClose = { navController.popBackStack() }) }
            composable<PreGradeAddFlawRoute> { AddFlawScreen(onClose = { navController.popBackStack() }) }
            composable<PreGradeAdjustRoute> { PreGradeAdjustScreen(onClose = { navController.popBackStack() }) }
            composable<SettingsRoute> { SettingsScreen(onRememberedSpots = { navController.navigate(RememberedSpotsRoute) }) }
            composable<RememberedSpotsRoute> { RememberedSpotsScreen(onBack = { navController.popBackStack() }) }
            composable<ScanRoute> {
                ScanScreen(
                    onBack = { navController.popBackStack() },
                    onTypeIt = { navController.navigate(SearchRoute()) },
                    onSearch = { query -> navController.navigate(SearchRoute(query)) },
                    onReview = { navController.navigate(ScanReviewRoute) },
                )
            }
            composable<ScanReviewRoute> {
                ScanReviewScreen(
                    onBack = { navController.popBackStack() },
                    onSearch = { query -> navController.navigate(SearchRoute(query)) },
                    // Added: leave the scan screens and go back to where scanning started.
                    onDone = { navController.popBackStack<ScanRoute>(inclusive = true) },
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCard = { id -> navController.navigate(CardPageRoute(id)) },
                )
            }
            composable<PendingScanRoute> { PendingScanScreen(onClose = { navController.popBackStack() }) }
            composable<CardPageRoute> { entry ->
                val cardId = entry.toRoute<CardPageRoute>().cardId
                CardPageScreen(
                    onClose = { navController.popBackStack() },
                    onOpenPreGrade = { id, inProgress ->
                        navController.navigate(if (inProgress) PreGradeAnalysingRoute(id) else PreGradeResultRoute(id))
                    },
                    onPreGrade = { navController.navigate(PreGradeFlowRoute(cardId)) },
                    onOpenSet = { setId -> navController.navigate(SetPageRoute(setId)) },
                )
            }
            composable<ValueRoute> {
                ValueScreen(onBack = { navController.popBackStack() }, onOpenCard = { id -> navController.navigate(CardPageRoute(id)) })
            }
            composable<SetPageRoute> {
                SetPageScreen(onBack = { navController.popBackStack() }, onOpenCard = { id -> navController.navigate(CardPageRoute(id)) })
            }
            composable<ManageBindersRoute> {
                ManageBindersScreen(
                    onBack = { navController.popBackStack() },
                    onChooseCover = { id -> navController.navigate(BinderCoverRoute(id)) },
                )
            }
            composable<BinderCoverRoute> { BinderCoverScreen(onClose = { navController.popBackStack() }) }
            composable<TradeSheetRoute> {
                TradeSheetScreen(
                    onBack = { navController.popBackStack() },
                    onFindCard = { navController.navigate(SearchRoute(forTrade = true)) },
                )
            }
        }
        }
        if (showBar) {
            val current = backStackEntry?.destination
            FloatingNavBar(
                isSelected = { destination ->
                    current?.hierarchy?.any { it.hasRoute(destination.route::class) } == true ||
                        // the Collection pages it leads to keep Collection lit
                        (destination == TopLevelDestination.COLLECTION && (current?.hasRoute(SetsRoute::class) == true || current?.hasRoute(ManageBindersRoute::class) == true))
                },
                onSelect = { navController.navigateTopLevel(it) },
                hazeState = hazeState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = FloatingBar.SideMargin, end = FloatingBar.SideMargin, bottom = systemNavigation + FloatingBar.BottomMargin),
            )
        }
        }
    }
    }
}

/**
 * Standard bottom-nav behaviour: one copy of each tab on the back stack, tab state saved
 * and restored, and Back from any tab returns to Home.
 */
/**
 * Done / Close on the analysing screen: on to Grades, where the analysis shows as a row. The screen is closed first.
 * Switching tabs alone saves the tab's screens and puts them back: started from the Grades tab, the analysing screen
 * was one of them, so Done saved it and brought it straight back and seemed to do nothing (owner, Dec 2026).
 */
internal fun NavHostController.leaveAnalysis() {
    popBackStack<PreGradeAnalysingRoute>(inclusive = true)
    navigateTopLevel(TopLevelDestination.GRADES)
}

fun NavHostController.navigateTopLevel(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
