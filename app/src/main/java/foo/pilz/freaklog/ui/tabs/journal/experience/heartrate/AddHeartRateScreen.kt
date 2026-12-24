package foo.pilz.freaklog.ui.tabs.journal.experience.heartrate

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.health.connect.client.PermissionController
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.tabs.journal.experience.rating.TimePickerSection
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateHealthConnect
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.utils.hasHealthPermissions
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddHeartRateScreen(
    viewModel: AddHeartRateViewModel = hiltViewModel(),
    navigateBack: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val context = LocalContext.current
  val focusRequester = remember { FocusRequester() }
  val focusManager = LocalFocusManager.current
  val writePermissionLauncher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        if (granted.containsAll(HeartRateHealthConnect.writePermissions)) {
          viewModel.onDoneTap(onDone = navigateBack)
        } else {
          Toast.makeText(context, "Health Connect permission denied", Toast.LENGTH_SHORT).show()
        }
      }
  LaunchedEffect(Unit) {
    focusRequester.requestFocus()
  }
  Scaffold(
      topBar = {
        TopAppBar(
            navigationIcon = { NavigateBackButton() },
            title = {
              Text("Record heart rate", style = MaterialTheme.typography.titleLargeEmphasized)
            },
            actions = {
              SaveHeartRateButton(
                  viewModel = viewModel,
                  onRequestPermission = {
                    writePermissionLauncher.launch(HeartRateHealthConnect.writePermissions)
                  },
                  onDone = navigateBack,
              )
            },
        )
      }
  ) { padding ->
    Column(
        modifier =
            Modifier.padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
      val bpmError = viewModel.bpmError
      OutlinedTextField(
          value = viewModel.bpm,
          onValueChange = viewModel::onChangeBpm,
          label = { Text(text = "Heart rate") },
          trailingIcon = { Text(text = "bpm") },
          isError = bpmError != null,
          keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
      )
      if (bpmError != null) {
        Text(
            text = bpmError,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
      }
      TimePickerSection(
          selectedTime = viewModel.localDateTimeFlow.collectAsStateWithLifecycle().value,
          onTimeChange = viewModel::onChangeTime,
      )
      Spacer(modifier = Modifier.height(spacing.fabBottomPad))
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SaveHeartRateButton(
    viewModel: AddHeartRateViewModel,
    onRequestPermission: () -> Unit,
    onDone: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  IconButton(
      shapes = IconButtonDefaults.shapes(),
      onClick = {
        when {
          !viewModel.isInputValid ->
              Toast.makeText(context, "Enter a valid heart rate", Toast.LENGTH_SHORT).show()
          !isHealthConnectAvailable(context) ->
              Toast.makeText(context, "Health Connect is not available", Toast.LENGTH_SHORT).show()
          else ->
              scope.launch {
                val granted =
                    runCatching {
                          hasHealthPermissions(
                              context,
                              HeartRateHealthConnect.writePermissions,
                          )
                        }
                        .getOrDefault(false)
                if (granted) viewModel.onDoneTap(onDone = onDone) else onRequestPermission()
              }
        }
      },
  ) {
    Icon(
        Icons.Filled.Done,
        contentDescription = "Save",
    )
  }
}
