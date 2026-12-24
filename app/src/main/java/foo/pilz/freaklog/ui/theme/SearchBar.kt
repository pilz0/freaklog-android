package foo.pilz.freaklog.ui.theme

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchBar(
    searchText: String,
    onChangeSearchText: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
  val focusManager = LocalFocusManager.current

  val spacing = LocalSpacing.current
  Surface(
      modifier =
          modifier
              .fillMaxWidth()
              .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    TextField(
        value = searchText,
        onValueChange = onChangeSearchText,
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
        trailingIcon = {
          if (searchText.isNotEmpty()) {
            IconButton(
                onClick = { onChangeSearchText("") },
                shapes = IconButtonDefaults.shapes(),
            ) {
              Icon(Icons.Default.Close, contentDescription = "Clear")
            }
          }
        },
        placeholder = { Text(placeholder) },
        modifier = Modifier.fillMaxWidth(),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        keyboardOptions =
            KeyboardOptions.Default.copy(
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
                capitalization = KeyboardCapitalization.Words,
            ),
        singleLine = true,
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
    )
  }
}
