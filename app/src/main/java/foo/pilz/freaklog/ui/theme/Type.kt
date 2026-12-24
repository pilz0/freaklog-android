/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * Freaklog is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Freaklog.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Typography for Freaklog.
 *
 * Derives from the Material 3 Expressive default scale (including all `*Emphasized` roles) while
 * tightening heading weights so dense screens like the experience timeline stay scannable.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val JournalTypography: Typography =
    Typography().let { base ->
      base.copy(
          headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
          headlineMedium =
              base.headlineMedium.copy(fontSize = 28.sp, fontWeight = FontWeight.SemiBold),
          headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
          titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
          titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
          displayLargeEmphasized = base.displayLargeEmphasized.copy(fontWeight = FontWeight.Bold),
          displayMediumEmphasized = base.displayMediumEmphasized.copy(fontWeight = FontWeight.Bold),
          displaySmallEmphasized = base.displaySmallEmphasized.copy(fontWeight = FontWeight.Bold),
          headlineLargeEmphasized =
              base.headlineLargeEmphasized.copy(fontWeight = FontWeight.SemiBold),
          headlineMediumEmphasized =
              base.headlineMediumEmphasized.copy(
                  fontSize = 28.sp,
                  fontWeight = FontWeight.SemiBold,
              ),
          headlineSmallEmphasized =
              base.headlineSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
          titleLargeEmphasized = base.titleLargeEmphasized.copy(fontWeight = FontWeight.SemiBold),
          titleMediumEmphasized = base.titleMediumEmphasized.copy(fontWeight = FontWeight.SemiBold),
          titleSmallEmphasized = base.titleSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
          labelLargeEmphasized = base.labelLargeEmphasized.copy(fontWeight = FontWeight.SemiBold),
          labelMediumEmphasized = base.labelMediumEmphasized.copy(fontWeight = FontWeight.SemiBold),
          labelSmallEmphasized = base.labelSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
      )
    }
