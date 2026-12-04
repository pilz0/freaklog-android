@file:Suppress("MatchingDeclarationName")

package foo.pilz.freaklog.ui.tabs.settings.wrapped

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@Composable
internal fun WrappedPage(year: WrappedYear, chapter: Chapter, active: Boolean) {
  val p = chapter.palette
  Column(
      Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    when (chapter) {
      Chapter.COVER -> {
        Imprint("FREAKLOG RECORDS   /   ${year.year}", p.accent)
        SpinningSleeve(year, p, active)
        SleeveTitle("Your year on record", p)
        Text(
            "The ${year.year} pressing",
            color = p.ink,
            style = MaterialTheme.typography.titleLarge,
        )
      }
      Chapter.TICKET -> Ticket(year, p)
      Chapter.BOOKENDS -> {
        Headline("From first entry to last", p)
        Bookend("SIDE A   /   OPENING DATE", year.opening, p)
        Bookend("SIDE B   /   CLOSING DATE", year.closing, p)
      }
      Chapter.RANKS -> Rankings(year, p)
      Chapter.CLOCK -> BroadcastHours(year, p)
      Chapter.WEEK -> WeeklyRhythm(year, p)
      Chapter.DEBUTS -> FirstPressings(year, p)
      Chapter.ROUTES -> {
        Headline("Liner notes", p)
        Text("How administration routes appear in your entries.", color = p.ink)
        year.routes.forEach { (name, count) ->
          CountLine(name, count, year.routes.first().second, p)
        }
      }
      Chapter.QUIZ -> Soundcheck(year, p)
      Chapter.MONTHS -> TourCalendar(year, p)
      Chapter.COMPARE -> year.prior?.let { DoubleFeature(year, it, p) }
      Chapter.POSTER -> PosterContents(year, p)
    }
  }
}

@Composable
private fun Ticket(year: WrappedYear, p: WrappedPalette) {
  Imprint("ADMIT ONE   /   ${year.year}", p.accent)
  Headline("The ticket stub", p)
  Column(
      Modifier.fillMaxWidth().background(p.ink).padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Imprint("PERSONAL JOURNAL", p.paper)
    Text(
        countLabel(year.total, "entry", "entries"),
        color = p.paper,
        fontWeight = FontWeight.Black,
        style = MaterialTheme.typography.displaySmall,
    )
    HorizontalDivider(color = p.paper)
    listOf(
            "Logged days" to year.loggedDays,
            "Experiences" to year.experiences,
            "Substances" to year.substanceCount,
            "Months with entries" to year.months.count { it.entries > 0 },
        )
        .forEach { (label, value) ->
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = p.paper)
            Imprint(value.toString(), p.paper)
          }
        }
  }
}

@Composable
private fun dateLabel(date: LocalDate): String {
  val locale = LocalConfiguration.current.locales[0]
  val format =
      remember(locale) {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMMd")
        DateTimeFormatter.ofPattern(pattern, locale)
      }
  return date.format(format)
}

internal fun namePreview(names: List<String>): String =
    names.take(3).joinToString(" · ") + if (names.size > 3) " +${names.size - 3} more" else ""

@Composable
private fun Bookend(label: String, entry: JournalDate, p: WrappedPalette) {
  HorizontalDivider(color = p.accent)
  Imprint(label, p.accent)
  SleeveTitle(dateLabel(entry.date), p)
  Text(namePreview(entry.names), color = p.ink, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun Rankings(year: WrappedYear, p: WrappedPalette) {
  var byDays by rememberSaveable { mutableStateOf(false) }
  val ranks = if (byDays) year.topByDays else year.topSubstances
  Headline("On rotation", p)
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    StoryChoice("Entries", !byDays, p) { byDays = false }
    StoryChoice("Distinct days", byDays, p) { byDays = true }
  }
  Text(
      if (byDays) "One count per substance per calendar day."
      else "One count per logged ingestion.",
      color = p.ink,
  )
  ranks.forEach { CountLine(it.name, it.count, ranks.first().count, p) }
}

@Composable
private fun WeeklyRhythm(year: WrappedYear, p: WrappedPalette) {
  val locale = LocalConfiguration.current.locales[0]
  val peak = year.weekdayDays.max()
  val labels =
      year.weekdayDays.indices.map {
        DayOfWeek.of(it + 1).getDisplayName(TextStyle.FULL, locale)
      }
  val leaders = labels.filterIndexed { i, _ -> year.weekdayDays[i] == peak }
  Headline("Weekly rhythm", p)
  Text("Distinct dates with an entry, by weekday.", color = p.ink)
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    year.weekdayDays.forEachIndexed { index, count ->
      Column(
          Modifier.weight(1f),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(3.dp),
      ) {
        Imprint(count.toString(), p.ink)
        val lit = (count * 8 + peak - 1) / peak
        for (step in 8 downTo 1) {
          Box(
              Modifier.fillMaxWidth()
                  .height(9.dp)
                  .background(
                      if (step > lit) p.ink.copy(alpha = 0.1f)
                      else if (count == peak) p.ink else p.accent
                  )
          )
        }
        Text(
            DayOfWeek.of(index + 1).getDisplayName(TextStyle.SHORT, locale),
            color = p.ink,
            style = MaterialTheme.typography.labelSmall,
        )
      }
    }
  }
  Text(
      if (leaders.size == 1) "${leaders.first()} appears most often."
      else "${leaders.joinToString()} tied at ${countLabel(peak, "date", "dates")} each.",
      color = p.ink,
  )
}

@Composable
private fun FirstPressings(year: WrappedYear, p: WrappedPalette) {
  val returning = year.substanceCount - year.debutCount
  Headline("First pressings", p)
  SleeveTitle(countLabel(year.debutCount, "debut", "debuts"), p)
  Text(
      if (year.debutCount == 0)
          "Every substance in this edition also appeared in an earlier journal year."
      else "First appearances anywhere in your personal journal.",
      color = p.ink,
      style = MaterialTheme.typography.titleMedium,
  )
  val firstNames =
      year.debuts.asSequence().flatMap { day -> day.names.map { day.date to it } }.take(4).toList()
  firstNames.forEach { (date, name) ->
    HorizontalDivider(color = p.accent.copy(alpha = 0.45f))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Text(name, Modifier.weight(1f), color = p.ink, style = MaterialTheme.typography.titleMedium)
      Imprint(dateLabel(date), p.accent)
    }
  }
  if (year.debutCount > firstNames.size)
      Text("+${year.debutCount - firstNames.size} more first appearances", color = p.ink)
  Text(
      "${countLabel(returning, "returning substance", "returning substances")} this year.",
      color = p.ink,
  )
}

@Composable
private fun DoubleFeature(year: WrappedYear, prior: PriorEdition, p: WrappedPalette) {
  Headline("Double feature", p)
  Text("Two editions of your journal, side by side.", color = p.ink)
  ComparisonRow("", prior.through.year.toString(), year.year.toString(), p)
  HorizontalDivider(color = p.accent)
  ComparisonRow("Entries", prior.entries.toString(), year.total.toString(), p)
  ComparisonRow("Logged days", prior.days.toString(), year.loggedDays.toString(), p)
  ComparisonRow("Substances", prior.substances.toString(), year.substanceCount.toString(), p)
  HorizontalDivider(color = p.accent)
  Text(
      "From ${dateLabel(year.through.withDayOfYear(1))} through " +
          "${dateLabel(prior.through)} ${prior.through.year} and " +
          "${dateLabel(year.through)} ${year.year}, respectively.",
      color = p.ink,
      style = MaterialTheme.typography.bodyMedium,
  )
}

@Composable
private fun ComparisonRow(label: String, previous: String, current: String, p: WrappedPalette) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1.4f), color = p.ink)
    Text(
        previous,
        Modifier.weight(1f),
        color = p.ink,
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(
        current,
        Modifier.weight(1f),
        color = p.accent,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Black,
    )
  }
}

@Composable
private fun PosterContents(year: WrappedYear, p: WrappedPalette) {
  Imprint("FREAKLOG RECORDS   /   WRAPPED", p.accent)
  SleeveTitle("${year.year} · ${edition(year)}", p)
  RecordArt(year, p, Modifier.fillMaxWidth().height(116.dp))
  Text(
      "${countLabel(year.total, "entry", "entries")}   ·   ${countLabel(year.loggedDays, "logged day", "logged days")}",
      color = p.ink,
      style = MaterialTheme.typography.titleLarge,
      fontWeight = FontWeight.Bold,
  )
  Text(
      "${countLabel(year.substanceCount, "substance", "substances")}   ·   " +
          countLabel(year.debutCount, "journal debut", "journal debuts"),
      color = p.ink,
  )
  Imprint("ON ROTATION   /   ENTRIES", p.accent)
  year.topSubstances.forEach { CountLine(it.name, it.count, year.topSubstances.first().count, p) }
}

@Composable
internal fun WrappedPoster(year: WrappedYear) {
  val p = Chapter.POSTER.palette
  Column(
      Modifier.fillMaxWidth().background(p.paper).padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    PosterContents(year, p)
  }
}
