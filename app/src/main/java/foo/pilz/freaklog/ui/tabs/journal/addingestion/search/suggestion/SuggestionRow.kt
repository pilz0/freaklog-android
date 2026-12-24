package foo.pilz.freaklog.ui.tabs.journal.addingestion.search.suggestion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.ui.components.segmentedListItemColors
import foo.pilz.freaklog.ui.tabs.journal.addingestion.search.suggestion.models.DoseAndUnit
import foo.pilz.freaklog.ui.tabs.journal.addingestion.search.suggestion.models.Suggestion
import foo.pilz.freaklog.ui.tabs.search.substance.roa.toReadableString
import foo.pilz.freaklog.ui.theme.LocalSpacing

@Preview(showBackground = true)
@Composable
fun SuggestionRowPreview(
    @PreviewParameter(SubstanceSuggestionProvider::class) suggestion: Suggestion
) {
  SuggestionRow(
      suggestion = suggestion,
      navigateToDose = { _: String, _: AdministrationRoute -> },
      navigateToCustomUnitChooseDose = {},
      navigateToCustomDose = { _: String, _: AdministrationRoute -> },
      navigateToChooseTime = {
          _: String,
          _: AdministrationRoute,
          _: Double?,
          _: String?,
          _: Boolean,
          _: Double?,
          _: Int? ->
      },
  )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SuggestionRow(
    suggestion: Suggestion,
    navigateToDose: (substanceName: String, route: AdministrationRoute) -> Unit,
    navigateToCustomUnitChooseDose: (customUnitId: Int) -> Unit,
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
    shapes: ListItemShapes? = null,
) {
  when (suggestion) {
    is Suggestion.CustomSubstanceSuggestion ->
        CustomSubstanceSuggestionRow(
            customSubstanceSuggestion = suggestion,
            navigateToCustomDose = navigateToCustomDose,
            navigateToChooseTime = navigateToChooseTime,
            shapes = shapes,
        )
    is Suggestion.CustomUnitSuggestion ->
        CustomUnitSuggestionRow(
            customUnitSuggestion = suggestion,
            navigateToCustomUnitChooseDose = navigateToCustomUnitChooseDose,
            navigateToChooseTime = navigateToChooseTime,
            shapes = shapes,
        )
    is Suggestion.PureSubstanceSuggestion ->
        PureSubstanceSuggestionRow(
            pureSubstanceSuggestion = suggestion,
            navigateToDose = navigateToDose,
            navigateToChooseTime = navigateToChooseTime,
            shapes = shapes,
        )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PureSubstanceSuggestionRow(
    pureSubstanceSuggestion: Suggestion.PureSubstanceSuggestion,
    navigateToDose: (substanceName: String, route: AdministrationRoute) -> Unit,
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
    shapes: ListItemShapes? = null,
) {
  val isDarkTheme = isSystemInDarkTheme()
  SuggestionCard(
      color = pureSubstanceSuggestion.adaptiveColor.getComposeColor(isDarkTheme),
      title =
          "${pureSubstanceSuggestion.substanceName} ${pureSubstanceSuggestion.administrationRoute.displayText.lowercase()}",
      onOtherDose = {
        navigateToDose(
            pureSubstanceSuggestion.substanceName,
            pureSubstanceSuggestion.administrationRoute,
        )
      },
      shapes = shapes,
  ) {
    pureSubstanceSuggestion.dosesAndUnit.forEach { doseAndUnit ->
      DoseSuggestionPill(
          label = formatDoseSuggestionLabel(doseAndUnit),
          onClick = {
            navigateToChooseTime(
                pureSubstanceSuggestion.substanceName,
                pureSubstanceSuggestion.administrationRoute,
                doseAndUnit.dose,
                doseAndUnit.unit,
                doseAndUnit.isEstimate,
                doseAndUnit.estimatedDoseStandardDeviation,
                null,
            )
          },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomUnitSuggestionRow(
    customUnitSuggestion: Suggestion.CustomUnitSuggestion,
    navigateToCustomUnitChooseDose: (customUnitId: Int) -> Unit,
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
    shapes: ListItemShapes? = null,
) {
  val customUnit = customUnitSuggestion.customUnit
  val isDarkTheme = isSystemInDarkTheme()
  SuggestionCard(
      color = customUnitSuggestion.adaptiveColor.getComposeColor(isDarkTheme),
      title =
          "${customUnit.substanceName} ${customUnit.administrationRoute.displayText.lowercase()}, ${customUnit.name}",
      onOtherDose = { navigateToCustomUnitChooseDose(customUnit.id) },
      shapes = shapes,
  ) {
    customUnitSuggestion.dosesAndUnit.forEach { customUnitDose ->
      DoseSuggestionPill(
          label = customUnitDose.getDoseDescription(customUnit.getPluralizableUnit()),
          onClick = {
            navigateToChooseTime(
                customUnit.substanceName,
                customUnit.administrationRoute,
                customUnitDose.dose,
                customUnit.unit,
                customUnitDose.isEstimate,
                customUnitDose.estimatedDoseStandardDeviation,
                customUnit.id,
            )
          },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomSubstanceSuggestionRow(
    customSubstanceSuggestion: Suggestion.CustomSubstanceSuggestion,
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
    shapes: ListItemShapes? = null,
) {
  val isDarkTheme = isSystemInDarkTheme()
  SuggestionCard(
      color = customSubstanceSuggestion.adaptiveColor.getComposeColor(isDarkTheme),
      title =
          "${customSubstanceSuggestion.customSubstance.name} ${customSubstanceSuggestion.administrationRoute.displayText.lowercase()}",
      onOtherDose = {
        navigateToCustomDose(
            customSubstanceSuggestion.customSubstance.name,
            customSubstanceSuggestion.administrationRoute,
        )
      },
      shapes = shapes,
  ) {
    customSubstanceSuggestion.dosesAndUnit.forEach { doseAndUnit ->
      DoseSuggestionPill(
          label = formatDoseSuggestionLabel(doseAndUnit),
          onClick = {
            navigateToChooseTime(
                customSubstanceSuggestion.customSubstance.name,
                customSubstanceSuggestion.administrationRoute,
                doseAndUnit.dose,
                doseAndUnit.unit,
                doseAndUnit.isEstimate,
                doseAndUnit.estimatedDoseStandardDeviation,
                null,
            )
          },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SuggestionCard(
    color: Color,
    title: String,
    onOtherDose: () -> Unit,
    shapes: ListItemShapes?,
    content: @Composable () -> Unit,
) {
  val spacing = LocalSpacing.current
  val body: @Composable () -> Unit = {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(
          modifier = Modifier.size(16.dp).clip(CircleShape).background(color),
      )
      Column(
          modifier = Modifier.weight(1f),
          verticalArrangement = Arrangement.spacedBy(spacing.xs),
      ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmallEmphasized,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
          SuggestionPillsLayout(
              horizontalSpacing = 6.dp,
              verticalSpacing = 6.dp,
              maxLines = 2,
              modifier = Modifier.fillMaxWidth(),
          ) {
            content()
            OtherDosePill(onClick = onOtherDose)
          }
        }
      }
    }
  }

  if (shapes != null) {
    SegmentedListItem(
        shapes = shapes,
        colors = segmentedListItemColors(),
        contentPadding =
            PaddingValues(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
        content = body,
    )
  } else {
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm)
    ) {
      body()
    }
  }
}

@Composable
private fun SuggestionPillsLayout(
    horizontalSpacing: Dp,
    verticalSpacing: Dp,
    maxLines: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
  Layout(
      modifier = modifier,
      content = content,
  ) { measurables, constraints ->
    if (measurables.isEmpty()) {
      return@Layout layout(0, 0) {}
    }
    val hGap = horizontalSpacing.roundToPx()
    val vGap = verticalSpacing.roundToPx()
    val maxWidth = constraints.maxWidth
    val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
    val otherPlaceable = measurables.last().measure(childConstraints)
    val dosePlaceables = measurables.dropLast(1).map { it.measure(childConstraints) }
    val rows = packSuggestionRows(dosePlaceables, otherPlaceable, maxWidth, hGap, maxLines)
    val rowHeights = rows.map { row -> row.maxOf { it.height } }
    val totalHeight = rowHeights.sum() + vGap * (rows.size - 1).coerceAtLeast(0)
    val totalWidth =
        rows.maxOfOrNull { row ->
          row.sumOf { it.width } + hGap * (row.size - 1).coerceAtLeast(0)
        } ?: 0

    layout(
        width = totalWidth.coerceIn(constraints.minWidth, constraints.maxWidth),
        height = totalHeight.coerceIn(constraints.minHeight, constraints.maxHeight),
    ) {
      var y = 0
      rows.forEachIndexed { rowIndex, row ->
        val rowHeight = rowHeights[rowIndex]
        var x = 0
        row.forEach { placeable ->
          val yOffset = (rowHeight - placeable.height) / 2
          placeable.placeRelative(x = x, y = y + yOffset)
          x += placeable.width + hGap
        }
        y += rowHeight + vGap
      }
    }
  }
}

private fun packSuggestionRows(
    dosePlaceables: List<Placeable>,
    otherPlaceable: Placeable,
    maxWidth: Int,
    hGap: Int,
    maxLines: Int,
): MutableList<MutableList<Placeable>> {
  val rows = mutableListOf<MutableList<Placeable>>()
  var currentRow = mutableListOf<Placeable>()
  var currentRowWidth = 0
  for (pill in dosePlaceables) {
    val neededWidth = if (currentRow.isEmpty()) pill.width else currentRowWidth + hGap + pill.width
    if (neededWidth <= maxWidth || currentRow.isEmpty()) {
      currentRow.add(pill)
      currentRowWidth = neededWidth
    } else if (rows.size + 1 < maxLines) {
      rows.add(currentRow)
      currentRow = mutableListOf(pill)
      currentRowWidth = pill.width
    } else {
      break
    }
  }
  if (currentRow.isNotEmpty()) rows.add(currentRow)
  appendOtherDosePill(rows, otherPlaceable, maxWidth, hGap, maxLines)
  return rows
}

private fun appendOtherDosePill(
    rows: MutableList<MutableList<Placeable>>,
    otherPlaceable: Placeable,
    maxWidth: Int,
    hGap: Int,
    maxLines: Int,
) {
  if (rows.isEmpty()) {
    rows.add(mutableListOf(otherPlaceable))
    return
  }
  val lastRow = rows.last()
  var lastRowWidth = lastRow.sumOf { it.width } + hGap * (lastRow.size - 1).coerceAtLeast(0)
  if (lastRowWidth + hGap + otherPlaceable.width <= maxWidth) {
    lastRow.add(otherPlaceable)
  } else if (rows.size < maxLines) {
    rows.add(mutableListOf(otherPlaceable))
  } else {
    while (lastRow.isNotEmpty() && lastRowWidth + hGap + otherPlaceable.width > maxWidth) {
      val removed = lastRow.removeAt(lastRow.lastIndex)
      lastRowWidth -= removed.width
      if (lastRow.isNotEmpty()) lastRowWidth -= hGap
    }
    lastRow.add(otherPlaceable)
  }
}

@Composable
private fun DoseSuggestionPill(
    label: String,
    onClick: () -> Unit,
) {
  Surface(
      onClick = onClick,
      shape = CircleShape,
      color = MaterialTheme.colorScheme.secondaryContainer,
      contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
  ) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

@Composable
private fun OtherDosePill(
    onClick: () -> Unit,
) {
  Surface(
      onClick = onClick,
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surfaceContainerHighest,
      contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
      Icon(
          imageVector = Icons.Default.Keyboard,
          contentDescription = null,
          modifier = Modifier.size(14.dp),
      )
      Text(
          text = "Other",
          style = MaterialTheme.typography.labelMedium,
          maxLines = 1,
      )
    }
  }
}

private fun formatDoseSuggestionLabel(doseAndUnit: DoseAndUnit): String {
  val dose = doseAndUnit.dose ?: return "Unknown"
  val description = "${dose.toReadableString()} ${doseAndUnit.unit}"
  return if (doseAndUnit.isEstimate) {
    if (doseAndUnit.estimatedDoseStandardDeviation != null) {
      "${dose.toReadableString()}±${doseAndUnit.estimatedDoseStandardDeviation.toReadableString()} ${doseAndUnit.unit}"
    } else {
      "~$description"
    }
  } else {
    description
  }
}
