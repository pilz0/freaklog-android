/*
 * Copyright (c) 2023. Isaak Hanimann.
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

package foo.pilz.freaklog.ui.tabs.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchField(
    modifier: Modifier,
    searchText: String,
    onChange: (searchText: String) -> Unit,
    categories: List<CategoryChipModel>,
    onFilterTapped: (filterName: String) -> Unit,
    isShowingFilter: Boolean,
    onClearFilters: () -> Unit = {},
) {
  val focusManager = LocalFocusManager.current
  val spacing = LocalSpacing.current
  var showFilterSheet by remember { mutableStateOf(false) }

  Surface(
      modifier =
          Modifier.fillMaxWidth()
              .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    TextField(
        value = searchText,
        onValueChange = { value -> onChange(value) },
        modifier = modifier,
        placeholder = { Text(text = "Search substances") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
        trailingIcon = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (searchText.isNotEmpty()) {
              IconButton(
                  onClick = { onChange("") },
                  shapes = IconButtonDefaults.shapes(),
              ) {
                Icon(Icons.Default.Close, contentDescription = "Close")
              }
            }
            if (isShowingFilter) {
              val activeFilterCount = remember(categories) { categories.count { it.isActive } }
              BadgedBox(
                  modifier =
                      Modifier.clickable(
                              onClick = {
                                focusManager.clearFocus()
                                showFilterSheet = true
                              }
                          )
                          .padding(horizontal = 16.dp),
                  badge = {
                    if (activeFilterCount > 0) {
                      Badge { Text(activeFilterCount.toString()) }
                    }
                  },
              ) {
                Icon(Icons.Default.FilterList, contentDescription = "Filter")
              }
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

  if (showFilterSheet && isShowingFilter) {
    CategoryFilterBottomSheet(
        categories = categories,
        onFilterTapped = onFilterTapped,
        onClearFilters = onClearFilters,
        onDismiss = { showFilterSheet = false },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryFilterBottomSheet(
    categories: List<CategoryChipModel>,
    onFilterTapped: (String) -> Unit,
    onClearFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val sheetState =
      rememberBottomSheetState(
          SheetValue.Hidden,
          setOf(SheetValue.Hidden, SheetValue.Expanded),
      )
  val metaCategories = remember(categories) { categories.filter { it.isMeta } }
  val classCategories = remember(categories) { categories.filter { !it.isMeta } }
  val hasActiveFilters = remember(categories) { categories.any { it.isActive } }

  ModalBottomSheet(
      onDismissRequest = onDismiss,
      sheetState = sheetState,
  ) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal)
                .padding(bottom = spacing.xl)
                .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
      Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = "Filter by category",
            style = MaterialTheme.typography.titleLargeEmphasized,
        )
        if (hasActiveFilters) {
          TextButton(onClick = onClearFilters) { Text("Clear") }
        }
      }

      if (metaCategories.isNotEmpty()) {
        CategoryFilterGroup(
            title = "General",
            categories = metaCategories,
            onFilterTapped = onFilterTapped,
        )
      }

      if (classCategories.isNotEmpty()) {
        CategoryFilterGroup(
            title = "Classes",
            categories = classCategories,
            onFilterTapped = onFilterTapped,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CategoryFilterGroup(
    title: String,
    categories: List<CategoryChipModel>,
    onFilterTapped: (String) -> Unit,
) {
  val spacing = LocalSpacing.current
  Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
    )
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
      FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(spacing.sm),
          verticalArrangement = Arrangement.spacedBy(spacing.sm),
      ) {
        categories.forEach { chip ->
          FilterChip(
              selected = chip.isActive,
              onClick = { onFilterTapped(chip.chipName) },
              label = {
                Text(
                    text = chip.chipName,
                    style = MaterialTheme.typography.labelMedium,
                )
              },
              leadingIcon =
                  if (chip.isActive) {
                    {
                      Icon(
                          imageVector = Icons.Filled.Check,
                          contentDescription = null,
                          modifier = Modifier.size(FilterChipDefaults.IconSize),
                      )
                    }
                  } else {
                    null
                  },
              colors =
                  FilterChipDefaults.filterChipColors(
                      containerColor = chip.color.copy(alpha = 0.08f),
                      selectedContainerColor = chip.color.copy(alpha = 0.22f),
                      labelColor = MaterialTheme.colorScheme.onSurface,
                      selectedLabelColor = MaterialTheme.colorScheme.onSurface,
                      selectedLeadingIconColor = MaterialTheme.colorScheme.onSurface,
                  ),
              border =
                  FilterChipDefaults.filterChipBorder(
                      enabled = true,
                      selected = chip.isActive,
                      borderColor = chip.color.copy(alpha = 0.28f),
                      selectedBorderColor = chip.color,
                      borderWidth = 1.dp,
                      selectedBorderWidth = 1.5.dp,
                  ),
          )
        }
      }
    }
  }
}
