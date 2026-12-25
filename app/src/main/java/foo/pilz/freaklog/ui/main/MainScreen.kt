/*
 * Copyright (c) 2022-2023. Isaak Hanimann.
 * This file is part of PsychonautWiki Journal.
 *
 * PsychonautWiki Journal is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * PsychonautWiki Journal is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with PsychonautWiki Journal.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.material3.Icon
import androidx.compose.material3.ShortNavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import foo.pilz.freaklog.ui.main.navigation.JournalTopLevelRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddIngestionRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.ExperienceRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.WrappedRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.journalGraph
import foo.pilz.freaklog.ui.main.navigation.graphs.saferGraph
import foo.pilz.freaklog.ui.main.navigation.graphs.searchGraph
import foo.pilz.freaklog.ui.main.navigation.graphs.settingsGraph
import foo.pilz.freaklog.ui.main.navigation.graphs.statsGraph
import foo.pilz.freaklog.ui.main.navigation.navEnterTransition
import foo.pilz.freaklog.ui.main.navigation.navExitTransition
import foo.pilz.freaklog.ui.main.navigation.navPopEnterTransition
import foo.pilz.freaklog.ui.main.navigation.navPopExitTransition
import foo.pilz.freaklog.ui.main.navigation.topLevelRoutes
import foo.pilz.freaklog.ui.tabs.journal.experience.teamsskin.TeamsChatSkin
import foo.pilz.freaklog.ui.tabs.journal.experience.teamsskin.TeamsSkinPayload
import foo.pilz.freaklog.ui.tabs.journal.outlookskin.OutlookInboxSkin
import foo.pilz.freaklog.ui.tabs.journal.outlookskin.OutlookSkinPayload
import foo.pilz.freaklog.ui.tabs.settings.funny.UltraFunSkinHostViewModel
import foo.pilz.freaklog.ui.tabs.stats.excelskin.ExcelSkinPayload
import foo.pilz.freaklog.ui.tabs.stats.excelskin.ExcelStatsSkin
import foo.pilz.freaklog.ui.utils.HapticFeedbackProvider
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.rememberHaptic

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongMethod")
@Composable
fun MainScreen(
    viewModel: MainScreenViewModel = hiltViewModel(),
    shouldNavigateToAddIngestion: Boolean = false,
    onAddIngestionNavigated: () -> Unit = {},
    shouldNavigateToJournalScreen: Boolean = false,
    onJournalScreenNavigated: () -> Unit = {},
    shouldNavigateToExperienceId: Int? = null,
    onExperienceNavigated: () -> Unit = {},
) {
  val isAccepted = viewModel.isAcceptedFlow.collectAsStateWithLifecycle().value ?: return
  if (isAccepted) {
    val navController = rememberNavController()
    val isHapticEnabled = viewModel.isHapticFeedbackEnabledFlow.collectAsStateWithLifecycle().value

    // Handle navigation to Add Ingestion when triggered from widget
    // The guard condition prevents re-execution when state is reset to false
    LaunchedEffect(shouldNavigateToAddIngestion) {
      if (shouldNavigateToAddIngestion) {
        navController.navigate(AddIngestionRoute()) {
          popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
          }
          launchSingleTop = true
        }
        onAddIngestionNavigated()
      }
    }

    LaunchedEffect(shouldNavigateToJournalScreen) {
      if (shouldNavigateToJournalScreen) {
        navController.navigate(JournalTopLevelRoute) {
          popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
          }
          launchSingleTop = true
        }
        onJournalScreenNavigated()
      }
    }

    LaunchedEffect(shouldNavigateToExperienceId) {
      if (shouldNavigateToExperienceId != null) {
        navController.navigate(ExperienceRoute(shouldNavigateToExperienceId)) {
          popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
          }
          launchSingleTop = true
        }
        onExperienceNavigated()
      }
    }

    val hideSafer = viewModel.activateSaferFlow.collectAsStateWithLifecycle().value
    val hideStats = viewModel.isStatsHiddenFlow.collectAsStateWithLifecycle().value
    val hideDrugs = viewModel.isDrugsHiddenFlow.collectAsStateWithLifecycle().value
    val routes =
        remember(hideSafer, hideStats, hideDrugs) {
          topLevelRoutes(hideSafer, hideStats, hideDrugs)
        }

    HapticFeedbackProvider(isEnabled = isHapticEnabled) {
      // The disguise skins are drawn over the whole app, so everything shares one Box.
      Box(modifier = Modifier.fillMaxSize()) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val performHaptic = rememberHaptic()

        val adaptiveLayout =
            NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfoV2())
        // The keyboard covers a bottom bar, which would still push the screen up by its height:
        // drop it while typing. A side rail stays.
        val isBottomBarUnderKeyboard =
            WindowInsets.isImeVisible &&
                (adaptiveLayout == NavigationSuiteType.ShortNavigationBarCompact ||
                    adaptiveLayout == NavigationSuiteType.ShortNavigationBarMedium ||
                    adaptiveLayout == NavigationSuiteType.NavigationBar)
        val isWrapped = navBackStackEntry?.destination?.hasRoute<WrappedRoute>() == true
        val layoutType =
            if (isBottomBarUnderKeyboard || isWrapped) NavigationSuiteType.None else adaptiveLayout
        NavigationSuiteScaffold(
            layoutType = layoutType,
            navigationSuiteItems = {
              val currentDestination = navBackStackEntry?.destination
              routes.forEach { topLevelRoute ->
                val selected =
                    currentDestination?.hierarchy?.any {
                      it.hasRoute(topLevelRoute.route::class)
                    } == true
                item(
                    icon = {
                      Icon(
                          if (selected) topLevelRoute.filledIcon else topLevelRoute.outlinedIcon,
                          contentDescription = null, // the label below already names the tab
                      )
                    },
                    label = { Text(topLevelRoute.name) },
                    selected = selected,
                    onClick = {
                      performHaptic(HapticType.CLICK)
                      if (selected) {
                        // Back to the tab's first screen; a no-op when already there. Popping
                        // blindly at the root would leave the tab and show Journal.
                        // The tab's graph is the one directly under the root graph; nested flows
                        // (e.g. adding an ingestion) are closed as well.
                        val tabGraph =
                            currentDestination.hierarchy.firstOrNull {
                              it.parent?.id == navController.graph.id
                            } as? NavGraph
                        tabGraph?.let {
                          navController.popBackStack(it.startDestinationId, inclusive = false)
                        }
                      } else {
                        navController.navigate(topLevelRoute.route) {
                          // Pop up to the start destination of the graph to
                          // avoid building up a large stack of destinations
                          // on the back stack as users select items
                          popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                          }
                          // Avoid multiple copies of the same destination when
                          // reselecting the same item
                          launchSingleTop = true
                          // Restore state when reselecting a previously selected item
                          restoreState = true
                        }
                      }
                    },
                )
              }
            },
        ) {
          NavHost(
              navController,
              modifier = Modifier.consumeWindowInsets(insetsCoveredByNavigation(layoutType)),
              startDestination = JournalTopLevelRoute,
              enterTransition = { navEnterTransition() },
              exitTransition = { navExitTransition() },
              popEnterTransition = { navPopEnterTransition() },
              popExitTransition = { navPopExitTransition() },
              // Navigation Compose 2.10 defaults predictivePopExitTransition to scaleOut(0.7f);
              // reuse the regular pop transitions so gesture back slides/fades instead of zooming
              // out.
              predictivePopEnterTransition = { _ -> navPopEnterTransition() },
              predictivePopExitTransition = { _ -> navPopExitTransition() },
          ) {
            journalGraph(navController)
            statsGraph(navController)
            searchGraph(navController)
            saferGraph(navController)
            settingsGraph(navController)
          }
        }
        UltraFunSkinOverlay(navController = navController)
      }
    }
  } else {
    AcceptConditionsScreen(onTapAccept = viewModel::accept)
  }
}

/**
 * This [NavigationSuiteScaffold] overload only consumes the insets of the older bar and rail types,
 * so with the short bar every screen would pad for the gesture bar a second time.
 */
@Composable
private fun insetsCoveredByNavigation(layoutType: NavigationSuiteType): WindowInsets =
    when (layoutType) {
      NavigationSuiteType.ShortNavigationBarCompact,
      NavigationSuiteType.ShortNavigationBarMedium ->
          ShortNavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)
      NavigationSuiteType.WideNavigationRailCollapsed,
      NavigationSuiteType.WideNavigationRailExpanded ->
          WideNavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
      else -> WindowInsets()
    }

@Composable
private fun UltraFunSkinOverlay(navController: NavHostController) {
  val skinHostViewModel: UltraFunSkinHostViewModel = hiltViewModel()
  val skinController = skinHostViewModel.controller
  when (val skin = skinController.state.collectAsStateWithLifecycle().value) {
    is TeamsSkinPayload ->
        TeamsChatSkin(
            ingestions = skin.ingestions,
            timelineModel = skin.timelineModel,
            timeDisplayOption = skin.timeDisplayOption,
            contactName = skin.contactName,
            onDismiss = skinController::dismiss,
        )
    is ExcelSkinPayload ->
        ExcelStatsSkin(
            statItems = skin.statItems,
            fileName = skin.fileName,
            onDismiss = skinController::dismiss,
        )
    is OutlookSkinPayload ->
        OutlookInboxSkin(
            rows = skin.rows,
            onOpenExperience = { experienceId ->
              skinController.dismiss()
              navController.navigate(ExperienceRoute(experienceId))
            },
            onDismiss = skinController::dismiss,
        )
  }
}
