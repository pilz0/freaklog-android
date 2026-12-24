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

package foo.pilz.freaklog.ui.tabs.journal.experience.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.theme.horizontalPadding

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CardWithTitle(
    modifier: Modifier = Modifier,
    title: String,
    innerPaddingHorizontal: Dp = horizontalPadding,
    content: @Composable (ColumnScope.() -> Unit),
) {
  val spacing = LocalSpacing.current
  Surface(
      modifier = modifier.fillMaxWidth().padding(vertical = spacing.xs),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
  ) {
    Column(modifier = Modifier.padding(top = spacing.sm, bottom = spacing.md)) {
      Text(
          text = title,
          style = MaterialTheme.typography.titleMediumEmphasized,
          // Always inset: innerPaddingHorizontal only lets full-width rows (e.g. buttons) reach
          // the card edge, the title must not touch it.
          modifier =
              Modifier.padding(
                  horizontal = spacing.screenHorizontal,
                  vertical = spacing.xs,
              ),
      )
      Column(Modifier.padding(horizontal = innerPaddingHorizontal)) {
        content()
      }
    }
  }
}

@Preview
@Composable
fun CardWithTitlePreview() {
  CardWithTitle(title = "Your card") {
    Text(text = "Content", modifier = Modifier.fillMaxWidth())
  }
}
