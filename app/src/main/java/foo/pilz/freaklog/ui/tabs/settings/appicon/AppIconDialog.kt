package foo.pilz.freaklog.ui.tabs.settings.appicon

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import foo.pilz.freaklog.ui.utils.HapticType

@Composable
fun AppIconDialog(
    visible: Boolean,
    selectedIcon: AppIcon,
    onSelectIcon: (AppIcon) -> Unit,
    onDismiss: () -> Unit,
    performHaptic: (HapticType) -> Unit,
) {
  if (!visible) return
  AlertDialog(
      onDismissRequest = onDismiss,
      title = { Text("App icon") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          AppIcon.entries.forEach { icon ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier =
                    Modifier.fillMaxWidth()
                        .selectable(
                            selected = icon == selectedIcon,
                            role = Role.RadioButton,
                            onClick = {
                              performHaptic(HapticType.CLICK)
                              onSelectIcon(icon)
                            },
                        )
                        .padding(vertical = 4.dp),
            ) {
              AppIconPreview(icon = icon)
              Column(modifier = Modifier.weight(1f)) {
                Text(text = icon.displayName, style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = icon.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              RadioButton(
                  selected = icon == selectedIcon,
                  onClick = null,
              )
            }
          }
          Text(
              text = "Your launcher may take a few seconds to update the icon.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(top = 4.dp),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = onDismiss) {
          Text("Done")
        }
      },
  )
}

@Composable
private fun AppIconPreview(icon: AppIcon) {
  val context = LocalContext.current
  val sizePx = with(LocalDensity.current) { 48.dp.roundToPx() }
  val bitmap =
      remember(icon.previewIconRes, sizePx) {
        ContextCompat.getDrawable(context, icon.previewIconRes)
            ?.toBitmap(width = sizePx, height = sizePx)
            ?.asImageBitmap()
      }
  if (bitmap != null) {
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier.size(48.dp).clip(CircleShape),
    )
  } else {
    Spacer(modifier = Modifier.size(48.dp))
  }
}
