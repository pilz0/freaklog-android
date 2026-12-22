package foo.pilz.freaklog.ui.e2e

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import foo.pilz.freaklog.MainActivity
import foo.pilz.freaklog.provider.JournalProvider
import foo.pilz.freaklog.ui.tabs.settings.funny.FunnyConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end navigation, settings, and deep-link intent smoke journeys across the live app. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class NavigationAndToolsE2ETest {

  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  @Before
  fun grantNotificationPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val context = ApplicationProvider.getApplicationContext<Context>()
      InstrumentationRegistry.getInstrumentation()
          .uiAutomation
          .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  private fun acceptConditionsIfShown() {
    val deadline = System.currentTimeMillis() + 15_000L
    while (System.currentTimeMillis() < deadline) {
      compose.waitForIdle()
      if (compose.onAllNodes(hasText("Continue")).fetchSemanticsNodes().isNotEmpty()) {
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
      } else if (
          compose.onAllNodes(hasContentDescription("Add")).fetchSemanticsNodes().isNotEmpty()
      ) {
        Thread.sleep(300)
        compose.waitForIdle()
        if (
            compose.onAllNodes(hasText("Continue")).fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodes(hasContentDescription("Add")).fetchSemanticsNodes().isNotEmpty()
        ) {
          return
        }
      } else {
        Thread.sleep(100)
      }
    }
    compose.waitUntilAtLeastOneExists(hasContentDescription("Add"), timeoutMillis = 5_000)
  }

  private fun openSettingsSubscreen(category: String, label: String) {
    compose.onNodeWithText(category).performScrollTo().performClick()
    compose.waitUntilAtLeastOneExists(hasText(label), timeoutMillis = 10_000)
    compose.onNodeWithText(label).performScrollTo().performClick()
    compose.waitUntilAtLeastOneExists(hasText(label), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Back").performClick()
    compose.waitUntilAtLeastOneExists(hasText(category), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Back").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Substances & units"), timeoutMillis = 10_000)
  }

  @Test
  fun wrappedIsAvailableOnlyWhileUltraFunModeIsOn() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val preferences =
        EntryPointAccessors.fromApplication(context, JournalProvider.ProviderEntryPoint::class.java)
            .userPreferences()
    val original = runBlocking { preferences.funnyConfigFlow.first() }
    try {
      runBlocking { preferences.saveFunnyConfig(FunnyConfig()) }
      acceptConditionsIfShown()
      compose.onNodeWithText("Settings").performClick()
      compose.onNodeWithText("Fun").performScrollTo().performClick()
      val switch = compose.onNodeWithText("Ultra fun mode")
      switch.performScrollTo()
      compose.onNodeWithText("Freaklog Wrapped").assertDoesNotExist()
      switch.performClick()
      compose.waitUntilAtLeastOneExists(hasText("Freaklog Wrapped"), timeoutMillis = 5_000)
      compose.onNodeWithText("Freaklog Wrapped").performScrollTo().performClick()
      compose.waitUntilAtLeastOneExists(hasContentDescription("Back"), timeoutMillis = 5_000)
      // Simulate a preference change while the destination is already open.
      runBlocking { preferences.saveFunnyConfig(FunnyConfig()) }
      compose.waitUntilAtLeastOneExists(hasText("Ultra fun mode"), timeoutMillis = 5_000)
      compose.onNodeWithText("Freaklog Wrapped").assertDoesNotExist()
    } finally {
      runBlocking { preferences.saveFunnyConfig(original) }
    }
  }

  @Test
  fun bottomNavigationAndSubScreensRenderWithoutCrash() {
    acceptConditionsIfShown()

    compose.onNodeWithText("Safer").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Safer use"), timeoutMillis = 10_000)
    compose.onNodeWithText("Drug testing services").performScrollTo().performClick()
    compose.waitUntilAtLeastOneExists(hasText("Drug testing services"), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Back").performClick()

    compose.onNodeWithText("Settings").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Substances & units"), timeoutMillis = 10_000)
    openSettingsSubscreen("Substances & units", "Custom units")
    openSettingsSubscreen("Substances & units", "Substance groups")
    openSettingsSubscreen("Notifications", "Reminders")
    openSettingsSubscreen("Dosing & safety", "Intake limits")
    openSettingsSubscreen("Integrations", "FreakQuery shell")

    compose.onNodeWithText("Drugs").performClick()
    compose.waitUntilAtLeastOneExists(hasText("25C-NBOMe"), timeoutMillis = 10_000)
    compose.onAllNodesWithText("25C-NBOMe").onFirst().performClick()
    compose.waitUntilAtLeastOneExists(hasText("25C-NBOMe"), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Back").performClick()

    compose.onNodeWithText("Stats").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Statistics"), timeoutMillis = 10_000)
    compose.onAllNodesWithText("Journal").onFirst().performClick()
    compose.waitUntilAtLeastOneExists(hasContentDescription("Add"), timeoutMillis = 10_000)
  }
}
