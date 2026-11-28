package foo.pilz.freaklog.ui.e2e

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import foo.pilz.freaklog.ui.main.AcceptConditionsScreen
import foo.pilz.freaklog.ui.theme.JournalTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** UI verification of the first-run harm-reduction conditions gate. */
@RunWith(AndroidJUnit4::class)
class AcceptConditionsUiTest {

  @get:Rule val compose = createComposeRule()

  @Test
  fun togglingCheckboxesGatesContinueAndEyeResetsAll() {
    var accepted = false
    compose.setContent {
      JournalTheme { AcceptConditionsScreen(onTapAccept = { accepted = true }) }
    }

    val responsibilityText =
        "I acknowledge that I am the only one responsible for my actions, especially when deciding to use drugs."

    compose.onNodeWithText("Continue").assertIsEnabled()
    compose.onNodeWithContentDescription(responsibilityText).performClick()
    compose.onNodeWithText("Continue").assertIsNotEnabled()

    compose.onNodeWithContentDescription("PsychonautWiki eye").performClick()
    compose.onNodeWithText("Continue").assertIsEnabled()

    compose.onNodeWithText("Continue").performClick()
    assertTrue(accepted)
  }
}
