package foo.pilz.freaklog.ui.tabs.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.CustomColorDialog
import foo.pilz.freaklog.ui.theme.horizontalPadding
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.rememberHaptic

/** [accentColor] is null while the app follows the system's Material You colors. */
@Composable
internal fun AccentColorRow(accentColor: Int?, onSelect: (Int?) -> Unit) {
  val performHaptic = rememberHaptic()
  var isPickingColor by remember { mutableStateOf(false) }
  Column(modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp)) {
    Text(text = "Accent color", style = MaterialTheme.typography.bodyLarge)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
      SegmentedButton(
          selected = accentColor == null,
          onClick = {
            performHaptic(HapticType.CLICK)
            onSelect(null)
          },
          shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
          label = { Text("System") },
      )
      SegmentedButton(
          selected = accentColor != null,
          onClick = {
            performHaptic(HapticType.CLICK)
            isPickingColor = true
          },
          shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
          label = { Text("Custom") },
      )
    }
  }
  if (isPickingColor) {
    CustomColorDialog(
        initialColor =
            AdaptiveColor.Custom(accentColor ?: MaterialTheme.colorScheme.primary.toArgb()),
        onDismiss = { isPickingColor = false },
        onPick = {
          isPickingColor = false
          onSelect(it.argb)
        },
    )
  }
}
