package foo.pilz.freaklog.ui.tabs.journal.experience.notification

import foo.pilz.freaklog.data.substances.classes.roa.DurationRange
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.HOUR_LIMIT_TO_SEPARATE_INGESTIONS
import java.time.Duration
import java.time.Instant

enum class Phase(val displayName: String) {
  ONSET("onset"),
  COMEUP("comeup"),
  PEAK("peak"),
  OFFSET("offset"),
  FINISHED("finished"),
  UNKNOWN("active"),
}

data class PhaseResult(
    val phase: Phase,
    val elapsedSeconds: Float,
    val remainingSeconds: Float?,
    val nextUpdateIntervalSeconds: Long,
)

object PhaseCalculator {

  private const val MIN_INTERVAL_SECONDS = 60L
  private const val MAX_INTERVAL_SECONDS = 1800L
  private val UNKNOWN_DURATION_FALLBACK_SECONDS = HOUR_LIMIT_TO_SEPARATE_INGESTIONS * 3600f

  fun currentPhase(
      ingestionTime: Instant,
      roaDuration: RoaDuration?,
      ingestionEndTime: Instant? = null,
  ): PhaseResult {
    // Negative when the ingestion lies in the future (logged ahead of time or clock skew).
    val sinceStartSeconds = Duration.between(ingestionTime, Instant.now()).seconds.toFloat()
    val secondsUntilStart = (-sinceStartSeconds).coerceAtLeast(0f)
    val elapsedSeconds = sinceStartSeconds.coerceAtLeast(0f)
    val rangeSeconds =
        ingestionEndTime?.let {
          Duration.between(ingestionTime, it).seconds.toFloat().coerceAtLeast(0f)
        } ?: 0f
    // Measured from now, so a pending ingestion counts its wait in `remaining`.
    val effectElapsedSeconds = sinceStartSeconds - rangeSeconds

    val boundaries = roaDuration?.let(::computeBoundaries)
    val (phase, timeToNextSec) =
        boundaries?.let { resolvePhaseAndTimeToNext(effectElapsedSeconds, it) }
            ?: (Phase.FINISHED to MAX_INTERVAL_SECONDS.toFloat())
    // Without an offset or total duration, the known phases don't tell when the effect ends.
    if (
        phase == Phase.FINISHED &&
            boundaries?.endOfEffect == null &&
            effectElapsedSeconds < UNKNOWN_DURATION_FALLBACK_SECONDS
    ) {
      return PhaseResult(Phase.UNKNOWN, elapsedSeconds, null, 300)
    }
    val remaining =
        if (phase != Phase.FINISHED) {
          boundaries?.endOfEffect?.minus(effectElapsedSeconds)?.coerceAtLeast(0f)
        } else {
          null
        }
    // Refresh once a pending ingestion starts so the elapsed time begins counting.
    val nextRefreshSec =
        if (secondsUntilStart > 0f) {
          minOf(timeToNextSec, secondsUntilStart)
        } else {
          timeToNextSec
        }
    val interval = smartInterval(nextRefreshSec)
    return PhaseResult(phase, elapsedSeconds, remaining, interval)
  }

  private data class PhaseBoundaries(
      val onsetEnd: Float?,
      val comeupEnd: Float?,
      val peakEnd: Float?,
      val offsetEnd: Float?,
      val totalEnd: Float?,
      /** Null when neither an offset nor a total duration is known. */
      val endOfEffect: Float?,
  )

  private fun computeBoundaries(roaDuration: RoaDuration): PhaseBoundaries {
    val onsetMid = midpointSec(roaDuration.onset)
    val comeupMid = midpointSec(roaDuration.comeup)
    val peakMid = midpointSec(roaDuration.peak)
    val offsetMid = midpointSec(roaDuration.offset)

    val onsetEnd = onsetMid
    val comeupEnd =
        if (onsetEnd != null || comeupMid != null) (onsetEnd ?: 0f) + (comeupMid ?: 0f) else null
    val peakEnd =
        if (comeupEnd != null || peakMid != null) (comeupEnd ?: onsetEnd ?: 0f) + (peakMid ?: 0f)
        else null
    val offsetEnd =
        if (peakEnd != null || offsetMid != null) {
          (peakEnd ?: comeupEnd ?: onsetEnd ?: 0f) + (offsetMid ?: 0f)
        } else {
          null
        }
    val totalEnd = midpointSec(roaDuration.total)
    val endOfEffect =
        if (offsetMid != null || totalEnd != null) listOfNotNull(offsetEnd, totalEnd).maxOrNull()
        else null
    return PhaseBoundaries(onsetEnd, comeupEnd, peakEnd, offsetEnd, totalEnd, endOfEffect)
  }

  private fun resolvePhaseAndTimeToNext(
      effectElapsedSeconds: Float,
      boundaries: PhaseBoundaries,
  ): Pair<Phase, Float> =
      when {
        boundaries.onsetEnd != null && effectElapsedSeconds < boundaries.onsetEnd ->
            Phase.ONSET to (boundaries.onsetEnd - effectElapsedSeconds)
        boundaries.comeupEnd != null && effectElapsedSeconds < boundaries.comeupEnd ->
            Phase.COMEUP to (boundaries.comeupEnd - effectElapsedSeconds)
        boundaries.peakEnd != null && effectElapsedSeconds < boundaries.peakEnd ->
            Phase.PEAK to (boundaries.peakEnd - effectElapsedSeconds)
        boundaries.offsetEnd != null && effectElapsedSeconds < boundaries.offsetEnd ->
            Phase.OFFSET to (boundaries.offsetEnd - effectElapsedSeconds)
        boundaries.totalEnd != null && effectElapsedSeconds < boundaries.totalEnd ->
            Phase.OFFSET to (boundaries.totalEnd - effectElapsedSeconds)
        else -> Phase.FINISHED to MAX_INTERVAL_SECONDS.toFloat()
      }

  fun smartInterval(timeToNextTransitionSec: Float): Long {
    if (!timeToNextTransitionSec.isFinite()) return MAX_INTERVAL_SECONDS
    val raw = (timeToNextTransitionSec / 3).toLong()
    return raw.coerceIn(MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS)
  }

  fun combinedInterval(phaseResults: List<PhaseResult>): Long {
    if (phaseResults.isEmpty()) return MAX_INTERVAL_SECONDS
    return phaseResults.minOf { it.nextUpdateIntervalSeconds }
  }

  private fun midpointSec(range: DurationRange?): Float? {
    if (range == null) return null
    val minSec = range.minInSec
    val maxSec = range.maxInSec
    return when {
      minSec != null && maxSec != null -> (minSec + maxSec) / 2f
      minSec != null -> minSec
      maxSec != null -> maxSec
      else -> null
    }
  }
}
