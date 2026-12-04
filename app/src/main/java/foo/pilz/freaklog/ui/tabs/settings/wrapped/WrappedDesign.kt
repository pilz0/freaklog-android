package foo.pilz.freaklog.ui.tabs.settings.wrapped

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class WrappedPalette(val paper: Color, val ink: Color, val accent: Color)

private val cream = Color(0xFFFFF1D9)
private val ink = Color(0xFF201C29)
private val plum = WrappedPalette(Color(0xFF30213A), cream, Color(0xFFFFAE8D))
private val citrus = WrappedPalette(Color(0xFFFFD166), ink, Color(0xFF7C3519))
private val lilac = WrappedPalette(Color(0xFFDBD2FF), ink, Color(0xFF5C429F))
private val teal = WrappedPalette(Color(0xFFC1EBDF), ink, Color(0xFF176355))
private val midnight = WrappedPalette(Color(0xFF1E2C50), cream, Color(0xFFAACBFF))
private val melon = WrappedPalette(Color(0xFFFFBBA9), ink, Color(0xFF773623))

internal enum class Chapter(val title: String, val palette: WrappedPalette) {
  COVER("Record sleeve", plum),
  TICKET("Ticket stub", citrus),
  BOOKENDS("Opening & closing tracks", melon),
  RANKS("On rotation", lilac),
  CLOCK("Broadcast hours", midnight),
  WEEK("Weekly rhythm", teal),
  DEBUTS("First pressings", plum),
  ROUTES("Liner notes", lilac),
  QUIZ("Soundcheck", citrus),
  MONTHS("Tour calendar", teal),
  COMPARE("Double feature", midnight),
  POSTER("The back cover", WrappedPalette(cream, ink, Color(0xFF923B2B))),
}

internal fun WrappedYear.chapters() =
    Chapter.entries.filter { chapter ->
      when (chapter) {
        Chapter.BOOKENDS,
        Chapter.WEEK -> loggedDays > 1
        Chapter.QUIZ -> quizMonths.isNotEmpty()
        Chapter.COMPARE -> prior != null
        else -> true
      }
    }

@Composable
internal fun Imprint(label: String, color: Color) {
  Text(
      label,
      color = color,
      style = MaterialTheme.typography.labelLarge,
      fontFamily = FontFamily.Monospace,
      fontWeight = FontWeight.Bold,
      letterSpacing = 1.sp,
  )
}

@Composable
internal fun Headline(label: String, palette: WrappedPalette) {
  Text(
      label,
      color = palette.ink,
      style = MaterialTheme.typography.displayMedium,
      fontWeight = FontWeight.Black,
      letterSpacing = (-1.6).sp,
      lineHeight = 46.sp,
  )
}

@Composable
internal fun SleeveTitle(label: String, palette: WrappedPalette) {
  Text(
      label,
      color = palette.ink,
      fontFamily = FontFamily.Serif,
      fontStyle = FontStyle.Italic,
      fontSize = 48.sp,
      lineHeight = 48.sp,
      letterSpacing = (-2).sp,
      fontWeight = FontWeight.Bold,
  )
}

internal fun countLabel(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

@Composable
internal fun CountLine(name: String, count: Int, max: Int, palette: WrappedPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          name,
          Modifier.weight(1f),
          color = palette.ink,
          style = MaterialTheme.typography.titleMedium,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
      )
      Imprint(count.toString(), palette.ink)
    }
    Box(Modifier.fillMaxWidth().height(5.dp).background(palette.ink.copy(alpha = 0.12f))) {
      Box(Modifier.fillMaxWidth(count.toFloat() / max).height(5.dp).background(palette.accent))
    }
  }
}

/**
 * Twelve cuts around the label encode the twelve monthly counts. Shared images use the same master.
 */
@Composable
internal fun RecordArt(
    year: WrappedYear,
    palette: WrappedPalette,
    modifier: Modifier,
    turn: Float = 0f,
) {
  Canvas(modifier.clipToBounds()) {
    val r = minOf(size.width * 0.45f, size.height * 0.55f)
    val pivot = Offset(size.width * 0.54f, size.height * 0.52f)
    drawLine(
        palette.accent,
        Offset(0f, size.height * 0.86f),
        Offset(size.width, size.height * 0.17f),
        2.dp.toPx(),
    )
    drawCircle(palette.accent, r, pivot + Offset(r * 0.08f, r * 0.04f))
    drawCircle(ink, r, pivot)
    rotate(year.year % 21 + turn, pivot) {
      for (i in 0..10) {
        drawCircle(
            cream.copy(alpha = 0.25f),
            r * (0.44f + 0.05f * i),
            pivot,
            style = Stroke(width = r * 0.007f),
        )
      }
      year.monthlyCounts.forEachIndexed { month, count ->
        if (count > 0) {
          val radius = r * (0.48f + 0.43f * count / year.peakCount)
          drawArc(
              palette.accent,
              -90f + month * 30f,
              23f,
              false,
              pivot - Offset(radius, radius),
              Size(radius * 2, radius * 2),
              style = Stroke(r * 0.032f),
          )
        }
      }
      drawCircle(palette.accent, r * 0.37f, pivot)
      drawLine(
          ink,
          pivot - Offset(r * 0.28f, r * 0.08f),
          pivot + Offset(r * 0.28f, -r * 0.08f),
          r * 0.045f,
      )
      drawCircle(cream, r * 0.046f, pivot)
    }
    // A four-point foil stamp on the sleeve.
    val c = Offset(pivot.x - r * 1.04f, pivot.y - r * 0.58f)
    val a = r * 0.22f
    val star =
        Path().apply {
          for (i in 0 until 8) {
            val angle = (i - 2) * PI / 4
            val radius = if (i % 2 == 0) a else a * 0.25f
            val x = c.x + cos(angle).toFloat() * radius
            val y = c.y + sin(angle).toFloat() * radius
            if (i == 0) moveTo(x, y) else lineTo(x, y)
          }
          close()
        }
    drawPath(star, palette.accent)
  }
}

@Composable
internal fun SpinningSleeve(year: WrappedYear, palette: WrappedPalette, active: Boolean) {
  val turn = remember { Animatable(-68f) }
  LaunchedEffect(active) {
    if (active) turn.animateTo(0f, tween(850)) else turn.snapTo(-68f)
  }
  RecordArt(year, palette, Modifier.fillMaxWidth().height(180.dp), turn.value)
}
