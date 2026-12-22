package foo.pilz.freaklog.ui.tabs.journal.experience.timeline

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTest {

  @Test
  fun `empty stages has null start and end without throwing`() {
    val session = SleepSessionSample(emptyList())
    assertNull(session.start)
    assertNull(session.end)
  }

  @Test
  fun `zero or negative widthInSeconds returns empty shapes`() {
    val start = Instant.parse("2026-01-01T00:00:00Z")
    val session =
        SleepSessionSample(
            listOf(
                SleepStageSample(
                    start = start,
                    end = start.plusSeconds(3600),
                    stage = SleepStageType.Sleeping,
                )
            )
        )
    val shapesZero = SleepHealthConnect.buildGraphShapes(listOf(session), start, 0f)
    assertTrue(shapesZero.isEmpty())

    val shapesNegative = SleepHealthConnect.buildGraphShapes(listOf(session), start, -10f)
    assertTrue(shapesNegative.isEmpty())
  }

  @Test
  fun `session with stages builds properly clamped shapes`() {
    val start = Instant.parse("2026-01-01T00:00:00Z")
    val session =
        SleepSessionSample(
            listOf(
                SleepStageSample(
                    start = start,
                    end = start.plusSeconds(3600),
                    stage = SleepStageType.Sleeping,
                )
            )
        )
    val shapes =
        SleepHealthConnect.buildGraphShapes(
            sessions = listOf(session),
            startTime = start,
            widthInSeconds = 7200f,
        )
    assertEquals(1, shapes.size)
    assertEquals(0f, shapes[0].x1, 0.001f)
    assertEquals(0.5f, shapes[0].x2, 0.001f)
    assertTrue(shapes[0].roundLeft)
    assertTrue(shapes[0].roundRight)
  }

  @Test(timeout = 5000)
  fun manyAlternatingStagesRemainSeparate() {
    val start = Instant.parse("2026-01-01T00:00:00Z")
    val stages =
        List(20_000) { i ->
          SleepStageSample(
              start.plusSeconds(i.toLong()),
              start.plusSeconds(i + 1L),
              if (i % 2 == 0) SleepStageType.Sleeping else SleepStageType.Awake,
          )
        }
    val shapes =
        SleepHealthConnect.buildGraphShapes(listOf(SleepSessionSample(stages)), start, 20_000f)
    assertEquals(20_000, shapes.size)
  }

  @Test
  fun `sleepStateAt handles nested overlapping intervals`() {
    val base = Instant.parse("2026-01-01T22:00:00Z")
    val samples =
        listOf(
            SleepStageSample(base, base.plusSeconds(8 * 3600L), SleepStageType.Sleeping),
            SleepStageSample(
                base.plusSeconds(1800),
                base.plusSeconds(3600),
                SleepStageType.SleepingREM,
            ),
            SleepStageSample(
                base.plusSeconds(3600),
                base.plusSeconds(5400),
                SleepStageType.SleepingLight,
            ),
            SleepStageSample(
                base.plusSeconds(5400),
                base.plusSeconds(7200),
                SleepStageType.SleepingDeep,
            ),
        )
    val match = SleepHealthConnect.sleepStateAt(samples, base.plusSeconds(5 * 3600L))
    assertEquals(SleepStageType.Sleeping, match?.stage)
  }

  @Test
  fun `flattenSleepSessions sorts stages from overlapping sessions`() {
    val base = Instant.parse("2026-01-01T22:00:00Z")
    val s1 =
        SleepSessionSample(
            listOf(
                SleepStageSample(base, base.plusSeconds(3600), SleepStageType.SleepingLight),
                SleepStageSample(
                    base.plusSeconds(7200),
                    base.plusSeconds(10_800),
                    SleepStageType.SleepingDeep,
                ),
            )
        )
    val s2 =
        SleepSessionSample(
            listOf(
                SleepStageSample(
                    base.plusSeconds(1800),
                    base.plusSeconds(5400),
                    SleepStageType.SleepingREM,
                )
            )
        )
    val flattened = SleepHealthConnect.flattenSleepSessions(listOf(s1, s2))
    assertEquals(
        listOf(base, base.plusSeconds(1800), base.plusSeconds(7200)),
        flattened.map { it.start },
    )
  }
}
