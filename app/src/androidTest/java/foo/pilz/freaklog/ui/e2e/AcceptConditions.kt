package foo.pilz.freaklog.ui.e2e

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick

/** Gets past the first-launch conditions screen, if there is one, to the Journal tab. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeTestRule.acceptConditionsIfShown() {
  val deadline = System.currentTimeMillis() + 15_000L
  while (System.currentTimeMillis() < deadline) {
    waitForIdle()
    if (onAllNodes(hasText("Continue")).fetchSemanticsNodes().isNotEmpty()) {
      try {
        onNodeWithText("Continue").performClick()
      } catch (_: AssertionError) {
        // Accepting is saved asynchronously, so the screen can close between the check and the tap.
      }
      waitForIdle()
    } else if (onAllNodes(hasContentDescription("Add")).fetchSemanticsNodes().isNotEmpty()) {
      Thread.sleep(300)
      waitForIdle()
      if (
          onAllNodes(hasText("Continue")).fetchSemanticsNodes().isEmpty() &&
              onAllNodes(hasContentDescription("Add")).fetchSemanticsNodes().isNotEmpty()
      ) {
        return
      }
    } else {
      Thread.sleep(100)
    }
  }
  waitUntilAtLeastOneExists(hasContentDescription("Add"), timeoutMillis = 5_000)
}
