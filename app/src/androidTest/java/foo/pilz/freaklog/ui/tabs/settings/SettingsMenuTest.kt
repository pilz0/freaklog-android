package foo.pilz.freaklog.ui.tabs.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import foo.pilz.freaklog.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pins the settings submenus: the menu lists the categories in order, each submenu holds the rows
 * of its topic, and search jumps straight to a setting's screen.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class SettingsMenuTest {

  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  private val rowsByCategory =
      linkedMapOf(
          "Journal" to listOf("Hide timeline", "Hide dosage dots", "Independent substance heights"),
          "Dosing & safety" to
              listOf("Show redose recommendation", "Intake limits", "Interaction settings"),
          "Substances & units" to listOf("Custom substances", "Custom units", "Substance groups"),
          "Appearance" to listOf("Substance colors", "Visible tabs", "App icon", "Haptic feedback"),
          "Notifications" to listOf("Reminders", "Live notification on new ingestion"),
          "Integrations" to
              listOf("Webhooks", "AnodyneWiki", "Health & vitals", "FreakQuery shell"),
          "AI assistant" to emptyList(),
          "Fun" to listOf("Ultra fun mode", "Achievements"),
          "Privacy & data" to
              listOf("Lock journal", "Export, import & backup", "Delete everything"),
          "About" to listOf("FAQ", "Source code"),
      )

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

  private fun openSettings() {
    acceptConditionsIfShown()
    compose.onNodeWithText("Settings").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Substances & units"), timeoutMillis = 10_000)
  }

  /** Index of the highest node showing [label]; "Journal" is also on the bottom navigation bar. */
  private fun topmostIndex(label: String): Int =
      compose
          .onAllNodes(hasText(label))
          .fetchSemanticsNodes()
          .withIndex()
          .minBy { it.value.positionInRoot.y }
          .index

  private fun topOf(label: String): Float =
      compose.onAllNodes(hasText(label)).fetchSemanticsNodes().minOf { it.positionInRoot.y }

  @Test
  fun menuListsCategoriesInOrder() {
    openSettings()
    rowsByCategory.keys.zipWithNext().forEach { (earlier, later) ->
      assertTrue(
          "Category \"$earlier\" should sit above \"$later\"",
          topOf(earlier) < topOf(later),
      )
    }
  }

  @Test
  fun everySubmenuHoldsItsRows() {
    openSettings()
    rowsByCategory
        .filterValues { it.isNotEmpty() }
        .forEach { (category, rows) ->
          compose
              .onAllNodesWithText(category)[topmostIndex(category)]
              .performScrollTo()
              .performClick()
          compose.waitUntilAtLeastOneExists(hasText(rows.first()), timeoutMillis = 10_000)
          rows.forEach { row ->
            assertTrue(
                "Submenu \"$category\" should show \"$row\"",
                compose.onAllNodes(hasText(row)).fetchSemanticsNodes().isNotEmpty(),
            )
          }
          compose.onNodeWithContentDescription("Back").performClick()
          compose.waitUntilAtLeastOneExists(hasText("Substances & units"), timeoutMillis = 10_000)
        }
  }

  @Test
  fun searchOpensTheMatchingScreen() {
    openSettings()
    compose.onNode(hasSetTextAction()).performTextInput("discord")
    compose.waitUntilAtLeastOneExists(hasText("Webhooks"), timeoutMillis = 5_000)
    compose.onNodeWithText("Webhooks").performClick()
    compose.waitUntilAtLeastOneExists(hasContentDescription("Back"), timeoutMillis = 10_000)
    compose.onNodeWithText("Webhooks").assertExists()
  }
}
