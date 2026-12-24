package foo.pilz.freaklog.ui.tabs.journal.addingestion.time

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.ui.utils.getDateWithWeekdayText
import foo.pilz.freaklog.ui.utils.getShortTimeText
import java.time.LocalDateTime

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Suppress("LongMethod")
@Composable
fun TimePointOrRangePicker(
    onChangeTimePickerOption: (option: IngestionTimePickerOption) -> Unit,
    ingestionTimePickerOption: IngestionTimePickerOption,
    localDateTimeStart: LocalDateTime,
    onChangeStartDateOrTime: (LocalDateTime) -> Unit,
    localDateTimeEnd: LocalDateTime,
    onChangeEndDateOrTime: (LocalDateTime) -> Unit,
    /** Off where the screen already offers a "Now" shortcut. */
    showNowButton: Boolean = true,
) {
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Row(
        modifier = Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
      ToggleButton(
          checked = ingestionTimePickerOption == IngestionTimePickerOption.POINT_IN_TIME,
          onCheckedChange = { onChangeTimePickerOption(IngestionTimePickerOption.POINT_IN_TIME) },
          shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
          modifier = Modifier.weight(1f),
      ) {
        Text("Point in time", maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      ToggleButton(
          checked = ingestionTimePickerOption == IngestionTimePickerOption.TIME_RANGE,
          onCheckedChange = { onChangeTimePickerOption(IngestionTimePickerOption.TIME_RANGE) },
          shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
          modifier = Modifier.weight(1f),
      ) {
        Text("Time range", maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
    // Beside the toggle, not after the date and time: there it wraps onto a line of its own.
    if (showNowButton && ingestionTimePickerOption == IngestionTimePickerOption.POINT_IN_TIME) {
      IconButton(
          onClick = { onChangeStartDateOrTime(LocalDateTime.now()) },
          shapes = IconButtonDefaults.shapes(),
      ) {
        Icon(Icons.Default.Update, contentDescription = "Update time to now")
      }
    }
  }
  AnimatedContent(
      targetState = ingestionTimePickerOption,
      label = "ingestionTimePicker",
  ) { option ->
    when (option) {
      IngestionTimePickerOption.POINT_IN_TIME -> {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
          DatePickerButton(
              localDateTime = localDateTimeStart,
              onChange = onChangeStartDateOrTime,
              dateString = localDateTimeStart.getDateWithWeekdayText(),
          )
          TimePickerButton(
              localDateTime = localDateTimeStart,
              onChange = onChangeStartDateOrTime,
              timeString = localDateTimeStart.getShortTimeText(),
              modifier = Modifier.weight(1f),
          )
        }
      }

      IngestionTimePickerOption.TIME_RANGE -> {
        Column {
          Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Start:")
            IconButton(
                onClick = {
                  onChangeStartDateOrTime(LocalDateTime.now())
                }
            ) {
              Icon(
                  Icons.Default.Update,
                  contentDescription = "Update time to now",
              )
            }
          }
          FlowRow(
              horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            DatePickerButton(
                localDateTime = localDateTimeStart,
                onChange = onChangeStartDateOrTime,
                dateString = localDateTimeStart.getDateWithWeekdayText(),
            )
            TimePickerButton(
                localDateTime = localDateTimeStart,
                onChange = onChangeStartDateOrTime,
                timeString = localDateTimeStart.getShortTimeText(),
                modifier = Modifier.weight(1f),
            )
          }
          Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("End:")
            IconButton(
                onClick = {
                  onChangeEndDateOrTime(LocalDateTime.now())
                }
            ) {
              Icon(
                  Icons.Default.Update,
                  contentDescription = "Update time to now",
              )
            }
          }
          FlowRow(
              horizontalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            DatePickerButton(
                localDateTime = localDateTimeEnd,
                onChange = onChangeEndDateOrTime,
                dateString = localDateTimeEnd.getDateWithWeekdayText(),
            )
            TimePickerButton(
                localDateTime = localDateTimeEnd,
                onChange = onChangeEndDateOrTime,
                timeString = localDateTimeEnd.getShortTimeText(),
                modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }
  }
}
