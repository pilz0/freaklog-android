package foo.pilz.freaklog.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import foo.pilz.freaklog.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun segmentedListItemColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    leadingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    supportingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
): ListItemColors =
    ListItemDefaults.segmentedColors(
        containerColor = containerColor,
        contentColor = contentColor,
        leadingContentColor = leadingContentColor,
        trailingContentColor = trailingContentColor,
        supportingContentColor = supportingContentColor,
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedListGroup(
    modifier: Modifier = Modifier,
    content: SegmentedListGroupScope.() -> Unit,
) {
  val scope = SegmentedListGroupScope().apply(content)
  val count = scope.items.size
  if (count == 0) return

  Column(
      modifier = modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
  ) {
    scope.items.forEachIndexed { index, itemContent ->
      itemContent(ListItemDefaults.segmentedShapes(index = index, count = count))
    }
  }
}

class SegmentedListGroupScope {
  internal val items = mutableListOf<@Composable (ListItemShapes) -> Unit>()

  fun item(content: @Composable (shapes: ListItemShapes) -> Unit) {
    items += content
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedNavigationItem(
    shapes: ListItemShapes,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  val spacing = LocalSpacing.current
  val isDestructive = tint == MaterialTheme.colorScheme.error
  SegmentedListItem(
      onClick = onClick,
      shapes = shapes,
      modifier = modifier,
      colors =
          segmentedListItemColors(
              contentColor = if (isDestructive) tint else MaterialTheme.colorScheme.onSurface,
              leadingContentColor = tint,
              trailingContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
          ),
      contentPadding =
          PaddingValues(
              horizontal = spacing.screenHorizontal,
              vertical = spacing.md,
          ),
      leadingContent =
          icon?.let {
            {
              Icon(
                  imageVector = it,
                  contentDescription = null,
                  modifier = Modifier.size(spacing.iconMd),
              )
            }
          },
      supportingContent =
          subtitle?.let {
            {
              Text(
                  text = it,
                  style = MaterialTheme.typography.bodyMedium,
              )
            }
          },
      trailingContent = {
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            modifier = Modifier.size(spacing.iconSm),
        )
      },
      content = {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
      },
  )
}
