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

  private val night = Instant.parse("2026-01-01T22:00:00Z")

  /** One hour per stage, drawn over ten hours starting at [night]. */
  private fun shapesOf(
      vararg stages: SleepStageType,
      startTime: Instant = night,
      withSleepStages: Boolean = false,
  ) =
      SleepHealthConnect.buildGraphShapes(
          listOf(
              SleepSessionSample(
                  stages.mapIndexed { i, stage ->
                    SleepStageSample(
                        night.plusSeconds(i * 3600L),
                        night.plusSeconds((i + 1) * 3600L),
                        stage,
                    )
                  }
              )
          ),
          startTime,
          36_000f,
          withSleepStages,
      )

  @Test
  fun `sleep stages merge into one line unless they are shown`() {
    val stages = arrayOf(SleepStageType.SleepingLight, SleepStageType.SleepingDeep)
    val merged = shapesOf(*stages).single()
    assertEquals(0.2f, merged.x2, 0.001f)
    assertEquals(SleepStageType.Sleeping.color, merged.color)
    assertEquals(
        stages.map { it.color },
        shapesOf(*stages, withSleepStages = true).map { it.color },
    )
  }

  @Test
  fun `an unknown stage leaves a gap between two sleep phases`() {
    val shapes =
        shapesOf(SleepStageType.Sleeping, SleepStageType.Unknown, SleepStageType.SleepingDeep)
    assertEquals(listOf(0f to 0.1f, 0.2f to 0.3f), shapes.map { it.x1 to it.x2 })
    assertTrue(shapes.all { it.roundLeft && it.roundRight })
  }

  @Test
  fun `a merged line is rounded where an unknown stage follows`() {
    val shapes =
        shapesOf(
            SleepStageType.SleepingLight,
            SleepStageType.SleepingDeep,
            SleepStageType.Unknown,
            SleepStageType.Awake,
        )
    assertEquals(2, shapes.size)
    assertTrue(shapes.first().roundRight)
  }

  @Test
  fun `lines are cut at the edges of the graph and hidden outside`() {
    val cut = shapesOf(SleepStageType.Sleeping, startTime = night.plusSeconds(1800)).single()
    assertEquals(0f, cut.x1, 0f)
    assertEquals(0.05f, cut.x2, 0.001f)
    assertTrue(shapesOf(SleepStageType.Sleeping, startTime = night.plusSeconds(7200)).isEmpty())
    assertTrue(shapesOf(SleepStageType.Sleeping, startTime = night.minusSeconds(40_000)).isEmpty())
  }

  @Test
  fun `sleepStateAt names the exact stage only on request`() {
    val samples =
        listOf(SleepStageSample(night, night.plusSeconds(3600), SleepStageType.SleepingREM))
    val at = night.plusSeconds(60)
    assertEquals(
        SleepStageType.Sleeping,
        SleepHealthConnect.sleepStateAt(samples, at)?.stage,
    )
    assertEquals(
        SleepStageType.SleepingREM,
        SleepHealthConnect.sleepStateAt(samples, at, withSleepStages = true)?.stage,
    )
  }

  @Test
  fun `sleepStateAt keeps awake and ignores unknown stages`() {
    fun stateFor(stage: SleepStageType) =
        SleepHealthConnect.sleepStateAt(
                listOf(SleepStageSample(night, night.plusSeconds(3600), stage)),
                night,
            )
            ?.stage
    assertEquals(SleepStageType.Awake, stateFor(SleepStageType.Awake))
    assertNull(stateFor(SleepStageType.Unknown))
  }
}
