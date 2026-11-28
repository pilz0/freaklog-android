package foo.pilz.freaklog.testing

import foo.pilz.freaklog.data.room.reminders.entities.Reminder
import foo.pilz.freaklog.data.substances.classes.roa.curve.BatemanCurve
import foo.pilz.freaklog.scheduled.ReminderSchedule
import foo.pilz.freaklog.ui.tabs.safer.tolerance.ParsedTolerance
import foo.pilz.freaklog.ui.tabs.safer.tolerance.ToleranceCalculator
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Property tests for pharmacokinetics, timezone/DST reminder scheduling, and tolerance decay. */
class PharmacokineticAndSchedulePropertyTest {

  @Test
  fun `bateman curve stays finite non-negative zero before start and bounded by peakHeight`() {
    val rng = Random(0xBA7E)
    repeat(200) { idx ->
      val ke = rng.nextDouble(1e-5, 5e-3)
      val ka = ke * rng.nextDouble(1.1, 10.0)
      val start = rng.nextDouble(-500.0, 5000.0).toFloat()
      val end = if (idx % 2 == 0) start else start + rng.nextDouble(10.0, 3600.0).toFloat()
      val peak = rng.nextDouble(0.0, 5.0).toFloat()
      val curve =
          BatemanCurve(
              ka = ka,
              ke = ke,
              ingestionStartSec = start,
              ingestionEndSec = end,
              peakHeight = peak,
              isCertain = idx % 3 != 0,
              maxCurveLengthSec = 604_800f,
          )

      assertEquals(0f, curve.valueAt(start))
      assertEquals(0f, curve.valueAt(start - 10f))
      assertEquals(0f, curve.valueAt(Float.NaN))
      assertEquals(0f, curve.valueAt(Float.POSITIVE_INFINITY))
      assertTrue(curve.curveEndSec.isFinite() && curve.curveEndSec >= end)

      val span = (curve.curveEndSec - start).coerceAtLeast(1f)
      for (step in 1..50) {
        val y = curve.valueAt(start + span * (step / 50f))
        assertTrue("Non-finite or negative value $y", y.isFinite() && y >= 0f)
        assertTrue("Value $y exceeded peakHeight $peak", y <= peak * 1.02f + 1e-4f)
      }
    }
  }

  @Test
  fun `reminder schedule respects enabled flag end bound allowed days and DST zones`() {
    val rng = Random(0x5C4E)
    val zones = listOf("UTC", "Europe/Berlin", "America/New_York", "Asia/Tokyo").map(ZoneId::of)
    val units = listOf("MINUTES", "HOURS", "DAYS")
    // Anchors spanning March & October DST transitions plus standard times.
    val anchors =
        listOf(
            Instant.parse("2026-03-29T00:30:00Z").toEpochMilli(),
            Instant.parse("2026-10-25T00:30:00Z").toEpochMilli(),
            Instant.parse("2026-06-15T12:00:00Z").toEpochMilli(),
        )

    repeat(200) { idx ->
      val zone = zones[idx % zones.size]
      val from = anchors[idx % anchors.size] + rng.nextLong(-86_400_000L, 86_400_000L)
      val enabled = rng.nextInt(5) != 0
      val mask = rng.nextInt(1, 128)
      val end = if (rng.nextBoolean()) from + rng.nextLong(60_000L, 10 * 86_400_000L) else null
      val isInterval = idx % 2 == 0
      val reminder =
          Reminder(
              title = "Prop-$idx",
              hour = rng.nextInt(0, 24),
              minute = rng.nextInt(0, 60),
              isEnabled = enabled,
              scheduleType =
                  if (isInterval) ReminderSchedule.SCHEDULE_TYPE_INTERVAL
                  else ReminderSchedule.SCHEDULE_TYPE_DAILY_AT_TIMES,
              intervalValue = rng.nextInt(1, 12),
              intervalUnit = units[rng.nextInt(units.size)],
              timesOfDay = "${rng.nextInt(0, 24).toString().padStart(2, '0')}:15,20:45",
              daysOfWeekMask = mask,
              startEpochMillis = from - rng.nextLong(0L, 3 * 86_400_000L),
              endEpochMillis = end,
          )
      val next = ReminderSchedule.nextFireAt(reminder, from, zone)
      if (!enabled) {
        assertNull(next)
      } else if (next != null) {
        assertTrue("Expected fire $next > from $from", next > from)
        if (end != null) assertTrue("Expected fire $next <= end $end", next <= end)
        val dowBit = 1 shl (Instant.ofEpochMilli(next).atZone(zone).dayOfWeek.value - 1)
        assertTrue("Day bit $dowBit not in mask $mask", (mask and dowBit) != 0)
      }
    }
  }

  @Test
  fun `tolerance level stays bounded in zero to one and decays monotonically over time`() {
    val rng = Random(0x701E)
    assertEquals(
        0f,
        ToleranceCalculator.computeToleranceLevel(
            emptyList(),
            ParsedTolerance(2f, 5f, 0f),
            Instant.now(),
        ),
    )
    repeat(150) {
      val now = Instant.parse("2026-06-01T12:00:00Z")
      val later = now.plusSeconds(rng.nextLong(1L, 14 * 86_400L))
      val halfDays = rng.nextDouble(0.2, 14.0).toFloat()
      val parsed = ParsedTolerance(halfDays, halfDays * 2.5f, 0f)
      val count = rng.nextInt(1, 8)
      val times = List(count) { now.minusSeconds(rng.nextLong(0L, 20 * 86_400L)) }

      val lvlNow = ToleranceCalculator.computeToleranceLevel(times, parsed, now)
      val lvlLater = ToleranceCalculator.computeToleranceLevel(times, parsed, later)
      assertTrue(lvlNow.isFinite() && lvlNow in 0f..1f)
      assertTrue(lvlLater.isFinite() && lvlLater in 0f..1f)
      assertTrue("Expected monotonic decay: $lvlLater <= $lvlNow", lvlLater <= lvlNow + 1e-6f)
    }
  }
}
