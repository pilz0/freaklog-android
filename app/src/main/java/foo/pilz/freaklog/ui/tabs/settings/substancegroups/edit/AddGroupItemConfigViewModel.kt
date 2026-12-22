package foo.pilz.freaklog.ui.tabs.settings.substancegroups.edit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.ui.main.navigation.graphs.AddGroupItemConfigRoute
import foo.pilz.freaklog.ui.tabs.search.substance.roa.toPreservedString
import foo.pilz.freaklog.ui.utils.evaluateNumericExpression
import foo.pilz.freaklog.ui.utils.isValidOptionalStandardDeviationText
import foo.pilz.freaklog.ui.utils.isValidPositiveDoseText
import foo.pilz.freaklog.ui.utils.stateInVm
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class AddGroupItemConfigViewModel
@Inject
constructor(
    private val substanceRepo: SubstanceRepository,
    private val experienceRepo: ExperienceRepository,
    private val groupRepo: foo.pilz.freaklog.data.room.experiences.SubstanceGroupRepository,
    state: SavedStateHandle,
) : ViewModel() {

  private val route = state.toRoute<AddGroupItemConfigRoute>()
  val groupId: Int = route.groupId
  val substanceName: String = route.substanceName
  val isCustomSubstance: Boolean = route.isCustomSubstance
  val itemId: Int = route.itemId
  val isEditing: Boolean = itemId >= 0

  var availableRoutes by
      mutableStateOf<List<AdministrationRoute>>(AdministrationRoute.entries.toList())
    private set

  private var defaultUnitsByRoute: Map<AdministrationRoute, String> = emptyMap()
  private var existingItem by mutableStateOf<SubstanceGroupItem?>(null)

  var administrationRoute by mutableStateOf(AdministrationRoute.ORAL)
    private set

  var doseText by mutableStateOf("")
  var unitsText by mutableStateOf("mg")
  var isEstimate by mutableStateOf(false)
  var estimatedStdDevText by mutableStateOf("")
  var saltForm by mutableStateOf("")
  private var isSaving = false

  val previousSaltFormsFlow: StateFlow<List<String>> =
      experienceRepo
          .getSortedIngestionsFlow(substanceName, limit = 10)
          .map { list ->
            list.mapNotNull { it.saltForm }.filter { it.isNotBlank() }.distinct()
          }
          .stateInVm(viewModelScope, emptyList())

  init {
    viewModelScope.launch {
      val loadedItem = if (isEditing) groupRepo.getItem(itemId) else null
      existingItem = loadedItem
      if (isCustomSubstance) {
        val custom = experienceRepo.getCustomSubstance(substanceName)
        if (loadedItem == null) {
          unitsText = custom?.units ?: "mg"
          administrationRoute = AdministrationRoute.ORAL
        }
      } else {
        val substance = substanceRepo.getSubstance(substanceName)
        if (substance != null) {
          val routes = substance.roas.map { it.route }
          if (routes.isNotEmpty()) {
            availableRoutes =
                if (loadedItem != null && loadedItem.administrationRoute !in routes) {
                  routes + loadedItem.administrationRoute
                } else {
                  routes
                }
            if (loadedItem == null) {
              administrationRoute = routes.first()
            }
          }
          defaultUnitsByRoute =
              substance.roas
                  .mapNotNull { roa ->
                    roa.roaDose?.units?.let { roa.route to it }
                  }
                  .toMap()
          if (loadedItem == null) {
            unitsText = defaultUnitsByRoute[administrationRoute] ?: "mg"
          }
        }
      }
      if (loadedItem != null) {
        administrationRoute = loadedItem.administrationRoute
        doseText = loadedItem.dose?.toPreservedString() ?: ""
        unitsText = loadedItem.units ?: ""
        isEstimate = loadedItem.isEstimate
        estimatedStdDevText = loadedItem.estimatedDoseStandardDeviation?.toPreservedString() ?: ""
        saltForm = loadedItem.saltForm ?: ""
      }
    }
  }

  fun onRouteChange(newRoute: AdministrationRoute) {
    if (newRoute == administrationRoute) return
    administrationRoute = newRoute
    defaultUnitsByRoute[newRoute]?.let { unitsText = it }
  }

  fun onDoseChange(value: String) {
    doseText = value
  }

  fun onUnitsChange(value: String) {
    unitsText = value
  }

  fun onEstimateChange(value: Boolean) {
    isEstimate = value
    if (!value) estimatedStdDevText = ""
  }

  fun onEstimatedStdDevChange(value: String) {
    estimatedStdDevText = value
  }

  fun onSaltFormChange(value: String) {
    saltForm = value
  }

  val canSave: Boolean
    get() {
      if (isEditing && existingItem == null) return false
      val doseOk =
          (isEditing && existingItem?.dose == null && doseText.isBlank()) ||
              isValidPositiveDoseText(doseText)
      return doseOk && (!isEstimate || isValidOptionalStandardDeviationText(estimatedStdDevText))
    }

  private fun buildItem(sortOrder: Int): SubstanceGroupItem {
    val dose = evaluateNumericExpression(doseText)
    val stdDev = evaluateNumericExpression(estimatedStdDevText)
    return SubstanceGroupItem(
        sortOrder = sortOrder,
        substanceName = substanceName,
        isCustomSubstance = isCustomSubstance,
        administrationRoute = administrationRoute,
        dose = dose,
        units = unitsText.ifBlank { null },
        isEstimate = isEstimate,
        estimatedDoseStandardDeviation = if (isEstimate) stdDev else null,
        customUnitId = null,
        saltForm = saltForm.trim().ifBlank { null },
    )
  }

  fun saveAndDismiss(onDone: () -> Unit) {
    if (!canSave || isSaving) return
    isSaving = true
    viewModelScope.launch {
      try {
        if (isEditing) {
          val current = existingItem ?: return@launch
          val updated =
              current.copy(
                  administrationRoute = administrationRoute,
                  dose = evaluateNumericExpression(doseText),
                  units = unitsText.ifBlank { null },
                  isEstimate = isEstimate,
                  estimatedDoseStandardDeviation =
                      if (isEstimate) evaluateNumericExpression(estimatedStdDevText) else null,
                  customUnitId =
                      if (
                          administrationRoute == current.administrationRoute &&
                              unitsText.ifBlank { null } == current.units
                      ) {
                        current.customUnitId
                      } else {
                        null
                      },
                  saltForm = saltForm.trim().ifBlank { null },
              )
          groupRepo.updateItem(updated)
        } else {
          val existing = groupRepo.getWithItems(groupId)
          val nextSort = (existing?.items?.maxOfOrNull { it.sortOrder } ?: -1) + 1
          groupRepo.appendItem(groupId, buildItem(nextSort))
        }
        withContext(Dispatchers.Main) { onDone() }
      } finally {
        isSaving = false
      }
    }
  }
}
