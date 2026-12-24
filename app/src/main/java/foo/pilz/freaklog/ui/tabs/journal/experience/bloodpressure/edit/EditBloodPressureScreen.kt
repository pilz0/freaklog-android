package foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.edit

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
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.components.DeleteConfirmDialog
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.BloodPressureScreenContent
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureHealthConnect
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.utils.hasHealthPermissions
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditBloodPressureScreen(
    viewModel: EditBloodPressureViewModel = hiltViewModel(),
    navigateBack: () -> Unit,
) {
  val spacing = LocalSpacing.current
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val savePermissionLauncher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        if (granted.containsAll(BloodPressureHealthConnect.writePermissions)) {
          viewModel.onDoneTap(onDone = navigateBack)
        } else {
          Toast.makeText(context, "Health Connect permission denied", Toast.LENGTH_SHORT).show()
        }
      }
  val deletePermissionLauncher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        if (granted.containsAll(BloodPressureHealthConnect.writePermissions)) {
          viewModel.delete(onDone = navigateBack)
        } else {
          Toast.makeText(context, "Health Connect permission denied", Toast.LENGTH_SHORT).show()
        }
      }
  val runWithWritePermission: (onGranted: () -> Unit, launchRequest: () -> Unit) -> Unit =
      { onGranted, launchRequest ->
        if (!isHealthConnectAvailable(context)) {
          Toast.makeText(context, "Health Connect is not available", Toast.LENGTH_SHORT).show()
        } else {
          scope.launch {
            val granted =
                runCatching {
                      hasHealthPermissions(context, BloodPressureHealthConnect.writePermissions)
                    }
                    .getOrDefault(false)
            if (granted) onGranted() else launchRequest()
          }
        }
      }
  var isShowingDeleteDialog by remember { mutableStateOf(false) }
  if (isShowingDeleteDialog) {
    DeleteConfirmDialog(
        title = "Delete blood pressure measurement?",
        onDelete = {
          isShowingDeleteDialog = false
          runWithWritePermission(
              { viewModel.delete(onDone = navigateBack) },
              { deletePermissionLauncher.launch(BloodPressureHealthConnect.writePermissions) },
          )
        },
        onDismiss = { isShowingDeleteDialog = false },
    )
  }
  Scaffold(
      topBar = {
        TopAppBar(
            navigationIcon = { NavigateBackButton() },
            title = {
              Text(
                  "Edit blood pressure measurement",
                  style = MaterialTheme.typography.titleLargeEmphasized,
              )
            },
            actions = {
              IconButton(
                  onClick = { isShowingDeleteDialog = true },
                  shapes = IconButtonDefaults.shapes(),
              ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete blood pressure measurement",
                )
              }
              IconButton(
                  shapes = IconButtonDefaults.shapes(),
                  onClick = {
                    if (viewModel.isInputValid) {
                      runWithWritePermission(
                          { viewModel.onDoneTap(onDone = navigateBack) },
                          {
                            savePermissionLauncher.launch(
                                BloodPressureHealthConnect.writePermissions
                            )
                          },
                      )
                    } else {
                      Toast.makeText(
                              context,
                              "Enter valid systolic and diastolic values",
                              Toast.LENGTH_SHORT,
                          )
                          .show()
                    }
                  },
              ) {
                Icon(
                    Icons.Filled.Done,
                    contentDescription = "Save",
                )
              }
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
          systolicError = viewModel.fieldErrors.systolic,
          diastolicError = viewModel.fieldErrors.diastolic,
      )
    }
  }
}
