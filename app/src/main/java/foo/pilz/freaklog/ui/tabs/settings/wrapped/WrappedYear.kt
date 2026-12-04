package foo.pilz.freaklog.ui.tabs.settings.wrapped

import foo.pilz.freaklog.data.room.experiences.WrappedEntry
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime

internal data class RankedSubstance(val name: String, val count: Int)

internal data class JournalDate(val date: LocalDate, val names: List<String>)

internal data class WrappedMonth(val entries: Int, val days: Int, val leaders: List<String>)

internal data class PriorEdition(
    val through: LocalDate,
    val entries: Int,
    val days: Int,
    val substances: Int,
)

internal data class WrappedYear(
    val year: Int,
    val through: LocalDate,
    val prior: PriorEdition?,
    val experiences: Int,
    val substanceCount: Int,
    val topSubstances: List<RankedSubstance>,
    val topByDays: List<RankedSubstance>,
    val months: List<WrappedMonth>,
    val weekdayDays: List<Int>,
    val hourCounts: List<Int>,
    val opening: JournalDate,
    val closing: JournalDate,
    val debuts: List<JournalDate>,
    val routes: List<Pair<String, Int>>,
) {
  val monthlyCounts = months.map { it.entries }
  val total = monthlyCounts.sum()
  val loggedDays = weekdayDays.sum()
  val peakCount = monthlyCounts.max()
  val peakMonths =
      monthlyCounts.indices.filter { monthlyCounts[it] == peakCount }.map { Month.of(it + 1) }
  val dayparts = hourCounts.chunked(6).map { it.sum() }
  val debutCount = debuts.sumOf { it.names.size }

  // Every option appeared in this journal. Offer a question only with a real alternative.
  val quizMonths: List<Month> = run {
    val runnersUp =
        months.indices
            .filter { monthlyCounts[it] in 1 until peakCount }
            .sortedByDescending { monthlyCounts[it] }
            .take(2)
    if (runnersUp.isEmpty()) emptyList()
    else (runnersUp.map { Month.of(it + 1) } + peakMonths.first()).sorted()
  }
}

private data class LocalEntry(val record: WrappedEntry, val time: ZonedDateTime) {
  val date: LocalDate = time.toLocalDate()
  val name: String
    get() = record.substanceName
}

/** Walk years chronologically so "first logged" always refers to the entire personal journal. */
internal fun wrappedYears(
    entries: List<WrappedEntry>,
    now: Instant,
    zone: ZoneId,
): List<WrappedYear> {
  val byYear =
      entries
          .asSequence()
          .filter { it.time <= now }
          .map { LocalEntry(it, it.time.atZone(zone)) }
          .groupBy { it.date.year }
          .toSortedMap()
  val localNow = now.atZone(zone)
  val previouslyLogged = mutableSetOf<String>()
  return byYear
      .map { (year, logs) ->
        val ongoing = year == localNow.year
        val through = if (ongoing) localNow.toLocalDate() else LocalDate.of(year, 12, 31)
        val cutoff = if (ongoing) localNow.minusYears(1).toInstant() else null
        val priorRows =
            byYear[year - 1].orEmpty().filter { cutoff == null || it.record.time <= cutoff }
        val prior =
            if (priorRows.isEmpty()) null
            else
                PriorEdition(
                    through.minusYears(1),
                    priorRows.size,
                    priorRows.distinctBy { it.date }.size,
                    priorRows.distinctBy { it.name }.size,
                )
        val summary = summarize(through, logs, previouslyLogged, prior)
        logs.mapTo(previouslyLogged) { it.name }
        summary
      }
      .asReversed()
}

private fun ranked(counts: Map<String, Int>): List<RankedSubstance> =
    counts
        .map { RankedSubstance(it.key, it.value) }
        .sortedWith(compareByDescending<RankedSubstance> { it.count }.thenBy { it.name })
        .take(5)

private fun summarize(
    through: LocalDate,
    logs: List<LocalEntry>,
    previous: Set<String>,
    prior: PriorEdition?,
): WrappedYear {
  val byName = logs.groupBy { it.name }
  val byDate = logs.groupBy { it.date }.toSortedMap()
  fun bookend(date: LocalDate) =
      JournalDate(date, byDate.getValue(date).map { it.name }.distinct().sorted())
  val monthGroups = logs.groupBy { it.date.monthValue }
  val months =
      (1..12).map { month ->
        val group = monthGroups[month].orEmpty()
        val counts = group.groupingBy { it.name }.eachCount()
        val peak = counts.values.maxOrNull()
        WrappedMonth(
            group.size,
            group.distinctBy { it.date }.size,
            counts.filterValues { it == peak }.keys.sorted(),
        )
      }
  val debuts =
      byName
          .filterKeys { it !in previous }
          .map { (name, records) -> name to records.minOf { it.date } }
          .groupBy({ it.second }, { it.first })
          .toSortedMap()
          .map { (date, names) -> JournalDate(date, names.sorted()) }
  val weekdays = IntArray(7)
  byDate.keys.forEach { weekdays[it.dayOfWeek.ordinal]++ }
  val hours = IntArray(24)
  logs.forEach { hours[it.time.hour]++ }
  return WrappedYear(
      year = through.year,
      through = through,
      prior = prior,
      experiences = logs.distinctBy { it.record.experienceId }.size,
      substanceCount = byName.size,
      topSubstances = ranked(byName.mapValues { it.value.size }),
      topByDays = ranked(byName.mapValues { (_, entries) -> entries.distinctBy { it.date }.size }),
      months = months,
      weekdayDays = weekdays.toList(),
      hourCounts = hours.toList(),
      opening = bookend(byDate.firstKey()),
      closing = bookend(byDate.lastKey()),
      debuts = debuts,
      routes =
          logs
              .groupingBy { it.record.administrationRoute.displayText }
              .eachCount()
              .toList()
              .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }),
  )
}
