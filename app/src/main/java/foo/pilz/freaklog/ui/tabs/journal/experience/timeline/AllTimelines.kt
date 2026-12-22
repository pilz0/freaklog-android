package foo.pilz.freaklog.ui.tabs.journal.experience.timeline

import android.graphics.Paint
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import foo.pilz.freaklog.data.room.experiences.entities.ShulginRatingOption
import foo.pilz.freaklog.ui.graph.paint.compileComposeScene
import foo.pilz.freaklog.ui.graph.paint.drawCompiledScene
import foo.pilz.freaklog.ui.graph.scene.GraphPrimitive
import foo.pilz.freaklog.ui.graph.scene.MarkerRole
import foo.pilz.freaklog.ui.graph.scene.Vec2
import foo.pilz.freaklog.ui.graph.scene.builders.buildAxisLabels
import foo.pilz.freaklog.ui.graph.scene.builders.buildTimelineScene
import foo.pilz.freaklog.ui.graph.style.GraphStyle
import foo.pilz.freaklog.ui.graph.style.LocalGraphStyle
import foo.pilz.freaklog.ui.tabs.journal.experience.components.TimeDisplayOption
import foo.pilz.freaklog.ui.tabs.journal.experience.components.getDurationText
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.getShortTimeText
import foo.pilz.freaklog.ui.utils.rememberHaptic
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

private val RATING_LINES: Map<ShulginRatingOption, List<String>> =
    ShulginRatingOption.entries.associateWith { it.verticalSign.split("\n") }

private class CachedBpTick(
    val tick: Int,
    val layoutResult: TextLayoutResult,
)

private class PositionedBpTick(
    val y: Float,
    val layoutResult: TextLayoutResult,
)

private class CompiledPolylineSeries(
    val color: Color,
    val path: Path?,
    val dots: List<Offset>,
)

private class CompiledSleepBand(
    val color: Color,
    val path: Path,
)

private class CompiledNoteMarker(
    val x: Float,
    val color: Color,
)

private class CompiledRatingMarker(
    val x: Float,
    val rating: ShulginRatingOption,
)

private class DragLabelCache(
    var text: String = "",
    var layout: TextLayoutResult? = null,
)

private class VitalSeriesWithGap(
    val series: VitalSeries,
    val maxGapSeconds: Long,
)

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun AllTimelines(
    model: AllTimelinesModel,
    isShowingCurrentTime: Boolean,
    timeDisplayOption: TimeDisplayOption,
    modifier: Modifier = Modifier,
    heartRateSamples: List<HeartRateSample> = emptyList(),
    sleepSamples: List<SleepSessionSample> = emptyList(),
    showSleepStages: Boolean = false,
    bloodPressureReadings: List<BloodPressureReading> = emptyList(),
    vitalSeries: List<VitalSeries> = emptyList(),
) {
  val isDarkTheme = isSystemInDarkTheme()
  val density = LocalDensity.current
  val graphStyle = LocalGraphStyle.current

  val onSurfaceColor = MaterialTheme.colorScheme.onSurface
  val surfaceColor = MaterialTheme.colorScheme.surface
  val cardColor = MaterialTheme.colorScheme.surfaceContainerLow

  val axisLabelSize = MaterialTheme.typography.labelMedium.fontSize
  val axisLabelTextPaint =
      remember(density, graphStyle.axisLabelColor, axisLabelSize) {
        Paint().apply {
          color = graphStyle.axisLabelColor.toArgb()
          textAlign = Paint.Align.CENTER
          textSize = density.run { axisLabelSize.toPx() }
        }
      }

  val dragTimeTextSize = MaterialTheme.typography.titleMedium
  val dragLabelStyle =
      remember(dragTimeTextSize, surfaceColor) {
        dragTimeTextSize.copy(color = surfaceColor, fontSize = 16.sp)
      }
  val textMeasurer = rememberTextMeasurer()
  val dragLabelCache = remember(dragLabelStyle, textMeasurer) { DragLabelCache() }

  val ratingSize = MaterialTheme.typography.labelLarge.fontSize
  val ratingTextPaint =
      remember(density, onSurfaceColor, ratingSize) {
        Paint().apply {
          color = onSurfaceColor.toArgb()
          textAlign = Paint.Align.CENTER
          textSize = density.run { ratingSize.toPx() }
        }
      }

  val currentTimeState = remember { mutableStateOf(Instant.now()) }
  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(isShowingCurrentTime, model.startTime, model.widthInSeconds, lifecycleOwner) {
    if (!isShowingCurrentTime) return@LaunchedEffect
    val initialNow = Instant.now()
    currentTimeState.value = initialNow
    if (!model.isOngoingAt(initialNow)) return@LaunchedEffect
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        val now = Instant.now()
        currentTimeState.value = now
        if (!model.isOngoingAt(now)) break
        delay(5000L.milliseconds)
      }
    }
  }

  val dragPointState = remember { mutableStateOf<Offset?>(null) }
  val verticalDistanceFromFinger = remember(density) { density.run { 60.dp.toPx() } }

  val scene =
      remember(model, graphStyle, isDarkTheme) {
        buildTimelineScene(model.timelineGroups(isDarkTheme), model.widthInSeconds, graphStyle)
      }

  val heartRateMaxGap = remember(heartRateSamples) { maxHeartRateGapSeconds(heartRateSamples) }
  val vitalSeriesWithGaps =
      remember(vitalSeries) {
        vitalSeries.map { series -> VitalSeriesWithGap(series, maxGapSeconds(series.samples)) }
      }

  val heartRatePolylines =
      remember(heartRateSamples, model.startTime, model.widthInSeconds) {
        buildHeartRatePolylines(heartRateSamples, model.startTime, model.widthInSeconds)
      }

  val vitalPolylines =
      remember(vitalSeries, model.startTime, model.widthInSeconds) {
        vitalSeries.map { series ->
          series.kind.color to
              buildVitalPolylines(
                  series.samples,
                  model.startTime,
                  model.widthInSeconds,
                  series.kind.minDeviation,
              )
        }
      }

  val bloodPressurePolylines =
      remember(bloodPressureReadings, model.startTime, model.widthInSeconds) {
        buildBloodPressurePolylines(bloodPressureReadings, model.startTime, model.widthInSeconds)
      }

  val sleepLines =
      remember(sleepSamples, model.startTime, model.widthInSeconds, showSleepStages) {
        SleepHealthConnect.buildGraphShapes(
            sleepSamples,
            model.startTime,
            model.widthInSeconds,
            withSleepStages = showSleepStages,
        )
      }

  val flattenedSleepStages =
      remember(sleepSamples) { SleepHealthConnect.flattenSleepSessions(sleepSamples) }

  // Density- and style-only values hoisted out of drawWithCache so zoom slider drags skip reallocs.
  val labelsHeightPx = remember(density, axisLabelSize) { density.run { axisLabelSize.toPx() } }
  val strokeWidthPx = remember(density) { density.run { 2.dp.toPx() } }
  val insetBottomPx = labelsHeightPx + strokeWidthPx
  val vitalStroke =
      remember(density) {
        Stroke(
            width = density.run { 1.5.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
      }
  val vitalDotRadiusPx = remember(density) { density.run { 2.dp.toPx() } }
  val bpOutlineStroke =
      remember(density) {
        Stroke(
            width = density.run { 1.5.dp.toPx() + 2.dp.toPx() },
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
      }
  val bpDotOuterRadiusPx = remember(density) { density.run { 3.dp.toPx() } }
  val bpDotInnerRadiusPx = remember(density) { density.run { 2.dp.toPx() } }
  val bpTickColor = remember(onSurfaceColor) { onSurfaceColor.copy(alpha = 0.4f) }
  val bpTickLengthPx = remember(density) { density.run { 6.dp.toPx() } }
  val bpTickStrokeWidthPx = remember(density) { density.run { 1.dp.toPx() } }
  val bpLabelPaddingPx = remember(density) { density.run { 8.dp.toPx() } }
  val markerStrokeWidthPx =
      remember(density, graphStyle.markerStrokeWidth) {
        density.run { graphStyle.markerStrokeWidth.toPx() }
      }
  val timedNoteDash =
      remember(strokeWidthPx) {
        PathEffect.dashPathEffect(floatArrayOf(strokeWidthPx * 2, strokeWidthPx * 2))
      }
  val sleepLineHeightPx = remember(density) { density.run { SLEEP_GRAPH_LINE_HEIGHT.dp.toPx() } }
  val sleepLineMarginBottomPx =
      remember(density) { density.run { SLEEP_GRAPH_LINE_MARGIN_BOTTOM.dp.toPx() } }
  val sleepLineRounding =
      remember(density) {
        val r = density.run { SLEEP_GRAPH_LINE_ROUNDING.dp.toPx() }
        CornerRadius(r, r)
      }
  val bpTickStyle =
      remember(graphStyle.axisLabelColor) {
        TextStyle(fontSize = 9.sp, color = graphStyle.axisLabelColor)
      }
  val measuredBpTicks =
      remember(bloodPressurePolylines, bpTickStyle, textMeasurer) {
        if (bloodPressurePolylines.hasScale) {
          roundBloodPressureTicks(
                  bloodPressurePolylines.minPressure,
                  bloodPressurePolylines.maxPressure,
              )
              .map { tick ->
                CachedBpTick(
                    tick = tick,
                    layoutResult = textMeasurer.measure(tick.toString(), style = bpTickStyle),
                )
              }
        } else {
          emptyList()
        }
      }

  // Haptic feedback for satisfying timeline scrubbing
  val performHaptic = rememberHaptic()
  val latestPerformHaptic = androidx.compose.runtime.rememberUpdatedState(performHaptic)
  val lastHapticX = remember { mutableFloatStateOf(0f) }
  val hapticThreshold = 15f

  Box(
      modifier =
          modifier
              .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                      latestPerformHaptic.value(HapticType.HEAVY_CLICK)
                      lastHapticX.floatValue = startOffset.x
                    },
                    onHorizontalDrag = { change, _ ->
                      change.consume()
                      dragPointState.value = change.position
                      if (abs(change.position.x - lastHapticX.floatValue) >= hapticThreshold) {
                        latestPerformHaptic.value(HapticType.TIMELINE_SCRUB)
                        lastHapticX.floatValue = change.position.x
                      }
                    },
                    onDragEnd = {
                      dragPointState.value = null
                      latestPerformHaptic.value(HapticType.CLICK)
                    },
                    onDragCancel = { dragPointState.value = null },
                )
              }
              .drawWithCache {
                val canvasWithLabelsHeight = size.height
                val canvasWidth = size.width
                val pixelsPerSec =
                    if (model.widthInSeconds > 0f) canvasWidth / model.widthInSeconds else 0f
                val canvasHeightWithVerticalLine =
                    (canvasWithLabelsHeight - insetBottomPx).coerceAtLeast(0f)

                val compiledScene =
                    compileComposeScene(
                        scene = scene,
                        style = graphStyle,
                        density = this,
                        width = canvasWidth,
                        height = canvasHeightWithVerticalLine,
                        textMeasurer = textMeasurer,
                    )
                val axisLabels =
                    buildAxisLabels(
                        startTime = model.startTime,
                        widthInSeconds = model.widthInSeconds,
                        canvasWidthPx = canvasWidth,
                    )
                val compiledHr =
                    compilePolylineSeries(
                        polylines = heartRatePolylines,
                        color = graphStyle.heartRateColor,
                        canvasWidth = canvasWidth,
                        plotHeight = canvasHeightWithVerticalLine,
                    )
                val compiledVitals = vitalPolylines.map { (color, polylines) ->
                  compilePolylineSeries(
                      polylines = polylines,
                      color = color,
                      canvasWidth = canvasWidth,
                      plotHeight = canvasHeightWithVerticalLine,
                  )
                }
                val compiledBpDiastolic =
                    compileSinglePolyline(
                        points = bloodPressurePolylines.diastolic,
                        color = graphStyle.bloodPressureDiastolicColor,
                        canvasWidth = canvasWidth,
                        plotHeight = canvasHeightWithVerticalLine,
                    )
                val compiledBpSystolic =
                    compileSinglePolyline(
                        points = bloodPressurePolylines.systolic,
                        color = graphStyle.bloodPressureSystolicColor,
                        canvasWidth = canvasWidth,
                        plotHeight = canvasHeightWithVerticalLine,
                    )
                val positionedBpTicks = measuredBpTicks.map { cached ->
                  val y =
                      bloodPressureYFraction(
                          cached.tick.toDouble(),
                          bloodPressurePolylines.minPressure,
                          bloodPressurePolylines.maxPressure,
                      ) * canvasHeightWithVerticalLine
                  PositionedBpTick(y = y, layoutResult = cached.layoutResult)
                }
                val sleepLinePos =
                    canvasWithLabelsHeight -
                        labelsHeightPx -
                        sleepLineMarginBottomPx -
                        sleepLineHeightPx
                val sleepZeroRounding = CornerRadius(0f, 0f)
                val compiledSleep =
                    if (sleepLines.isEmpty()) {
                      emptyList()
                    } else {
                      sleepLines
                          .groupBy { it.color }
                          .map { (color, lines) ->
                            val path = Path()
                            lines.forEach { line ->
                              path.addRoundRect(
                                  RoundRect(
                                      rect =
                                          Rect(
                                              offset = Offset(line.x1 * canvasWidth, sleepLinePos),
                                              size =
                                                  Size(
                                                      (line.x2 - line.x1) * canvasWidth,
                                                      sleepLineHeightPx,
                                                  ),
                                          ),
                                      topLeft =
                                          if (line.roundLeft) sleepLineRounding
                                          else sleepZeroRounding,
                                      bottomLeft =
                                          if (line.roundLeft) sleepLineRounding
                                          else sleepZeroRounding,
                                      topRight =
                                          if (line.roundRight) sleepLineRounding
                                          else sleepZeroRounding,
                                      bottomRight =
                                          if (line.roundRight) sleepLineRounding
                                          else sleepZeroRounding,
                                  )
                              )
                            }
                            CompiledSleepBand(color = color, path = path)
                          }
                    }
                val compiledRatings =
                    model.dataForRatings.map { data ->
                      CompiledRatingMarker(
                          x = Duration.between(model.startTime, data.time).seconds * pixelsPerSec,
                          rating = data.option,
                      )
                    }
                val compiledNotes =
                    model.timedNotes.map { note ->
                      CompiledNoteMarker(
                          x = Duration.between(model.startTime, note.time).seconds * pixelsPerSec,
                          color = note.color.getComposeColor(isDarkTheme),
                      )
                    }

                onDrawBehind {
                  inset(left = 0f, top = 0f, right = 0f, bottom = insetBottomPx) {
                    drawCompiledPolylineSeries(compiledHr, vitalStroke, vitalDotRadiusPx)
                    compiledVitals.forEach { series ->
                      drawCompiledPolylineSeries(series, vitalStroke, vitalDotRadiusPx)
                    }

                    drawCompiledScene(compiledScene)

                    drawCompiledBloodPressure(
                        series = compiledBpDiastolic,
                        outlineColor = cardColor,
                        stroke = vitalStroke,
                        outlineStroke = bpOutlineStroke,
                        outerDotRadius = bpDotOuterRadiusPx,
                        innerDotRadius = bpDotInnerRadiusPx,
                    )
                    drawCompiledBloodPressure(
                        series = compiledBpSystolic,
                        outlineColor = cardColor,
                        stroke = vitalStroke,
                        outlineStroke = bpOutlineStroke,
                        outerDotRadius = bpDotOuterRadiusPx,
                        innerDotRadius = bpDotInnerRadiusPx,
                    )
                    positionedBpTicks.forEach { tick ->
                      drawLine(
                          color = bpTickColor,
                          start = Offset(0f, tick.y),
                          end = Offset(bpTickLengthPx, tick.y),
                          strokeWidth = bpTickStrokeWidthPx,
                      )
                      drawText(
                          textLayoutResult = tick.layoutResult,
                          topLeft =
                              Offset(
                                  bpLabelPaddingPx,
                                  tick.y - tick.layoutResult.size.height / 2f,
                              ),
                      )
                    }

                    compiledSleep.forEach { band ->
                      drawPath(path = band.path, color = band.color, alpha = 0.9f)
                    }

                    compiledRatings.forEach { marker ->
                      drawRatingAtX(
                          timeStartX = marker.x,
                          canvasHeightOuter = canvasHeightWithVerticalLine,
                          rating = marker.rating,
                          textPaint = ratingTextPaint,
                          strokeWidth = strokeWidthPx,
                      )
                    }

                    compiledNotes.forEach { note ->
                      drawLine(
                          color = note.color,
                          start = Offset(x = note.x, y = 0f),
                          end = Offset(x = note.x, y = canvasHeightWithVerticalLine),
                          strokeWidth = strokeWidthPx,
                          cap = StrokeCap.Round,
                          pathEffect = timedNoteDash,
                      )
                    }
                  }

                  drawContext.canvas.nativeCanvas.apply {
                    axisLabels.forEach { axisLabel ->
                      drawText(
                          axisLabel.label,
                          axisLabel.xFraction * canvasWidth,
                          canvasWithLabelsHeight,
                          axisLabelTextPaint,
                      )
                    }
                  }
                }
              }
  ) {
    // Isolate frequently changing current-time marker and drag crosshair so 5s ticks and
    // 60-120fps scrubs never redraw the compiled curves, vitals, BP, sleep, or axis labels.
    Spacer(
        modifier =
            Modifier.matchParentSize().drawBehind {
              inset(left = 0f, top = 0f, right = 0f, bottom = insetBottomPx) {
                val plotHeight = size.height
                val canvasWidth = size.width
                val marker =
                    currentTimeMarker(
                        model,
                        currentTimeState.value,
                        isShowingCurrentTime,
                        graphStyle,
                    )
                if (marker != null) {
                  val markerX = marker.xFraction * canvasWidth
                  drawLine(
                      color = Color(marker.color),
                      start = Offset(markerX, plotHeight),
                      end = Offset(markerX, 0f),
                      strokeWidth = markerStrokeWidthPx,
                      cap = StrokeCap.Round,
                  )
                }

                dragPointState.value?.let { dragPoint ->
                  val pixelsPerSec =
                      if (model.widthInSeconds > 0f) canvasWidth / model.widthInSeconds else 0f
                  drawDragPointLineAndTimeLabel(
                      dragPoint = dragPoint,
                      canvasWidth = canvasWidth,
                      canvasHeightWithVerticalLine = plotHeight,
                      pixelsPerSec = pixelsPerSec,
                      model = model,
                      dragPointToTextVerticalDistance = verticalDistanceFromFinger,
                      textMeasurer = textMeasurer,
                      labelStyle = dragLabelStyle,
                      labelCache = dragLabelCache,
                      timeDisplayOption = timeDisplayOption,
                      lineColor = onSurfaceColor,
                      backgroundColor = onSurfaceColor,
                      heartRateSamples = heartRateSamples,
                      heartRateMaxGapSeconds = heartRateMaxGap,
                      flattenedSleepStages = flattenedSleepStages,
                      showSleepStages = showSleepStages,
                      vitalSeriesWithGaps = vitalSeriesWithGaps,
                  )
                }
              }
            }
    )
  }
}

private fun compilePolylineSeries(
    polylines: List<List<Vec2>>,
    color: Color,
    canvasWidth: Float,
    plotHeight: Float,
): CompiledPolylineSeries {
  var path: Path? = null
  var dots: MutableList<Offset>? = null
  polylines.forEach { polyline ->
    when (polyline.size) {
      0 -> Unit
      1 -> {
        val point = polyline.first()
        val target = dots ?: mutableListOf<Offset>().also { dots = it }
        target += Offset(point.x * canvasWidth, point.y * plotHeight)
      }
      else -> {
        val target = path ?: Path().also { path = it }
        polyline.forEachIndexed { index, point ->
          val x = point.x * canvasWidth
          val y = point.y * plotHeight
          if (index == 0) target.moveTo(x, y) else target.lineTo(x, y)
        }
      }
    }
  }
  return CompiledPolylineSeries(color = color, path = path, dots = dots ?: emptyList())
}

private fun compileSinglePolyline(
    points: List<Vec2>,
    color: Color,
    canvasWidth: Float,
    plotHeight: Float,
): CompiledPolylineSeries =
    if (points.isEmpty()) {
      CompiledPolylineSeries(color = color, path = null, dots = emptyList())
    } else {
      compilePolylineSeries(
          polylines = listOf(points),
          color = color,
          canvasWidth = canvasWidth,
          plotHeight = plotHeight,
      )
    }

/** Thin lines for heart rate and the other vitals; an isolated sample becomes a dot. */
private fun DrawScope.drawCompiledPolylineSeries(
    series: CompiledPolylineSeries,
    stroke: Stroke,
    dotRadius: Float,
) {
  series.path?.let { drawPath(path = it, color = series.color, style = stroke) }
  series.dots.forEach { center ->
    drawCircle(color = series.color, radius = dotRadius, center = center)
  }
}

private fun roundBloodPressureTicks(min: Double, max: Double): List<Int> {
  if (!min.isFinite() || !max.isFinite() || max <= min) return emptyList()
  val first = min.roundToInt().toLong()
  return (0 until 32).mapNotNull { index ->
    val value = first + index * 25L
    value.takeIf { it <= max && it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
  }
}

@Suppress("LongParameterList")
private fun DrawScope.drawCompiledBloodPressure(
    series: CompiledPolylineSeries,
    outlineColor: Color,
    stroke: Stroke,
    outlineStroke: Stroke,
    outerDotRadius: Float,
    innerDotRadius: Float,
) {
  series.path?.let { path ->
    drawPath(path = path, color = outlineColor, style = outlineStroke)
    drawPath(path = path, color = series.color, style = stroke)
  }
  series.dots.forEach { center ->
    drawCircle(color = outlineColor, radius = outerDotRadius, center = center)
    drawCircle(color = series.color, radius = innerDotRadius, center = center)
  }
}

private fun currentTimeMarker(
    model: AllTimelinesModel,
    currentTime: Instant,
    isShowingCurrentTime: Boolean,
    style: GraphStyle,
): GraphPrimitive.VerticalMarker? {
  if (!isShowingCurrentTime || model.widthInSeconds <= 0f) return null
  val endTime = model.startTime.plusSeconds(model.widthInSeconds.toLong())
  if (currentTime.isBefore(model.startTime) || currentTime.isAfter(endTime)) return null
  val seconds = Duration.between(model.startTime, currentTime).seconds.toFloat()
  return GraphPrimitive.VerticalMarker(
      xFraction = seconds / model.widthInSeconds,
      color = style.currentTimeColor.toArgb(),
      role = MarkerRole.CurrentTime,
  )
}

@Suppress("LongParameterList")
private fun DrawScope.drawDragPointLineAndTimeLabel(
    dragPoint: Offset,
    canvasWidth: Float,
    canvasHeightWithVerticalLine: Float,
    pixelsPerSec: Float,
    model: AllTimelinesModel,
    dragPointToTextVerticalDistance: Float,
    textMeasurer: TextMeasurer,
    labelStyle: TextStyle,
    labelCache: DragLabelCache,
    timeDisplayOption: TimeDisplayOption,
    lineColor: Color,
    backgroundColor: Color,
    heartRateSamples: List<HeartRateSample>,
    heartRateMaxGapSeconds: Long,
    flattenedSleepStages: List<SleepStageSample>,
    showSleepStages: Boolean,
    vitalSeriesWithGaps: List<VitalSeriesWithGap>,
) {
  val horizontallyLimitedDragPoint =
      Offset(
          x = dragPoint.x.coerceIn(0f, canvasWidth),
          y = dragPoint.y,
      )

  drawVerticalDragLine(
      lineColor,
      horizontallyLimitedDragPoint,
      canvasHeightWithVerticalLine,
  )

  drawDragTimeLabelWithBackground(
      horizontallyLimitedDragPoint = horizontallyLimitedDragPoint,
      pixelsPerSec = pixelsPerSec,
      model = model,
      dragPointToTextVerticalDistance = dragPointToTextVerticalDistance,
      textMeasurer = textMeasurer,
      canvasWidth = canvasWidth,
      canvasHeightWithVerticalLine = canvasHeightWithVerticalLine,
      backgroundColor = backgroundColor,
      labelStyle = labelStyle,
      labelCache = labelCache,
      timeDisplayOption = timeDisplayOption,
      heartRateSamples = heartRateSamples,
      heartRateMaxGapSeconds = heartRateMaxGapSeconds,
      flattenedSleepStages = flattenedSleepStages,
      showSleepStages = showSleepStages,
      vitalSeriesWithGaps = vitalSeriesWithGaps,
  )
}

@Suppress("LongParameterList")
private fun buildDragTimeLabel(
    model: AllTimelinesModel,
    timeAtDragPoint: Instant,
    timeDisplayOption: TimeDisplayOption,
    heartRateSamples: List<HeartRateSample>,
    heartRateMaxGapSeconds: Long,
    flattenedSleepStages: List<SleepStageSample>,
    showSleepStages: Boolean,
    vitalSeriesWithGaps: List<VitalSeriesWithGap>,
): String {
  val timeOnlyLabel =
      when (timeDisplayOption) {
        TimeDisplayOption.RELATIVE_TO_NOW -> {
          val now = Instant.now()
          if (timeAtDragPoint < now) {
            getDurationText(fromInstant = timeAtDragPoint, toInstant = now) + " ago"
          } else {
            "in " + getDurationText(fromInstant = timeAtDragPoint, toInstant = now)
          }
        }
        TimeDisplayOption.RELATIVE_TO_START ->
            getDurationText(fromInstant = model.startTime, toInstant = timeAtDragPoint) + " in"
        TimeDisplayOption.TIME_BETWEEN,
        TimeDisplayOption.REGULAR -> timeAtDragPoint.getShortTimeText()
      }
  val bpmAtDragPoint = nearestBpm(heartRateSamples, timeAtDragPoint, heartRateMaxGapSeconds)
  val timeLabel =
      if (bpmAtDragPoint != null) "$timeOnlyLabel, $bpmAtDragPoint bpm" else timeOnlyLabel
  val sleepStageAtDragPoint =
      SleepHealthConnect.sleepStateAt(
          flattenedSleepStages,
          timeAtDragPoint,
          withSleepStages = showSleepStages,
      )
  val vitalsLabel =
      vitalSeriesWithGaps
          .mapNotNull { entry ->
            nearestVitalValue(entry.series.samples, timeAtDragPoint, entry.maxGapSeconds)
                ?.let(entry.series.kind::format)
          }
          .joinToString(" · ")
          .ifEmpty { null }
  return listOfNotNull(
          listOfNotNull(timeLabel, sleepStageAtDragPoint?.stage?.displayText).joinToString(" · "),
          vitalsLabel,
      )
      .joinToString("\n")
}

@Suppress("LongParameterList")
private fun DrawScope.drawDragTimeLabelWithBackground(
    horizontallyLimitedDragPoint: Offset,
    pixelsPerSec: Float,
    model: AllTimelinesModel,
    dragPointToTextVerticalDistance: Float,
    textMeasurer: TextMeasurer,
    canvasWidth: Float,
    canvasHeightWithVerticalLine: Float,
    backgroundColor: Color,
    labelStyle: TextStyle,
    labelCache: DragLabelCache,
    timeDisplayOption: TimeDisplayOption,
    heartRateSamples: List<HeartRateSample>,
    heartRateMaxGapSeconds: Long,
    flattenedSleepStages: List<SleepStageSample>,
    showSleepStages: Boolean,
    vitalSeriesWithGaps: List<VitalSeriesWithGap>,
) {
  if (pixelsPerSec <= 0f) return
  val secondsAtDragPoint = horizontallyLimitedDragPoint.x / pixelsPerSec
  val timeAtDragPoint = model.startTime.plusSeconds(secondsAtDragPoint.toLong())
  val textHeight = max(0f, horizontallyLimitedDragPoint.y - dragPointToTextVerticalDistance)

  val fullLabel =
      buildDragTimeLabel(
          model = model,
          timeAtDragPoint = timeAtDragPoint,
          timeDisplayOption = timeDisplayOption,
          heartRateSamples = heartRateSamples,
          heartRateMaxGapSeconds = heartRateMaxGapSeconds,
          flattenedSleepStages = flattenedSleepStages,
          showSleepStages = showSleepStages,
          vitalSeriesWithGaps = vitalSeriesWithGaps,
      )

  val measuredText =
      (if (fullLabel == labelCache.text) labelCache.layout else null)
          ?: textMeasurer.measure(fullLabel, style = labelStyle).also {
            labelCache.text = fullLabel
            labelCache.layout = it
          }
  val textSize = measuredText.size
  val padding = 12.dp.toPx()
  val rectSize =
      textSize.toSize().let {
        it.copy(width = it.width + padding * 2, height = it.height + padding * 1.5f)
      }

  val rectTopLeft =
      Offset(
          x =
              (horizontallyLimitedDragPoint.x - rectSize.width / 2).coerceIn(
                  0f,
                  max(0f, canvasWidth - rectSize.width),
              ),
          y =
              (textHeight - rectSize.height / 2).coerceIn(
                  0f,
                  max(0f, canvasHeightWithVerticalLine - rectSize.height),
              ),
      )

  val cornerRadius = 12.dp.toPx()
  drawRoundRect(
      color = backgroundColor,
      size = rectSize,
      topLeft = rectTopLeft,
      cornerRadius = CornerRadius(x = cornerRadius, y = cornerRadius),
  )

  drawText(
      textLayoutResult = measuredText,
      topLeft =
          Offset(
              x = rectTopLeft.x + (rectSize.width - textSize.width) / 2,
              y = rectTopLeft.y + (rectSize.height - textSize.height) / 2,
          ),
  )
}

private fun DrawScope.drawVerticalDragLine(
    dragLineColor: Color,
    horizontallyLimitedDragPoint: Offset,
    canvasHeightWithVerticalLine: Float,
) {
  drawLine(
      color = dragLineColor,
      start = Offset(x = horizontallyLimitedDragPoint.x, y = canvasHeightWithVerticalLine),
      end = Offset(x = horizontallyLimitedDragPoint.x, y = 0f),
      strokeWidth = 3.dp.toPx(),
      cap = StrokeCap.Round,
  )
}

fun DrawScope.drawRating(
    startTime: Instant,
    ratingTime: Instant,
    pixelsPerSec: Float,
    canvasHeightOuter: Float,
    rating: ShulginRatingOption,
    textPaint: Paint,
    strokeWidth: Float = 2.dp.toPx(),
) {
  val timeStartInSec = Duration.between(startTime, ratingTime).seconds
  val timeStartX = timeStartInSec * pixelsPerSec
  drawRatingAtX(
      timeStartX = timeStartX,
      canvasHeightOuter = canvasHeightOuter,
      rating = rating,
      textPaint = textPaint,
      strokeWidth = strokeWidth,
  )
}

private fun DrawScope.drawRatingAtX(
    timeStartX: Float,
    canvasHeightOuter: Float,
    rating: ShulginRatingOption,
    textPaint: Paint,
    strokeWidth: Float,
) {
  val lineHeight = textPaint.textSize
  val lines = RATING_LINES[rating] ?: rating.verticalSign.split("\n")
  val signHeight = lines.size * lineHeight
  val verticalLineHeight = (canvasHeightOuter - 2 * lineHeight - signHeight) / 2

  drawLine(
      color = Color.Gray,
      start = Offset(x = timeStartX, y = 0f),
      end = Offset(x = timeStartX, y = verticalLineHeight),
      strokeWidth = strokeWidth,
      cap = StrokeCap.Round,
  )

  var y = verticalLineHeight + 1.5f * lineHeight
  drawContext.canvas.nativeCanvas.apply {
    for (line in lines) {
      drawText(line, timeStartX, y, textPaint)
      y += lineHeight
    }
  }

  drawLine(
      color = Color.Gray,
      start = Offset(x = timeStartX, y = y),
      end = Offset(x = timeStartX, y = canvasHeightOuter),
      strokeWidth = strokeWidth,
      cap = StrokeCap.Round,
  )
}

fun DrawScope.drawTimedNote(
    startTime: Instant,
    noteTime: Instant,
    pixelsPerSec: Float,
    canvasHeightOuter: Float,
    color: Color,
    strokeWidth: Float = 2.dp.toPx(),
    pathEffect: PathEffect =
        PathEffect.dashPathEffect(floatArrayOf(strokeWidth * 2, strokeWidth * 2)),
) {
  val timeStartInSec = Duration.between(startTime, noteTime).seconds
  val timeStartX = timeStartInSec * pixelsPerSec

  drawLine(
      color = color,
      start = Offset(x = timeStartX, y = 0f),
      end = Offset(x = timeStartX, y = canvasHeightOuter),
      strokeWidth = strokeWidth,
      cap = StrokeCap.Round,
      pathEffect = pathEffect,
  )
}
