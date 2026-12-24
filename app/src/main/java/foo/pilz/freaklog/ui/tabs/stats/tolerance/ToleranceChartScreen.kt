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

package foo.pilz.freaklog.ui.tabs.stats.tolerance

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.components.EmptyScreenDisclaimer
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.theme.horizontalPadding
import foo.pilz.freaklog.ui.utils.getStringOfPattern
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

private val TOLERANCE_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
fun ToleranceChartScreen(
    viewModel: ToleranceChartViewModel = hiltViewModel(),
) {
  val toleranceData by viewModel.toleranceDataFlow.collectAsStateWithLifecycle()
  val sinceDate by viewModel.sinceDate.collectAsStateWithLifecycle()
  val isTimeRelative by viewModel.isTimeRelative.collectAsStateWithLifecycle()

  ToleranceChartScreenContent(
      toleranceData = toleranceData,
      sinceDate = sinceDate,
      isTimeRelative = isTimeRelative,
      onChangeSinceDate = viewModel::setSinceDate,
      onChangeIsTimeRelative = viewModel::setIsTimeRelative,
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ToleranceChartScreenContent(
    toleranceData: ToleranceData,
    sinceDate: Instant,
    isTimeRelative: Boolean,
    onChangeSinceDate: (Instant) -> Unit,
    onChangeIsTimeRelative: (Boolean) -> Unit,
) {
  var showDatePicker by remember { mutableStateOf(false) }
  var showLimitationsSheet by remember { mutableStateOf(false) }
  var showInfoSheet by remember { mutableStateOf(false) }

  Scaffold(
      topBar = {
        TopAppBar(
            navigationIcon = { NavigateBackButton() },
            title = {
              Text(
                  text = "Tolerance",
                  style = MaterialTheme.typography.titleLargeEmphasized,
              )
            },
        )
      }
  ) { padding ->
    Column(
        modifier =
            Modifier.fillMaxSize()
                .padding(padding)
                .padding(horizontal = horizontalPadding)
                .verticalScroll(rememberScrollState())
    ) {
      // Settings Area
      Row(
          modifier =
              Modifier.fillMaxWidth()
                  .padding(vertical = 8.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .clickable { showDatePicker = true }
                  .padding(vertical = 8.dp, horizontal = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = "Start date",
            style = MaterialTheme.typography.bodyLarge,
        )
        val localDate = sinceDate.atZone(ZoneId.systemDefault()).toLocalDate()
        Text(
            text = localDate.format(TOLERANCE_DATE_FORMATTER),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).padding(horizontal = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
            text = "Relative time",
            style = MaterialTheme.typography.bodyLarge,
        )
        Switch(
            checked = isTimeRelative,
            onCheckedChange = onChangeIsTimeRelative,
        )
      }

      Spacer(modifier = Modifier.height(16.dp))

      if (toleranceData.toleranceWindows.isEmpty()) {
        EmptyScreenDisclaimer(
            title = "No ingestions with tolerance info",
            description = "Ingestions with tolerance curves in this range will appear here.",
        )
      } else {
        ToleranceChart(
            toleranceWindows = toleranceData.toleranceWindows,
            isTimeRelative = isTimeRelative,
            sinceDate = sinceDate,
        )
      }

      Spacer(modifier = Modifier.height(16.dp))

      val excluded = toleranceData.substancesInIngestionsButNotChart
      if (excluded.isNotEmpty()) {
        Text(
            text = "Excluding ${joinNames(excluded)} because of missing tolerance info",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Spacer(modifier = Modifier.height(24.dp))

      InfoRow(
          title = "Chart limitations",
          onClick = { showLimitationsSheet = true },
      )

      Spacer(modifier = Modifier.height(8.dp))

      InfoRow(
          title = "Tolerance info",
          onClick = { showInfoSheet = true },
      )

      Spacer(modifier = Modifier.height(32.dp))
    }
  }

  if (showDatePicker) {
    val datePickerState =
        rememberDatePickerState(initialSelectedDateMillis = instantToDatePickerUtcMillis(sinceDate))
    DatePickerDialog(
        onDismissRequest = { showDatePicker = false },
        confirmButton = {
          TextButton(
              onClick = {
                datePickerState.selectedDateMillis?.let { millis ->
                  onChangeSinceDate(datePickerUtcMillisToInstant(millis))
                }
                showDatePicker = false
              }
          ) {
            Text("OK")
          }
        },
        dismissButton = {
          TextButton(onClick = { showDatePicker = false }) {
            Text("Cancel")
          }
        },
    ) {
      DatePicker(state = datePickerState)
    }
  }

  if (showLimitationsSheet) {
    ChartLimitationsSheet(onDismissRequest = { showLimitationsSheet = false })
  }

  if (showInfoSheet) {
    ToleranceInfoSheet(onDismissRequest = { showInfoSheet = false })
  }
}

@Composable
fun InfoRow(
    title: String,
    onClick: () -> Unit,
) {
  Surface(
      onClick = onClick,
      modifier = Modifier.fillMaxWidth(),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
  ) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Default.Info, // Or a specific icon if needed
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
      }
      Icon(
          imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun ToleranceChart(
    toleranceWindows: List<ToleranceWindow>,
    isTimeRelative: Boolean,
    sinceDate: Instant,
) {
  val isDarkTheme = isSystemInDarkTheme()

  if (toleranceWindows.isEmpty()) return

  val bounds =
      remember(toleranceWindows, sinceDate) {
        val currentNow = Instant.now()
        val maxInWindows = toleranceWindows.maxOfOrNull { it.end } ?: currentNow
        val resolvedMax = if (maxInWindows > currentNow) maxInWindows else currentNow
        val duration = Duration.between(sinceDate, resolvedMax).toMillis().coerceAtLeast(1L)
        ToleranceChartBounds(
            maxTime = resolvedMax,
            totalDuration = duration,
            nowMillis = currentNow.toEpochMilli(),
            minTimeMillis = sinceDate.toEpochMilli(),
            maxTimeMillis = resolvedMax.toEpochMilli(),
        )
      }
  val minTime = sinceDate

  // Distinct substances, sorted if needed. The input list toleranceWindows contains all windows.
  // We need to know which substance goes to which row.
  // The view model seems to provide them sorted by name or so.
  val substanceNames =
      remember(toleranceWindows) { toleranceWindows.map { it.substanceName }.distinct().sorted() }
  val substanceIndexByName =
      remember(substanceNames) {
        substanceNames.withIndex().associate { (index, name) -> name to index }
      }
  val numberOfRows = substanceNames.size

  val rowHeight = 32.dp
  val chartHeight = rowHeight * numberOfRows

  Column(modifier = Modifier.fillMaxWidth()) {
    Row(modifier = Modifier.fillMaxWidth()) {
      // Substance Labels Column
      Column(
          modifier =
              Modifier.width(100.dp) // Fixed width for labels
                  .padding(end = 8.dp)
      ) {
        substanceNames.forEach { name ->
          Box(
              modifier = Modifier.height(rowHeight),
              contentAlignment = Alignment.CenterStart,
          ) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      // Chart Area
      val nowLineColor = MaterialTheme.colorScheme.onSurface
      val gridColor =
          if (isDarkTheme) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.1f)
      val gridStepMillis =
          remember(bounds.totalDuration) { adaptiveGridStepMillis(bounds.totalDuration) }
      Box(
          modifier =
              Modifier.weight(1f).height(chartHeight).drawWithCache {
                val canvasWidth = size.width
                val canvasHeight = size.height
                val singleRowHeight = canvasHeight / numberOfRows
                val cornerRadiusPx = 4.dp.toPx()
                val cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                val barHeight = singleRowHeight * 0.6f
                val barTopOffset = (singleRowHeight - barHeight) / 2f
                onDrawBehind {
                  var currentGridTime = bounds.minTimeMillis
                  while (currentGridTime <= bounds.maxTimeMillis) {
                    val gridX =
                        ((currentGridTime - bounds.minTimeMillis).toFloat() /
                            bounds.totalDuration) * canvasWidth
                    if (gridX in 0f..canvasWidth) {
                      drawLine(
                          color = gridColor,
                          start = Offset(gridX, 0f),
                          end = Offset(gridX, canvasHeight),
                          strokeWidth = 1f,
                      )
                    }
                    currentGridTime += gridStepMillis
                  }

                  toleranceWindows.forEach { window ->
                    val substanceIndex = substanceIndexByName[window.substanceName] ?: -1
                    if (substanceIndex >= 0) {
                      val startMillis =
                          window.start.toEpochMilli().coerceAtLeast(bounds.minTimeMillis)
                      val endMillis = window.end.toEpochMilli()

                      if (endMillis > bounds.minTimeMillis) {
                        val startX =
                            ((startMillis - bounds.minTimeMillis).toFloat() /
                                bounds.totalDuration) * canvasWidth
                        val endX =
                            ((endMillis - bounds.minTimeMillis).toFloat() / bounds.totalDuration) *
                                canvasWidth
                        val topY = substanceIndex * singleRowHeight
                        val barWidth = (endX - startX).coerceAtLeast(2f)

                        drawRoundRect(
                            color = window.barColor(isDarkTheme),
                            topLeft = Offset(startX, topY + barTopOffset),
                            size = Size(barWidth, barHeight),
                            cornerRadius = cornerRadius,
                        )
                      }
                    }
                  }

                  // Draw current time line
                  val nowX =
                      ((bounds.nowMillis - bounds.minTimeMillis).toFloat() / bounds.totalDuration) *
                          canvasWidth
                  if (nowX in 0f..canvasWidth) {
                    drawLine(
                        color = nowLineColor,
                        start = Offset(nowX, 0f),
                        end = Offset(nowX, canvasHeight),
                        strokeWidth = 2f,
                    )
                  }
                }
              }
      )
    }

    // Time labels below chart
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 100.dp) // Align with chart start
    ) {
      Box(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
        Text(
            text =
                if (isTimeRelative) getRelativeTimeLabel(minTime)
                else minTime.getStringOfPattern("MMM d"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterStart),
        )

        // We could add more intermediate labels if needed

        Text(
            text =
                if (isTimeRelative) getRelativeTimeLabel(bounds.maxTime)
                else bounds.maxTime.getStringOfPattern("MMM d"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
      }
    }
  }
}

private fun getRelativeTimeLabel(time: Instant): String {
  val now = Instant.now()
  val duration = Duration.between(time, now)

  return when {
    duration.isNegative -> {
      val absDuration = duration.abs()
      when {
        absDuration.toDays() > 0 -> "in ${absDuration.toDays()}d"
        absDuration.toHours() > 0 -> "in ${absDuration.toHours()}h"
        else -> "in ${absDuration.toMinutes()}m"
      }
    }
    duration.toDays() > 0 -> "${duration.toDays()}d ago"
    duration.toHours() > 0 -> "${duration.toHours()}h ago"
    else -> "${duration.toMinutes()}m ago"
  }
}

@Preview
@Composable
fun ToleranceChartScreenPreview() {
  val now = Instant.now()
  val lsdWindow =
      ToleranceWindow(
          substanceName = "Cocaine",
          start = now.minus(10, ChronoUnit.DAYS),
          end = now.plus(4, ChronoUnit.DAYS),
          toleranceType = ToleranceType.FULL,
          substanceColor = Color(0xFFFF453A), // Red-ish color
      )
  val mushroomsWindow =
      ToleranceWindow(
          substanceName = "Mephedrone",
          start = now.minus(2, ChronoUnit.DAYS),
          end = now.plus(5, ChronoUnit.DAYS),
          toleranceType = ToleranceType.HALF,
          substanceColor = Color(0xFF32D74B), // Green-ish color
      )

  ToleranceChartScreenContent(
      toleranceData =
          ToleranceData(
              toleranceWindows = listOf(lsdWindow, mushroomsWindow),
              numberOfSubstancesInChart = 2,
              substancesInIngestionsButNotChart = listOf("DMT", "2C-B"),
              substanceCompanions = emptyList(),
          ),
      sinceDate = Instant.now().minus(Duration.ofDays(90)),
      isTimeRelative = false,
      onChangeSinceDate = {},
      onChangeIsTimeRelative = {},
  )
}

/** "A", "A and B", "A, B, and C". */
internal fun joinNames(names: List<String>): String =
    when (names.size) {
      0 -> ""
      1 -> names[0]
      2 -> "${names[0]} and ${names[1]}"
      else -> names.dropLast(1).joinToString(", ") + ", and " + names.last()
    }

internal fun instantToDatePickerUtcMillis(
    instant: Instant,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Long =
    instant.atZone(zoneId).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

internal fun datePickerUtcMillisToInstant(
    utcMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Instant =
    Instant.ofEpochMilli(utcMillis)
        .atZone(ZoneOffset.UTC)
        .toLocalDate()
        .atStartOfDay(zoneId)
        .toInstant()

private data class ToleranceChartBounds(
    val maxTime: Instant,
    val totalDuration: Long,
    val nowMillis: Long,
    val minTimeMillis: Long,
    val maxTimeMillis: Long,
)

private val GRID_STEP_DAYS = longArrayOf(7L, 14L, 30L, 90L, 180L, 365L)

private fun adaptiveGridStepMillis(totalDurationMillis: Long): Long {
  val dayMillis = Duration.ofDays(1).toMillis()
  for (days in GRID_STEP_DAYS) {
    val step = days * dayMillis
    if (totalDurationMillis / step <= 30L) return step
  }
  return (totalDurationMillis / 30L).coerceAtLeast(dayMillis)
}
