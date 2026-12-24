package foo.pilz.freaklog.ui.tabs.settings.substancegroups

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
fun SubstanceGroupCard(
    group: SubstanceGroupWithItems,
    onClick: () -> Unit,
) {
  val spacing = LocalSpacing.current
  Surface(
      onClick = onClick,
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
        modifier = Modifier.padding(spacing.lg),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
      Text(
          text = group.group.name,
          style = MaterialTheme.typography.titleMediumEmphasized,
      )
      val subtitle =
          if (group.items.isEmpty()) {
            "No substances"
          } else {
            group.sortedItems.joinToString(", ") { it.substanceName }
          }
      Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
      )
    }
  }
}
