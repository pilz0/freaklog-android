package foo.pilz.freaklog.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThan
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AccentColorTest {
  @Test
  fun `text stays readable for any seed`() {
    val seeds =
        listOf(
            Color.Red,
            Color.Yellow,
            Color.Green,
            Color.Blue,
            Color.White,
            Color.Black,
            Color.Gray,
        )
    for (seed in seeds) {
      for (isDark in listOf(false, true)) {
        val scheme = accentColorScheme(seed.toArgb(), isDark)
        val pairs =
            listOf(
                scheme.onPrimary to scheme.primary,
                scheme.onPrimaryContainer to scheme.primaryContainer,
                scheme.onSecondaryContainer to scheme.secondaryContainer,
                scheme.onTertiaryContainer to scheme.tertiaryContainer,
                scheme.primary to scheme.surface,
                scheme.onSurface to scheme.surfaceContainerHighest,
                scheme.onSurfaceVariant to scheme.surface,
            )
        for ((text, background) in pairs) {
          assertThat(ColorUtils.calculateContrast(text.toArgb(), background.toArgb()))
              .isGreaterThanOrEqualTo(4.5)
        }
      }
    }
  }

  @Test
  fun `primary keeps the seed's hue and a gray seed stays gray`() {
    val blue = accentColorScheme(Color.Blue.toArgb(), isDark = false).primary
    assertThat(maxOf(blue.red, blue.green)).isLessThan(blue.blue)

    val gray = accentColorScheme(Color.Gray.toArgb(), isDark = false).primary
    val channels = listOf(gray.red, gray.green, gray.blue)
    assertThat(channels.max() - channels.min()).isLessThan(0.05f)
  }

  @Test
  fun `accent color follows the system until one is picked`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val preferences =
        UserPreferences(
            PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = {
                  File(context.cacheDir, "accent-${System.nanoTime()}.preferences_pb")
                },
            )
        )

    preferences.accentColorFlow.test {
      assertThat(awaitItem()).isEqualTo(null)
      preferences.saveAccentColor(Color.Red.toArgb())
      assertThat(awaitItem()).isEqualTo(Color.Red.toArgb())
      preferences.saveAccentColor(null)
      assertThat(awaitItem()).isEqualTo(null)
      cancelAndIgnoreRemainingEvents()
    }
  }
}
