/*
 * Copyright (c) 2024-2026.
 * This file is part of FreakLog.
 *
 * FreakLog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.ui

import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.relations.CustomSubstanceWithEverything
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import foo.pilz.freaklog.ui.graph.scene.builders.CurveSegment
import foo.pilz.freaklog.ui.graph.scene.builders.NormalizedTimeRange
import foo.pilz.freaklog.ui.graph.scene.builders.RawIngestion
import foo.pilz.freaklog.ui.graph.scene.builders.RawPoint
import foo.pilz.freaklog.ui.graph.scene.builders.TimelineShape
import foo.pilz.freaklog.ui.graph.scene.builders.buildRawCurve
import foo.pilz.freaklog.ui.graph.scene.builders.buildRawTimeRanges
import foo.pilz.freaklog.ui.graph.scene.builders.normalizeCurve
import foo.pilz.freaklog.ui.graph.scene.builders.rangeWeightToUse
import foo.pilz.freaklog.ui.graph.scene.builders.selectTimelineShape
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.max

/**
 * Pure-Kotlin model that turns a list of recent ingestions into the data needed to draw the
 * timeline graph in the home-screen widget.
 *
 * Reuses the in-app [TimelineShape] / [buildRawCurve] engine so the widget renders all 8 RoA
 * duration shapes, true quadratic Bezier curves, mixed solid+dotted segments, time-range bands,
 * dose-relative heights, and dose superposition identically to the app. Substances without any
 * duration data ([TimelineShape.None]) never produce a fabricated curve or stretch the window.
 */
data class WidgetTimelineModel(
    /** Start of the visible window. */
    val windowStart: Instant,
    /** End of the visible window (exclusive). */
    val windowEnd: Instant,
    /** Reference time used as the "now" marker. */
    val now: Instant,
    /** One drawable per substance + route group. Coordinates are normalized to `[0..1]`. */
    val groups: List<TimelineGroup>,
) {
  val widthInSeconds: Float
    get() = Duration.between(windowStart, windowEnd).seconds.toFloat().coerceAtLeast(1f)

  /** Seconds from [windowStart] to [now] (may be negative or past [widthInSeconds]). */
  val nowSecondsFromStart: Float
    get() = Duration.between(windowStart, now).seconds.toFloat()

  /** True when there is at least one real duration curve segment to draw. */
  val hasContent: Boolean
    get() = groups.any { group -> group.segments.any { it.points.size >= 2 } }

  data class TimelineGroup(
      val color: AdaptiveColor,
      /** Normalized curve segments (`seconds` and `height` in `[0..1]`), preserving Beziers. */
      val segments: List<CurveSegment>,
      /** Normalized ingestion dot positions (`seconds` relative to window, `height` on curve). */
      val ingestionDots: List<RawPoint>,
      /** Normalized baseline bands for time-range ingestions. */
      val timeRanges: List<NormalizedTimeRange>,
      /** Normalized curve height at [now], or null if outside window or inactive at [now]. */
      val nowHeightFraction: Float?,
  ) {
    /** True when all segments in this group are solid (no uncertain/dotted segments). */
    val isComplete: Boolean
      get() = segments.isNotEmpty() && segments.none { it.dotted }
  }

  companion object {
    internal fun buildSubstanceDurations(
        substances: List<Substance>,
        customProfiles: Map<String, CustomSubstanceWithEverything>,
        useIntranasalForRectal: Boolean = false,
    ): Map<String, Map<AdministrationRoute, RoaDuration?>> =
        customProfiles.mapValues { (_, profile) ->
          val base = profile.durations.associate { it.route to it.toRoaDuration() }
          if (useIntranasalForRectal) {
            val candidate =
                profile.durations.firstOrNull { it.route == AdministrationRoute.INSUFFLATED }
                    ?: profile.durations.firstOrNull { it.route == AdministrationRoute.RECTAL }
            val effectiveRectal = candidate?.toRoaDuration()
            if (effectiveRectal != null) {
              base + (AdministrationRoute.RECTAL to effectiveRectal)
            } else {
              base
            }
          } else {
            base
          }
        } +
            substances.associate { substance ->
              val base = substance.roas.associate { it.route to it.roaDuration }
              val roas =
                  if (useIntranasalForRectal) {
                    val effectiveRectal =
                        substance.getEffectiveRoa(AdministrationRoute.RECTAL, true)?.roaDuration
                    if (effectiveRectal != null) {
                      base + (AdministrationRoute.RECTAL to effectiveRectal)
                    } else {
                      base
                    }
                  } else {
                    base
                  }
              substance.name to roas
            }

    internal fun buildNormalizedDurationIndex(
        durationsBySubstance: Map<String, Map<AdministrationRoute, RoaDuration?>>,
    ): Map<String, Map<AdministrationRoute, RoaDuration?>> {
      val normalized =
          LinkedHashMap<String, Map<AdministrationRoute, RoaDuration?>>(durationsBySubstance.size)
      for ((key, value) in durationsBySubstance) {
        val cleanedKey = key.trim().lowercase(Locale.ROOT)
        if (!normalized.containsKey(cleanedKey)) {
          normalized[cleanedKey] = value
        }
      }
      return normalized
    }

    internal fun findRoaDuration(
        durationsBySubstance: Map<String, Map<AdministrationRoute, RoaDuration?>>,
        substanceName: String,
        route: AdministrationRoute,
        normalizedIndex: Map<String, Map<AdministrationRoute, RoaDuration?>>? = null,
    ): RoaDuration? {
      val direct = durationsBySubstance[substanceName]?.get(route)
      if (direct != null) return direct
      val cleaned = substanceName.trim().lowercase(Locale.ROOT)
      val matchedDurations =
          normalizedIndex?.get(cleaned)
              ?: durationsBySubstance.entries
                  .firstOrNull { it.key.trim().equals(cleaned, ignoreCase = true) }
                  ?.value
      return matchedDurations?.get(route)
    }

    /** Default lookback when there is no early active ingestion. */
    internal const val DEFAULT_LOOKBACK_SECONDS = 60L * 60L // 1 hour
    /** Default lookahead when there is no late effect ending. */
    internal const val DEFAULT_LOOKAHEAD_SECONDS = 3L * 60L * 60L // 3 hours
    /** Padding added before the earliest active ingestion. */
    private const val START_PADDING_SECONDS = 30L * 60L // 30 minutes
    /** Padding added after the latest predicted effect end. */
    private const val END_PADDING_SECONDS = 30L * 60L // 30 minutes
    /** Maximum total window width. Beyond this the graph becomes useless. */
    private const val MAX_WINDOW_SECONDS = 24L * 60L * 60L // 24 hours
    /** Maximum lookback. */
    private const val MAX_LOOKBACK_SECONDS = 12L * 60L * 60L // 12 hours
    /** Maximum future dot inclusion horizon. */
    private const val MAX_FUTURE_SECONDS = 12L * 60L * 60L // 12 hours
    /** Recency window for keeping durationless ingestions listed in the widget text. */
    internal const val DEFAULT_TOTAL_DURATION_SECONDS = 6L * 60L * 60L // 6 hours
    /** Drop ingestions whose effect ended this long before [now]. */
    internal const val INACTIVE_GRACE_SECONDS = 30L * 60L // 30 minutes
    private const val MIN_NOW_MARKER_HEIGHT = 0.001f

    /**
     * @param now reference time used for "now" and active-ingestion filtering.
     * @param ingestions all candidate ingestions (typically last 48h).
     * @param durationsBySubstance per-substance route -> [RoaDuration] map.
     * @param areSubstanceHeightsIndependent normalize each substance independently when true.
     */
    fun build(
        now: Instant,
        ingestions: List<IngestionInput>,
        durationsBySubstance: Map<String, Map<AdministrationRoute, RoaDuration?>>,
        areSubstanceHeightsIndependent: Boolean = false,
    ): WidgetTimelineModel {
      val normalizedIndex = buildNormalizedDurationIndex(durationsBySubstance)
      val resolvedAll = ingestions.map { ing ->
        val roa =
            findRoaDuration(
                durationsBySubstance,
                ing.substanceName,
                ing.route,
                normalizedIndex,
            )
        val shape = selectTimelineShape(roa)
        val rangeSeconds = rangeDurationSeconds(ing)
        val endOffsetSeconds =
            computeShapeEndOffsetSeconds(shape, ing.horizontalWeight, rangeSeconds)
        ResolvedIngestion(
            input = ing,
            shape = shape,
            rangeSeconds = rangeSeconds,
            endOffsetSeconds = endOffsetSeconds,
        )
      }

      val activeCurves = resolvedAll.filter { resolved ->
        val endOffset = resolved.endOffsetSeconds ?: return@filter false
        val endInstant = resolved.input.time.plusSeconds(endOffset.toLong())
        endInstant.isAfter(now.minusSeconds(INACTIVE_GRACE_SECONDS))
      }

      if (activeCurves.isEmpty()) {
        return WidgetTimelineModel(
            windowStart = now.minusSeconds(DEFAULT_LOOKBACK_SECONDS),
            windowEnd = now.plusSeconds(DEFAULT_LOOKAHEAD_SECONDS),
            now = now,
            groups = emptyList(),
        )
      }

      val (windowStart, windowEnd) = computeAdaptiveWindow(now, activeCurves)
      val widthInSeconds =
          Duration.between(windowStart, windowEnd).seconds.toFloat().coerceAtLeast(1f)
      val nowFraction = Duration.between(windowStart, now).seconds.toFloat() / widthInSeconds

      val curveGroups =
          buildNormalizedCurveGroups(
              windowStart = windowStart,
              widthInSeconds = widthInSeconds,
              nowFraction = nowFraction,
              activeCurves = activeCurves,
              areSubstanceHeightsIndependent = areSubstanceHeightsIndependent,
          )
      val durationlessDotGroups =
          buildDurationlessDotGroups(
              now = now,
              windowStart = windowStart,
              windowEnd = windowEnd,
              widthInSeconds = widthInSeconds,
              resolvedAll = resolvedAll,
          )

      return WidgetTimelineModel(
          windowStart = windowStart,
          windowEnd = windowEnd,
          now = now,
          groups = curveGroups + durationlessDotGroups,
      )
    }

    private fun rangeDurationSeconds(input: IngestionInput): Float {
      val end = input.endTime ?: return 0f
      if (!end.isAfter(input.time)) return 0f
      return Duration.between(input.time, end).seconds.toFloat().coerceAtLeast(0f)
    }

    private fun computeAdaptiveWindow(
        now: Instant,
        resolved: List<ResolvedIngestion>,
    ): Pair<Instant, Instant> {
      val earliestStart = resolved.minOf { it.input.time }
      val latestEnd = resolved.maxOf { item ->
        item.input.time.plusSeconds((item.endOffsetSeconds ?: 0f).toLong())
      }

      val maxLookback = now.minusSeconds(MAX_LOOKBACK_SECONDS)
      val rawStart = earliestStart.minusSeconds(START_PADDING_SECONDS)
      val defaultStart = now.minusSeconds(DEFAULT_LOOKBACK_SECONDS)
      val candidateStart = if (rawStart.isBefore(defaultStart)) rawStart else defaultStart
      val windowStart = if (candidateStart.isBefore(maxLookback)) maxLookback else candidateStart

      val rawEnd = latestEnd.plusSeconds(END_PADDING_SECONDS)
      val defaultEnd = now.plusSeconds(DEFAULT_LOOKAHEAD_SECONDS)
      var windowEnd = if (rawEnd.isAfter(defaultEnd)) rawEnd else defaultEnd

      val maxEnd = windowStart.plusSeconds(MAX_WINDOW_SECONDS)
      if (windowEnd.isAfter(maxEnd)) {
        windowEnd = maxEnd
      }
      return windowStart to windowEnd
    }

    private fun buildNormalizedCurveGroups(
        windowStart: Instant,
        widthInSeconds: Float,
        nowFraction: Float,
        activeCurves: List<ResolvedIngestion>,
        areSubstanceHeightsIndependent: Boolean,
    ): List<TimelineGroup> {
      val rawGroups =
          activeCurves
              .groupBy { GroupKey(it.input.substanceName, it.input.route) }
              .values
              .map { items ->
                val rawIngestions = items.map { item ->
                  RawIngestion(
                      startSeconds =
                          Duration.between(windowStart, item.input.time).seconds.toFloat(),
                      endSeconds =
                          item.input.endTime
                              ?.takeIf { it.isAfter(item.input.time) }
                              ?.let {
                                Duration.between(windowStart, it).seconds.toFloat()
                              },
                      horizontalWeight = item.input.horizontalWeight.coerceIn(0f, 1f),
                      height = item.input.height.takeIf { it.isFinite() && it >= 0f } ?: 1f,
                  )
                }
                val shape = items.first().shape
                RawGroup(
                    color = items.first().input.color,
                    rawCurve = buildRawCurve(shape, rawIngestions),
                    rawTimeRanges = buildRawTimeRanges(rawIngestions),
                )
              }

      val overallMax = rawGroups.maxOfOrNull { it.rawCurve.nonNormalisedHeight } ?: 1f
      val safeOverallMax = if (overallMax.isFinite() && overallMax > 0f) overallMax else 1f

      return rawGroups.map { group ->
        val refHeight =
            if (areSubstanceHeightsIndependent) {
              group.rawCurve.nonNormalisedHeight
            } else {
              safeOverallMax
            }
        val normalized = normalizeCurve(group.rawCurve, refHeight, widthInSeconds)
        val normalizedRanges =
            group.rawTimeRanges.map {
              NormalizedTimeRange(
                  startFraction = it.startSeconds / widthInSeconds,
                  endFraction = it.endSeconds / widthInSeconds,
                  intersectionCount = it.intersectionCount,
              )
            }
        TimelineGroup(
            color = group.color,
            segments = normalized.segments,
            ingestionDots = normalized.ingestionDots,
            timeRanges = normalizedRanges,
            nowHeightFraction = evaluateCurveAtFraction(normalized.segments, nowFraction),
        )
      }
    }

    private fun buildDurationlessDotGroups(
        now: Instant,
        windowStart: Instant,
        windowEnd: Instant,
        widthInSeconds: Float,
        resolvedAll: List<ResolvedIngestion>,
    ): List<TimelineGroup> {
      val cutoff = now.minusSeconds(DEFAULT_TOTAL_DURATION_SECONDS + INACTIVE_GRACE_SECONDS)
      val maxFuture = now.plusSeconds(MAX_FUTURE_SECONDS)
      val dots = resolvedAll.filter { item ->
        item.shape is TimelineShape.None &&
            item.input.time.isAfter(cutoff) &&
            !item.input.time.isAfter(maxFuture) &&
            !item.input.time.isBefore(windowStart) &&
            !item.input.time.isAfter(windowEnd)
      }
      if (dots.isEmpty()) return emptyList()
      return dots
          .groupBy { GroupKey(it.input.substanceName, it.input.route) }
          .values
          .map { items ->
            TimelineGroup(
                color = items.first().input.color,
                segments = emptyList(),
                ingestionDots =
                    items.map { item ->
                      val sec = Duration.between(windowStart, item.input.time).seconds.toFloat()
                      RawPoint(seconds = sec / widthInSeconds, height = 0f, isIngestionDot = true)
                    },
                timeRanges = emptyList(),
                nowHeightFraction = null,
            )
          }
    }

    private fun computeShapeEndOffsetSeconds(
        shape: TimelineShape,
        horizontalWeight: Float,
        rangeSeconds: Float = 0f,
    ): Float? {
      val w = horizontalWeight.coerceIn(0f, 1f)
      val safeRange = rangeSeconds.coerceAtLeast(0f)
      return when (shape) {
        is TimelineShape.Full -> {
          val weightToUse =
              if (safeRange > 0f) rangeWeightToUse(safeRange, shape.peak.minInSeconds, w) else w
          safeRange +
              shape.onset.interpolateAtValueInSeconds(0.5f) +
              shape.comeup.interpolateAtValueInSeconds(0.5f) +
              shape.peak.interpolateAtValueInSeconds(weightToUse) +
              shape.offset.interpolateAtValueInSeconds(weightToUse)
        }
        is TimelineShape.OnsetComeupPeakTotal ->
            safeRange +
                max(
                    shape.onset.interpolateAtValueInSeconds(0.5f) +
                        shape.comeup.interpolateAtValueInSeconds(0.5f) +
                        shape.peak.interpolateAtValueInSeconds(w),
                    shape.total.interpolateAtValueInSeconds(w),
                )
        is TimelineShape.OnsetComeupTotal ->
            safeRange +
                max(
                    shape.onset.interpolateAtValueInSeconds(0.5f) +
                        shape.comeup.interpolateAtValueInSeconds(0.5f),
                    shape.total.interpolateAtValueInSeconds(w),
                )
        is TimelineShape.OnsetTotal ->
            safeRange +
                max(
                    shape.onset.interpolateAtValueInSeconds(0.5f),
                    shape.total.interpolateAtValueInSeconds(w),
                )
        is TimelineShape.Total -> safeRange + shape.total.interpolateAtValueInSeconds(w)
        is TimelineShape.OnsetComeupPeak ->
            safeRange +
                shape.onset.interpolateAtValueInSeconds(0.5f) +
                shape.comeup.interpolateAtValueInSeconds(0.5f) +
                shape.peak.interpolateAtValueInSeconds(w)
        is TimelineShape.OnsetComeup ->
            safeRange +
                shape.onset.interpolateAtValueInSeconds(0.5f) +
                shape.comeup.interpolateAtValueInSeconds(0.5f)
        // stretchedRangeSegments leaves Onset unshifted because it never rises above zero.
        is TimelineShape.Onset -> shape.onset.interpolateAtValueInSeconds(0.5f)
        TimelineShape.None -> null
      }
    }

    /**
     * Determines the current [IngestionPhase] for a single ingestion and its [RoaDuration]. This is
     * the single source of truth shared between the graph model and the widget text lines.
     */
    fun resolveIngestionPhase(
        elapsedSeconds: Float,
        roa: RoaDuration?,
        horizontalWeight: Float = 0.5f,
        endTimeOffsetSeconds: Float = 0f,
    ): IngestionPhase {
      if (elapsedSeconds < 0f) return IngestionPhase.NotStarted
      val shape = selectTimelineShape(roa)
      if (shape is TimelineShape.None) {
        return if (elapsedSeconds < DEFAULT_TOTAL_DURATION_SECONDS + INACTIVE_GRACE_SECONDS) {
          IngestionPhase.UnknownDuration
        } else {
          IngestionPhase.Finished
        }
      }
      val rangeSeconds = endTimeOffsetSeconds.coerceAtLeast(0f)
      val w = horizontalWeight.coerceIn(0f, 1f)
      return phaseForShape(shape, elapsedSeconds, rangeSeconds, w)
    }

    private fun phaseForShape(
        shape: TimelineShape,
        elapsedSeconds: Float,
        rangeSeconds: Float,
        w: Float,
    ): IngestionPhase =
        when (shape) {
          is TimelineShape.Full -> phaseForFullRange(shape, elapsedSeconds, rangeSeconds, w)
          is TimelineShape.OnsetComeupPeakTotal,
          is TimelineShape.OnsetComeupTotal,
          is TimelineShape.OnsetTotal,
          is TimelineShape.Total ->
              phaseForPartialWithTotal(shape, elapsedSeconds - rangeSeconds, w)
          is TimelineShape.OnsetComeupPeak,
          is TimelineShape.OnsetComeup,
          is TimelineShape.Onset -> phaseForOpenEnded(shape, elapsedSeconds, rangeSeconds, w)
          TimelineShape.None -> IngestionPhase.UnknownDuration
        }

    private fun phaseForFullRange(
        shape: TimelineShape.Full,
        elapsedSeconds: Float,
        rangeSeconds: Float,
        w: Float,
    ): IngestionPhase {
      val onset = shape.onset.interpolateAtValueInSeconds(0.5f)
      val comeup = shape.comeup.interpolateAtValueInSeconds(0.5f)
      val weightToUse =
          if (rangeSeconds > 0f) rangeWeightToUse(rangeSeconds, shape.peak.minInSeconds, w) else w
      val peak = shape.peak.interpolateAtValueInSeconds(weightToUse)
      val offset = shape.offset.interpolateAtValueInSeconds(weightToUse)
      // Onset stays anchored to ingestion start; intake range stretches comeup completion.
      val onsetEnd = onset
      val comeupEnd = rangeSeconds + onset + comeup
      val peakEnd = comeupEnd + peak
      val offsetEnd = peakEnd + offset
      return phaseForBoundaries(elapsedSeconds, onsetEnd, comeupEnd, peakEnd, offsetEnd)
    }

    private fun phaseForPartialWithTotal(
        shape: TimelineShape,
        effElapsed: Float,
        w: Float,
    ): IngestionPhase =
        when (shape) {
          is TimelineShape.OnsetComeupPeakTotal -> {
            val onsetEnd = shape.onset.interpolateAtValueInSeconds(0.5f)
            val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
            val peakEnd = comeupEnd + shape.peak.interpolateAtValueInSeconds(w)
            val offsetEnd = max(peakEnd, shape.total.interpolateAtValueInSeconds(w))
            phaseForBoundaries(effElapsed, onsetEnd, comeupEnd, peakEnd, offsetEnd)
          }
          is TimelineShape.OnsetComeupTotal -> {
            val onsetEnd = shape.onset.interpolateAtValueInSeconds(0.5f)
            val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
            val totalEnd = max(comeupEnd, shape.total.interpolateAtValueInSeconds(w))
            when {
              effElapsed < onsetEnd -> IngestionPhase.Onset(peakInSeconds = comeupEnd - effElapsed)
              effElapsed < comeupEnd ->
                  IngestionPhase.Comeup(peakInSeconds = comeupEnd - effElapsed)
              effElapsed < totalEnd + INACTIVE_GRACE_SECONDS ->
                  IngestionPhase.Active(remainingSeconds = totalEnd - effElapsed)
              else -> IngestionPhase.Finished
            }
          }
          is TimelineShape.OnsetTotal -> {
            val onsetEnd = shape.onset.interpolateAtValueInSeconds(0.5f)
            val totalEnd = max(onsetEnd, shape.total.interpolateAtValueInSeconds(w))
            when {
              effElapsed < onsetEnd ->
                  IngestionPhase.Onset(
                      peakInSeconds = (totalEnd * 0.5f - effElapsed).coerceAtLeast(0f)
                  )
              effElapsed < totalEnd + INACTIVE_GRACE_SECONDS ->
                  IngestionPhase.Active(remainingSeconds = totalEnd - effElapsed)
              else -> IngestionPhase.Finished
            }
          }
          is TimelineShape.Total -> {
            val totalEnd = shape.total.interpolateAtValueInSeconds(w)
            if (effElapsed < totalEnd + INACTIVE_GRACE_SECONDS) {
              IngestionPhase.Active(remainingSeconds = totalEnd - effElapsed)
            } else {
              IngestionPhase.Finished
            }
          }
          else -> IngestionPhase.UnknownDuration
        }

    private fun phaseForOpenEnded(
        shape: TimelineShape,
        elapsedSeconds: Float,
        rangeSeconds: Float,
        w: Float,
    ): IngestionPhase =
        when (shape) {
          is TimelineShape.OnsetComeupPeak -> {
            val effElapsed = elapsedSeconds - rangeSeconds
            val onsetEnd = shape.onset.interpolateAtValueInSeconds(0.5f)
            val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
            val peakEnd = comeupEnd + shape.peak.interpolateAtValueInSeconds(w)
            when {
              effElapsed < onsetEnd -> IngestionPhase.Onset(peakInSeconds = comeupEnd - effElapsed)
              effElapsed < comeupEnd ->
                  IngestionPhase.Comeup(peakInSeconds = comeupEnd - effElapsed)
              effElapsed < peakEnd + INACTIVE_GRACE_SECONDS ->
                  IngestionPhase.Peak(remainingSeconds = (peakEnd - effElapsed).coerceAtLeast(0f))
              else -> IngestionPhase.Finished
            }
          }
          is TimelineShape.OnsetComeup -> {
            val effElapsed = elapsedSeconds - rangeSeconds
            val onsetEnd = shape.onset.interpolateAtValueInSeconds(0.5f)
            val comeupEnd = onsetEnd + shape.comeup.interpolateAtValueInSeconds(0.5f)
            when {
              effElapsed < onsetEnd -> IngestionPhase.Onset(peakInSeconds = comeupEnd - effElapsed)
              effElapsed < comeupEnd + INACTIVE_GRACE_SECONDS ->
                  IngestionPhase.Comeup(peakInSeconds = (comeupEnd - effElapsed).coerceAtLeast(0f))
              else -> IngestionPhase.Finished
            }
          }
          is TimelineShape.Onset -> {
            val onsetEnd = shape.onset.interpolateAtValueInSeconds(0.5f)
            if (elapsedSeconds < onsetEnd + INACTIVE_GRACE_SECONDS) {
              IngestionPhase.Onset(peakInSeconds = (onsetEnd - elapsedSeconds).coerceAtLeast(0f))
            } else {
              IngestionPhase.Finished
            }
          }
          else -> IngestionPhase.UnknownDuration
        }

    private fun phaseForBoundaries(
        effElapsed: Float,
        onsetEnd: Float,
        comeupEnd: Float,
        peakEnd: Float,
        offsetEnd: Float,
    ): IngestionPhase =
        when {
          effElapsed < onsetEnd -> IngestionPhase.Onset(peakInSeconds = comeupEnd - effElapsed)
          effElapsed < comeupEnd -> IngestionPhase.Comeup(peakInSeconds = comeupEnd - effElapsed)
          effElapsed < peakEnd -> IngestionPhase.Peak(remainingSeconds = peakEnd - effElapsed)
          effElapsed < offsetEnd + INACTIVE_GRACE_SECONDS ->
              IngestionPhase.Offset(remainingSeconds = offsetEnd - effElapsed)
          else -> IngestionPhase.Finished
        }

    internal fun evaluateCurveAtFraction(
        segments: List<CurveSegment>,
        xFraction: Float,
    ): Float? {
      if (segments.isEmpty() || !xFraction.isFinite() || xFraction < 0f || xFraction > 1f) {
        return null
      }
      var bestHeight: Float? = null
      for (segment in segments) {
        val points = segment.points
        for (i in 1 until points.size) {
          val y = evaluateSegmentSpan(points[i - 1], points[i], xFraction) ?: continue
          if (bestHeight == null || y > bestHeight) {
            bestHeight = y
          }
        }
      }
      return bestHeight?.coerceIn(0f, 1f)?.takeIf { it > MIN_NOW_MARKER_HEIGHT }
    }

    private fun evaluateSegmentSpan(p0: RawPoint, p1: RawPoint, x: Float): Float? {
      val x0 = p0.seconds
      val y0 = p0.height
      val x1 = p1.seconds
      val y1 = p1.height
      val cx = p1.controlSeconds
      val cy = p1.controlHeight
      if (cx != null && cy != null) {
        val minX = minOf(x0, cx, x1)
        val maxX = maxOf(x0, cx, x1)
        if (x < minX || x > maxX) return null
        if (maxX <= minX) return maxOf(y0, y1)
        val t = solveQuadBezierT(x0, cx, x1, x)
        val mt = 1f - t
        return mt * mt * y0 + 2f * mt * t * cy + t * t * y1
      }
      if (x1 <= x0 || x < x0 || x > x1) return null
      val t = (x - x0) / (x1 - x0)
      return y0 + (y1 - y0) * t
    }

    private fun solveQuadBezierT(x0: Float, cx: Float, x1: Float, targetX: Float): Float {
      var low = 0f
      var high = 1f
      val increasing = x1 >= x0
      repeat(20) {
        val mid = (low + high) * 0.5f
        val mt = 1f - mid
        val valX = mt * mt * x0 + 2f * mt * mid * cx + mid * mid * x1
        if ((increasing && valX < targetX) || (!increasing && valX > targetX)) {
          low = mid
        } else {
          high = mid
        }
      }
      return (low + high) * 0.5f
    }
  }

  /** Input for the model. Independent of Room entities so the model is testable. */
  data class IngestionInput(
      val substanceName: String,
      val route: AdministrationRoute,
      val time: Instant,
      val color: AdaptiveColor,
      val endTime: Instant? = null,
      val height: Float = 1f,
      val horizontalWeight: Float = 0.5f,
  )

  private data class GroupKey(val substanceName: String, val route: AdministrationRoute)

  private data class RawGroup(
      val color: AdaptiveColor,
      val rawCurve: foo.pilz.freaklog.ui.graph.scene.builders.RawTimelineCurve,
      val rawTimeRanges: List<foo.pilz.freaklog.ui.graph.scene.builders.RawTimeRange>,
  )

  private data class ResolvedIngestion(
      val input: IngestionInput,
      val shape: TimelineShape,
      val rangeSeconds: Float,
      val endOffsetSeconds: Float?,
  )
}

/**
 * The current phase of a single ingestion, as resolved by
 * [WidgetTimelineModel.Companion.resolveIngestionPhase]. This is the single source of truth shared
 * between the graph model and the widget text lines.
 */
sealed class IngestionPhase {
  /** Ingestion is in the future. */
  data object NotStarted : IngestionPhase()

  /** In onset phase; [peakInSeconds] until the peak starts. */
  data class Onset(val peakInSeconds: Float) : IngestionPhase()

  /** In comeup phase; [peakInSeconds] until the peak starts. */
  data class Comeup(val peakInSeconds: Float) : IngestionPhase()

  /** Currently at peak; [remainingSeconds] until peak ends. */
  data class Peak(val remainingSeconds: Float) : IngestionPhase()

  /** In offset / come-down; [remainingSeconds] may be negative once past predicted end. */
  data class Offset(val remainingSeconds: Float) : IngestionPhase()

  /**
   * Partial/total-only substance with real duration data: nominally active according to its total
   * duration + grace window. [remainingSeconds] may be negative once past predicted end.
   */
  data class Active(val remainingSeconds: Float) : IngestionPhase()

  /**
   * Substance has no duration data at all — listed while recent without any fake countdown or
   * fabricated curve.
   */
  data object UnknownDuration : IngestionPhase()

  /** Effect ended and grace period elapsed — ingestion should be hidden. */
  data object Finished : IngestionPhase()
}
