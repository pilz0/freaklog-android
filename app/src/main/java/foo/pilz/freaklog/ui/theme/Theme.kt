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

package foo.pilz.freaklog.ui.theme

import android.content.Context
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.ui.graph.style.LocalGraphStyle
import foo.pilz.freaklog.ui.graph.style.themedGraphStyle

// Default screen-edge padding. Bumped from the upstream 10.dp to the
// Material 3 standard 16.dp so list and card content no longer feels
// pinched against the edge of the screen. Prefer `MaterialTheme.spacing.lg`
// in new code; this constant remains for backwards compatibility.
val horizontalPadding = 16.dp
val verticalPaddingCards = 4.dp
val minimumTouchTargetHeight = 48.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JournalTheme(content: @Composable () -> Unit) {
  val isDarkTheme = isSystemInDarkTheme()
  val context = LocalContext.current
  val accentColor = AccentColor.argb
  val colorScheme =
      remember(isDarkTheme, context, accentColor) {
        journalColorScheme(context, accentColor, isDarkTheme)
      }
  val graphStyle = remember(colorScheme) { themedGraphStyle(colorScheme) }
  CompositionLocalProvider(LocalSpacing provides DefaultSpacing) {
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = JournalShapes,
        typography = JournalTypography,
    ) {
      SharedTransitionLayout {
        CompositionLocalProvider(
            LocalGraphStyle provides graphStyle,
            LocalSharedTransitionScope provides this@SharedTransitionLayout,
            content = content,
        )
      }
    }
  }
}

/** The scheme for a picked [accentColor], or the system's Material You colors when it is null. */
fun journalColorScheme(context: Context, accentColor: Int?, isDark: Boolean): ColorScheme =
    when {
      accentColor != null -> accentColorScheme(accentColor, isDark)
      isDark -> dynamicDarkColorScheme(context)
      else -> dynamicLightColorScheme(context)
    }

val LocalSharedTransitionScope =
    compositionLocalOf<SharedTransitionScope> {
      error("No SharedTransitionScope provided")
    }
