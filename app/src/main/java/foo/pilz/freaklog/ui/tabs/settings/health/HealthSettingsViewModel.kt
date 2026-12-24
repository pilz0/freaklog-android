package foo.pilz.freaklog.ui.tabs.settings.health

import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.health.FhirPatientDetails
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.health.HealthConnectResyncResult
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalKind
import foo.pilz.freaklog.ui.tabs.settings.combinations.BloodPressureDisplay
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class HealthSettingsViewModel
@Inject
constructor(
    private val userPreferences: UserPreferences,
    private val healthConnectSync: HealthConnectIngestionSync,
    @ApplicationScope private val externalScope: CoroutineScope,
) : ViewModel() {

  val isVitalsEnabledFlow: StateFlow<Boolean> =
      userPreferences.isVitalsEnabledFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val sleepStagesEnabledFlow: StateFlow<Boolean> =
      userPreferences.areSleepStagesEnabledFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val bloodPressureDisplayFlow: StateFlow<BloodPressureDisplay> =
      userPreferences.bloodPressureDisplayFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = BloodPressureDisplay.COMBINED,
      )

  val extraVitalsFlow: StateFlow<Set<VitalKind>> =
      userPreferences.extraVitalsFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = emptySet(),
      )

  val aiAssistantEnabledFlow: StateFlow<Boolean> =
      userPreferences.aiAssistantEnabledFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val aiVitalsEnabledFlow: StateFlow<Boolean> =
      userPreferences.aiVitalsEnabledFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val hcWriteNutritionEnabledFlow: StateFlow<Boolean> =
      userPreferences.hcWriteNutritionEnabledFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val hcWriteMedicationsEnabledFlow: StateFlow<Boolean> =
      userPreferences.hcWriteMedicationsEnabledFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val hcWriteRecreationalMedicationsFlow: StateFlow<Boolean> =
      userPreferences.hcWriteRecreationalMedicationsFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = false,
      )

  val fhirPatientDetailsFlow: StateFlow<FhirPatientDetails> =
      userPreferences.fhirPatientDetailsFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = FhirPatientDetails(),
      )

  private val _isResyncing = MutableStateFlow(false)
  val isResyncingFlow: StateFlow<Boolean> = _isResyncing.asStateFlow()

  val snackbarHostState = SnackbarHostState()

  fun saveIsVitalsEnabled(value: Boolean) = viewModelScope.launch {
    userPreferences.saveIsVitalsEnabled(value)
  }

  fun saveSleepStagesEnabled(value: Boolean) = viewModelScope.launch {
    userPreferences.saveAreSleepStagesEnabled(value)
  }

  fun saveBloodPressureDisplay(value: BloodPressureDisplay) = viewModelScope.launch {
    userPreferences.saveBloodPressureDisplay(value)
  }

  fun saveExtraVitalEnabled(kind: VitalKind, enabled: Boolean) = viewModelScope.launch {
    userPreferences.saveExtraVitalEnabled(kind, enabled)
  }

  fun saveAiVitalsEnabled(value: Boolean) = viewModelScope.launch {
    userPreferences.saveAiVitalsEnabled(value)
  }

  fun saveHcWriteNutritionEnabled(value: Boolean) = viewModelScope.launch {
    userPreferences.saveHcWriteNutritionEnabled(value)
  }

  fun saveHcWriteMedicationsEnabled(value: Boolean) = viewModelScope.launch {
    userPreferences.saveHcWriteMedicationsEnabled(value)
  }

  fun saveHcWriteRecreationalMedications(value: Boolean) = viewModelScope.launch {
    userPreferences.saveHcWriteRecreationalMedications(value)
  }

  fun saveFhirPatientDetails(value: FhirPatientDetails) {
    externalScope.launch {
      userPreferences.saveFhirPatientDetails(value)
      if (!healthConnectSync.syncPatientDetails()) {
        snackbarHostState.showSnackbar("Saved, but Health Connect couldn't be updated")
      }
    }
  }

  fun resyncMedications() {
    if (_isResyncing.value) return
    _isResyncing.value = true
    externalScope.launch {
      val result =
          try {
            withContext(Dispatchers.IO) { healthConnectSync.resyncAll() }
          } finally {
            _isResyncing.value = false
          }
      val message =
          when (result) {
            HealthConnectResyncResult.Disabled -> "Health Connect sync is turned off"
            HealthConnectResyncResult.Unavailable -> "Health Connect is not available"
            HealthConnectResyncResult.MissingPermission -> "Health Connect write permission missing"
            is HealthConnectResyncResult.Completed ->
                if (result.failedBatches > 0) {
                  "Resync completed with ${result.failedBatches} failed batch(es)"
                } else {
                  "Resynced ${result.nutritionUpserted} nutrition and " +
                      "${result.medicationUpserted} medication entries"
                }
          }
      snackbarHostState.showSnackbar(message)
    }
  }

  fun showMessage(message: String) = viewModelScope.launch {
    snackbarHostState.showSnackbar(message)
  }
}
