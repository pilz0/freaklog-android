package foo.pilz.freaklog.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.ui.theme.LocalSpacing

class SegmentedListGroupScope {
  internal val items = mutableListOf<@Composable (ListItemShapes) -> Unit>()

  fun item(content: @Composable (shapes: ListItemShapes) -> Unit) {
    items += content
  }
}

object SegmentedListGroupDefaults {
  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  fun itemColors(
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
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun segmentedListItemColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    leadingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    supportingContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
): ListItemColors =
    SegmentedListGroupDefaults.itemColors(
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
  SegmentedTextRowItem(
      shapes = shapes,
      text = text,
      onClick = onClick,
      modifier = modifier,
      icon = icon,
      subtitle = subtitle,
      tint = tint,
      showChevron = true,
  )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedActionItem(
    shapes: ListItemShapes,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
  SegmentedTextRowItem(
      shapes = shapes,
      text = text,
      onClick = onClick,
      modifier = modifier,
      icon = icon,
      subtitle = subtitle,
      tint = tint,
      showChevron = false,
  )
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedTextRowItem(
    shapes: ListItemShapes,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    icon: ImageVector?,
    subtitle: String?,
    tint: Color,
    showChevron: Boolean,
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
      trailingContent =
          if (showChevron) {
            {
              Icon(
                  imageVector = Icons.Filled.ChevronRight,
                  contentDescription = null,
                  modifier = Modifier.size(spacing.iconSm),
              )
            }
          } else {
            null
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedSwitchItem(
    shapes: ListItemShapes,
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onInfoClick: (() -> Unit)? = null,
) {
  val spacing = LocalSpacing.current
  SegmentedListItem(
      onClick = { onCheckedChange(!checked) },
      shapes = shapes,
      modifier = modifier,
      colors = segmentedListItemColors(),
      contentPadding =
          PaddingValues(
              horizontal = spacing.screenHorizontal,
              vertical = spacing.sm,
          ),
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
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
      },
      content = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
          Text(
              text = text,
              style = MaterialTheme.typography.bodyLarge,
              overflow = TextOverflow.Ellipsis,
              maxLines = 2,
              modifier = Modifier.weight(1f, fill = false),
          )
          if (onInfoClick != null) {
            IconButton(
                onClick = onInfoClick,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(32.dp),
            ) {
              Icon(
                  imageVector = Icons.Outlined.Info,
                  contentDescription = "Show more info",
                  modifier = Modifier.size(18.dp),
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      },
  )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedContentItem(
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    leadingContent: @Composable (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    supportingContent: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
  val spacing = LocalSpacing.current
  val padding =
      PaddingValues(
          horizontal = spacing.screenHorizontal,
          vertical = spacing.md,
      )
  if (onClick != null) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        colors = segmentedListItemColors(),
        contentPadding = padding,
        leadingContent = leadingContent,
        trailingContent = trailingContent,
        supportingContent = supportingContent,
        content = content,
    )
  } else {
    SegmentedListItem(
        shapes = shapes,
        modifier = modifier,
        colors = segmentedListItemColors(),
        contentPadding = padding,
        leadingContent = leadingContent,
        trailingContent = trailingContent,
        supportingContent = supportingContent,
        content = content,
    )
  }
}
