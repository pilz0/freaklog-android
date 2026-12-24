/*
 * Copyright (c) 2022. Isaak Hanimann.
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

package foo.pilz.freaklog.ui.main.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import foo.pilz.freaklog.ui.main.navigation.graphs.AddCustomSubstanceRouteOnSearchGraph
import foo.pilz.freaklog.ui.main.navigation.graphs.AddCustomSubstanceRouteOnSettingsGraph
import foo.pilz.freaklog.ui.main.navigation.graphs.AddCustomUnitsParentRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddIngestionRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddIntakeLimitParentRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddRatingRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddSprayRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddSubstanceGroupRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AddTimedNoteRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.AiProfileEditorRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.CustomDurationEditorRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.CustomDurationRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.EditReminderRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.RecordBloodPressureRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.RecordHeartRateRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.TimelineScreenRoute
import foo.pilz.freaklog.ui.main.navigation.graphs.WebhookEditorRoute

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val expressiveMotionScheme = MotionScheme.expressive()

private val topLevelRouteClasses =
    listOf(
        StatsTopLevelRoute::class,
        JournalTopLevelRoute::class,
        DrugsTopLevelRoute::class,
        SaferUseTopLevelRoute::class,
        SettingsTopLevelRoute::class,
    )

private val modalGraphRouteClasses =
    listOf(
        AddIngestionRoute::class,
        AddCustomUnitsParentRoute::class,
        AddIntakeLimitParentRoute::class,
    )

private val standaloneModalRouteClasses =
    listOf(
        AddCustomSubstanceRouteOnSettingsGraph::class,
        AddCustomSubstanceRouteOnSearchGraph::class,
        AddSubstanceGroupRoute::class,
        AddRatingRoute::class,
        AddTimedNoteRoute::class,
        RecordBloodPressureRoute::class,
        RecordHeartRateRoute::class,
        TimelineScreenRoute::class,
        AddSprayRoute::class,
        EditReminderRoute::class,
        WebhookEditorRoute::class,
        AiProfileEditorRoute::class,
    )

inline fun <reified T : Any> NavGraphBuilder.composableWithTransitions(
    noinline content: @Composable (AnimatedVisibilityScope.(NavBackStackEntry) -> Unit)
) {
  composable<T>(
      exitTransition = { navExitTransition() },
      popEnterTransition = { navPopEnterTransition() },
      enterTransition = { navEnterTransition() },
      popExitTransition = { navPopExitTransition() },
      content = content,
  )
}

/** Enter transition for forward navigation within or across tabs using M3E expressive springs. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun AnimatedContentTransitionScope<NavBackStackEntry>.navEnterTransition(): EnterTransition {
  val motion = expressiveMotionScheme
  return when {
    isChangingTab() -> {
      fadeIn(animationSpec = motion.defaultEffectsSpec()) +
          scaleIn(
              initialScale = 0.96f,
              animationSpec = motion.defaultSpatialSpec(),
          )
    }
    isSharedElementTransition() -> {
      fadeIn(animationSpec = motion.defaultEffectsSpec())
    }
    isEnteringModal() -> {
      slideIntoContainer(
          towards = AnimatedContentTransitionScope.SlideDirection.Up,
          animationSpec = motion.defaultSpatialSpec(),
          initialOffset = { (it * 0.08f).toInt() },
      ) +
          scaleIn(
              initialScale = 0.94f,
              animationSpec = motion.defaultSpatialSpec(),
          ) +
          fadeIn(animationSpec = motion.defaultEffectsSpec())
    }
    else -> {
      slideIntoContainer(
          towards = AnimatedContentTransitionScope.SlideDirection.Start,
          animationSpec = motion.defaultSpatialSpec(),
          initialOffset = { (it * 0.15f).toInt() },
      ) +
          scaleIn(
              initialScale = 0.96f,
              animationSpec = motion.defaultSpatialSpec(),
          ) +
          fadeIn(animationSpec = motion.defaultEffectsSpec())
    }
  }
}

/** Exit transition for forward navigation within or across tabs using M3E expressive springs. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun AnimatedContentTransitionScope<NavBackStackEntry>.navExitTransition(): ExitTransition {
  val motion = expressiveMotionScheme
  return when {
    isChangingTab() -> {
      fadeOut(animationSpec = motion.fastEffectsSpec()) +
          scaleOut(
              targetScale = 0.96f,
              animationSpec = motion.defaultSpatialSpec(),
          )
    }
    isSharedElementTransition() -> {
      fadeOut(animationSpec = motion.fastEffectsSpec())
    }
    isEnteringModal() -> {
      scaleOut(
          targetScale = 0.95f,
          animationSpec = motion.defaultSpatialSpec(),
      ) + fadeOut(animationSpec = motion.fastEffectsSpec())
    }
    else -> {
      slideOutOfContainer(
          towards = AnimatedContentTransitionScope.SlideDirection.Start,
          animationSpec = motion.defaultSpatialSpec(),
          targetOffset = { (it * 0.10f).toInt() },
      ) +
          scaleOut(
              targetScale = 0.94f,
              animationSpec = motion.defaultSpatialSpec(),
          ) +
          fadeOut(animationSpec = motion.fastEffectsSpec())
    }
  }
}

/** Enter transition when popping a destination (button or predictive back gesture). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun AnimatedContentTransitionScope<NavBackStackEntry>.navPopEnterTransition(): EnterTransition {
  val motion = expressiveMotionScheme
  return when {
    isChangingTab() -> {
      fadeIn(animationSpec = motion.defaultEffectsSpec()) +
          scaleIn(
              initialScale = 0.96f,
              animationSpec = motion.defaultSpatialSpec(),
          )
    }
    isSharedElementTransition() -> {
      fadeIn(animationSpec = motion.defaultEffectsSpec())
    }
    isExitingModal() -> {
      scaleIn(
          initialScale = 0.95f,
          animationSpec = motion.defaultSpatialSpec(),
      ) + fadeIn(animationSpec = motion.defaultEffectsSpec())
    }
    else -> {
      slideIntoContainer(
          towards = AnimatedContentTransitionScope.SlideDirection.End,
          animationSpec = motion.defaultSpatialSpec(),
          initialOffset = { (it * 0.10f).toInt() },
      ) +
          scaleIn(
              initialScale = 0.94f,
              animationSpec = motion.defaultSpatialSpec(),
          ) +
          fadeIn(animationSpec = motion.defaultEffectsSpec())
    }
  }
}

/** Exit transition when popping a destination (button or predictive back gesture). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun AnimatedContentTransitionScope<NavBackStackEntry>.navPopExitTransition(): ExitTransition {
  val motion = expressiveMotionScheme
  return when {
    isChangingTab() -> {
      fadeOut(animationSpec = motion.fastEffectsSpec()) +
          scaleOut(
              targetScale = 0.96f,
              animationSpec = motion.defaultSpatialSpec(),
          )
    }
    isSharedElementTransition() -> {
      fadeOut(animationSpec = motion.fastEffectsSpec())
    }
    isExitingModal() -> {
      slideOutOfContainer(
          towards = AnimatedContentTransitionScope.SlideDirection.Down,
          animationSpec = motion.defaultSpatialSpec(),
          targetOffset = { (it * 0.08f).toInt() },
      ) +
          scaleOut(
              targetScale = 0.94f,
              animationSpec = motion.defaultSpatialSpec(),
          ) +
          fadeOut(animationSpec = motion.fastEffectsSpec())
    }
    else -> {
      slideOutOfContainer(
          towards = AnimatedContentTransitionScope.SlideDirection.End,
          animationSpec = motion.defaultSpatialSpec(),
          targetOffset = { (it * 0.15f).toInt() },
      ) +
          scaleOut(
              targetScale = 0.92f,
              animationSpec = motion.defaultSpatialSpec(),
          ) +
          fadeOut(animationSpec = motion.fastEffectsSpec())
    }
  }
}

fun AnimatedContentTransitionScope<NavBackStackEntry>.isChangingTab(): Boolean {
  val initialTopLevel =
      initialState.destination.hierarchy.firstOrNull { navDestination ->
        topLevelRouteClasses.any { navDestination.hasRoute(it) }
      }
  val targetTopLevel =
      targetState.destination.hierarchy.firstOrNull { navDestination ->
        topLevelRouteClasses.any { navDestination.hasRoute(it) }
      }
  return initialTopLevel != targetTopLevel
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isSharedElementTransition(): Boolean {
  val initialIsDuration =
      initialState.destination.hasRoute(CustomDurationRoute::class) ||
          initialState.destination.hasRoute(CustomDurationEditorRoute::class)
  val targetIsDuration =
      targetState.destination.hasRoute(CustomDurationRoute::class) ||
          targetState.destination.hasRoute(CustomDurationEditorRoute::class)
  return initialIsDuration && targetIsDuration
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isEnteringModal(): Boolean {
  val enteringModalGraph = modalGraphRouteClasses.any { graphClass ->
    targetState.destination.hierarchy.any { it.hasRoute(graphClass) } &&
        initialState.destination.hierarchy.none { it.hasRoute(graphClass) }
  }
  if (enteringModalGraph) return true

  return standaloneModalRouteClasses.any { targetState.destination.hasRoute(it) } &&
      standaloneModalRouteClasses.none { initialState.destination.hasRoute(it) }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.isExitingModal(): Boolean {
  val exitingModalGraph = modalGraphRouteClasses.any { graphClass ->
    initialState.destination.hierarchy.any { it.hasRoute(graphClass) } &&
        targetState.destination.hierarchy.none { it.hasRoute(graphClass) }
  }
  if (exitingModalGraph) return true

  return standaloneModalRouteClasses.any { initialState.destination.hasRoute(it) } &&
      standaloneModalRouteClasses.none { targetState.destination.hasRoute(it) }
}
