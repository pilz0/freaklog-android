package foo.pilz.freaklog.ui.graph.scene.builders

import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import kotlin.math.max
import kotlin.math.min

data class RawPoint(
    val seconds: Float,
    val height: Float,
    val isIngestionDot: Boolean = false,
    val controlSeconds: Float? = null,
    val controlHeight: Float? = null,
)

data class CurveSegment(val points: List<RawPoint>, val dotted: Boolean)

data class RawTimelineCurve(
    val segments: List<CurveSegment>,
    val ingestionDots: List<RawPoint>,
    val nonNormalisedHeight: Float,
    val endSeconds: Float,
)

data class RawIngestion(
    val startSeconds: Float,
    val endSeconds: Float?,
    val horizontalWeight: Float,
    val height: Float,
)

data class NormalizedCurve(
    val segments: List<CurveSegment>,
    val ingestionDots: List<RawPoint>,
    val endFraction: Float,
)

private fun Float.finiteNonNegative(): Float = if (isFinite() && this >= 0f) this else 0f

fun normalizeCurve(
    raw: RawTimelineCurve,
    referenceHeight: Float,
    widthSeconds: Float,
): NormalizedCurve {
  val safeRef = if (!referenceHeight.isFinite() || referenceHeight <= 0f) 1f else referenceHeight
  val safeWidth = if (!widthSeconds.isFinite() || widthSeconds <= 0f) 1f else widthSeconds
  fun map(p: RawPoint) =
      RawPoint(
          seconds = p.seconds / safeWidth,
          height = p.height / safeRef,
          isIngestionDot = p.isIngestionDot,
          controlSeconds = p.controlSeconds?.div(safeWidth),
          controlHeight = p.controlHeight?.div(safeRef),
      )
  return NormalizedCurve(
      segments = raw.segments.map { CurveSegment(it.points.map(::map), it.dotted) },
      ingestionDots = raw.ingestionDots.map(::map),
      endFraction = raw.endSeconds / safeWidth,
  )
}

sealed interface TimelineShape {
  data class Full(
      val onset: FullDurationRange,
      val comeup: FullDurationRange,
      val peak: FullDurationRange,
      val offset: FullDurationRange,
  ) : TimelineShape

  data class OnsetComeupPeakTotal(
      val onset: FullDurationRange,
      val comeup: FullDurationRange,
      val peak: FullDurationRange,
      val total: FullDurationRange,
  ) : TimelineShape

  data class OnsetComeupTotal(
      val onset: FullDurationRange,
      val comeup: FullDurationRange,
      val total: FullDurationRange,
  ) : TimelineShape

  data class OnsetTotal(val onset: FullDurationRange, val total: FullDurationRange) : TimelineShape

  data class Total(val total: FullDurationRange) : TimelineShape

  data class OnsetComeupPeak(
      val onset: FullDurationRange,
      val comeup: FullDurationRange,
      val peak: FullDurationRange,
  ) : TimelineShape

  data class OnsetComeup(val onset: FullDurationRange, val comeup: FullDurationRange) :
      TimelineShape

  data class Onset(val onset: FullDurationRange) : TimelineShape

  data object None : TimelineShape
}

fun selectTimelineShape(roa: RoaDuration?): TimelineShape {
  if (roa == null) return TimelineShape.None
  val onset = roa.onset?.toFullDurationRange()
  val comeup = roa.comeup?.toFullDurationRange()
  val peak = roa.peak?.toFullDurationRange()
  val offset = roa.offset?.toFullDurationRange()
  val total = roa.total?.toFullDurationRange()

  return selectExactShape(onset, comeup, peak, offset, total)
      ?: selectOffsetFallback(onset, comeup, peak, offset)
      ?: selectTotalFallback(onset, comeup, peak, total)
      ?: selectOpenEndedFallback(onset, comeup, peak)
      ?: TimelineShape.None
}

private fun selectExactShape(
    onset: FullDurationRange?,
    comeup: FullDurationRange?,
    peak: FullDurationRange?,
    offset: FullDurationRange?,
    total: FullDurationRange?,
): TimelineShape? =
    when {
      onset != null && comeup != null && peak != null && offset != null ->
          TimelineShape.Full(onset, comeup, peak, offset)
      onset != null && comeup != null && peak != null && total != null ->
          TimelineShape.OnsetComeupPeakTotal(onset, comeup, peak, total)
      onset != null && comeup != null && total != null ->
          TimelineShape.OnsetComeupTotal(onset, comeup, total)
      onset != null && total != null -> TimelineShape.OnsetTotal(onset, total)
      else -> null
    }

private val zeroDurationRange = FullDurationRange(0f, 0f)

private fun selectOffsetFallback(
    onset: FullDurationRange?,
    comeup: FullDurationRange?,
    peak: FullDurationRange?,
    offset: FullDurationRange?,
): TimelineShape? {
  if (offset == null) return null
  if (onset != null || comeup != null || peak != null) {
    val effOnset = onset ?: zeroDurationRange
    val effComeup = comeup ?: zeroDurationRange
    val effPeak = peak ?: zeroDurationRange
    return TimelineShape.Full(effOnset, effComeup, effPeak, offset)
  }
  return TimelineShape.Total(offset)
}

private fun selectTotalFallback(
    onset: FullDurationRange?,
    comeup: FullDurationRange?,
    peak: FullDurationRange?,
    total: FullDurationRange?,
): TimelineShape? {
  if (total == null) return null
  val effOnset = onset ?: zeroDurationRange
  if (peak != null) {
    val effComeup = comeup ?: zeroDurationRange
    return TimelineShape.OnsetComeupPeakTotal(effOnset, effComeup, peak, total)
  }
  if (comeup != null) {
    return TimelineShape.OnsetComeupTotal(effOnset, comeup, total)
  }
  return TimelineShape.Total(total)
}

private fun selectOpenEndedFallback(
    onset: FullDurationRange?,
    comeup: FullDurationRange?,
    peak: FullDurationRange?,
): TimelineShape? =
    when {
      onset != null && comeup != null && peak != null ->
          TimelineShape.OnsetComeupPeak(onset, comeup, peak)
      comeup != null && peak != null ->
          TimelineShape.OnsetComeupPeak(zeroDurationRange, comeup, peak)
      onset != null && comeup != null -> TimelineShape.OnsetComeup(onset, comeup)
      peak != null -> {
        val effOnset = onset ?: zeroDurationRange
        val effComeup = comeup ?: zeroDurationRange
        TimelineShape.OnsetComeupPeak(effOnset, effComeup, peak)
      }
      comeup != null -> TimelineShape.OnsetComeup(zeroDurationRange, comeup)
      onset != null -> TimelineShape.Onset(onset)
      else -> null
    }

fun sampleRangeCurve(
    startX: Float,
    endX: Float,
    hMax: Float,
    onset: Float,
    comeup: Float,
    peak: Float,
    offset: Float,
): List<RawPoint> {
  if (startX >= endX) return emptyList()
  val params = RangeCurveParams(startX, endX, hMax, onset, comeup, peak, offset)
  val steps = 30
  val startSample = startX + onset
  val endSample = endX + onset + comeup + peak + offset
  val stepSize = (endSample - startSample) / steps
  val points = ArrayList<RawPoint>(steps + 1)
  points.add(RawPoint(startSample, 0f))
  for (step in 1 until steps) {
    val x = startSample + step * stepSize
    points.add(RawPoint(seconds = x, height = expressionAt(x, params)))
  }
  points.add(RawPoint(endSample, 0f))
  return points
}

private class RangeCurveParams(
    startX: Float,
    endX: Float,
    hMax: Float,
    onset: Float,
    comeup: Float,
    peak: Float,
    offset: Float,
) {
  val s = startX.toDouble()
  val e = endX.toDouble()
  val on = onset.toDouble()
  val cu = comeup.toDouble()
  val pk = peak.toDouble()
  val off = offset.toDouble()
  val halfHMax = 0.5 * hMax.toDouble()
  val denominator = cu * off * (e - s)
}

private fun expressionAt(x: Float, params: RangeCurveParams): Float {
  if (params.denominator == 0.0) return 0f

  val xd = x.toDouble()
  val s = params.s
  val e = params.e
  val on = params.on
  val cu = params.cu
  val pk = params.pk
  val off = params.off
  fun clamp(v: Double) = min(e, max(s, v))

  val c1 = clamp(-on + xd)
  val c2 = clamp(-cu - on + xd)
  val c3 = clamp(-cu - on - pk + xd)
  val c4 = clamp(-cu - off - on - pk + xd)

  val term1 = 2 * cu * off * (c2 - c3)
  val term2 = 2 * cu * (c3 - c4) * (cu + off + on + pk - xd)
  val term3 = cu * (c3.pow2() - c4.pow2())
  val term4 = 2 * off * (on - xd) * (-c1 + c2)
  val term5 = off * (-c1.pow2() + c2.pow2())

  val numerator = params.halfHMax * (term1 + term2 + term3 + term4 + term5)
  val result = numerator / params.denominator
  return if (result.isFinite()) result.toFloat() else 0f
}

private fun Double.pow2(): Double = this * this

private data class Seg(val sx: Float, val sy: Float, val ex: Float, val ey: Float) {
  fun toPiece(): LinearPiece {
    val slope = (ey.toDouble() - sy) / (ex.toDouble() - sx)
    return LinearPiece(sx, ex, slope, sy - slope * sx)
  }
}

/** A straight line that counts on `[start, end)`. */
internal class LinearPiece(
    val start: Float,
    val end: Float,
    val slope: Double,
    val intercept: Double,
)

/**
 * The sum of every piece covering each of [xs], in the order of [xs]. One sweep over sorted starts
 * and ends keeps this O((pieces + xs) log) instead of rescanning every piece per x.
 */
internal fun sumLinearPiecesAt(pieces: List<LinearPiece>, xs: List<Float>): DoubleArray {
  val live = pieces.filter { it.end > it.start && it.slope.isFinite() && it.intercept.isFinite() }
  val byStart = live.sortedBy { it.start }
  val byEnd = live.sortedBy { it.end }
  val sums = DoubleArray(xs.size)
  var isSorted = true
  var prevNonNaN = Float.NEGATIVE_INFINITY
  for (idx in xs.indices) {
    val value = xs[idx]
    if (!value.isNaN()) {
      if (value < prevNonNaN) {
        isSorted = false
        break
      }
      prevNonNaN = value
    }
  }
  val order = if (isSorted) null else xs.indices.sortedBy { xs[it] }
  var opened = 0
  var closed = 0
  var slope = 0.0
  var intercept = 0.0
  for (pos in xs.indices) {
    val i = order?.get(pos) ?: pos
    val x = xs[i]
    if (x.isNaN()) continue
    while (opened < byStart.size && byStart[opened].start <= x) {
      slope += byStart[opened].slope
      intercept += byStart[opened].intercept
      opened++
    }
    while (closed < byEnd.size && byEnd[closed].end <= x) {
      slope -= byEnd[closed].slope
      intercept -= byEnd[closed].intercept
      closed++
    }
    if (opened == closed) {
      // Nothing covers x; drop accumulated rounding error.
      slope = 0.0
      intercept = 0.0
    } else {
      sums[i] = slope * x + intercept
    }
  }
  return sums
}

private fun pointsToSegs(points: List<RawPoint>): List<Seg> = points.zipWithNext { a, b ->
  Seg(a.seconds, a.height, b.seconds, b.height)
}

private fun sumHeightsAt(segs: List<Seg>, xs: List<Float>): DoubleArray =
    sumLinearPiecesAt(segs.map { it.toPiece() }, xs)

private class SuperposedCurve(
    val points: List<RawPoint>,
    val ingestionDots: List<RawPoint>,
)

private fun superpose(segs: List<Seg>, ingestionXs: List<Float>): SuperposedCurve {
  val breakpointXs = segs.flatMap { listOf(it.sx, it.ex) }.distinct()
  val consideredXs = ArrayList<Float>(ingestionXs.size + breakpointXs.size)
  consideredXs.addAll(ingestionXs)
  consideredXs.addAll(breakpointXs)
  val heights = sumHeightsAt(segs, consideredXs)
  val points =
      consideredXs
          .mapIndexed { i, x -> RawPoint(seconds = x, height = heights[i].toFloat()) }
          .sortedBy { it.seconds }
  val ingestionDots = ingestionXs.mapIndexed { i, x ->
    RawPoint(seconds = x, height = heights[i].toFloat(), isIngestionDot = true)
  }
  return SuperposedCurve(points = points, ingestionDots = ingestionDots)
}

private fun segmentsToSegs(segments: List<CurveSegment>): List<Seg> {
  val result = mutableListOf<Seg>()
  for (segment in segments) {
    val points = segment.points
    for (i in 1 until points.size) {
      val prev = points[i - 1]
      val cur = points[i]
      val cs = cur.controlSeconds
      val ch = cur.controlHeight
      if (cs != null && ch != null) {
        val steps = 12
        var px = prev.seconds
        var py = prev.height
        for (s in 1..steps) {
          val t = s.toFloat() / steps
          val mt = 1f - t
          val x = mt * mt * prev.seconds + 2 * mt * t * cs + t * t * cur.seconds
          val y = mt * mt * prev.height + 2 * mt * t * ch + t * t * cur.height
          result += Seg(px, py, x, y)
          px = x
          py = y
        }
      } else {
        result += Seg(prev.seconds, prev.height, cur.seconds, cur.height)
      }
    }
  }
  return result
}

private fun TimelineShape.returnsToBaseline(): Boolean =
    when (this) {
      is TimelineShape.Full,
      is TimelineShape.OnsetComeupPeakTotal,
      is TimelineShape.OnsetComeupTotal,
      is TimelineShape.OnsetTotal,
      is TimelineShape.Total -> true
      is TimelineShape.OnsetComeupPeak,
      is TimelineShape.OnsetComeup,
      is TimelineShape.Onset,
      TimelineShape.None -> false
    }

internal fun rangeWeightToUse(
    rangeInSeconds: Float,
    peakMinInSeconds: Float,
    horizontalWeight: Float,
): Float {
  val t = if (peakMinInSeconds > 0f) (rangeInSeconds / peakMinInSeconds).coerceIn(0f, 1f) else 1f
  return horizontalWeight + (0.5f - horizontalWeight) * t
}

private fun rangeSegmentsFor(shape: TimelineShape.Full, line: RawIngestion): List<Seg> {
  val endX = line.endSeconds ?: return emptyList()
  val startX = line.startSeconds
  val rangeInSeconds = endX - startX
  val onsetInSeconds = shape.onset.interpolateAtValueInSeconds(0.5f)
  val comeupInSeconds = shape.comeup.interpolateAtValueInSeconds(0.5f)
  val weightToUse = rangeWeightToUse(rangeInSeconds, shape.peak.minInSeconds, line.horizontalWeight)
  val peakInSeconds = shape.peak.interpolateAtValueInSeconds(weightToUse)
  val offsetInSeconds = shape.offset.interpolateAtValueInSeconds(weightToUse)
  return pointsToSegs(
      sampleRangeCurve(
          startX,
          endX,
          line.height,
          onsetInSeconds,
          comeupInSeconds,
          peakInSeconds,
          offsetInSeconds,
      )
  )
}

private fun trapezoidSegmentsFor(shape: TimelineShape.Full, line: RawIngestion): List<Seg> {
  val onsetEndX = line.startSeconds + shape.onset.interpolateAtValueInSeconds(0.5f)
  val comeupEndX = onsetEndX + shape.comeup.interpolateAtValueInSeconds(0.5f)
  val peakEndX = comeupEndX + shape.peak.interpolateAtValueInSeconds(line.horizontalWeight)
  val offsetEndX = peakEndX + shape.offset.interpolateAtValueInSeconds(line.horizontalWeight)
  return listOf(
      Seg(onsetEndX, 0f, comeupEndX, line.height),
      Seg(comeupEndX, line.height, peakEndX, line.height),
      Seg(peakEndX, line.height, offsetEndX, 0f),
  )
}

/**
 * A comeup or offset of zero length (e.g. a route without comeup data) is drawn as a one second
 * step: the range formula divides by both, and [superpose] can't hold two heights at one time.
 */
private fun FullDurationRange.asRamp() =
    FullDurationRange(minInSeconds.coerceAtLeast(1f), maxInSeconds.coerceAtLeast(1f))

internal fun buildFull(
    fullShape: TimelineShape.Full,
    lines: List<RawIngestion>,
): RawTimelineCurve {
  val shape = fullShape.copy(comeup = fullShape.comeup.asRamp(), offset = fullShape.offset.asRamp())
  val pointLines = lines.filter { it.endSeconds == null }
  val segs =
      pointLines.flatMap { trapezoidSegmentsFor(shape, it) } +
          lines.flatMap { rangeSegmentsFor(shape, it) }
  val ingestionXs = pointLines.map { it.startSeconds }
  val superposed = superpose(segs, ingestionXs)
  val points = superposed.points
  val nonNorm = points.maxOfOrNull { it.height } ?: 0.01f
  val end =
      points.maxOfOrNull { it.seconds }
          ?: (shape.onset.maxInSeconds +
              shape.comeup.maxInSeconds +
              shape.peak.maxInSeconds +
              shape.offset.maxInSeconds)
  return RawTimelineCurve(
      segments = listOf(CurveSegment(points, dotted = false)),
      ingestionDots = superposed.ingestionDots,
      nonNormalisedHeight = nonNorm,
      endSeconds = end,
  )
}

internal fun buildOnsetComeupPeakTotal(
    shape: TimelineShape.OnsetComeupPeakTotal,
    line: RawIngestion,
): List<CurveSegment> {
  val start = line.startSeconds
  val onsetEnd = start + shape.onset.interpolateAtValueInSeconds(0.5f)
  val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
  val peakEnd = comeupEnd + shape.peak.interpolateAtValueInSeconds(line.horizontalWeight)
  val totalEnd = start + shape.total.interpolateAtValueInSeconds(line.horizontalWeight)
  val solid =
      CurveSegment(
          listOf(
              RawPoint(start, 0f),
              RawPoint(onsetEnd, 0f),
              RawPoint(comeupEnd, line.height),
              RawPoint(peakEnd, line.height),
          ),
          dotted = false,
      )
  val tail =
      CurveSegment(
          listOf(RawPoint(peakEnd, line.height), RawPoint(totalEnd, 0f)),
          dotted = true,
      )
  return listOf(solid, tail)
}

internal fun buildOnsetComeupTotal(
    shape: TimelineShape.OnsetComeupTotal,
    line: RawIngestion,
): List<CurveSegment> {
  val start = line.startSeconds
  val onsetEnd = start + shape.onset.interpolateAtValueInSeconds(0.5f)
  val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
  val totalEnd = start + shape.total.interpolateAtValueInSeconds(line.horizontalWeight)
  val solid =
      CurveSegment(
          listOf(RawPoint(start, 0f), RawPoint(onsetEnd, 0f), RawPoint(comeupEnd, line.height)),
          dotted = false,
      )
  val controlSeconds = comeupEnd + (totalEnd - comeupEnd) * 0.5f
  val tail =
      CurveSegment(
          listOf(
              RawPoint(comeupEnd, line.height),
              RawPoint(totalEnd, 0f, controlSeconds = controlSeconds, controlHeight = line.height),
          ),
          dotted = true,
      )
  return listOf(solid, tail)
}

internal fun buildOnsetTotal(
    shape: TimelineShape.OnsetTotal,
    line: RawIngestion,
): List<CurveSegment> {
  val start = line.startSeconds
  val onsetEnd = start + shape.onset.interpolateAtValueInSeconds(0.5f)
  val totalEnd = start + shape.total.interpolateAtValueInSeconds(line.horizontalWeight)
  val peakSeconds = start + (totalEnd - start) * 0.5f
  val solid =
      CurveSegment(
          listOf(RawPoint(start, 0f), RawPoint(onsetEnd, 0f)),
          dotted = false,
      )
  val upControl = peakSeconds - (peakSeconds - onsetEnd) * 0.5f
  val downControl = peakSeconds + (totalEnd - peakSeconds) * 0.5f
  val tail =
      CurveSegment(
          listOf(
              RawPoint(onsetEnd, 0f),
              RawPoint(
                  peakSeconds,
                  line.height,
                  controlSeconds = upControl,
                  controlHeight = line.height,
              ),
              RawPoint(totalEnd, 0f, controlSeconds = downControl, controlHeight = line.height),
          ),
          dotted = true,
      )
  return listOf(solid, tail)
}

internal fun buildTotal(shape: TimelineShape.Total, line: RawIngestion): List<CurveSegment> {
  val start = line.startSeconds
  val midSeconds = start + shape.total.minInSeconds / 2f
  val totalEnd = start + shape.total.interpolateAtValueInSeconds(line.horizontalWeight)
  val riseControlSeconds = midSeconds - (midSeconds - start) * 0.5f
  val fallControlSeconds = midSeconds + (totalEnd - midSeconds) * 0.5f
  val dotted =
      CurveSegment(
          listOf(
              RawPoint(start, 0f),
              RawPoint(
                  midSeconds,
                  line.height,
                  controlSeconds = riseControlSeconds,
                  controlHeight = line.height,
              ),
              RawPoint(
                  totalEnd,
                  0f,
                  controlSeconds = fallControlSeconds,
                  controlHeight = line.height,
              ),
          ),
          dotted = true,
      )
  return listOf(dotted)
}

internal fun buildOnsetComeupPeak(
    shape: TimelineShape.OnsetComeupPeak,
    line: RawIngestion,
): List<CurveSegment> {
  val start = line.startSeconds
  val onsetEnd = start + shape.onset.interpolateAtValueInSeconds(0.5f)
  val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
  val peakEnd = comeupEnd + shape.peak.interpolateAtValueInSeconds(line.horizontalWeight)
  val solid =
      CurveSegment(
          listOf(
              RawPoint(start, 0f),
              RawPoint(onsetEnd, 0f),
              RawPoint(comeupEnd, line.height),
              RawPoint(peakEnd, line.height),
          ),
          dotted = false,
      )
  return listOf(solid)
}

internal fun buildOnsetComeup(
    shape: TimelineShape.OnsetComeup,
    line: RawIngestion,
): List<CurveSegment> {
  val start = line.startSeconds
  val onsetEnd = start + shape.onset.interpolateAtValueInSeconds(0.5f)
  val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
  val solid =
      CurveSegment(
          listOf(RawPoint(start, 0f), RawPoint(onsetEnd, 0f), RawPoint(comeupEnd, line.height)),
          dotted = false,
      )
  return listOf(solid)
}

internal fun buildOnset(shape: TimelineShape.Onset, line: RawIngestion): List<CurveSegment> {
  val start = line.startSeconds
  val onsetEnd = start + shape.onset.interpolateAtValueInSeconds(0.5f)
  val solid =
      CurveSegment(
          listOf(RawPoint(start, 0f), RawPoint(onsetEnd, 0f)),
          dotted = false,
      )
  return listOf(solid)
}

fun buildRawCurve(shape: TimelineShape, lines: List<RawIngestion>): RawTimelineCurve {
  val safeLines = lines.map { it.copy(height = it.height.finiteNonNegative()) }
  if (shape is TimelineShape.Full) return buildFull(shape, safeLines)
  val pointLines = safeLines.filter { it.endSeconds == null }
  val ingestionSeconds = pointLines.map { it.startSeconds }
  val lastSeconds = safeLines.maxOfOrNull { it.endSeconds ?: it.startSeconds } ?: 0f

  if (safeLines.size > 1 && shape.returnsToBaseline()) {
    val segs = safeLines.flatMap { segmentsToSegs(simpleSegmentsFor(shape, it)) }
    val superposed = superpose(segs, ingestionSeconds)
    val points = superposed.points
    val nonNorm = points.maxOfOrNull { it.height }?.takeIf { it.isFinite() && it > 0f } ?: 0.01f
    val end = points.maxOfOrNull { it.seconds } ?: lastSeconds
    return RawTimelineCurve(
        listOf(CurveSegment(points, dotted = false)),
        superposed.ingestionDots,
        nonNorm,
        end,
    )
  }

  val segments = safeLines.flatMap { simpleSegmentsFor(shape, it) }
  val allPoints = segments.flatMap { it.points }
  val nonNorm = allPoints.maxOfOrNull { it.height } ?: 0.01f
  val end = allPoints.maxOfOrNull { it.seconds } ?: lastSeconds
  val ingestionDots = pointLines.map {
    RawPoint(seconds = it.startSeconds, height = 0f, isIngestionDot = true)
  }
  return RawTimelineCurve(segments, ingestionDots, nonNorm, end)
}

private fun simpleSegmentsFor(shape: TimelineShape, line: RawIngestion): List<CurveSegment> =
    holdPeakForRange(buildSimpleSegments(shape, line), line)

internal fun holdPeakForRange(
    segments: List<CurveSegment>,
    line: RawIngestion,
): List<CurveSegment> {
  val rangeSeconds = (line.endSeconds ?: return segments) - line.startSeconds
  val points = segments.flatMap { it.points }
  val maxHeight = points.maxOfOrNull { it.height } ?: return segments
  if (!rangeSeconds.isFinite() || rangeSeconds <= 0f || maxHeight <= 0f) return segments
  val peakIndex = points.indexOfFirst { it.height == maxHeight }
  fun RawPoint.shifted() =
      copy(seconds = seconds + rangeSeconds, controlSeconds = controlSeconds?.plus(rangeSeconds))
  var index = 0
  return segments.map { segment ->
    val held =
        segment.points.flatMap { point ->
          val position = index++
          when {
            position < peakIndex -> listOf(point)
            position == peakIndex ->
                listOf(point, RawPoint(point.seconds + rangeSeconds, point.height))
            else -> listOf(point.shifted())
          }
        }
    CurveSegment(held, segment.dotted)
  }
}

private fun buildSimpleSegments(shape: TimelineShape, line: RawIngestion): List<CurveSegment> =
    when (shape) {
      is TimelineShape.OnsetComeupPeakTotal -> buildOnsetComeupPeakTotal(shape, line)
      is TimelineShape.OnsetComeupTotal -> buildOnsetComeupTotal(shape, line)
      is TimelineShape.OnsetTotal -> buildOnsetTotal(shape, line)
      is TimelineShape.Total -> buildTotal(shape, line)
      is TimelineShape.OnsetComeupPeak -> buildOnsetComeupPeak(shape, line)
      is TimelineShape.OnsetComeup -> buildOnsetComeup(shape, line)
      is TimelineShape.Onset -> buildOnset(shape, line)
      TimelineShape.None,
      is TimelineShape.Full -> emptyList()
    }
