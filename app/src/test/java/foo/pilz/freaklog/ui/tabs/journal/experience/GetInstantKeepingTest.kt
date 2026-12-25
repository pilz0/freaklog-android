package foo.pilz.freaklog.ui.tabs.journal.experience

import foo.pilz.freaklog.ui.utils.getLocalDateTime
import java.time.Instant
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class GetInstantKeepingTest {

  private val zone = TimeZone.getDefault()

  @Before
  fun setUp() {
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
  }

  @After
  fun tearDown() {
    TimeZone.setDefault(zone)
  }

  @Test
  fun `keeps the original in the repeated hour and resolves changed times`() {
    val secondPass = Instant.parse("2025-10-26T01:30:00Z")
    val local = secondPass.getLocalDateTime()

    assertEquals(secondPass, local.getInstantKeeping(secondPass))
    assertEquals(
        Instant.parse("2025-10-26T03:30:00Z"),
        local.plusHours(2).getInstantKeeping(secondPass),
    )
    assertEquals(Instant.parse("2025-10-26T00:30:00Z"), local.getInstantKeeping(null))
  }
}
