package foo.pilz.freaklog.ui.graph.scene.builders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineCurvePeakHoldTest {

  @Test
  fun rangedOnsetComeupHoldsItsHeightUntilTheRangeEnds() {
    val shape = TimelineShape.OnsetComeup(FullDurationRange(60f, 60f), FullDurationRange(60f, 60f))
    val curve = buildRawCurve(shape, listOf(RawIngestion(0f, 600f, 0.5f, 1f)))
    val points = curve.segments.single().points
    assertEquals(listOf(0f, 60f, 120f, 720f), points.map { it.seconds })
    assertEquals(listOf(0f, 0f, 1f, 1f), points.map { it.height })
    assertEquals(0, curve.ingestionDots.size)
    assertEquals(720f, curve.endSeconds)
  }

  @Test
  fun rangedTotalShiftsTheComedownByTheRangeLength() {
    val shape = TimelineShape.Total(FullDurationRange(3600f, 3600f))
    val curve = buildRawCurve(shape, listOf(RawIngestion(0f, 1200f, 0.5f, 1f)))
    val points = curve.segments.single().points
    assertEquals(listOf(0f, 1800f, 3000f, 4800f), points.map { it.seconds })
    assertEquals(listOf(0f, 1f, 1f, 0f), points.map { it.height })
    assertEquals(1800f + 1200f + 900f, points.last().controlSeconds)
  }

  @Test
  fun rangedSolidThenDottedShapeDoesNotDuplicateThePlateau() {
    val shape =
        TimelineShape.OnsetComeupTotal(
            FullDurationRange(60f, 60f),
            FullDurationRange(60f, 60f),
            FullDurationRange(3600f, 3600f),
        )
    val curve = buildRawCurve(shape, listOf(RawIngestion(0f, 600f, 0.5f, 1f)))
    val (solid, dotted) = curve.segments
    assertEquals(listOf(0f, 60f, 120f, 720f), solid.points.map { it.seconds })
    assertEquals(listOf(720f, 4200f), dotted.points.map { it.seconds })
  }

  @Test
  fun rangedHoldIgnoresPointsSharingThePeakTimeAtLowerHeight() {
    val shape = TimelineShape.OnsetComeup(FullDurationRange(60f, 60f), FullDurationRange(0f, 0f))
    val curve = buildRawCurve(shape, listOf(RawIngestion(0f, 600f, 0.5f, 1f)))
    val points = curve.segments.single().points
    assertEquals(listOf(0f, 60f, 60f, 660f), points.map { it.seconds })
    assertEquals(listOf(0f, 0f, 1f, 1f), points.map { it.height })
  }

  @Test
  fun rangedHoldKeepsTimeMovingForwardForEveryShape() {
    val r = FullDurationRange(300f, 900f)
    val shapes =
        listOf(
            TimelineShape.OnsetComeupPeakTotal(r, r, r, FullDurationRange(7200f, 9000f)),
            TimelineShape.OnsetComeupTotal(r, r, FullDurationRange(7200f, 9000f)),
            TimelineShape.OnsetTotal(r, FullDurationRange(7200f, 9000f)),
            TimelineShape.Total(FullDurationRange(7200f, 9000f)),
            TimelineShape.OnsetComeupPeak(r, r, r),
            TimelineShape.OnsetComeup(r, r),
            TimelineShape.Onset(r),
        )
    for (shape in shapes) {
      for (weight in listOf(0f, 0.5f, 1f)) {
        val line = RawIngestion(100f, 2500f, weight, 0.7f)
        val single = buildRawCurve(shape, listOf(line.copy(endSeconds = null)))
        val ranged = buildRawCurve(shape, listOf(line))
        val points = ranged.segments.flatMap { it.points }
        assertTrue("$shape", points.zipWithNext().all { (a, b) -> b.seconds >= a.seconds })
        assertTrue("$shape", points.all { p -> p.controlSeconds?.let { it >= 0f } ?: true })
        assertEquals("$shape", single.nonNormalisedHeight, ranged.nonNormalisedHeight)
        val expectedEnd =
            if (single.nonNormalisedHeight > 0f) single.endSeconds + 2400f else single.endSeconds
        assertEquals("$shape", expectedEnd, ranged.endSeconds)
      }
    }
  }

  @Test
  fun rangedPlateauAddsToAnOverlappingPointDose() {
    val shape = TimelineShape.Total(FullDurationRange(3600f, 3600f))
    val curve =
        buildRawCurve(
            shape,
            listOf(RawIngestion(0f, null, 0.5f, 1f), RawIngestion(0f, 1200f, 0.5f, 1f)),
        )
    assertEquals(2.0, curve.nonNormalisedHeight.toDouble(), 1e-4)
    val atEnd = curve.segments.single().points.last()
    assertEquals(4800f, atEnd.seconds)
    assertEquals(0.0, atEnd.height.toDouble(), 1e-4)
  }

  @Test
  fun rangedIngestionsSuperposeWithPointIngestions() {
    val shape = TimelineShape.Total(FullDurationRange(3600f, 3600f))
    val curve =
        buildRawCurve(
            shape,
            listOf(RawIngestion(0f, null, 0.5f, 1f), RawIngestion(0f, 1200f, 0.5f, 1f)),
        )
    assertEquals(1, curve.segments.size)
    assertTrue(curve.nonNormalisedHeight > 1f)
    assertTrue(curve.segments.single().points.all { it.height.isFinite() && it.seconds.isFinite() })
  }
}
