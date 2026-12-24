package foo.pilz.freaklog.ui.tabs.journal.experience.heartrate

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.ui.utils.getInstant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val MIN_BPM = 1L
const val MAX_BPM = 300L

@HiltViewModel
class AddHeartRateViewModel
internal constructor(
    @ApplicationContext private val context: Context,
    private val clientProvider: (Context) -> HealthConnectClient,
) : ViewModel() {

  @Inject
  constructor(
      @ApplicationContext context: Context,
  ) : this(
      context = context,
      clientProvider = HealthConnectClient::getOrCreate,
  )

  var bpm by mutableStateOf("")
  var localDateTimeFlow = MutableStateFlow(LocalDateTime.now())
  private var isSaving = false

  private val parsedBpm
    get() = bpm.trim().toLongOrNull()?.takeIf { it in MIN_BPM..MAX_BPM }

  val isInputValid
    get() = parsedBpm != null

  val bpmError
    get() =
        when {
          bpm.isBlank() -> null
          bpm.trim().toLongOrNull() == null -> "Enter a whole number"
          parsedBpm == null -> "Must be between $MIN_BPM and $MAX_BPM bpm"
          else -> null
        }

  fun onChangeTime(newLocalDateTime: LocalDateTime) {
    viewModelScope.launch {
      localDateTimeFlow.emit(newLocalDateTime)
    }
  }

  fun onChangeBpm(newBpm: String) {
    bpm = newBpm
  }

  @Suppress("TooGenericExceptionCaught")
  fun onDoneTap(onDone: () -> Unit = {}) {
    val beatsPerMinute = parsedBpm ?: return
    if (isSaving) return
    isSaving = true
    val time = localDateTimeFlow.value.getInstant()
    val offset = ZoneId.systemDefault().rules.getOffset(time)
    val record =
        HeartRateRecord(
            startTime = time,
            startZoneOffset = offset,
            endTime = time,
            endZoneOffset = offset,
            samples = listOf(HeartRateRecord.Sample(time, beatsPerMinute)),
            metadata = Metadata.manualEntry(),
        )
    viewModelScope.launch {
      try {
        clientProvider(context).insertRecords(listOf(record))
        withContext(Dispatchers.Main) { onDone() }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Toast.makeText(
                context,
                "Couldn't save heart rate: ${e.message ?: "unknown error"}",
                Toast.LENGTH_LONG,
            )
            .show()
      } finally {
        isSaving = false
      }
    }
  }
}
