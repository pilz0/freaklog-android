package foo.pilz.freaklog.ui.tabs.search.custom

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.components.SectionHeader
import foo.pilz.freaklog.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomRisksEditorScreen(
    navigateBack: () -> Unit,
    viewModel: CustomRisksEditorViewModel = hiltViewModel(),
) {
  val spacing = LocalSpacing.current
  val effects = viewModel.effectsFlow.collectAsStateWithLifecycle().value
  val general = viewModel.generalRisksFlow.collectAsStateWithLifecycle().value
  val longTerm = viewModel.longTermRisksFlow.collectAsStateWithLifecycle().value

  Scaffold(
      topBar = {
        TopAppBar(
            title = {
              Text("Risks & effects", style = MaterialTheme.typography.titleLargeEmphasized)
            },
            navigationIcon = {
              IconButton(onClick = navigateBack, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
              }
            },
            actions = {
              TextButton(onClick = { viewModel.save(navigateBack) }) {
                Text("Save")
              }
            },
        )
      },
  ) { padding ->
    LazyColumn(
        modifier =
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
        contentPadding = PaddingValues(vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
      item { SectionHeader("Effects") }
      item {
        LongTextCard(
            value = effects,
            onChange = viewModel::onEffectsChange,
            label = "Effects",
        )
      }

      item { SectionHeader("Risks") }
      item {
        LongTextCard(
            value = general,
            onChange = viewModel::onGeneralRisksChange,
            label = "General risks",
        )
      }

      item { SectionHeader("Long-term risks") }
      item {
        LongTextCard(
            value = longTerm,
            onChange = viewModel::onLongTermRisksChange,
            label = "Long-term risks",
        )
      }
    }
  }
}

@Composable
private fun LongTextCard(
    value: String,
    onChange: (String) -> Unit,
    label: String,
) {
  val spacing = LocalSpacing.current
  Surface(
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.screenHorizontal),
  ) {
    Column(modifier = Modifier.padding(spacing.lg)) {
      OutlinedTextField(
          value = value,
          onValueChange = onChange,
          label = { Text(label) },
          keyboardOptions =
              KeyboardOptions(
                  keyboardType = KeyboardType.Text,
                  capitalization = KeyboardCapitalization.Sentences,
              ),
          minLines = 4,
          modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}
