package foo.pilz.freaklog.ui.tabs.settings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import foo.pilz.freaklog.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pins the settings card layout: 10 descriptively named cards in the approved order, with rows
 * grouped under the card that fits their topic. Guards against the cards regressing into
 * miscellaneous catch-all groupings.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class SettingsCardOrderTest {

  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  private val cardTitles =
      listOf(
          "Journal",
          "Dosing & safety",
          "Substances & units",
          "Appearance",
          "Notifications",
          "Integrations",
          "AI assistant",
          "Fun",
          "Privacy & data",
          "About")

  private val rowLabels =
      listOf(
          "Ultra fun mode",
          "Achievements",
          "Export, import & backup",
          "Delete everything",
          "Intake limits",
          "Interaction settings",
          "Source code",
          "Manage",
          "Automation",
          "Recommendations",
          "App data",
          "Attribution")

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

  /**
   * Top of the highest node showing each label, or [Float.NaN] when absent. The settings list is
   * an eagerly composed column, so every card and row is present without scrolling; the minimum
   * picks the card title where a label also appears on the bottom navigation bar.
   */
  private fun topOf(vararg labels: String): Map<String, Float> {
    return labels.associateWith { label ->
      val nodes = compose.onAllNodes(hasText(label)).fetchSemanticsNodes()
      if (nodes.isEmpty()) Float.NaN else nodes.minOf { it.boundingBox.top.toFloat() }
    }
  }

  @Test
  fun settingsCardsAreGroupedInApprovedOrder() {
    acceptConditionsIfShown()
    compose.onNodeWithText("Settings").performClick()
    compose.waitUntilAtLeastOneExists(hasText("Custom units"), timeoutMillis = 10_000)

    val tops = topOf(*(cardTitles + rowLabels).toTypedArray())
    cardTitles.forEach { title ->
      assertTrue(
          "Expected a card titled \"$title\" on the settings screen",
          !tops[title]!!.isNaN(),
      )
    }

    // The card titles must appear top to bottom in the approved order.
    cardTitles.windowed(2).forEach { (earlier, later) ->
      assertTrue(
          "Card \"$earlier\" should sit above card \"$later\" " +
              "(top ${tops[earlier]!!} >= ${tops[later]!!})",
          tops[earlier]!! < tops[later]!!,
      )
    }

    // Spot checks that rows landed in the cards that fit their topic.
    fun between(label: String, lower: String, upper: String) {
      val top = tops[label]!!
      val floor = tops[lower]!!
      val ceiling = tops[upper]!!
      assertTrue(
          "Row \"$label\" should sit between \"$lower\" and \"$upper\" (top $top, " +
              "floor $floor, ceiling $ceiling)",
          floor < top && top < ceiling,
      )
    }

    between("Ultra fun mode", "Fun", "Privacy & data")
    between("Achievements", "Fun", "Privacy & data")
    between("Export, import & backup", "Privacy & data", "About")
    between("Delete everything", "Privacy & data", "About")
    between("Intake limits", "Dosing & safety", "Substances & units")
    between("Interaction settings", "Dosing & safety", "Substances & units")
    assertTrue(
        "Row \"Source code\" should sit below the \"About\" card title",
        tops["About"]!! < tops["Source code"]!!,
    )

    // Retired card titles must be gone.
    listOf("Manage", "Automation", "Recommendations", "App data", "Attribution").forEach {
      assertTrue(
          "Retired card title \"$it\" is still on the settings screen",
          tops[it]!!.isNaN(),
      )
    }
  }
}