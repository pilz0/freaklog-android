package foo.pilz.freaklog.ui.e2e

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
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

  @Test
  fun widgetAddIngestionIntentOpensAddIngestionDirectly() {
    ActivityScenario.launch(MainActivity::class.java).use { compose.acceptConditionsIfShown() }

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
