package foo.pilz.freaklog.ui.tabs.journal.experience.timeline

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.SkinTemperatureRecord
import foo.pilz.freaklog.ui.graph.scene.Vec2
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import foo.pilz.freaklog.ui.utils.readHealthRecords
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Optional Health Connect vitals drawn on the timeline next to heart rate. Each one is off until
 * the user turns it on in Settings, which also asks for its read permission.
 */
enum class VitalKind(
    val title: String,
    val description: String,
    val recordType: KClass<out Record>,
    /** Smallest value spread that fills the line's vertical range, so noise stays flat. */
    val minDeviation: Float,
    val color: Color,
) {
  OXYGEN_SATURATION(
      "Blood oxygen (SpO₂)",
      "Can drop with opioids and other depressants",
      OxygenSaturationRecord::class,
      3f,
      Color(0xFF42A5F5),
  ),
  RESPIRATORY_RATE(
      "Respiratory rate",
      "Slowed breathing with depressants",
      RespiratoryRateRecord::class,
      4f,
      Color(0xFF26A69A),
  ),
  BODY_TEMPERATURE(
      "Body temperature",
      "Overheating with stimulants and MDMA",
      BodyTemperatureRecord::class,
      0.5f,
      Color(0xFFFF7043),
  ),
  SKIN_TEMPERATURE(
      "Skin temperature change",
      "Change from your baseline, from wearables that measure it",
      SkinTemperatureRecord::class,
      0.5f,
      Color(0xFFFFB300),
  ),
  HEART_RATE_VARIABILITY(
      "Heart rate variability",
      "RMSSD, a rough marker of stress and recovery",
      HeartRateVariabilityRmssdRecord::class,
      20f,
      Color(0xFFAB47BC),
  );

  val readPermission: String
    get() = HealthPermission.getReadPermission(recordType)

  val permissions: Set<String>
    get() =
        setOf(
            readPermission,
            HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY,
        )

  fun format(value: Double): String =
      when (this) {
        OXYGEN_SATURATION -> "${value.roundToInt()}% SpO₂"
        RESPIRATORY_RATE -> "${value.roundToInt()} breaths/min"
        BODY_TEMPERATURE -> "%.1f °C".format(Locale.getDefault(), value)
        SKIN_TEMPERATURE -> "%+.1f °C skin".format(Locale.getDefault(), value)
        HEART_RATE_VARIABILITY -> "${value.roundToInt()} ms HRV"
      }

  /** Skin temperature needs a recent Health Connect; everything else is always there. */
  fun isSupported(context: Context): Boolean =
      isHealthConnectAvailable(context) &&
          (this != SKIN_TEMPERATURE || isSkinTemperatureSupported(context))
}

internal fun isSkinTemperatureSupported(context: Context): Boolean =
    isHealthConnectAvailable(context) &&
        runCatching {
              HealthConnectClient.getOrCreate(context)
                  .features
                  .getFeatureStatus(HealthConnectFeatures.FEATURE_SKIN_TEMPERATURE) ==
                  HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            }
            .getOrDefault(false)

/** How often vitals are re-read while a timeline still reaches past now (experience ongoing). */
val VITALS_REFRESH_INTERVAL: Duration = Duration.ofMinutes(5)

fun AllTimelinesModel.isOngoingAt(now: Instant): Boolean =
    startTime.plusSeconds(widthInSeconds.toLong()).isAfter(now)

@Immutable data class VitalSample(val time: Instant, val value: Double)

@Immutable data class VitalSeries(val kind: VitalKind, val samples: List<VitalSample>)

object VitalsHealthConnect {
  /** Reads every kind in [kinds] whose permission is granted; kinds without data are left out. */
  @Suppress("TooGenericExceptionCaught")
  suspend fun read(
      context: Context,
      kinds: Set<VitalKind>,
      start: Instant,
      end: Instant,
      grantedPermissions: Set<String>? = null,
      downsample: Boolean = true,
  ): List<VitalSeries> {
    if (kinds.isEmpty()) return emptyList()
    return withContext(Dispatchers.IO) {
      if (!isHealthConnectAvailable(context)) return@withContext emptyList()
      val granted =
          grantedPermissions
              ?: HealthConnectClient.getOrCreate(context)
                  .permissionController
                  .getGrantedPermissions()
      val supportedSkinTemp =
          if (VitalKind.SKIN_TEMPERATURE in kinds) isSkinTemperatureSupported(context) else false
      val eligibleKinds = kinds.filter { kind ->
        kind.readPermission in granted && (kind != VitalKind.SKIN_TEMPERATURE || supportedSkinTemp)
      }
      if (eligibleKinds.isEmpty()) return@withContext emptyList()
      coroutineScope {
        eligibleKinds
            .map { kind ->
              async {
                val lookback =
                    if (kind == VitalKind.SKIN_TEMPERATURE) Duration.ofHours(24) else Duration.ZERO
                // One unreadable type (e.g. revoked meanwhile) shouldn't hide the others.
                val samples =
                    try {
                      readHealthRecords(context, kind.recordType, start, end, lookback)
                          .flatMap { it.toVitalSamples() }
                          .filter { !it.time.isBefore(start) && !it.time.isAfter(end) }
                          .sortedBy { it.time }
                    } catch (e: CancellationException) {
                      throw e
                    } catch (_: Exception) {
                      emptyList()
                    }
                samples
                    .takeIf { it.isNotEmpty() }
                    ?.let {
                      VitalSeries(kind, if (downsample) downsampleVitals(it, start, end) else it)
                    }
              }
            }
            .awaitAll()
            .filterNotNull()
      }
    }
  }
}

internal fun Record.toVitalSamples(): List<VitalSample> =
    when (this) {
      is OxygenSaturationRecord -> listOf(VitalSample(time, percentage.value))
      is RespiratoryRateRecord -> listOf(VitalSample(time, rate))
      is BodyTemperatureRecord -> listOf(VitalSample(time, temperature.inCelsius))
      is SkinTemperatureRecord -> deltas.map { VitalSample(it.time, it.delta.inCelsius) }
      is HeartRateVariabilityRmssdRecord -> listOf(VitalSample(time, heartRateVariabilityMillis))
      else -> emptyList()
    }

private const val MAX_POINTS = 500

internal fun downsampleVitals(
    samples: List<VitalSample>,
    start: Instant,
    end: Instant,
): List<VitalSample> {
  if (samples.size <= MAX_POINTS) return samples
  val spanSeconds = Duration.between(start, end).seconds
  val bucketSeconds = max(1L, spanSeconds / MAX_POINTS)
  val startEpoch = start.epochSecond
  val maxBucket = max(0, ((end.epochSecond - startEpoch) / bucketSeconds).toInt())
  val bucketCount = maxBucket + 1
  if (bucketCount <= MAX_POINTS * 2) {
    val timeSums = LongArray(bucketCount)
    val valueSums = DoubleArray(bucketCount)
    val counts = IntArray(bucketCount)
    for (sample in samples) {
      val rawIndex = ((sample.time.epochSecond - startEpoch) / bucketSeconds).toInt()
      val idx = rawIndex.coerceIn(0, maxBucket)
      timeSums[idx] += sample.time.epochSecond
      valueSums[idx] += sample.value
      counts[idx]++
    }
    val result = ArrayList<VitalSample>(bucketCount)
    for (idx in 0 until bucketCount) {
      val count = counts[idx]
      if (count > 0) {
        result.add(
            VitalSample(
                time = Instant.ofEpochSecond((timeSums[idx].toDouble() / count).roundToLong()),
                value = valueSums[idx] / count,
            )
        )
      }
    }
    return result
  }
  val buckets = java.util.TreeMap<Long, DoubleArray>()
  for (sample in samples) {
    val key = Duration.between(start, sample.time).seconds / bucketSeconds
    val acc = buckets.getOrPut(key) { DoubleArray(3) }
    acc[0] += sample.time.epochSecond.toDouble()
    acc[1] += sample.value
    acc[2] += 1.0
  }
  return buckets.values.map { acc ->
    VitalSample(
        time = Instant.ofEpochSecond((acc[0] / acc[2]).roundToLong()),
        value = acc[1] / acc[2],
    )
  }
}

private val MAX_GAP: Duration = Duration.ofMinutes(5)
private const val MAX_HEIGHT_FRACTION = 0.35f

/**
 * Polylines for one vital, centred on its median and scaled to the larger deviation (at least
 * [minDeviation]). A gap much longer than the usual sampling interval starts a new polyline.
 */
fun buildVitalPolylines(
    samples: List<VitalSample>,
    startTime: Instant,
    widthInSeconds: Float,
    minDeviation: Float,
): List<List<Vec2>> {
  if (samples.isEmpty() || widthInSeconds <= 0f) return emptyList()
  val sortedValues = FloatArray(samples.size) { samples[it].value.toFloat() }
  sortedValues.sort()
  val median = sortedValues[sortedValues.size / 2]
  val maxDeviation =
      max(max(sortedValues.last() - median, median - sortedValues.first()), minDeviation)
  val gapSeconds = maxGapSeconds(samples)
  val polylines = mutableListOf<MutableList<Vec2>>()
  var previousTime: Instant? = null
  for (sample in samples) {
    if (previousTime == null || Duration.between(previousTime, sample.time).seconds > gapSeconds) {
      polylines.add(mutableListOf())
    }
    polylines
        .last()
        .add(
            Vec2(
                x = Duration.between(startTime, sample.time).seconds / widthInSeconds,
                y = 0.5f - (sample.value.toFloat() - median) / maxDeviation * MAX_HEIGHT_FRACTION,
            )
        )
    previousTime = sample.time
  }
  return polylines
}

internal fun nearestVitalValue(
    samples: List<VitalSample>,
    at: Instant,
    maxGapSec: Long,
): Double? {
  if (samples.isEmpty()) return null
  if (at.isBefore(samples.first().time) || at.isAfter(samples.last().time)) return null
  var low = 0
  var high = samples.lastIndex
  while (low < high) {
    val mid = (low + high) ushr 1
    if (samples[mid].time < at) low = mid + 1 else high = mid
  }
  val right = samples[low]
  val rightDiff = abs(Duration.between(right.time, at).seconds)
  val best =
      if (low > 0) {
        val left = samples[low - 1]
        val leftDiff = abs(Duration.between(left.time, at).seconds)
        if (leftDiff <= rightDiff) left to leftDiff else right to rightDiff
      } else {
        right to rightDiff
      }
  return if (best.second <= maxGapSec) best.first.value else null
}

/** The sample closest to [at], unless [at] falls in a gap or outside the samples. */
fun nearestVitalValue(samples: List<VitalSample>, at: Instant): Double? =
    nearestVitalValue(samples, at, maxGapSeconds(samples))

internal fun maxGapSeconds(samples: List<VitalSample>): Long {
  if (samples.size < 2) return MAX_GAP.seconds
  val intervals = LongArray(samples.size - 1)
  for (i in 0 until samples.lastIndex) {
    intervals[i] = Duration.between(samples[i].time, samples[i + 1].time).seconds
  }
  intervals.sort()
  return max(MAX_GAP.seconds, intervals[intervals.size / 2] * 3)
}
