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

package foo.pilz.freaklog.ui.tabs.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.YOU
import foo.pilz.freaklog.ui.components.EmptyScreenDisclaimer
import foo.pilz.freaklog.ui.components.segmentedListItemColors
import foo.pilz.freaklog.ui.tabs.search.substance.roa.toReadableString
import foo.pilz.freaklog.ui.theme.JournalTheme
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.getStringOfPattern
import foo.pilz.freaklog.ui.utils.rememberHaptic
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel = hiltViewModel(),
    navigateToSubstanceCompanion: (substanceName: String, consumerName: String?) -> Unit,
    navigateToToleranceChart: () -> Unit = {},
) {
  val statsModel by viewModel.statsModelFlow.collectAsStateWithLifecycle()
  val consumerNamesSorted by viewModel.sortedConsumerNamesFlow.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { viewModel.runExcelSkin() }
  val loadedStatsModel = statsModel
  if (loadedStatsModel == null) {
    Scaffold(topBar = { TopAppBar(title = { Text("Statistics") }) }) { padding ->
      Box(modifier = Modifier.padding(padding))
    }
  } else {
    StatsScreen(
        statsModel = loadedStatsModel,
        consumerNamesSorted = consumerNamesSorted,
        callbacks =
            StatsScreenCallbacks(
                navigateToSubstanceCompanion = navigateToSubstanceCompanion,
                navigateToToleranceChart = navigateToToleranceChart,
                onTapOption = viewModel::onTapOption,
                onChangeConsumerName = viewModel::onChangeConsumer,
                onChangeSortOption = viewModel::onChangeSortOption,
                onOpenSpreadsheet = viewModel::showExcelSkin,
            ),
    )
  }
}

@Preview
@Composable
fun StatsPreview(@PreviewParameter(StatsPreviewProvider::class) statsModel: StatsModel) {
  JournalTheme {
    StatsScreen(
        statsModel = statsModel,
        consumerNamesSorted = listOf("You", "Someone else"),
        callbacks = StatsScreenCallbacks(),
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StatsScreen(
    statsModel: StatsModel,
    consumerNamesSorted: List<String>,
    callbacks: StatsScreenCallbacks,
) {
  val performHaptic = rememberHaptic()
  val spacing = LocalSpacing.current

  Scaffold(
      topBar = {
        StatsTopBar(
            consumerName = statsModel.consumerName,
            consumerNamesSorted = consumerNamesSorted,
            onOpenSpreadsheet = callbacks.onOpenSpreadsheet,
            onChangeConsumerName = callbacks.onChangeConsumerName,
            onOpenToleranceChart = callbacks.navigateToToleranceChart,
        )
      },
  ) { padding ->
    if (!statsModel.areThereAnyIngestions) {
      Box(modifier = Modifier.fillMaxSize().padding(padding)) {
        EmptyScreenDisclaimer(
            title = "Nothing to show yet",
            description =
                "Start logging your ingestions to see an overview of your consumption pattern.",
        )
      }
      return@Scaffold
    }

    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      Row(
          modifier =
              Modifier.fillMaxWidth()
                  .padding(horizontal = spacing.screenHorizontal, vertical = spacing.xs),
          horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
      ) {
        val options = TimePickerOption.entries
        options.forEachIndexed { index, option ->
          val shapes =
              when (index) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
              }
          ToggleButton(
              checked = statsModel.selectedOption == option,
              onCheckedChange = {
                performHaptic(HapticType.SELECTION)
                callbacks.onTapOption(option)
              },
              shapes = shapes,
              modifier = Modifier.weight(1f),
          ) {
            Text(option.displayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }
      }

      if (statsModel.statItems.isEmpty()) {
        EmptyScreenDisclaimer(
            title = "No ingestions in ${statsModel.selectedOption.emptyRangeText}",
            description = "Choose a longer duration range to see statistics.",
        )
      } else {
        StatsLoadedContent(statsModel = statsModel, callbacks = callbacks)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatsLoadedContent(
    statsModel: StatsModel,
    callbacks: StatsScreenCallbacks,
) {
  val spacing = LocalSpacing.current
  val performHaptic = rememberHaptic()
  val isDarkTheme = isSystemInDarkTheme()
  val itemCount = statsModel.statItems.size
  LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding =
          PaddingValues(
              start = spacing.lg,
              end = spacing.lg,
              top = spacing.sm,
              bottom = spacing.xxl,
          ),
      verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
  ) {
    item(key = "overview_row", contentType = "overview") {
      Box(modifier = Modifier.padding(bottom = spacing.sm)) {
        StatsOverviewRow(statsModel = statsModel)
      }
    }
    item(key = "activity_chart", contentType = "activity_chart") {
      Box(modifier = Modifier.padding(bottom = spacing.sm)) {
        StatsActivityChartCard(
            statsModel = statsModel,
            isDarkTheme = isDarkTheme,
        )
      }
    }
    item(key = "substances_header", contentType = "section_header") {
      Box(modifier = Modifier.padding(top = spacing.xs, bottom = spacing.xs)) {
        SubstancesSectionHeader(
            sortOption = statsModel.sortOption,
            onChangeSortOption = callbacks.onChangeSortOption,
        )
      }
    }
    itemsIndexed(
        statsModel.statItems,
        key = { _, item -> item.substanceName },
        contentType = { _, _ -> "substance_stat" },
    ) { index, subStat ->
      SegmentedListItem(
          onClick = {
            performHaptic(HapticType.SELECTION)
            callbacks.navigateToSubstanceCompanion(
                subStat.substanceName,
                statsModel.consumerName,
            )
          },
          shapes = ListItemDefaults.segmentedShapes(index = index, count = itemCount),
          colors = segmentedListItemColors(),
          contentPadding = PaddingValues(horizontal = spacing.md, vertical = spacing.sm),
      ) {
        SubstanceStatCardContent(stat = subStat, isDarkTheme = isDarkTheme)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatsTopBar(
    consumerName: String?,
    consumerNamesSorted: List<String>,
    onOpenSpreadsheet: () -> Unit,
    onChangeConsumerName: (String?) -> Unit,
    onOpenToleranceChart: () -> Unit,
) {
  val performHaptic = rememberHaptic()
  TopAppBar(
      title = {
        Text(
            text = if (consumerName == null) "Statistics" else "Statistics for $consumerName",
            style = MaterialTheme.typography.titleLargeEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      },
      actions = {
        IconButton(onClick = onOpenSpreadsheet, shapes = IconButtonDefaults.shapes()) {
          Icon(Icons.Outlined.GridOn, contentDescription = "Show as spreadsheet")
        }
        if (consumerNamesSorted.isNotEmpty()) {
          var isConsumerSelectionExpanded by remember { mutableStateOf(false) }
          Box {
            IconButton(
                onClick = {
                  performHaptic(HapticType.CLICK)
                  isConsumerSelectionExpanded = true
                },
                shapes = IconButtonDefaults.shapes(),
            ) {
              Icon(Icons.Outlined.Person, contentDescription = "Consumer")
            }
            DropdownMenuPopup(
                expanded = isConsumerSelectionExpanded,
                onDismissRequest = { isConsumerSelectionExpanded = false },
            ) {
              DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 1)) {
                val total = consumerNamesSorted.size + 1
                ConsumerMenuItem(
                    label = YOU,
                    selected = consumerName == null,
                    index = 0,
                    count = total,
                    onClick = {
                      performHaptic(HapticType.SELECTION)
                      onChangeConsumerName(null)
                      isConsumerSelectionExpanded = false
                    },
                )
                consumerNamesSorted.forEachIndexed { idx, name ->
                  ConsumerMenuItem(
                      label = name,
                      selected = consumerName == name,
                      index = idx + 1,
                      count = total,
                      onClick = {
                        performHaptic(HapticType.SELECTION)
                        onChangeConsumerName(name)
                        isConsumerSelectionExpanded = false
                      },
                  )
                }
              }
            }
          }
        }
        IconButton(
            onClick = {
              performHaptic(HapticType.CLICK)
              onOpenToleranceChart()
            },
            shapes = IconButtonDefaults.shapes(),
        ) {
          Icon(Icons.Outlined.Schedule, contentDescription = "Tolerance")
        }
      },
  )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConsumerMenuItem(
    label: String,
    selected: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
  SelectableDropdownMenuItem(
      selected = selected,
      onClick = onClick,
      text = { Text(label) },
      shapes = MenuDefaults.itemShape(index = index, count = count),
      selectedLeadingIcon = {
        Icon(
            Icons.Filled.Check,
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
      },
  )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatsOverviewRow(statsModel: StatsModel) {
  val spacing = LocalSpacing.current
  Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
  ) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.md, vertical = spacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
      OverviewMetricItem(label = "Ingestions", value = statsModel.totalIngestions.toString())
      OverviewMetricItem(label = "Experiences", value = statsModel.totalExperiences.toString())
      OverviewMetricItem(label = "Substances", value = statsModel.statItems.size.toString())
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OverviewMetricItem(
    label: String,
    value: String,
) {
  Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
        text = value,
        style = MaterialTheme.typography.titleSmallEmphasized,
        maxLines = 1,
        modifier = Modifier.alignByBaseline(),
    )
    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier.alignByBaseline(),
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatsActivityChartCard(
    statsModel: StatsModel,
    isDarkTheme: Boolean,
) {
  val spacing = LocalSpacing.current
  val performHaptic = rememberHaptic()
  var selectedBucketIndex by
      remember(
          statsModel.selectedOption,
          statsModel.consumerName,
          statsModel.chartBuckets,
      ) {
        mutableStateOf<Int?>(null)
      }

  Surface(
      modifier = Modifier.fillMaxWidth(),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
  ) {
    Column(
        modifier = Modifier.padding(spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
      Text(
          text = "Ingestions since ${statsModel.startDateText}",
          style = MaterialTheme.typography.titleMediumEmphasized,
      )
      val selectedBucket = selectedBucketIndex?.let { statsModel.chartBuckets.getOrNull(it) }
      if (selectedBucket != null) {
        SelectedStatsBucketStrip(
            bucket = selectedBucket,
            isDarkTheme = isDarkTheme,
            onDismiss = { selectedBucketIndex = null },
        )
      }
      BarChart(
          buckets = statsModel.chartBuckets,
          selectedIndex = selectedBucketIndex,
          onBarTapped = { idx ->
            performHaptic(HapticType.TICK)
            selectedBucketIndex = if (selectedBucketIndex == idx) null else idx
          },
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectedStatsBucketStrip(
    bucket: StatsChartBucket,
    isDarkTheme: Boolean,
    onDismiss: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val countLabel =
      "${bucket.totalCount} ${if (bucket.totalCount == 1) "ingestion" else "ingestions"}"
  Surface(
      shape = RoundedCornerShape(spacing.cornerLg),
      color = MaterialTheme.colorScheme.secondaryContainer,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
        modifier =
            Modifier.padding(
                start = spacing.md,
                end = spacing.xs,
                top = spacing.sm,
                bottom = spacing.sm,
            ),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
            text = "${bucket.fullDateText} · $countLabel",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (bucket.items.isNotEmpty()) {
          FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            bucket.items.forEach { item ->
              Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Box(
                    modifier =
                        Modifier.size(8.dp)
                            .clip(CircleShape)
                            .background(item.color.getComposeColor(isDarkTheme))
                )
                val name = item.substanceName.ifBlank { "Substance" }
                Text(
                    text = "$name ×${item.count}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
              }
            }
          }
        }
      }
      IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Clear selection",
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubstancesSectionHeader(
    sortOption: StatsSortOption,
    onChangeSortOption: (StatsSortOption) -> Unit,
) {
  val performHaptic = rememberHaptic()
  var isSortMenuExpanded by remember { mutableStateOf(false) }

  Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        "Substances",
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
    )
    Box {
      FilterChip(
          selected = false,
          onClick = { isSortMenuExpanded = true },
          label = { Text("Sort: ${sortOption.displayText}") },
          trailingIcon = {
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
          },
      )
      DropdownMenuPopup(
          expanded = isSortMenuExpanded,
          onDismissRequest = { isSortMenuExpanded = false },
      ) {
        DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 1)) {
          val options = StatsSortOption.entries
          options.forEachIndexed { index, option ->
            SelectableDropdownMenuItem(
                selected = sortOption == option,
                onClick = {
                  performHaptic(HapticType.SELECTION)
                  onChangeSortOption(option)
                  isSortMenuExpanded = false
                },
                text = { Text(option.displayText) },
                shapes = MenuDefaults.itemShape(index = index, count = options.size),
                selectedLeadingIcon = {
                  Icon(
                      Icons.Filled.Check,
                      contentDescription = null,
                      modifier = Modifier.size(ButtonDefaults.IconSize),
                  )
                },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SubstanceStatCardContent(
    stat: StatItem,
    isDarkTheme: Boolean,
) {
  val spacing = LocalSpacing.current
  val substanceColor = stat.color.getComposeColor(isDarkTheme)
  val primaryDoseText =
      when {
        stat.totalDose != null -> formatTotalDose(stat.totalDose)
        stat.knownTotalDose != null -> "${formatTotalDose(stat.knownTotalDose)}+"
        stat.hasMixedUnits -> "Mixed units"
        else -> "Unknown dose"
      }

  Column(
      modifier =
          Modifier.fillMaxWidth()
              .drawBehind {
                val radius = 3.dp.toPx()
                drawRoundRect(
                    color = substanceColor,
                    topLeft = Offset.Zero,
                    size = Size(6.dp.toPx(), size.height),
                    cornerRadius = CornerRadius(radius, radius),
                )
              }
              .padding(start = 6.dp + spacing.md),
      verticalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    SubstanceStatCardHeader(stat = stat, primaryDoseText = primaryDoseText)
    Text(
        text =
            "${stat.ingestionCount} ${if (stat.ingestionCount == 1) "ingestion" else "ingestions"} · " +
                "${stat.experienceCount} ${if (stat.experienceCount == 1) "experience" else "experiences"}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val metaLine = rememberMetaLine(stat)
    if (metaLine.isNotEmpty()) {
      Text(
          text = metaLine,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun SubstanceStatCardHeader(stat: StatItem, primaryDoseText: String) {
  val spacing = LocalSpacing.current
  Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(spacing.sm),
  ) {
    Text(
        text = stat.substanceName,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.weight(1f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Column(horizontalAlignment = Alignment.End) {
      Text(
          text = primaryDoseText,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
      )
      if (stat.unknownDoseCount > 0 && (stat.knownTotalDose != null || stat.hasMixedUnits)) {
        Text(
            text = "${stat.unknownDoseCount} unknown",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Icon(
        imageVector = Icons.Default.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
    )
  }
}

@Composable
private fun rememberMetaLine(stat: StatItem): String {
  val locales = LocalConfiguration.current.locales
  val locale = if (locales.isEmpty) Locale.ROOT else locales[0]
  return remember(stat.routeCounts, stat.lastUsed, locale) {
    val routes =
        stat.routeCounts.joinToString(" · ") {
          "${it.administrationRoute.displayText.lowercase(locale)} ${it.count}x"
        }
    val formattedDate =
        stat.lastUsed?.let { instant ->
          // Corrupt timestamps can fall outside the supported date range and throw
          runCatching { instant.getStringOfPattern("dd MMM yyyy") }.getOrNull()
        }
    buildList {
          if (routes.isNotBlank()) add(routes)
          if (formattedDate != null) add("Last $formattedDate")
        }
        .joinToString(" · ")
  }
}

private fun formatTotalDose(totalDose: TotalDose): String {
  val value = totalDose.dose.toReadableString()
  val uncertainty =
      totalDose.estimatedDoseStandardDeviation?.let { "±${it.toReadableString()}" }.orEmpty()
  val estimatePrefix =
      if (totalDose.isEstimate && totalDose.estimatedDoseStandardDeviation == null) "~" else ""
  return "$estimatePrefix$value$uncertainty ${totalDose.units}"
}
