package foo.pilz.freaklog.ui

import android.app.UiModeManager
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.glance.color.DynamicThemeColorProviders
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import foo.pilz.freaklog.ui.theme.accentColorScheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "night")
class WidgetThemeTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val red = Color.Red.toArgb()

  @Test
  fun `the app's light or dark choice wins over a dark system`() {
    assertThat(WidgetTheme(null, UiModeManager.MODE_NIGHT_NO).isDark(context)).isFalse()
    assertThat(WidgetTheme(null, UiModeManager.MODE_NIGHT_YES).isDark(context)).isTrue()
    assertThat(WidgetTheme(null, UiModeManager.MODE_NIGHT_AUTO).isDark(context)).isTrue()
  }

  @Test
  fun `an explicit light mode keeps light colors on a dark system`() {
    val colors = WidgetTheme(red, UiModeManager.MODE_NIGHT_NO).glanceColors(context)
    assertThat(colors.background.getColor(context))
        .isEqualTo(accentColorScheme(red, isDark = false).background)
  }

  @Test
  fun `a picked accent still follows the system's dark mode`() {
    val colors = WidgetTheme(red, UiModeManager.MODE_NIGHT_AUTO).glanceColors(context)
    assertThat(colors.primary.getColor(context))
        .isEqualTo(accentColorScheme(red, isDark = true).primary)
  }

  @Test
  fun `the launcher resolves the colors when everything follows the system`() {
    assertThat(WidgetTheme(null, UiModeManager.MODE_NIGHT_AUTO).glanceColors(context))
        .isSameInstanceAs(DynamicThemeColorProviders)
  }

  @Test
  fun `the heatmap's strongest shade is the picked accent`() {
    assertThat(heatmapPalette(isDarkMode = true, emptyColor = 0, accentColor = red).last())
        .isEqualTo(red)
  }
}
