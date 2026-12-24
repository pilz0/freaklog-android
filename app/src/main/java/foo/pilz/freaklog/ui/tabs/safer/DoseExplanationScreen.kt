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

package foo.pilz.freaklog.ui.tabs.safer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import foo.pilz.freaklog.data.substances.classes.roa.DoseClass
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.tabs.search.substance.SectionWithTitle
import foo.pilz.freaklog.ui.tabs.search.substance.VerticalSpace
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.theme.horizontalPadding

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Preview
@Composable
fun DoseExplanationScreen() {
  val spacing = LocalSpacing.current
  Scaffold(
      topBar = {
        TopAppBar(
            navigationIcon = { NavigateBackButton() },
            title = {
              Text(
                  "Dosage classification",
                  style = MaterialTheme.typography.titleLargeEmphasized,
              )
            },
        )
      }
  ) { padding ->
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding)
    ) {
      VerticalSpace()
      Surface(
          modifier = Modifier.padding(vertical = spacing.xs, horizontal = spacing.screenHorizontal),
          shape = MaterialTheme.shapes.large,
          color = MaterialTheme.colorScheme.surfaceContainer,
      ) {
        Text(
            text =
                "The range and intensity of the effects of a substance depends upon a number of" +
                    " factors. These include route of administration, dosage, set and setting, and " +
                    "personal and environmental factors.\n" +
                    "Effective doses can be divided into five categories: threshold, light, common, strong, and heavy.",
            textAlign = TextAlign.Left,
            modifier =
                Modifier.padding(vertical = spacing.md, horizontal = spacing.screenHorizontal),
        )
      }
      DoseClass.entries.forEach {
        SectionWithTitle(title = it.name) {
          Text(
              text = it.description,
              textAlign = TextAlign.Left,
              modifier =
                  Modifier.padding(bottom = spacing.md).padding(horizontal = horizontalPadding),
          )
        }
      }
    }
  }
}
