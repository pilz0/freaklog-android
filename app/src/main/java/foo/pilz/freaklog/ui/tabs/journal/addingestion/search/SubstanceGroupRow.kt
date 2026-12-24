package foo.pilz.freaklog.ui.tabs.journal.addingestion.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import foo.pilz.freaklog.data.room.experiences.relations.SubstanceGroupWithItems
import foo.pilz.freaklog.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SubstanceGroupRow(
    group: SubstanceGroupWithItems,
    onTap: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val subtitle =
      if (group.items.isEmpty()) {
        "No substances"
      } else {
        group.sortedItems.joinToString(", ") { it.substanceName }
      }
  Surface(
      onClick = onTap,
      modifier = Modifier.fillMaxWidth(),
      color = MaterialTheme.colorScheme.surfaceContainer,
  ) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
      Text(
          text = group.group.name,
          style = MaterialTheme.typography.titleMediumEmphasized,
      )
      Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
