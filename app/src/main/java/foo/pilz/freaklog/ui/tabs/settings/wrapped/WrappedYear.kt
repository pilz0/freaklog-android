package foo.pilz.freaklog.ui.tabs.settings.wrapped

import foo.pilz.freaklog.data.room.experiences.WrappedEntry
import java.time.Instant
import java.time.Month
import java.time.ZoneId

internal data class RankedSubstance(val name: String, val count: Int)

internal data class WrappedYear(
    val year: Int,
    val loggedDays: Int,
    val substanceCount: Int,
    val topSubstances: List<RankedSubstance>,
    val monthlyCounts: List<Int>,
) {
  val total = monthlyCounts.sum()
  val peakCount = monthlyCounts.max()
  val peakMonths =
      monthlyCounts.indices.filter { monthlyCounts[it] == peakCount }.map { Month.of(it + 1) }
}

/** Counts each ingestion once, on its local start date, regardless of dose or unit. */
internal fun wrappedYears(
    entries: List<WrappedEntry>,
    now: Instant,
    zone: ZoneId,
): List<WrappedYear> =
    entries
        .asSequence()
        .filter { it.time <= now }
        .map { it.time.atZone(zone).toLocalDate() to it.substanceName }
        .groupBy { (date, _) -> date.year }
        .map { (year, logs) ->
          val counts = logs.groupingBy { it.second }.eachCount()
          val months = IntArray(12)
          for ((date, _) in logs) months[date.month.ordinal]++
          WrappedYear(
              year = year,
              loggedDays = logs.mapTo(mutableSetOf()) { it.first }.size,
              substanceCount = counts.size,
              topSubstances =
                  counts
                      .map { RankedSubstance(it.key, it.value) }
                      .sortedWith(
                          compareByDescending<RankedSubstance> { it.count }.thenBy { it.name }
                      )
                      .take(5),
              monthlyCounts = months.toList(),
          )
        }
        .sortedByDescending { it.year }
