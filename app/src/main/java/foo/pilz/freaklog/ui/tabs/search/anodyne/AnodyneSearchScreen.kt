package foo.pilz.freaklog.ui.tabs.search.anodyne

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.anodyne.model.AnodyneIndexEntry
import foo.pilz.freaklog.ui.theme.horizontalPadding
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.rememberHaptic

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AnodyneSearchScreen(
    viewModel: AnodyneSearchViewModel = hiltViewModel(),
    navigateBack: () -> Unit,
    navigateToSubstance: (String) -> Unit,
) {
  val query by viewModel.queryFlow.collectAsStateWithLifecycle()
  val state by viewModel.state.collectAsStateWithLifecycle()
  val performHaptic = rememberHaptic()

  Scaffold(
      topBar = {
        TopAppBar(
            title = {
              Text("AnodyneWiki Search", style = MaterialTheme.typography.titleLargeEmphasized)
            },
            navigationIcon = {
              IconButton(
                  onClick = {
                    performHaptic(HapticType.CLICK)
                    navigateBack()
                  },
                  shapes = IconButtonDefaults.shapes(),
              ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
              }
            },
            actions = {
              IconButton(
                  onClick = {
                    performHaptic(HapticType.CLICK)
                    viewModel.refresh()
                  },
                  shapes = IconButtonDefaults.shapes(),
              ) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
              }
            },
        )
      },
  ) { padding ->
    Column(
        modifier = Modifier.padding(padding).fillMaxSize(),
    ) {
      AnodyneSearchField(query = query, onQueryChange = viewModel::onQueryChange)

      AnodyneSearchContent(
          state = state,
          query = query,
          onRetry = viewModel::refresh,
          onSelectEntry = { entry ->
            performHaptic(HapticType.SELECTION)
            navigateToSubstance(entry.title)
          },
      )
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AnodyneSearchField(query: String, onQueryChange: (String) -> Unit) {
  Surface(
      modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 8.dp),
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Search substances, aliases, classes...") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
          if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                shapes = IconButtonDefaults.shapes(),
            ) {
              Icon(Icons.Outlined.Clear, contentDescription = "Clear")
            }
          }
        },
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

@Composable
private fun AnodyneSearchContent(
    state: AnodyneSearchState,
    query: String,
    onRetry: () -> Unit,
    onSelectEntry: (AnodyneIndexEntry) -> Unit,
) {
  when (state) {
    is AnodyneSearchState.Loading -> {
      Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator()
      }
    }
    is AnodyneSearchState.Error -> {
      Box(
          modifier = Modifier.fillMaxSize().padding(24.dp),
          contentAlignment = Alignment.Center,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(
              text = state.message,
              color = MaterialTheme.colorScheme.error,
              style = MaterialTheme.typography.bodyMedium,
          )
          Spacer(Modifier.height(16.dp))
          Button(onClick = onRetry) {
            Text("Retry")
          }
        }
      }
    }
    is AnodyneSearchState.Success -> {
      if (state.entries.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
          Text(
              text =
                  if (query.isBlank()) "No substances found in index"
                  else "No matching substance found",
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
          itemsIndexed(
              state.entries,
              key = { index, entry -> "${index}_${entry.title}" },
              contentType = { _, _ -> "entry" },
          ) { _, entry ->
            AnodyneIndexEntryRow(
                entry = entry,
                onClick = { onSelectEntry(entry) },
            )
            HorizontalDivider()
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnodyneIndexEntryRow(
    entry: AnodyneIndexEntry,
    onClick: () -> Unit,
) {
  Column(
      modifier =
          Modifier.fillMaxWidth()
              .clickable(onClick = onClick)
              .padding(horizontal = horizontalPadding, vertical = 12.dp),
  ) {
    Text(
        text = entry.title,
        style = MaterialTheme.typography.titleMedium,
    )
    if (entry.abbreviations.isNotEmpty()) {
      val abbrevText = remember(entry.abbreviations) { entry.abbreviations.joinToString(" · ") }
      Text(
          text = abbrevText,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    val classes = remember(entry.classes) { entry.classes.distinct().take(4) }
    if (classes.isNotEmpty()) {
      Spacer(Modifier.height(4.dp))
      FlowRow(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        classes.forEach { tag ->
          SuggestionChip(
              onClick = onClick,
              label = {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall,
                )
              },
              colors =
                  SuggestionChipDefaults.suggestionChipColors(
                      containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                  ),
              border = null,
          )
        }
      }
    }
  }
}
