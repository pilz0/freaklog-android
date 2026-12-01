package foo.pilz.freaklog.ui.tabs.settings.substancegroups.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.ui.tabs.journal.experience.components.SaltFormPicker
import foo.pilz.freaklog.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddGroupItemConfigScreen(
    navigateBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: AddGroupItemConfigViewModel = hiltViewModel(),
) {
  val spacing = LocalSpacing.current
  val previousSaltForms by viewModel.previousSaltFormsFlow.collectAsStateWithLifecycle()

  Scaffold(
      topBar = {
        TopAppBar(
            title = { Text(viewModel.substanceName) },
            navigationIcon = {
              IconButton(onClick = navigateBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
              }
            },
        )
      },
      floatingActionButton = {
        ExtendedFloatingActionButton(
            text = { Text(if (viewModel.isEditing) "Save" else "Add to group") },
            icon = {
              Icon(
                  if (viewModel.isEditing) Icons.Default.Done else Icons.Default.Add,
                  contentDescription = null,
              )
            },
            onClick = { viewModel.saveAndDismiss(onSaved) },
            containerColor =
                if (viewModel.canSave) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.imePadding(),
        )
      },
  ) { padding ->
    Column(
        modifier =
            Modifier.padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
      GroupItemRouteDropdown(
          selectedRoute = viewModel.administrationRoute,
          availableRoutes = viewModel.availableRoutes,
          onRouteChange = viewModel::onRouteChange,
      )
      GroupItemDoseFields(viewModel = viewModel)
      SaltFormPicker(
          saltForm = viewModel.saltForm,
          previousSaltForms = previousSaltForms,
          onSaltFormChange = viewModel::onSaltFormChange,
          modifier = Modifier.fillMaxWidth(),
      )
      Spacer(modifier = Modifier.height(spacing.fabBottomPad))
    }
  }
}

@Composable
private fun GroupItemRouteDropdown(
    selectedRoute: AdministrationRoute,
    availableRoutes: List<AdministrationRoute>,
    onRouteChange: (AdministrationRoute) -> Unit,
) {
  val spacing = LocalSpacing.current
  var routeMenuOpen by remember { mutableStateOf(false) }

  Box(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
    OutlinedTextField(
        value = selectedRoute.displayText,
        onValueChange = {},
        readOnly = true,
        label = { Text("Route") },
        trailingIcon = {
          if (routeMenuOpen) {
            Icon(Icons.Default.ArrowDropUp, contentDescription = null)
          } else {
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
          }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Surface(
        modifier =
            Modifier.fillMaxSize()
                .padding(top = spacing.sm)
                .clip(MaterialTheme.shapes.extraSmall)
                .clickable { routeMenuOpen = !routeMenuOpen },
        color = Color.Transparent,
    ) {}
    DropdownMenu(
        expanded = routeMenuOpen,
        onDismissRequest = { routeMenuOpen = false },
    ) {
      availableRoutes.forEach { route ->
        DropdownMenuItem(
            text = { Text(route.displayText) },
            onClick = {
              onRouteChange(route)
              routeMenuOpen = false
            },
        )
      }
    }
  }
}

@Composable
private fun GroupItemDoseFields(viewModel: AddGroupItemConfigViewModel) {
  val spacing = LocalSpacing.current
  Row(
      horizontalArrangement = Arrangement.spacedBy(spacing.md),
      modifier = Modifier.fillMaxWidth(),
  ) {
    OutlinedTextField(
        value = viewModel.doseText,
        onValueChange = viewModel::onDoseChange,
        label = { Text("Dose") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.weight(1f),
    )
    OutlinedTextField(
        value = viewModel.unitsText,
        onValueChange = viewModel::onUnitsChange,
        label = { Text("Units") },
        singleLine = true,
        modifier = Modifier.weight(1f),
    )
  }
  Row(
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Text("Estimated dose", style = MaterialTheme.typography.bodyLarge)
    Switch(
        checked = viewModel.isEstimate,
        onCheckedChange = viewModel::onEstimateChange,
    )
  }
  if (viewModel.isEstimate) {
    OutlinedTextField(
        value = viewModel.estimatedStdDevText,
        onValueChange = viewModel::onEstimatedStdDevChange,
        label = { Text("Standard deviation (optional)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
  }
}
