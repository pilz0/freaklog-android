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

package foo.pilz.freaklog.ui.tabs.journal.addingestion.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.relations.SubstanceGroupWithItems
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.ui.components.segmentedListItemColors
import foo.pilz.freaklog.ui.tabs.journal.addingestion.search.suggestion.SuggestionRow
import foo.pilz.freaklog.ui.tabs.journal.addingestion.search.suggestion.models.Suggestion
import foo.pilz.freaklog.ui.tabs.search.SubstanceModel
import foo.pilz.freaklog.ui.theme.LocalSpacing

@Composable
fun AddIngestionSearchScreen(
    navigateToCheckInteractions: (substanceName: String) -> Unit,
    navigateToCheckSaferUse: (substanceName: String) -> Unit,
    navigateToChooseRoute: (substanceName: String) -> Unit,
    navigateToDose: (substanceName: String, route: AdministrationRoute) -> Unit,
    navigateToChooseCustomSubstanceDose:
        (customSubstanceName: String, route: AdministrationRoute) -> Unit,
    navigateToChooseTime:
        (
            substanceName: String,
            route: AdministrationRoute,
            dose: Double?,
            units: String?,
            isEstimate: Boolean,
            estimatedDoseStandardDeviation: Double?,
            customUnitId: Int?,
        ) -> Unit,
    navigateToCustomSubstanceChooseRoute: (customSubstanceName: String) -> Unit,
    navigateToCustomUnitChooseDose: (customUnitId: Int) -> Unit,
    navigateToAddCustomSubstanceScreen: (searchText: String) -> Unit,
    navigateToSubstanceGroupFinish: (groupId: Int) -> Unit,
    viewModel: AddIngestionSearchViewModel = hiltViewModel(),
) {
  val searchText = viewModel.searchTextFlow.collectAsStateWithLifecycle().value
  AddIngestionSearchScreen(
      navigateToCheckInteractions = navigateToCheckInteractions,
      navigateToCheckSaferUse = navigateToCheckSaferUse,
      navigateToChooseRoute = navigateToChooseRoute,
      navigateToCustomDose = navigateToChooseCustomSubstanceDose,
      navigateToCustomSubstanceChooseRoute = navigateToCustomSubstanceChooseRoute,
      navigateToChooseTime = navigateToChooseTime,
      navigateToDose = navigateToDose,
      navigateToAddCustomSubstanceScreen = {
        navigateToAddCustomSubstanceScreen(searchText)
      },
      navigateToCustomUnitChooseDose = navigateToCustomUnitChooseDose,
      suggestions = viewModel.filteredSuggestions.collectAsStateWithLifecycle().value,
      searchText = searchText,
      onChangeSearchText = {
        viewModel.updateSearchText(it)
      },
      filteredSubstances = viewModel.filteredSubstancesFlow.collectAsStateWithLifecycle().value,
      filteredCustomUnits = viewModel.filteredCustomUnitsFlow.collectAsStateWithLifecycle().value,
      filteredCustomSubstances =
          viewModel.filteredCustomSubstancesFlow.collectAsStateWithLifecycle().value,
      filteredSubstanceGroups =
          viewModel.filteredSubstanceGroupsFlow.collectAsStateWithLifecycle().value,
      navigateToSubstanceGroupFinish = navigateToSubstanceGroupFinish,
  )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddIngestionSearchScreen(
    navigateToCheckInteractions: (substanceName: String) -> Unit,
    navigateToChooseRoute: (substanceName: String) -> Unit,
    navigateToCheckSaferUse: (substanceName: String) -> Unit,
    navigateToDose: (substanceName: String, route: AdministrationRoute) -> Unit,
    navigateToCustomDose: (customSubstanceName: String, route: AdministrationRoute) -> Unit,
    navigateToChooseTime:
        (
            substanceName: String,
            route: AdministrationRoute,
            dose: Double?,
            units: String?,
            isEstimate: Boolean,
            estimatedDoseStandardDeviation: Double?,
            customUnitId: Int?,
        ) -> Unit,
    navigateToCustomSubstanceChooseRoute: (customSubstanceName: String) -> Unit,
    navigateToAddCustomSubstanceScreen: () -> Unit,
    navigateToCustomUnitChooseDose: (customUnitId: Int) -> Unit,
    suggestions: List<Suggestion>,
    searchText: String,
    onChangeSearchText: (searchText: String) -> Unit,
    filteredSubstances: List<SubstanceModel>,
    filteredCustomUnits: List<CustomUnit>,
    filteredCustomSubstances: List<CustomSubstance>,
    filteredSubstanceGroups: List<SubstanceGroupWithItems> = emptyList(),
    navigateToSubstanceGroupFinish: (groupId: Int) -> Unit = {},
) {
  val focusRequester = remember { FocusRequester() }
  var isFocused by remember { mutableStateOf(false) }
  val focusManager = LocalFocusManager.current
  val spacing = LocalSpacing.current
  Scaffold(
      floatingActionButton = {
        if (!isFocused) {
          FloatingActionButton(onClick = { focusRequester.requestFocus() }) {
            Icon(Icons.Default.Keyboard, contentDescription = "Keyboard")
          }
        }
      }
  ) { padding ->
    Column(modifier = Modifier.padding(padding)) {
      LinearProgressIndicator(
          progress = { 0.17f },
          modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
      )
      Surface(
          modifier =
              Modifier.fillMaxWidth()
                  .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
          shape = CircleShape,
          color = MaterialTheme.colorScheme.surfaceContainerHigh,
      ) {
        TextField(
            value = searchText,
            onValueChange = { value -> onChangeSearchText(value) },
            modifier =
                Modifier.fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focusState -> isFocused = focusState.isFocused }
                    .clearAndSetSemantics {},
            placeholder = { Text(text = "Search substances") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
            trailingIcon = {
              if (searchText.isNotEmpty()) {
                IconButton(
                    onClick = { onChangeSearchText("") },
                    shapes = IconButtonDefaults.shapes(),
                ) {
                  Icon(Icons.Default.Close, contentDescription = "Close")
                }
              }
            },
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            keyboardOptions =
                KeyboardOptions.Default.copy(
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done,
                    capitalization = KeyboardCapitalization.Words,
                ),
            singleLine = true,
            colors =
                TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
        )
      }
      LazyColumn(
          contentPadding =
              PaddingValues(
                  start = spacing.screenHorizontal,
                  end = spacing.screenHorizontal,
                  bottom = spacing.fabBottomPad,
              ),
          verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
      ) {
        if (filteredSubstanceGroups.isNotEmpty()) {
          stickyHeader(key = "header_groups", contentType = "header") {
            SectionHeader(title = "Substance groups")
          }
          itemsIndexed(
              filteredSubstanceGroups,
              key = { _, group -> "sg_${group.group.id}" },
              contentType = { _, _ -> "substance_group" },
          ) { index, group ->
            SegmentedListItem(
                onClick = { navigateToSubstanceGroupFinish(group.group.id) },
                shapes =
                    ListItemDefaults.segmentedShapes(
                        index = index,
                        count = filteredSubstanceGroups.size,
                    ),
                colors = segmentedListItemColors(),
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
            ) {
              SubstanceGroupRow(
                  group = group,
                  onTap = { navigateToSubstanceGroupFinish(group.group.id) },
              )
            }
          }
        }
        if (suggestions.isNotEmpty()) {
          stickyHeader(key = "header_suggestions", contentType = "header") {
            SectionHeader(title = "Quick logging")
          }
        }
        itemsIndexed(
            suggestions,
            key = { _, suggestion ->
              when (suggestion) {
                is Suggestion.PureSubstanceSuggestion ->
                    "pure:${suggestion.substanceName}:${suggestion.administrationRoute}"
                is Suggestion.CustomUnitSuggestion -> "unit:${suggestion.customUnit.id}"
                is Suggestion.CustomSubstanceSuggestion ->
                    "custom:${suggestion.customSubstance.id}:${suggestion.administrationRoute}"
              }
            },
            contentType = { _, _ -> "suggestion" },
        ) { index, suggestion ->
          SuggestionRow(
              suggestion = suggestion,
              navigateToDose = navigateToDose,
              navigateToCustomUnitChooseDose = navigateToCustomUnitChooseDose,
              navigateToCustomDose = navigateToCustomDose,
              navigateToChooseTime = navigateToChooseTime,
              shapes = ListItemDefaults.segmentedShapes(index = index, count = suggestions.size),
          )
        }
        if (filteredCustomSubstances.isNotEmpty()) {
          stickyHeader(key = "header_custom_substances", contentType = "header") {
            SectionHeader(title = "Custom substances")
          }
        }
        itemsIndexed(
            filteredCustomSubstances,
            key = { _, customSubstance -> "customSubstance:${customSubstance.id}" },
            contentType = { _, _ -> "substance" },
        ) { index, customSubstance ->
          SegmentedListItem(
              onClick = { navigateToCustomSubstanceChooseRoute(customSubstance.name) },
              shapes =
                  ListItemDefaults.segmentedShapes(
                      index = index,
                      count = filteredCustomSubstances.size,
                  ),
              colors = segmentedListItemColors(),
              contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
          ) {
            SubstanceRowAddIngestion(
                substanceModel =
                    remember(customSubstance.name) {
                      SubstanceModel(
                          name = customSubstance.name,
                          commonNames = emptyList(),
                          categories = emptyList(),
                          hasSaferUse = false,
                          hasInteractions = false,
                      )
                    },
                onTap = { navigateToCustomSubstanceChooseRoute(customSubstance.name) },
            )
          }
        }
        if (filteredCustomUnits.isNotEmpty()) {
          stickyHeader(key = "header_custom_units", contentType = "header") {
            SectionHeader(title = "Custom units")
          }
        }
        itemsIndexed(
            filteredCustomUnits,
            key = { _, customUnit -> "customUnit:${customUnit.id}" },
            contentType = { _, _ -> "custom_unit" },
        ) { index, customUnit ->
          SegmentedListItem(
              onClick = { navigateToCustomUnitChooseDose(customUnit.id) },
              shapes =
                  ListItemDefaults.segmentedShapes(
                      index = index,
                      count = filteredCustomUnits.size,
                  ),
              colors = segmentedListItemColors(),
              contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
          ) {
            CustomUnitRowAddIngestion(
                customUnit = customUnit,
                navigateToCustomUnitChooseDose = navigateToCustomUnitChooseDose,
            )
          }
        }
        if (filteredSubstances.isNotEmpty()) {
          stickyHeader(key = "header_substances", contentType = "header") {
            SectionHeader(title = "Substances")
          }
        }
        itemsIndexed(
            filteredSubstances,
            key = { _, substance -> substance.name },
            contentType = { _, _ -> "substance" },
        ) { index, substance ->
          val openSubstance: () -> Unit = {
            if (substance.hasSaferUse) {
              navigateToCheckSaferUse(substance.name)
            } else if (substance.hasInteractions) {
              navigateToCheckInteractions(substance.name)
            } else {
              navigateToChooseRoute(substance.name)
            }
          }
          SegmentedListItem(
              onClick = openSubstance,
              shapes =
                  ListItemDefaults.segmentedShapes(
                      index = index,
                      count = filteredSubstances.size,
                  ),
              colors = segmentedListItemColors(),
              contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
          ) {
            SubstanceRowAddIngestion(
                substanceModel = substance,
                onTap = { openSubstance() },
            )
          }
        }
        item(key = "add_custom_substance", contentType = "footer") {
          TextButton(
              onClick = navigateToAddCustomSubstanceScreen,
              modifier = Modifier.padding(top = spacing.sm),
          ) {
            Icon(Icons.Outlined.Add, contentDescription = "Add")
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(text = "Add custom substance")
          }
        }
        item(key = "empty_message", contentType = "empty") {
          if (filteredSubstances.isEmpty() && filteredCustomSubstances.isEmpty()) {
            Text("No matching substance found", modifier = Modifier.padding(10.dp))
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionHeader(title: String) {
  val spacing = LocalSpacing.current
  Box(
      modifier =
          Modifier.fillMaxWidth()
              .background(MaterialTheme.colorScheme.background)
              .padding(start = spacing.xs, top = spacing.md, bottom = spacing.xs)
  ) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
    )
  }
}

@Composable
fun ColorCircle(adaptiveColor: AdaptiveColor) {
  val isDarkTheme = isSystemInDarkTheme()
  Surface(
      shape = CircleShape,
      color = adaptiveColor.getComposeColor(isDarkTheme),
      modifier = Modifier.size(25.dp),
  ) {}
}
