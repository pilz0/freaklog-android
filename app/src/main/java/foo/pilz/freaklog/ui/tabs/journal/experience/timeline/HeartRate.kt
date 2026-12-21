package foo.pilz.freaklog.ui.tabs.journal.experience.timeline

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import foo.pilz.freaklog.ui.graph.scene.Vec2
import foo.pilz.freaklog.ui.utils.hasHealthPermissions
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import foo.pilz.freaklog.ui.utils.readHealthRecords
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable data class HeartRateSample(val time: Instant, val bpm: Long)

object HeartRateHealthConnect {
  val permissions: Set<String> =
      setOf(
          HealthPermission.getReadPermission(HeartRateRecord::class),
          HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY,
      )

  fun isAvailable(context: Context) = isHealthConnectAvailable(context)

  suspend fun isPermissionGranted(context: Context): Boolean =
      hasHealthPermissions(context, permissions)

  suspend fun read(context: Context, start: Instant, end: Instant): List<HeartRateSample> =
      withContext(Dispatchers.IO) {
        val samples =
            readHealthRecords(context, HeartRateRecord::class, start, end).flatMap { record ->
              record.samples
                  .filter { !it.time.isBefore(start) && !it.time.isAfter(end) }
                  .map { HeartRateSample(it.time, it.beatsPerMinute) }
            }
        downsampleHeartRate(samples.sortedBy { it.time }, start, end)
      }
}

internal fun downsampleHeartRate(
    samples: List<HeartRateSample>,
    start: Instant,
    end: Instant,
): List<HeartRateSample> =
    downsampleVitals(samples.map { it.asVital() }, start, end).map {
      HeartRateSample(it.time, it.value.roundToLong())
    }

private const val MIN_BPM_DEVIATION = 15f
private const val MAX_HR_GAP_SECONDS = 5L * 60L

fun buildHeartRatePolylines(
    samples: List<HeartRateSample>,
    startTime: Instant,
    widthInSeconds: Float,
): List<List<Vec2>> =
    buildVitalPolylines(samples.map { it.asVital() }, startTime, widthInSeconds, MIN_BPM_DEVIATION)

internal fun maxHeartRateGapSeconds(samples: List<HeartRateSample>): Long {
  if (samples.size < 2) return MAX_HR_GAP_SECONDS
  val intervals = LongArray(samples.size - 1)
  for (i in 0 until samples.lastIndex) {
    intervals[i] = Duration.between(samples[i].time, samples[i + 1].time).seconds
  }
  intervals.sort()
  return max(MAX_HR_GAP_SECONDS, intervals[intervals.size / 2] * 3)
}

internal fun nearestBpm(
    samples: List<HeartRateSample>,
    at: Instant,
    maxGapSec: Long,
): Long? {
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
  return if (best.second <= maxGapSec) best.first.bpm else null
}

fun nearestBpm(samples: List<HeartRateSample>, at: Instant): Long? =
    nearestBpm(samples, at, maxHeartRateGapSeconds(samples))

private fun HeartRateSample.asVital() = VitalSample(time, bpm.toDouble())
