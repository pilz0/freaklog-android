package foo.pilz.freaklog

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchIntentTest {

  @Test
  fun `a fresh launch routes its intent`() {
    assertTrue(shouldHandleLaunchIntent(null, Intent.FLAG_ACTIVITY_NEW_TASK))
  }

  @Test
  fun `a recreated activity does not route an intent that was already handled`() {
    assertFalse(shouldHandleLaunchIntent(false, 0))
  }

  @Test
  fun `a recreated activity still routes an intent that was waiting for unlock`() {
    assertTrue(shouldHandleLaunchIntent(true, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
  }

  @Test
  fun `reopening from recents does not route the old intent again`() {
    val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
    assertFalse(shouldHandleLaunchIntent(null, flags))
  }
}
