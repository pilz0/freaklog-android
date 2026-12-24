package foo.pilz.freaklog.ui.tabs.journal.addingestion.time

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.data.substances.classes.IngestionCategory

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IngestionCategoryPicker(
    ingestionCategory: IngestionCategory?,
    onIngestionCategoryChange: (IngestionCategory?) -> Unit,
    inheritedCategory: IngestionCategory?,
    modifier: Modifier = Modifier,
) {
  Column(modifier = modifier) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
      val categories = IngestionCategory.entries
      val total = categories.size + 1
      ToggleButton(
          checked = ingestionCategory == null,
          onCheckedChange = { onIngestionCategoryChange(null) },
          shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
          modifier = Modifier.weight(1f),
      ) {
        Text("Default", maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
      categories.forEachIndexed { index, category ->
        val shapes =
            if (index + 1 == total - 1) {
              ButtonGroupDefaults.connectedTrailingButtonShapes()
            } else {
              ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
        ToggleButton(
            checked = ingestionCategory == category,
            onCheckedChange = { onIngestionCategoryChange(category) },
            shapes = shapes,
            modifier = Modifier.weight(1f),
        ) {
          Text(category.displayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }

    AnimatedVisibility(ingestionCategory == null) {
      Row(
          modifier = Modifier.padding(vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
            Icons.Outlined.Info,
            contentDescription = null,
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text =
                "Inherited as ${
                        (inheritedCategory ?: IngestionCategory.DEFAULT_INGESTION_CATEGORY)
                            .displayText
                    }",
            style = MaterialTheme.typography.bodySmall,
        )
      }
    }
  }
}
