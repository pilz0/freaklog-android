package foo.pilz.freaklog.ui.tabs.settings.wrapped

import foo.pilz.freaklog.data.room.experiences.WrappedEntry
import java.time.Instant
import java.time.Month
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedYearTest {
  private val zone = ZoneId.of("Europe/Berlin")
  private val now = Instant.parse("2026-07-01T10:00:00Z")

  @Test
  fun `local midnight determines year and day, future entries are excluded`() {
    val entries =
        listOf(
            WrappedEntry("Tea", Instant.parse("2025-12-31T22:59:59Z")),
            WrappedEntry("Coffee", Instant.parse("2025-12-31T23:00:00Z")),
            WrappedEntry("Coffee", Instant.parse("2026-01-01T18:00:00Z")),
            WrappedEntry("Tea", now),
            WrappedEntry("Future", now.plusSeconds(1)),
        )
    val years = wrappedYears(entries, now, zone)
    assertEquals(listOf(2026, 2025), years.map { it.year })
    val recap = years.first()
    assertEquals(2, recap.loggedDays)
    assertEquals(3, recap.total)
    assertEquals(2, recap.substanceCount)
    assertEquals(
        listOf(RankedSubstance("Coffee", 2), RankedSubstance("Tea", 1)),
        recap.topSubstances,
    )
    assertEquals(listOf(Month.JANUARY), recap.peakMonths)
    assertEquals(1, recap.monthlyCounts[Month.JULY.ordinal])
    assertEquals(1, years.last().total)
  }

  @Test
  fun `ties and top five are stable regardless of query order`() {
    val entries =
        listOf("F", "E", "D", "C", "B", "A").mapIndexed { i, name ->
          WrappedEntry(name, if (i % 2 == 0) now else Instant.parse("2026-04-04T12:00:00Z"))
        }
    val recap = wrappedYears(entries, now, zone).single()
    assertEquals(recap, wrappedYears(entries.reversed(), now, zone).single())
    assertEquals(listOf("A", "B", "C", "D", "E"), recap.topSubstances.map { it.name })
    assertEquals(6, recap.substanceCount)
    assertEquals(listOf(Month.APRIL, Month.JULY), recap.peakMonths)
  }

  @Test
  fun `empty and future-only journals have no recap`() {
    assertTrue(wrappedYears(emptyList(), now, zone).isEmpty())
    assertTrue(wrappedYears(listOf(WrappedEntry("Tea", now.plusSeconds(1))), now, zone).isEmpty())
  }
}
