package foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.add

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Pressure
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.webhook.BloodPressureWebhookReading
import foo.pilz.freaklog.data.webhook.BloodPressureWebhookSender
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.main.navigation.graphs.RecordBloodPressureRoute
import foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.bloodPressureFieldErrors
import foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.isBloodPressureInputValid
import foo.pilz.freaklog.ui.utils.getInstant
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class AddBloodPressureViewModel
internal constructor(
    @ApplicationContext private val context: Context,
    private val bloodPressureWebhookSender: BloodPressureWebhookSender,
    @ApplicationScope private val externalScope: CoroutineScope,
    state: SavedStateHandle,
    private val clientProvider: (Context) -> HealthConnectClient,
) : ViewModel() {

  @Inject
  constructor(
      @ApplicationContext context: Context,
      bloodPressureWebhookSender: BloodPressureWebhookSender,
      @ApplicationScope externalScope: CoroutineScope,
      state: SavedStateHandle,
  ) : this(
      context = context,
      bloodPressureWebhookSender = bloodPressureWebhookSender,
      externalScope = externalScope,
      state = state,
      clientProvider = HealthConnectClient::getOrCreate,
  )

  private val experienceId: Int = state.toRoute<RecordBloodPressureRoute>().experienceId
  var systolic by mutableStateOf("")
  var diastolic by mutableStateOf("")
  var localDateTimeFlow = MutableStateFlow(LocalDateTime.now())
  private var isSaving = false

  val fieldErrors
    get() = bloodPressureFieldErrors(systolic, diastolic)

  val isInputValid
    get() = isBloodPressureInputValid(systolic, diastolic)

  fun onChangeTime(newLocalDateTime: LocalDateTime) {
    viewModelScope.launch {
      localDateTimeFlow.emit(newLocalDateTime)
    }
  }

  fun onChangeSystolic(newSystolic: String) {
    systolic = newSystolic
  }

  fun onChangeDiastolic(newDiastolic: String) {
    diastolic = newDiastolic
  }

  fun onDoneTap(onDone: () -> Unit = {}) {
    if (!isInputValid || isSaving) return
    val systolicValue = systolic.trim().replace(',', '.').toDoubleOrNull() ?: return
    val diastolicValue = diastolic.trim().replace(',', '.').toDoubleOrNull() ?: return
    isSaving = true
    val time = localDateTimeFlow.value.getInstant()
    val record =
        BloodPressureRecord(
            time = time,
            zoneOffset = java.time.ZoneId.systemDefault().rules.getOffset(time),
            metadata = Metadata.manualEntry(),
            systolic = Pressure.millimetersOfMercury(systolicValue),
            diastolic = Pressure.millimetersOfMercury(diastolicValue),
        )
    viewModelScope.launch {
      try {
        val client = clientProvider(context)
        val response = client.insertRecords(listOf(record))
        val insertedRecordId = response.recordIdsList.firstOrNull()
        externalScope.launch {
          bloodPressureWebhookSender.send(
              BloodPressureWebhookReading(
                  recordId = insertedRecordId,
                  experienceId = experienceId,
                  time = record.time,
                  systolic = systolicValue,
                  diastolic = diastolicValue,
              )
          )
        }
        withContext(Dispatchers.Main) { onDone() }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Toast.makeText(
                context,
                "Couldn't save blood pressure measurement: ${e.message ?: "unknown error"}",
                Toast.LENGTH_LONG,
            )
            .show()
      } finally {
        isSaving = false
      }
    }
  }
}
