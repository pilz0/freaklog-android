package foo.pilz.freaklog.ui.theme

import androidx.annotation.ColorInt
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils

/**
 * The accent color the user picked, or null to follow the system's Material You colors.
 * `JournalApplication` keeps it in sync with `UserPreferences.accentColorFlow`; every
 * [JournalTheme] recomposes when it changes.
 */
object AccentColor {
  var argb: Int? by mutableStateOf(null)
}

/** Below this chroma a seed counts as gray, and its hue is meaningless. */
private const val GRAY_CHROMA = 8f

/**
 * A full color scheme derived from [seed], using the tones Material 3 assigns to its dynamic
 * schemes. The seed's lightness is ignored so text stays readable whatever color is picked.
 */
fun accentColorScheme(@ColorInt seed: Int, isDark: Boolean): ColorScheme {
  val (hue, chroma) = FloatArray(3).also { ColorUtils.colorToM3HCT(seed, it) }
  val primaryChroma = if (chroma < GRAY_CHROMA) chroma else chroma.coerceAtLeast(48f)

  fun palette(paletteHue: Float, paletteChroma: Float): (Int, Int) -> Color = { light, dark ->
    val tone = if (isDark) dark else light
    Color(
        ColorUtils.M3HCTToColor(
            paletteHue % 360f,
            paletteChroma.coerceAtMost(primaryChroma),
            tone.toFloat(),
        )
    )
  }
  val primary = palette(hue, primaryChroma)
  val secondary = palette(hue, 16f)
  val tertiary = palette(hue + 60f, 24f)
  val neutral = palette(hue, 8f)

  val base = if (isDark) darkColorScheme() else lightColorScheme()
  return base.copy(
      primary = primary(40, 80),
      onPrimary = primary(100, 20),
      primaryContainer = primary(90, 30),
      onPrimaryContainer = primary(10, 90),
      inversePrimary = primary(80, 40),
      secondary = secondary(40, 80),
      onSecondary = secondary(100, 20),
      secondaryContainer = secondary(90, 30),
      onSecondaryContainer = secondary(10, 90),
      tertiary = tertiary(40, 80),
      onTertiary = tertiary(100, 20),
      tertiaryContainer = tertiary(90, 30),
      onTertiaryContainer = tertiary(10, 90),
      background = neutral(98, 6),
      onBackground = neutral(10, 90),
      surface = neutral(98, 6),
      onSurface = neutral(10, 90),
      surfaceVariant = neutral(90, 30),
      onSurfaceVariant = neutral(30, 80),
      surfaceTint = primary(40, 80),
      inverseSurface = neutral(20, 90),
      inverseOnSurface = neutral(95, 20),
      outline = neutral(50, 60),
      outlineVariant = neutral(80, 30),
      surfaceBright = neutral(98, 24),
      surfaceDim = neutral(87, 6),
      surfaceContainer = neutral(94, 12),
      surfaceContainerHigh = neutral(92, 17),
      surfaceContainerHighest = neutral(90, 22),
      surfaceContainerLow = neutral(96, 10),
      surfaceContainerLowest = neutral(100, 4),
      primaryFixed = primary(90, 90),
      primaryFixedDim = primary(80, 80),
      onPrimaryFixed = primary(10, 10),
      onPrimaryFixedVariant = primary(30, 30),
      secondaryFixed = secondary(90, 90),
      secondaryFixedDim = secondary(80, 80),
      onSecondaryFixed = secondary(10, 10),
      onSecondaryFixedVariant = secondary(30, 30),
      tertiaryFixed = tertiary(90, 90),
      tertiaryFixedDim = tertiary(80, 80),
      onTertiaryFixed = tertiary(10, 10),
      onTertiaryFixedVariant = tertiary(30, 30),
  )
}
