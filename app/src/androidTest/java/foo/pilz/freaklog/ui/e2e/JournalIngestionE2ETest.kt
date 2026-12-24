package foo.pilz.freaklog.ui.e2e

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import foo.pilz.freaklog.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end user journey through MainActivity, Navigation, ViewModels, and Room. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class JournalIngestionE2ETest {

  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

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

  private fun logCaffeineIngestion(dose: String) {
    compose.onNodeWithContentDescription("Add").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Substances"), timeoutMillis = 10_000)

    compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("Caffeine"))
    compose.onAllNodesWithText("Caffeine").onFirst().performClick()

    compose.waitUntilAtLeastOneExists(hasText("Caffeine safer use"), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Next").performClick()

    compose.waitUntilAtLeastOneExists(hasText("Caffeine interactions"), timeoutMillis = 10_000)
    if (compose.onAllNodes(hasText("Dismiss")).fetchSemanticsNodes().isNotEmpty()) {
      compose.onNodeWithText("Dismiss").performClick()
    }
    compose.onNodeWithContentDescription("Next").performClick()

    compose.waitUntilAtLeastOneExists(hasText("Caffeine route"), timeoutMillis = 10_000)
    compose.onAllNodesWithText("Oral").onFirst().performClick()

    compose.waitUntilAtLeastOneExists(hasText("Caffeine Oral dose"), timeoutMillis = 10_000)
    compose.onAllNodes(hasSetTextAction()).onFirst().performTextInput(dose)
    Espresso.closeSoftKeyboard()
    compose.waitUntilAtLeastOneExists(hasContentDescription("Next"), timeoutMillis = 5_000)
    compose.onNodeWithContentDescription("Next").performClick()

    compose.waitUntilAtLeastOneExists(hasText("Caffeine ingestion"), timeoutMillis = 10_000)
    compose.waitUntilAtLeastOneExists(hasContentDescription("Done"), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Done").performClick()
  }

  @Test
  fun createEditAndDeleteIngestionPersistsEndToEnd() {
    acceptConditionsIfShown()
    logCaffeineIngestion("100")

    compose.waitUntilAtLeastOneExists(hasText("Caffeine"), timeoutMillis = 15_000)
    compose.onAllNodesWithText("Caffeine").onFirst().performClick()

    clickIngestionRow("100 mg")

    compose.waitUntilAtLeastOneExists(hasText("Edit ingestion"), timeoutMillis = 10_000)
    // The screen loads the ingestion asynchronously; typing earlier mixes with the loaded dose.
    compose.waitUntilAtLeastOneExists(
        hasSetTextAction() and hasText("Dose") and hasText("100"),
        timeoutMillis = 10_000,
    )
    val doseField = compose.onNode(hasSetTextAction() and hasText("Dose"))
    doseField.performScrollTo()
    doseField.performTextClearance()
    doseField.performTextInput("150")
    Espresso.closeSoftKeyboard()
    compose.waitUntilAtLeastOneExists(
        hasSetTextAction() and hasText("150"),
        timeoutMillis = 5_000,
    )
    compose.waitForIdle()
    compose.onNodeWithContentDescription("Done").performClick()
    // On slower emulators the first tap can be swallowed by the closing keyboard.
    if (!compose.waitUntilGoneOrTimeout(hasText("Edit ingestion"), 3_000)) {
      compose.onNodeWithContentDescription("Done").performClick()
    }

    clickIngestionRow("150 mg")
    compose.waitUntilAtLeastOneExists(
        hasContentDescription("Delete ingestion"),
        timeoutMillis = 10_000,
    )
    compose.onNodeWithContentDescription("Delete ingestion").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Delete ingestion?"), timeoutMillis = 5_000)
    compose.onNodeWithText("Delete").performClick()

    compose.waitUntilAtLeastOneExists(hasContentDescription("Edit options"), timeoutMillis = 10_000)
    compose.onNodeWithContentDescription("Edit options").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Delete experience"), timeoutMillis = 5_000)
    compose.onNodeWithText("Delete experience").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Delete experience?"), timeoutMillis = 5_000)
    compose.onNodeWithText("Delete").performClick()

    compose.waitUntilAtLeastOneExists(hasContentDescription("Add"), timeoutMillis = 10_000)
  }

  private fun clickIngestionRow(doseText: String) {
    compose.waitUntilAtLeastOneExists(
        hasText(doseText, substring = true),
        timeoutMillis = 10_000,
    )
    // Scroll down so fabBottomPad lifts the row clear of the extended FAB on narrow AVDs.
    compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput {
      swipeUp(startY = bottom * 0.7f, endY = top)
    }
    compose.waitForIdle()
    val row = compose.onAllNodesWithText(doseText, substring = true).onFirst()
    row.performScrollTo()
    compose.waitForIdle()
    // Tap near the left edge so the right-aligned "Add to experience" FAB cannot intercept it.
    row.performTouchInput { click(Offset(width * 0.15f, centerY)) }
  }

  private fun androidx.compose.ui.test.junit4.ComposeTestRule.waitUntilGoneOrTimeout(
      matcher: androidx.compose.ui.test.SemanticsMatcher,
      timeoutMillis: Long,
  ): Boolean =
      try {
        waitUntilDoesNotExist(matcher, timeoutMillis)
        true
      } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {
        false
      }
}
