package foo.pilz.freaklog.ui.utils

import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GetTimeDifferenceTextTest {

  @Test
  fun testSameOrFutureInstantIsJustNow() {
    val from = Instant.parse("2024-01-01T12:05:00Z")
    assertEquals("just now", getTimeDifferenceText(from, from))
    assertEquals("just now", getTimeDifferenceText(from, Instant.parse("2024-01-01T12:00:00Z")))
  }

  @Test
  fun testMinutesDifference() {
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-01-01T12:30:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("minutes"))
    assertTrue(result.contains("30"))
  }

  @Test
  fun testHoursDifference() {
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-01-01T16:00:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("hours"))
  }

  @Test
  fun testDaysDifference() {
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-01-04T12:00:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("days"))
  }

  @Test
  fun testWeeksDifference() {
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-02-15T12:00:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("weeks"))
  }

  @Test
  fun testMonthsDifference() {
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-05-01T12:00:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("months"))
  }

  @Test
  fun testYearsDifference() {
    val from = Instant.parse("2020-01-01T12:00:00Z")
    val to = Instant.parse("2024-01-01T12:00:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("years"))
  }

  @Test
  fun testSmallMinutesDifference() {
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-01-01T12:05:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("minutes"))
    assertTrue(result.contains("5"))
  }

  @Test
  fun testExactlyThreeHours() {
    // hours > 3 check uses strict >, so exactly 3.0h is NOT > 3 → falls into the minutes branch
    val from = Instant.parse("2024-01-01T12:00:00Z")
    val to = Instant.parse("2024-01-01T15:00:00Z")
    val result = getTimeDifferenceText(from, to)
    assertTrue(result.contains("minutes"))
    assertTrue(result.contains("180"))
  }

  @Test
  fun minutesCountElapsedTimeAcrossClockChanges() {
    val previous = TimeZone.getDefault()
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
    try {
      // 01:50 CET to 03:05 CEST: the clock jumps an hour ahead at 02:00.
      assertEquals(
          "15 minutes",
          getTimeDifferenceText(
              Instant.parse("2024-03-31T00:50:00Z"),
              Instant.parse("2024-03-31T01:05:00Z"),
          ),
      )
      // 02:50 CEST to 02:10 CET: the clock falls back an hour at 03:00.
      assertEquals(
          "20 minutes",
          getTimeDifferenceText(
              Instant.parse("2024-10-27T00:50:00Z"),
              Instant.parse("2024-10-27T01:10:00Z"),
          ),
      )
    } finally {
      TimeZone.setDefault(previous)
    }
  }
}
