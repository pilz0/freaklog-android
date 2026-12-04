package foo.pilz.freaklog.ui.tabs.settings.wrapped

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

internal data class WrappedPalette(val paper: Color, val ink: Color, val accent: Color)

private val darkInk = Color(0xFF211825)
internal val wrappedPalettes =
    listOf(
        WrappedPalette(Color(0xFF342142), Color(0xFFFFF3DF), Color(0xFFFF9379)),
        WrappedPalette(Color(0xFFFFC45C), darkInk, Color(0xFFA43F23)),
        WrappedPalette(Color(0xFFD8CCFF), darkInk, Color(0xFF6445AD)),
        WrappedPalette(Color(0xFFB4E5DF), darkInk, Color(0xFF156962)),
        WrappedPalette(Color(0xFFFFEAD4), darkInk, Color(0xFFA43F23)),
    )

@Composable
internal fun WrappedPage(year: WrappedYear, page: Int) {
  val palette = wrappedPalettes[page]
  if (page == wrappedPalettes.lastIndex) {
    WrappedPoster(year)
    return
  }
  Column(
      Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    when (page) {
      0 -> {
        Imprint(palette)
        FolioArt(palette, Modifier.fillMaxWidth().height(166.dp))
        Headline("Your year\nin entries", palette)
        Text(
            year.year.toString(),
            color = palette.accent,
            fontSize = 46.sp,
            fontWeight = FontWeight.Black,
        )
      }
      1 -> {
        Imprint(palette)
        FolioArt(palette, Modifier.fillMaxWidth().height(92.dp))
        Headline(countLabel(year.loggedDays, "day", "days"), palette)
        Text(
            "Your journal has ${countLabel(year.total, "ingestion", "ingestions")} across these dates in ${year.year}.",
            style = MaterialTheme.typography.headlineSmall,
            color = palette.ink,
        )
      }
      2 -> {
        Headline("Most logged", palette)
        val first = year.topSubstances.first()
        Text(
            "${first.name} appears in ${first.count} of your ${countLabel(year.total, "entry", "entries")}.",
            color = palette.ink,
        )
        RankedList(year, palette)
      }
      3 -> {
        Headline("Month by month", palette)
        MonthChart(year, palette)
        val months =
            year.peakMonths.joinToString { it.getDisplayName(TextStyle.FULL, Locale.getDefault()) }
        val subject = if (year.peakMonths.size == 12) "Every month" else months
        val perMonth = if (year.peakMonths.size == 1) "" else " each"
        Text(
            "$subject had the most entries (${year.peakCount}$perMonth).",
            style = MaterialTheme.typography.titleLarge,
            color = palette.ink,
        )
      }
    }
  }
}

@Composable
internal fun WrappedPoster(year: WrappedYear) {
  val palette = wrappedPalettes.last()
  Column(
      Modifier.fillMaxWidth().background(palette.paper).padding(24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Imprint(palette)
    FolioArt(palette, Modifier.fillMaxWidth().height(72.dp))
    Headline("${year.year} in review", palette)
    Text(
        "${countLabel(year.total, "ingestion", "ingestions")} · ${countLabel(year.loggedDays, "day", "days")} logged",
        style = MaterialTheme.typography.titleMedium,
        color = palette.ink,
    )
    Text(countLabel(year.substanceCount, "substance", "substances"), color = palette.ink)
    Text(
        "Most logged",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = palette.ink,
    )
    RankedList(year, palette)
  }
}

private fun countLabel(n: Int, singular: String, plural: String) =
    "$n ${if (n == 1) singular else plural}"

@Composable
private fun RankedList(year: WrappedYear, palette: WrappedPalette) {
  year.topSubstances.forEach { substance ->
    HorizontalDivider(color = palette.ink.copy(alpha = 0.3f))
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
          substance.name,
          Modifier.weight(1f),
          color = palette.ink,
          style = MaterialTheme.typography.titleLarge,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
      )
      Text(
          substance.count.toString(),
          color = palette.accent,
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Black,
      )
    }
  }
}

@Composable
private fun MonthChart(year: WrappedYear, palette: WrappedPalette) {
  val locale = Locale.getDefault()
  val description =
      year.monthlyCounts
          .mapIndexed { i, n -> "${Month.of(i + 1).getDisplayName(TextStyle.FULL, locale)} $n" }
          .joinToString()
  val peak = year.peakCount
  Row(
      Modifier.fillMaxWidth().height(132.dp).semantics { contentDescription = description },
      horizontalArrangement = Arrangement.spacedBy(4.dp),
      verticalAlignment = Alignment.Bottom,
  ) {
    year.monthlyCounts.forEach { count ->
      val height = 3.dp + 125.dp * (count.toFloat() / peak)
      Box(
          Modifier.weight(1f)
              .height(height)
              .background(if (count == peak) palette.ink else palette.accent)
      )
    }
  }
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(Month.JANUARY.getDisplayName(TextStyle.SHORT, locale), color = palette.ink)
    Text(Month.DECEMBER.getDisplayName(TextStyle.SHORT, locale), color = palette.ink)
  }
}

@Composable
private fun Headline(label: String, palette: WrappedPalette) {
  Text(
      label,
      color = palette.ink,
      style = MaterialTheme.typography.displayMedium,
      fontWeight = FontWeight.Black,
      letterSpacing = (-1.5).sp,
  )
}

@Composable
private fun Imprint(palette: WrappedPalette) {
  Text(
      "FREAKLOG  /  WRAPPED",
      color = palette.ink,
      fontWeight = FontWeight.Bold,
      style = MaterialTheme.typography.labelLarge,
      letterSpacing = 2.sp,
  )
}

/** A fan of journal leaves, drawn at the available size for both slides and the exported poster. */
@Composable
private fun FolioArt(palette: WrappedPalette, modifier: Modifier) {
  Canvas(modifier.clipToBounds()) {
    val leaf = Size(size.width * 0.57f, size.height * 0.78f)
    repeat(14) { i ->
      val pivot = Offset(size.width * (0.18f + i * 0.048f), size.height * 0.5f)
      rotate(-22f + i * 2.8f, pivot) {
        drawRoundRect(
            palette.accent,
            Offset(pivot.x - leaf.width / 2, pivot.y - leaf.height / 2),
            leaf,
            CornerRadius(size.height * 0.18f),
            style = Stroke(width = 2.dp.toPx()),
        )
      }
    }
  }
}
