package foo.pilz.freaklog.ui.tabs.settings.wrapped

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.rememberHaptic
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val showNames =
    listOf("After Hours", "The Morning Show", "Afternoon Radio", "The Evening Set")
private val slots = listOf("00:00–05:59", "06:00–11:59", "12:00–17:59", "18:00–23:59")

internal fun edition(year: WrappedYear): String {
  if (year.total == 1) return "The Single"
  val winners = year.dayparts.indices.filter { year.dayparts[it] == year.dayparts.max() }
  return if (winners.size == 1) showNames[winners.first()] else "Split Frequencies"
}

@Composable
internal fun BroadcastHours(year: WrappedYear, p: WrappedPalette) {
  val peak = year.dayparts.max()
  val tied = year.dayparts.count { it == peak } > 1
  Imprint("LOCAL TIME   /   24 HOURS", p.accent)
  Headline(edition(year), p)
  // Midnight at the top. Each spoke is an hour; length is proportional to entries.
  Box(Modifier.fillMaxWidth().height(138.dp), contentAlignment = Alignment.Center) {
    Canvas(Modifier.fillMaxWidth().height(138.dp)) {
      val r = size.minDimension * 0.48f
      val most = year.hourCounts.max()
      drawCircle(p.accent.copy(alpha = 0.5f), r * 0.52f, style = Stroke(1.dp.toPx()))
      year.hourCounts.forEachIndexed { hour, count ->
        val angle = (hour - 6) * PI / 12
        val unit = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        val length = (0.57f + 0.42f * count / most) * r
        drawLine(
            if (count == 0) p.ink.copy(alpha = 0.32f) else p.accent,
            center + unit * (r * 0.55f),
            center + unit * length,
            3.dp.toPx(),
        )
      }
    }
    Imprint("24h", p.ink)
  }
  val busyHours = year.hourCounts.indices.filter { year.hourCounts[it] == year.hourCounts.max() }
  val hourNote =
      if (busyHours.size <= 3) {
        val hours = busyHours.joinToString(" / ") { it.toString().padStart(2, '0') + ":00" }
        "Peak hour${if (busyHours.size > 1) "s" else ""} · $hours"
      } else "${busyHours.size} hours tied for the most entries"
  Imprint(hourNote, p.accent)
  Text(
      if (year.total == 1) "One entry. A single-track edition."
      else if (tied) "The busiest time slots tied at ${countLabel(peak, "entry", "entries")} each."
      else "Your edition is named for the time slot with the most entries.",
      color = p.ink,
  )
  slots.forEachIndexed { i, label ->
    CountLine("$label  ·  ${showNames[i]}", year.dayparts[i], peak, p)
  }
}

@Composable
internal fun StoryChoice(label: String, selected: Boolean, p: WrappedPalette, onClick: () -> Unit) {
  val haptic = rememberHaptic()
  val shape = RoundedCornerShape(24.dp)
  Box(
      Modifier.clip(shape)
          .background(if (selected) p.ink else p.paper)
          .border(1.dp, p.ink, shape)
          .selectable(
              selected,
              role = Role.RadioButton,
              onClick = {
                haptic(HapticType.SELECTION)
                onClick()
              },
          )
          .heightIn(min = 48.dp)
          .padding(horizontal = 16.dp, vertical = 6.dp),
      contentAlignment = Alignment.Center,
  ) {
    Text(label, color = if (selected) p.paper else p.ink)
  }
}

private fun Month.label(locale: Locale, style: TextStyle = TextStyle.FULL): String =
    getDisplayName(style, locale)

@Composable
internal fun Soundcheck(year: WrappedYear, p: WrappedPalette) {
  val locale = LocalConfiguration.current.locales[0]
  var guess by rememberSaveable(year.year, year.quizMonths) { mutableIntStateOf(0) }
  Imprint("SOUNDCHECK", p.accent)
  Headline("Know your own mix?", p)
  Text(
      "Which of these months has the most entries in your ${year.year} journal?",
      color = p.ink,
      style = MaterialTheme.typography.titleLarge,
  )
  year.quizMonths.forEach { month ->
    StoryChoice(month.label(locale), guess == month.value, p) { guess = month.value }
  }
  if (guess != 0) {
    val month = Month.of(guess)
    val answer =
        if (month in year.peakMonths) "You called it."
        else
            "${month.label(locale)} had ${countLabel(year.months[guess - 1].entries, "entry", "entries")}."
    val peaks = year.peakMonths.joinToString { it.label(locale) }
    Text(
        "$answer $peaks recorded ${countLabel(year.peakCount, "entry", "entries")}${if (year.peakMonths.size > 1) " each" else ""}.",
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = p.ink,
        style = MaterialTheme.typography.titleMedium,
    )
  }
}

@Composable
internal fun TourCalendar(year: WrappedYear, p: WrappedPalette) {
  val locale = LocalConfiguration.current.locales[0]
  var selected by rememberSaveable(year.year) { mutableIntStateOf(year.peakMonths.first().value) }
  val haptic = rememberHaptic()
  Headline("Tour calendar", p)
  val peaks = year.peakMonths.joinToString { it.label(locale) }
  Text(
      "$peaks led with ${countLabel(year.peakCount, "entry", "entries")}" +
          "${if (year.peakMonths.size > 1) " each" else ""}. Tap a month for its tracklist.",
      color = p.ink,
  )
  for (row in (1..12).chunked(3)) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      row.forEach { number ->
        val inPeriod = number <= year.through.monthValue
        val chosen = selected == number
        val m = Month.of(number)
        val count = year.months[number - 1].entries
        Column(
            Modifier.weight(1f)
                .background(
                    if (chosen) p.ink
                    else p.ink.copy(alpha = 0.05f + 0.14f * count / year.peakCount)
                )
                .selectable(
                    chosen,
                    enabled = inPeriod,
                    role = Role.RadioButton,
                    onClick = {
                      haptic(HapticType.TICK)
                      selected = number
                    },
                )
                .heightIn(min = 56.dp)
                .padding(8.dp)
        ) {
          Imprint(m.label(locale, TextStyle.SHORT), if (chosen) p.paper else p.ink)
          Text(if (inPeriod) count.toString() else "—", color = if (chosen) p.paper else p.ink)
        }
      }
    }
  }
  val detail = year.months[selected - 1]
  Column(
      Modifier.semantics { liveRegion = LiveRegionMode.Polite },
      verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Imprint(Month.of(selected).label(locale), p.accent)
    Text(
        if (detail.entries == 0) "No entries in your journal for this month."
        else
            "${countLabel(detail.entries, "entry", "entries")} across ${countLabel(detail.days, "date", "dates")}.",
        color = p.ink,
        style = MaterialTheme.typography.titleLarge,
    )
    if (detail.leaders.isNotEmpty())
        Text("Most logged · ${namePreview(detail.leaders)}", color = p.ink)
  }
}
