package foo.pilz.freaklog.ui.tabs.settings.substancegroups.edit

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem
import foo.pilz.freaklog.ui.components.DeleteConfirmDialog

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditSubstanceGroupScreen(
    navigateBack: () -> Unit,
    navigateToAddItem: (groupId: Int) -> Unit,
    navigateToEditItem: (SubstanceGroupItem) -> Unit,
    viewModel: EditSubstanceGroupViewModel = hiltViewModel(),
) {
  var isShowingDeleteDialog by remember { mutableStateOf(false) }
  val name by viewModel.nameFlow.collectAsStateWithLifecycle()
  val items by viewModel.itemsFlow.collectAsStateWithLifecycle()

  Scaffold(
      topBar = {
        TopAppBar(
            title = {
              Text("Edit substance group", style = MaterialTheme.typography.titleLargeEmphasized)
            },
            navigationIcon = {
              IconButton(onClick = navigateBack, shapes = IconButtonDefaults.shapes()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
              }
            },
            actions = {
              val context = LocalContext.current
              IconButton(
                  onClick = { viewModel.share(context) },
                  shapes = IconButtonDefaults.shapes(),
              ) {
                Icon(Icons.Outlined.IosShare, contentDescription = "Share")
              }
              TextButton(
                  onClick = { viewModel.save(navigateBack) },
                  enabled = name.isNotBlank(),
              ) {
                Text("Save")
              }
            },
        )
      },
  ) { padding ->
    SubstanceGroupEditorContent(
        padding = padding,
        name = name,
        onNameChange = viewModel::onNameChange,
        items = items,
        itemActions =
            SubstanceGroupItemActions(
                onAdd = { navigateToAddItem(viewModel.id) },
                onEdit = navigateToEditItem,
                onRemove = viewModel::removeItem,
            ),
        onDelete = { isShowingDeleteDialog = true },
    )

    if (isShowingDeleteDialog) {
      DeleteConfirmDialog(
          title = "Delete group?",
          onDelete = {
            isShowingDeleteDialog = false
            viewModel.delete(navigateBack)
          },
          onDismiss = { isShowingDeleteDialog = false },
      )
    }
  }
}
