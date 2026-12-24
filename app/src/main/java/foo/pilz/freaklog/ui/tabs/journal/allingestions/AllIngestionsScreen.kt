/*
 * Copyright (c) 2024. Isaak Hanimann.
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

package foo.pilz.freaklog.ui.tabs.journal.allingestions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.ui.components.DeleteConfirmDialog
import foo.pilz.freaklog.ui.components.EmptyScreenDisclaimer
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.components.segmentedListItemColors
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.theme.SearchBar
import foo.pilz.freaklog.ui.theme.horizontalPadding
import foo.pilz.freaklog.ui.utils.getMediumDateText
import foo.pilz.freaklog.ui.utils.getShortTimeText
import foo.pilz.freaklog.ui.utils.getStringOfPattern
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

@Composable
fun AllIngestionsScreen(
    viewModel: AllIngestionsViewModel = hiltViewModel(),
    navigateToEditIngestion: (Int) -> Unit,
) {
  val sections by viewModel.ingestionSectionsFlow.collectAsStateWithLifecycle()
  val searchText by viewModel.searchText.collectAsStateWithLifecycle()
  val isTimeRelative by viewModel.isTimeRelative.collectAsStateWithLifecycle()

  AllIngestionsScreenContent(
      sections = sections,
      searchText = searchText,
      isTimeRelative = isTimeRelative,
      onSearchTextChange = viewModel::setSearchText,
      onTimeRelativeChange = viewModel::setIsTimeRelative,
      onIngestionClick = { navigateToEditIngestion(it.ingestion.id) },
      onDeleteIngestion = { viewModel.deleteIngestion(it.ingestion) },
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AllIngestionsScreenContent(
    sections: List<IngestionSection>?,
    searchText: String,
    isTimeRelative: Boolean,
    onSearchTextChange: (String) -> Unit,
    onTimeRelativeChange: (Boolean) -> Unit,
    onIngestionClick: (IngestionWithCompanionAndCustomUnit) -> Unit,
    onDeleteIngestion: (IngestionWithCompanionAndCustomUnit) -> Unit,
) {
  var ingestionToDelete by remember { mutableStateOf<IngestionWithCompanionAndCustomUnit?>(null) }

  Scaffold(
      topBar = {
        TopAppBar(
            navigationIcon = { NavigateBackButton() },
            title = {
              Text("All ingestions", style = MaterialTheme.typography.titleLargeEmphasized)
            },
            actions = {
              IconToggleButton(
                  checked = isTimeRelative,
                  onCheckedChange = onTimeRelativeChange,
                  shapes = IconButtonDefaults.toggleableShapes(),
              ) {
                if (isTimeRelative) {
                  Icon(Icons.Filled.Timer, contentDescription = "Absolute time")
                } else {
                  Icon(Icons.Outlined.Timer, contentDescription = "Relative time")
                }
              }
            },
        )
      }
  ) { padding ->
    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      SearchBar(
          searchText = searchText,
          onChangeSearchText = onSearchTextChange,
          placeholder = "Search by substance name",
      )

      when {
        sections == null -> Unit
        sections.isEmpty() ->
            EmptyScreenDisclaimer(
                title = if (searchText.isEmpty()) "No ingestions yet" else "No results",
                description =
                    if (searchText.isEmpty()) {
                      "Your logged ingestions will appear here."
                    } else {
                      "No ingestions match \"$searchText\"."
                    },
            )
        else ->
            IngestionsSectionList(
                sections = sections,
                isTimeRelative = isTimeRelative,
                onIngestionClick = onIngestionClick,
                onRequestDelete = { ingestionToDelete = it },
            )
      }
    }
  }

  ingestionToDelete?.let { ingestionWithCompanion ->
    DeleteConfirmDialog(
        title = "Delete ingestion?",
        text =
            "This will permanently delete this ${ingestionWithCompanion.ingestion.substanceName} ingestion.",
        onDelete = {
          onDeleteIngestion(ingestionWithCompanion)
          ingestionToDelete = null
        },
        onDismiss = { ingestionToDelete = null },
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IngestionsSectionList(
    sections: List<IngestionSection>,
    isTimeRelative: Boolean,
    onIngestionClick: (IngestionWithCompanionAndCustomUnit) -> Unit,
    onRequestDelete: (IngestionWithCompanionAndCustomUnit) -> Unit,
) {
  val spacing = LocalSpacing.current
  LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
      verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
  ) {
    sections.forEach { section ->
      item(key = "header_${section.date}", contentType = "header") {
        SectionHeader(date = section.date)
      }
      val count = section.ingestions.size
      itemsIndexed(
          section.ingestions,
          key = { _, item -> item.ingestion.id },
          contentType = { _, _ -> "ingestion" },
      ) { index, ingestionWithCompanion ->
        val shapes = ListItemDefaults.segmentedShapes(index = index, count = count)
        SegmentedListItem(
            onClick = { onIngestionClick(ingestionWithCompanion) },
            shapes = shapes,
            colors = segmentedListItemColors(),
            contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm),
        ) {
          IngestionItemContent(
              ingestionWithCompanion = ingestionWithCompanion,
              isTimeRelative = isTimeRelative,
              onDelete = { onRequestDelete(ingestionWithCompanion) },
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionHeader(date: LocalDate) {
  val spacing = LocalSpacing.current
  val dateText = remember(date) { date.getMediumDateText() }
  Text(
      text = dateText,
      style = MaterialTheme.typography.labelLargeEmphasized,
      color = MaterialTheme.colorScheme.primary,
      modifier =
          Modifier.fillMaxWidth()
              .padding(start = spacing.xs, top = spacing.md, bottom = spacing.xs),
  )
}

@Composable
fun IngestionItem(
    ingestionWithCompanion: IngestionWithCompanionAndCustomUnit,
    isTimeRelative: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
  Box(
      modifier =
          Modifier.fillMaxWidth()
              .clickable(onClick = onClick)
              .padding(horizontal = horizontalPadding, vertical = 5.dp),
  ) {
    IngestionItemContent(
        ingestionWithCompanion = ingestionWithCompanion,
        isTimeRelative = isTimeRelative,
        onDelete = onDelete,
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun IngestionItemContent(
    ingestionWithCompanion: IngestionWithCompanionAndCustomUnit,
    isTimeRelative: Boolean,
    onDelete: () -> Unit,
) {
  val isDarkTheme = isSystemInDarkTheme()
  val ingestion = ingestionWithCompanion.ingestion
  val color =
      (ingestionWithCompanion.substanceCompanion?.color ?: AdaptiveColor.RED).getComposeColor(
          isDarkTheme
      )
  val timeText =
      remember(ingestion.time, isTimeRelative) {
        if (isTimeRelative) {
          getRelativeTimeString(ingestion.time)
        } else {
          ingestion.time.getShortTimeText()
        }
      }

  Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        modifier =
            Modifier.size(8.dp, 40.dp).background(color = color, shape = RoundedCornerShape(4.dp))
    )

    Spacer(modifier = Modifier.width(12.dp))

    Column(modifier = Modifier.weight(1f)) {
      Text(
          text = ingestion.substanceName,
          style = MaterialTheme.typography.titleMediumEmphasized,
      )
      Row {
        Text(
            text =
                "${ingestionWithCompanion.doseDescription} • ${ingestion.administrationRoute.displayText}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Text(
        text = timeText,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    IconButton(onClick = onDelete, shapes = IconButtonDefaults.shapes()) {
      Icon(
          Icons.Default.Delete,
          contentDescription = "Delete",
          tint = MaterialTheme.colorScheme.error,
      )
    }
  }
}

private fun getRelativeTimeString(time: Instant): String {
  val now = Instant.now()
  val duration = Duration.between(time, now)

  return when {
    duration.isNegative || duration.toMinutes() < 1 -> "now"
    duration.toHours() < 1 -> "${duration.toMinutes()}m ago"
    duration.toDays() < 1 -> "${duration.toHours()}h ago"
    duration.toDays() < 7 -> "${duration.toDays()}d ago"
    else -> time.getStringOfPattern("MMM d")
  }
}

@Preview
@Composable
fun AllIngestionsScreenPreview() {
  AllIngestionsScreenContent(
      sections = emptyList(),
      searchText = "",
      isTimeRelative = false,
      onSearchTextChange = {},
      onTimeRelativeChange = {},
      onIngestionClick = {},
      onDeleteIngestion = {},
  )
}
