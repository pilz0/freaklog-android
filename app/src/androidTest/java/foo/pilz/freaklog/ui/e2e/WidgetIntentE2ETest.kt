package foo.pilz.freaklog.ui.e2e

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import foo.pilz.freaklog.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end check that widget launch intents route straight into Add Ingestion. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class WidgetIntentE2ETest {

  @get:Rule val compose = createEmptyComposeRule()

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

  @Test
  fun widgetAddIngestionIntentOpensAddIngestionDirectly() {
    ActivityScenario.launch(MainActivity::class.java).use { acceptConditionsIfShown() }

    val context = ApplicationProvider.getApplicationContext<Context>()
    val intent =
        Intent(context, MainActivity::class.java).apply {
          action = "${context.packageName}${MainActivity.ACTION_ADD_INGESTION}"
        }
    ActivityScenario.launch<MainActivity>(intent).use {
      compose.waitUntilAtLeastOneExists(hasText("Substances"), timeoutMillis = 15_000)
    }
  }
}
