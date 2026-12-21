package foo.pilz.freaklog.ui.graph.scene.builders

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong
import kotlin.time.DurationUnit
import kotlin.time.toDuration

private val HOUR_LABELS = Array(24) { hour -> if (hour < 10) "0$hour" else hour.toString() }

data class AxisLabel(val xFraction: Float, val label: String)

fun buildAxisLabels(
    startTime: Instant,
    widthInSeconds: Float,
    canvasWidthPx: Float,
): List<AxisLabel> {
  if (widthInSeconds <= 0f || canvasWidthPx <= 0f) return emptyList()
  val widthInWholeHours = widthInSeconds.toLong().toDuration(DurationUnit.SECONDS).inWholeHours
  if (widthInWholeHours <= 0L) return emptyList()
  val widthPerHour = canvasWidthPx / widthInWholeHours
  val minWidthPerHour = 80.0
  var stepSize = (minWidthPerHour / widthPerHour).roundToLong()
  if (stepSize == 0L) stepSize = 1
  val zone = ZoneId.systemDefault()
  val dates =
      instantsBetween(
          startTime = startTime,
          endTime = startTime.plusSeconds(widthInSeconds.toLong()),
          stepSizeInHours = stepSize,
          zone = zone,
      )
  return dates.map {
    val distanceInSec = Duration.between(startTime, it).seconds
    AxisLabel(
        xFraction = distanceInSec / widthInSeconds,
        label = HOUR_LABELS[it.atZone(zone).hour],
    )
  }
}

internal fun instantsBetween(
    startTime: Instant,
    endTime: Instant,
    stepSizeInHours: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Instant> {
  val firstDate = startTime.nearestFullHourInTheFuture(zone)
  val result = mutableListOf<Instant>()
  var checkTime = firstDate
  while (checkTime.isBefore(endTime)) {
    result.add(checkTime)
    checkTime = checkTime.plus(stepSizeInHours, ChronoUnit.HOURS)
  }
  return result
}

private fun Instant.nearestFullHourInTheFuture(zone: ZoneId): Instant {
  val oneHourInFuture = this.plus(1, ChronoUnit.HOURS)
  val dateTime = oneHourInFuture.atZone(zone)
  val seconds = dateTime.second
  val minutes = dateTime.minute
  val newDateTime = dateTime.minusMinutes(minutes.toLong()).minusSeconds(seconds.toLong())
  return newDateTime.toInstant()
}
