package foo.pilz.freaklog.data.ai.vitals

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.health.BloodGlucoseHealthConnect
import foo.pilz.freaklog.data.health.BloodGlucoseReading
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureReading
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateSample
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepSessionSample
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalKind
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalSeries
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalsHealthConnect
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/** Canonical metric keys accepted by `get_vitals` and returned in tool metadata. */
object VitalsTypes {
  const val HEART_RATE = "heart_rate"
  const val BLOOD_PRESSURE = "blood_pressure"
  const val BLOOD_GLUCOSE = "blood_glucose"
  const val SLEEP = "sleep"
  const val OXYGEN_SATURATION = "oxygen_saturation"
  const val RESPIRATORY_RATE = "respiratory_rate"
  const val BODY_TEMPERATURE = "body_temperature"
  const val SKIN_TEMPERATURE = "skin_temperature"
  const val HEART_RATE_VARIABILITY = "heart_rate_variability"

  val ALL: List<String> =
      listOf(
          HEART_RATE,
          BLOOD_PRESSURE,
          BLOOD_GLUCOSE,
          SLEEP,
          OXYGEN_SATURATION,
          RESPIRATORY_RATE,
          BODY_TEMPERATURE,
          SKIN_TEMPERATURE,
          HEART_RATE_VARIABILITY,
      )

  private val ALIASES =
      mapOf(
          "hr" to HEART_RATE,
          "heart_rate" to HEART_RATE,
          "heartrate" to HEART_RATE,
          "bpm" to HEART_RATE,
          "pulse" to HEART_RATE,
          "bp" to BLOOD_PRESSURE,
          "blood_pressure" to BLOOD_PRESSURE,
          "bloodpressure" to BLOOD_PRESSURE,
          "bg" to BLOOD_GLUCOSE,
          "glucose" to BLOOD_GLUCOSE,
          "blood_glucose" to BLOOD_GLUCOSE,
          "bloodglucose" to BLOOD_GLUCOSE,
          "blood_sugar" to BLOOD_GLUCOSE,
          "bloodsugar" to BLOOD_GLUCOSE,
          "sugar" to BLOOD_GLUCOSE,
          "glycaemia" to BLOOD_GLUCOSE,
          "glycemia" to BLOOD_GLUCOSE,
          "cgm" to BLOOD_GLUCOSE,
          "sleep" to SLEEP,
          "sleep_sessions" to SLEEP,
          "spo2" to OXYGEN_SATURATION,
          "oxygen" to OXYGEN_SATURATION,
          "blood_oxygen" to OXYGEN_SATURATION,
          "oxygen_saturation" to OXYGEN_SATURATION,
          "rr" to RESPIRATORY_RATE,
          "resp" to RESPIRATORY_RATE,
          "respiration" to RESPIRATORY_RATE,
          "respiratory_rate" to RESPIRATORY_RATE,
          "breathing" to RESPIRATORY_RATE,
          "temp" to BODY_TEMPERATURE,
          "temperature" to BODY_TEMPERATURE,
          "body_temp" to BODY_TEMPERATURE,
          "body_temperature" to BODY_TEMPERATURE,
          "skin_temp" to SKIN_TEMPERATURE,
          "skin_temperature" to SKIN_TEMPERATURE,
          "hrv" to HEART_RATE_VARIABILITY,
          "rmssd" to HEART_RATE_VARIABILITY,
          "heart_rate_variability" to HEART_RATE_VARIABILITY,
      )

  fun normalize(raw: String): String? {
    val key = raw.trim().lowercase(Locale.ROOT).replace('-', '_').replace(' ', '_')
    return ALIASES[key]
  }

  fun keyFor(kind: VitalKind): String =
      when (kind) {
        VitalKind.OXYGEN_SATURATION -> OXYGEN_SATURATION
        VitalKind.RESPIRATORY_RATE -> RESPIRATORY_RATE
        VitalKind.BODY_TEMPERATURE -> BODY_TEMPERATURE
        VitalKind.SKIN_TEMPERATURE -> SKIN_TEMPERATURE
        VitalKind.HEART_RATE_VARIABILITY -> HEART_RATE_VARIABILITY
      }

  fun unitFor(kind: VitalKind): String =
      when (kind) {
        VitalKind.OXYGEN_SATURATION -> "%"
        VitalKind.RESPIRATORY_RATE -> "breaths/min"
        VitalKind.BODY_TEMPERATURE -> "°C"
        VitalKind.SKIN_TEMPERATURE -> "°C delta"
        VitalKind.HEART_RATE_VARIABILITY -> "ms RMSSD"
      }

  fun labelFor(type: String): String =
      when (type) {
        HEART_RATE -> "heart rate"
        BLOOD_PRESSURE -> "blood pressure"
        BLOOD_GLUCOSE -> "blood glucose"
        SLEEP -> "sleep"
        OXYGEN_SATURATION -> "SpO₂"
        RESPIRATORY_RATE -> "respiratory rate"
        BODY_TEMPERATURE -> "body temp"
        SKIN_TEMPERATURE -> "skin temp"
        HEART_RATE_VARIABILITY -> "HRV"
        else -> type
      }
}

data class VitalsSnapshot(
    val healthConnectAvailable: Boolean,
    val grantedTypes: Set<String>,
    val missingPermissionTypes: Set<String>,
    val heartRate: List<HeartRateSample>,
    val bloodPressure: List<BloodPressureReading>,
    val sleep: List<SleepSessionSample>,
    val extraVitals: List<VitalSeries>,
    val bloodGlucose: List<BloodGlucoseReading> = emptyList(),
)

interface VitalsDataSource {
  suspend fun read(start: Instant, end: Instant, requestedTypes: Set<String>?): VitalsSnapshot
}

@Singleton
class HealthConnectVitalsDataSource
@Inject
constructor(
    @ApplicationContext private val context: Context,
) : VitalsDataSource {

  private class PermissionReader(
      private val targetTypes: Set<String>,
      private val grantedPermissions: Set<String>,
  ) {
    val grantedTypes = linkedSetOf<String>()
    val missingTypes = linkedSetOf<String>()

    suspend fun <T> read(
        type: String,
        readPermission: String,
        block: suspend () -> List<T>,
    ): List<T> {
      if (type !in targetTypes) return emptyList()
      return if (readPermission in grantedPermissions) {
        grantedTypes += type
        safeRead(block)
      } else {
        missingTypes += type
        emptyList()
      }
    }

    suspend fun <T> safeRead(block: suspend () -> List<T>): List<T> =
        try {
          block()
        } catch (ce: CancellationException) {
          throw ce
        } catch (_: Exception) {
          emptyList()
        }
  }

  override suspend fun read(
      start: Instant,
      end: Instant,
      requestedTypes: Set<String>?,
  ): VitalsSnapshot {
    val targetTypes = requestedTypes?.takeIf { it.isNotEmpty() } ?: VitalsTypes.ALL.toSet()
    if (!isHealthConnectAvailable(context)) {
      return unavailableSnapshot(targetTypes)
    }
    val grantedPermissions =
        try {
          HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
        } catch (ce: CancellationException) {
          throw ce
        } catch (_: Exception) {
          return unavailableSnapshot(targetTypes)
        }

    val reader = PermissionReader(targetTypes, grantedPermissions)
    val heartRate =
        reader.read(VitalsTypes.HEART_RATE, HeartRateHealthConnect.readPermission) {
          HeartRateHealthConnect.read(context, start, end, downsample = false)
        }
    val bloodPressure =
        reader.read(VitalsTypes.BLOOD_PRESSURE, BloodPressureHealthConnect.readPermission) {
          BloodPressureHealthConnect.read(context, start, end)
        }
    val bloodGlucose =
        reader.read(VitalsTypes.BLOOD_GLUCOSE, BloodGlucoseHealthConnect.readPermission) {
          BloodGlucoseHealthConnect.read(context, start, end)
        }
    val sleep =
        reader.read(VitalsTypes.SLEEP, SleepHealthConnect.readPermission) {
          SleepHealthConnect.read(context, start, end)
        }

    val extraKinds = linkedSetOf<VitalKind>()
    VitalKind.entries.forEach { kind ->
      val key = VitalsTypes.keyFor(kind)
      if (key in targetTypes && kind.isSupported(context)) {
        if (kind.readPermission in grantedPermissions) {
          reader.grantedTypes += key
          extraKinds += kind
        } else {
          reader.missingTypes += key
        }
      }
    }
    val extraVitals =
        if (extraKinds.isEmpty()) emptyList()
        else {
          reader.safeRead {
            VitalsHealthConnect.read(
                context = context,
                kinds = extraKinds,
                start = start,
                end = end,
                grantedPermissions = grantedPermissions,
                downsample = false,
            )
          }
        }

    return VitalsSnapshot(
        healthConnectAvailable = true,
        grantedTypes = reader.grantedTypes,
        missingPermissionTypes = reader.missingTypes,
        heartRate = heartRate,
        bloodPressure = bloodPressure,
        sleep = sleep,
        extraVitals = extraVitals,
        bloodGlucose = bloodGlucose,
    )
  }

  private fun unavailableSnapshot(targetTypes: Set<String>) =
      VitalsSnapshot(
          healthConnectAvailable = false,
          grantedTypes = emptySet(),
          missingPermissionTypes = targetTypes,
          heartRate = emptyList(),
          bloodPressure = emptyList(),
          sleep = emptyList(),
          extraVitals = emptyList(),
          bloodGlucose = emptyList(),
      )
}
