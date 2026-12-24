package foo.pilz.freaklog.ui

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.util.Log
import androidx.annotation.ColorInt
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.core.graphics.ColorUtils
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.updateAll
import androidx.glance.color.ColorProviders
import androidx.glance.color.DynamicThemeColorProviders
import androidx.glance.material3.ColorProviders
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.theme.journalColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * The app's theme settings, for the home screen widgets. The launcher resolves a widget's day/night
 * colors with the system's dark mode, so an explicit light or dark choice needs fixed colors.
 */
internal data class WidgetTheme(@param:ColorInt val accentColor: Int?, val nightMode: Int) {

  fun isDark(context: Context): Boolean =
      when (nightMode) {
        UiModeManager.MODE_NIGHT_YES -> true
        UiModeManager.MODE_NIGHT_NO -> false
        else ->
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
      }

  fun colorScheme(context: Context): ColorScheme =
      journalColorScheme(context, accentColor, isDark(context))

  fun glanceColors(context: Context): ColorProviders =
      when {
        nightMode == UiModeManager.MODE_NIGHT_YES || nightMode == UiModeManager.MODE_NIGHT_NO ->
            ColorProviders(colorScheme(context))
        accentColor != null ->
            ColorProviders(
                light = journalColorScheme(context, accentColor, isDark = false),
                dark = journalColorScheme(context, accentColor, isDark = true),
            )
        else -> DynamicThemeColorProviders
      }
}

internal val UserPreferences.widgetThemeFlow: Flow<WidgetTheme>
  get() = combine(accentColorFlow, nightModeFlow, ::WidgetTheme)

/** Collects [themeFlow] because a running Glance session recomposes instead of starting over. */
@Composable
internal fun WidgetGlanceTheme(
    context: Context,
    themeFlow: Flow<WidgetTheme>,
    initialTheme: WidgetTheme,
    content: @Composable () -> Unit,
) {
  val theme by produceState(initialTheme, themeFlow) { themeFlow.collect { value = it } }
  GlanceTheme(colors = remember(theme) { theme.glanceColors(context) }, content = content)
}

internal suspend fun recolorJournalWidgets(context: Context) {
  try {
    MyAppWidget().updateAll(context)
    HeatmapAppWidget().updateAll(context)
  } catch (ce: CancellationException) {
    throw ce
  } catch (e: Exception) {
    Log.w("WidgetTheme", "Failed to recolor journal widgets", e)
  }
}

/** Heatmap shades from least to most active: green by default, else shades of the picked accent. */
internal fun heatmapPalette(
    isDarkMode: Boolean,
    @ColorInt emptyColor: Int,
    @ColorInt accentColor: Int?,
): IntArray =
    when {
      accentColor != null ->
          floatArrayOf(0.35f, 0.55f, 0.78f, 1f)
              .map { ColorUtils.blendARGB(emptyColor, accentColor, it) }
              .toIntArray()
      isDarkMode ->
          intArrayOf(
              0xFF0E4429.toInt(),
              0xFF006D32.toInt(),
              0xFF26A641.toInt(),
              0xFF39D353.toInt(),
          )
      else ->
          intArrayOf(
              0xFF9BE9A8.toInt(),
              0xFF40C463.toInt(),
              0xFF30A14E.toInt(),
              0xFF216E39.toInt(),
          )
    }
