package foo.pilz.freaklog.ui.tabs.settings.wrapped

import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import foo.pilz.freaklog.data.room.experiences.WrappedEntry
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.ui.theme.JournalTheme
import java.time.DayOfWeek
import java.time.Instant
import java.time.Month
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale
import org.junit.Rule
import org.junit.Test

class WrappedStoryTest {
  @get:Rule val compose = createComposeRule()

  @Test
  fun flipTheChartsAnswerTheQuizExploreAMonthAndReplay() {
    val march = Instant.parse("2025-03-10T07:00:00Z")
    val april = Instant.parse("2025-04-04T20:00:00Z")
    fun entry(name: String, time: Instant) = WrappedEntry(name, time, 1, AdministrationRoute.ORAL)
    val rows =
        listOf(entry("Tea", march), entry("Tea", march), entry("Mint", march), entry("Mint", april))
    val year = wrappedYears(rows, april, ZoneOffset.UTC).single()
    val appLocale = if (Locale.getDefault().language == "de") Locale.FRENCH else Locale.GERMAN
    compose.setContent {
      val config = Configuration(LocalConfiguration.current).apply { setLocale(appLocale) }
      CompositionLocalProvider(LocalConfiguration provides config) {
        JournalTheme { WrappedStory(year) }
      }
    }
    fun next() {
      compose.onNodeWithText("Next").performClick()
    }
    compose.onNodeWithText("Open recap").performClick()
    next()
    compose
        .onNodeWithText(Month.MARCH.getDisplayName(TextStyle.FULL, appLocale), substring = true)
        .assertExists()
    next()
    compose.onNodeWithText("Distinct days").performScrollTo().performClick()
    compose.onNodeWithText("One count per substance per calendar day.").assertExists()
    repeat(2) { next() }
    compose
        .onNodeWithText(DayOfWeek.MONDAY.getDisplayName(TextStyle.SHORT, appLocale))
        .assertExists()
    repeat(3) { next() }
    // Only the quiz option is clickable with exactly this text (the month grid adds a count).
    compose
        .onNode(
            hasText(Month.MARCH.getDisplayName(TextStyle.FULL, appLocale)) and
                hasClickAction() and
                SemanticsMatcher("single-text node") {
                  it.config.getOrNull(SemanticsProperties.Text)?.size == 1
                }
        )
        .performScrollTo()
        .performClick()
    compose.onNodeWithText("You called it.", substring = true).assertExists()
    next()
    compose
        .onNodeWithText(Month.APRIL.getDisplayName(TextStyle.SHORT, appLocale))
        .performScrollTo()
        .performClick()
    compose.onNodeWithText("Most logged · Mint").assertExists()
    next()
    compose.onNodeWithText("Share card").assertExists()
    compose.onNodeWithContentDescription("Replay Wrapped").performClick()
    compose.onNodeWithText("Open recap").assertExists()
  }
}
