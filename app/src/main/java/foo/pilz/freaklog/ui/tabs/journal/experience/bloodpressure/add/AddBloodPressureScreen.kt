package foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.add

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.BloodPressureScreenContent
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureHealthConnect
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.utils.hasHealthPermissions
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddBloodPressureScreen(
    viewModel: AddBloodPressureViewModel = hiltViewModel(),
    navigateBack: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val context = LocalContext.current
  val writePermissionLauncher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        if (granted.containsAll(BloodPressureHealthConnect.writePermissions)) {
          viewModel.onDoneTap(onDone = navigateBack)
        } else {
          Toast.makeText(context, "Health Connect permission denied", Toast.LENGTH_SHORT).show()
        }
      }
  Scaffold(
      topBar = {
        TopAppBar(
            navigationIcon = { NavigateBackButton() },
            title = {
              Text(
                  "Add blood pressure measurement",
                  style = MaterialTheme.typography.titleLargeEmphasized,
              )
            },
            actions = {
              SaveBloodPressureButton(
                  viewModel = viewModel,
                  onRequestPermission = {
                    writePermissionLauncher.launch(BloodPressureHealthConnect.writePermissions)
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
      BloodPressureScreenContent(
          selectedTime = viewModel.localDateTimeFlow.collectAsStateWithLifecycle().value,
          onTimeChange = viewModel::onChangeTime,
          diastolic = viewModel.diastolic,
          systolic = viewModel.systolic,
          onDiastolicChange = viewModel::onChangeDiastolic,
          onSystolicChange = viewModel::onChangeSystolic,
          shouldFocusTextFieldOnAppear = true,
          systolicError = viewModel.fieldErrors.systolic,
          diastolicError = viewModel.fieldErrors.diastolic,
      )
    }
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SaveBloodPressureButton(
    viewModel: AddBloodPressureViewModel,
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
              Toast.makeText(
                      context,
                      "Enter valid systolic and diastolic values",
                      Toast.LENGTH_SHORT,
                  )
                  .show()
          !isHealthConnectAvailable(context) ->
              Toast.makeText(
                      context,
                      "Health Connect is not available",
                      Toast.LENGTH_SHORT,
                  )
                  .show()
          else ->
              scope.launch {
                val granted =
                    runCatching {
                          hasHealthPermissions(
                              context,
                              BloodPressureHealthConnect.writePermissions,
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
