package foo.pilz.freaklog.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import foo.pilz.freaklog.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionHeader(
    text: String,
    content: @Composable RowScope.() -> Unit = {},
) {
  val spacing = LocalSpacing.current
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .padding(start = spacing.screenHorizontal + spacing.xs, end = spacing.xs)
              .padding(top = spacing.md, bottom = spacing.xs),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.weight(1f),
    )
    content()
  }
}
