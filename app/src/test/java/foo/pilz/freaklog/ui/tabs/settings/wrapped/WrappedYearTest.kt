package foo.pilz.freaklog.ui.tabs.settings.wrapped

import foo.pilz.freaklog.data.room.experiences.WrappedEntry
import foo.pilz.freaklog.data.substances.AdministrationRoute
import java.time.Instant
import java.time.Month
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedYearTest {
  private val zone = ZoneId.of("Europe/Berlin")
  private val now = Instant.parse("2026-07-01T10:00:00Z")

  private fun entry(
      name: String,
      instant: Instant,
      experience: Int = 1,
      route: AdministrationRoute = AdministrationRoute.ORAL,
  ) = WrappedEntry(name, instant, experience, route)

  @Test
  fun `local midnight determines year and day, future entries are excluded`() {
    val entries =
        listOf(
            entry("Tea", Instant.parse("2025-12-31T22:59:59Z")),
            entry("Coffee", Instant.parse("2025-12-31T23:00:00Z")),
            entry("Coffee", Instant.parse("2026-01-01T18:00:00Z")),
            entry("Tea", now),
            entry("Future", now.plusSeconds(1)),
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
          entry(name, if (i % 2 == 0) now else Instant.parse("2026-04-04T12:00:00Z"))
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
    assertTrue(wrappedYears(listOf(entry("Tea", now.plusSeconds(1))), now, zone).isEmpty())
  }

  @Test
  fun `returning names, distinct days and routes reflect the selected year`() {
    val jan = Instant.parse("2026-01-03T11:00:00Z")
    val feb = Instant.parse("2026-02-11T22:00:00Z")
    val rows =
        listOf(
            entry("Tea", jan.minusSeconds(365L * 86400)),
            entry("Tea", jan),
            entry("Tea", jan),
            entry("Tea", jan),
            entry("Cocoa", jan, experience = 2),
            entry("Cocoa", feb, experience = 2, route = AdministrationRoute.SUBLINGUAL),
            entry("Mint", feb, experience = 2),
        )
    val y = wrappedYears(rows, now, zone).first()
    assertEquals(2, y.experiences)
    assertEquals(2, y.debutCount)
    assertEquals(listOf("Cocoa", "Mint"), y.debuts.flatMap { it.names })
    assertEquals(RankedSubstance("Tea", 3), y.topSubstances.first())
    assertEquals(RankedSubstance("Cocoa", 2), y.topByDays.first())
    assertEquals(listOf("Cocoa", "Tea"), y.opening.names)
    assertEquals(listOf("Cocoa", "Mint"), y.closing.names)
    assertEquals(listOf(0, 0, 1, 0, 0, 1, 0), y.weekdayDays)
    assertEquals(listOf(0, 0, 4, 2), y.dayparts)
    assertEquals(listOf("Oral" to 5, "Sublingual" to 1), y.routes)
    assertEquals(WrappedMonth(2, 1, listOf("Cocoa", "Mint")), y.months[1])
    assertEquals(WrappedMonth(0, 0, emptyList()), y.months[2])
    assertEquals(listOf(Month.JANUARY, Month.FEBRUARY), y.quizMonths)
    assertEquals(12, y.chapters().size)
    assertEquals("Afternoon Radio", edition(y))
  }

  @Test
  fun `a single entry gets a shorter story and equal months never ask an unwinnable question`() {
    val one = wrappedYears(listOf(entry("Tea", now)), now, zone).single()
    assertEquals("The Single", edition(one))
    assertEquals(8, one.chapters().size)
    assertTrue(Chapter.QUIZ !in one.chapters())
    assertTrue(Chapter.BOOKENDS !in one.chapters())
    val tie =
        wrappedYears(
                listOf(entry("Tea", now), entry("Tea", Instant.parse("2026-01-01T22:00:00Z"))),
                now,
                zone,
            )
            .single()
    assertEquals("Split Frequencies", edition(tie))
    assertTrue(tie.quizMonths.isEmpty())
    assertEquals(10, tie.chapters().size)
  }

  @Test
  fun `fall back clock change still counts one calendar date`() {
    val first = Instant.parse("2025-10-26T00:30:00Z")
    val y =
        wrappedYears(listOf(entry("Tea", first), entry("Tea", first.plusSeconds(3600))), now, zone)
            .single()
    assertEquals(2, y.hourCounts[2])
    assertEquals(1, y.loggedDays)
    assertEquals(1, y.weekdayDays.last())
  }

  @Test
  fun `previous edition compares only the equivalent elapsed part of the preceding year`() {
    val cutoff = Instant.parse("2024-02-29T11:00:00Z")
    val rows =
        listOf(
            entry("Tea", Instant.parse("2023-02-28T11:00:00Z")),
            entry("Coffee", Instant.parse("2023-02-28T11:00:01Z")),
            entry("Tea", cutoff),
        )
    val y = wrappedYears(rows, cutoff, zone).first()
    val prior = requireNotNull(y.prior)
    assertEquals("2023-02-28", prior.through.toString())
    assertEquals(1, prior.entries)
    assertEquals(1, prior.days)
    assertEquals(1, prior.substances)
    assertEquals(0, y.debutCount)
    assertTrue(Chapter.COMPARE in y.chapters())
    assertTrue(wrappedYears(rows.drop(1), cutoff, zone).first().prior == null)
  }
}
