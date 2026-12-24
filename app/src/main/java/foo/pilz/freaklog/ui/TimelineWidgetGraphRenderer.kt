/*
 * Copyright (c) 2026.
 * This file is part of FreakLog.
 *
 * FreakLog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposePathEffect
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import foo.pilz.freaklog.ui.graph.scene.builders.CurveSegment
import foo.pilz.freaklog.ui.graph.scene.builders.buildAxisLabels
import foo.pilz.freaklog.ui.theme.md_theme_dark_primary
import foo.pilz.freaklog.ui.theme.md_theme_light_primary
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Renders [WidgetTimelineModel] to a crisp PNG bitmap suitable for Glance RemoteViews.
 *
 * Bitmap dimensions (`800×228`, ARGB_8888 ≈ 730 KB) leave healthy headroom under Android's 1 MB
 * Binder IPC limit while delivering sharper curves, Bezier support, vertical gradient fills, a
 * curve intersection dot on the `"now"` line, and edge-clamped non-overlapping axis labels.
 */
internal object TimelineWidgetGraphRenderer {
  const val WIDTH_PX = 800
  const val HEIGHT_PX = 228
  private const val PEAK_HEIGHT_FRACTION = 0.86f
  private const val STROKE_WIDTH = 4f
  private const val CORNER_PATH_EFFECT_RADIUS = 14f
  private const val DASH_LENGTH = 12f
  private const val DASH_GAP = 10f
  private const val INGESTION_DOT_RADIUS = 5f
  private const val NOW_DOT_OUTER_RADIUS = 6f
  private const val NOW_DOT_INNER_RADIUS = 4f
  private const val NOW_CAP_RADIUS = 3.5f
  private const val TIME_RANGE_BAND_HEIGHT = 4f
  private const val GRADIENT_TOP_ALPHA = 78
  private const val GRADIENT_BOTTOM_ALPHA = 10
  private const val LABEL_TEXT_SIZE = 20f
  private const val LABEL_MIN_GAP_PX = 8f

  fun render(
      context: Context,
      model: WidgetTimelineModel,
      appWidgetId: Int,
      isDarkMode: Boolean,
  ): String? {
    if (!model.hasContent) return null
    val layout =
        TimelineGraphLayout(
            width = WIDTH_PX,
            height = HEIGHT_PX,
            widthInSeconds = model.widthInSeconds,
        )
    if (
        !TimelineGraphGeometry.canRender(
            layout.widthInSeconds,
            layout.graphWidth,
            layout.graphHeight,
        )
    ) {
      return null
    }
    val hourTicks = computeHourTicks(layout, model)
    val bitmap = createBitmap(WIDTH_PX, HEIGHT_PX)
    val canvas = Canvas(bitmap)
    drawGrid(canvas, layout, hourTicks, isDarkMode)
    drawCurvesAndBands(canvas, layout, model, isDarkMode)
    drawIngestionDots(canvas, layout, model, isDarkMode)
    drawNowIndicator(canvas, layout, model, isDarkMode)
    drawAxisLabels(canvas, layout, model, hourTicks, isDarkMode)
    return writeBitmapToCache(context, bitmap, appWidgetId)
  }

  private fun computeHourTicks(
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
  ): List<HourTick> =
      buildAxisLabels(
              startTime = model.windowStart,
              widthInSeconds = layout.widthInSeconds,
              canvasWidthPx = layout.graphWidth,
          )
          .map { HourTick(layout.graphLeft + it.xFraction * layout.graphWidth, it.label) }

  private fun drawGrid(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      hourTicks: List<HourTick>,
      isDarkMode: Boolean,
  ) {
    val accent = if (isDarkMode) md_theme_dark_primary.toArgb() else md_theme_light_primary.toArgb()
    val gridPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.argb(40, Color.red(accent), Color.green(accent), Color.blue(accent))
          strokeWidth = 1f
          style = Paint.Style.STROKE
        }
    val midGuidePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.argb(22, Color.red(accent), Color.green(accent), Color.blue(accent))
          strokeWidth = 1f
          style = Paint.Style.STROKE
        }
    val baselinePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent))
          strokeWidth = 1.8f
          style = Paint.Style.STROKE
        }
    hourTicks.forEach { tick ->
      canvas.drawLine(tick.x, layout.graphTop, tick.x, layout.baselineY, gridPaint)
    }
    val midY = layout.baselineY - layout.graphHeight * PEAK_HEIGHT_FRACTION * 0.5f
    canvas.drawLine(layout.graphLeft, midY, layout.graphRight, midY, midGuidePaint)
    canvas.drawLine(
        layout.graphLeft,
        layout.baselineY,
        layout.graphRight,
        layout.baselineY,
        baselinePaint,
    )
  }

  private fun drawCurvesAndBands(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
      isDarkMode: Boolean,
  ) {
    val peakHeight = layout.graphHeight * PEAK_HEIGHT_FRACTION
    val cornerEffect = CornerPathEffect(CORNER_PATH_EFFECT_RADIUS)
    val dottedEffect =
        ComposePathEffect(DashPathEffect(floatArrayOf(DASH_LENGTH, DASH_GAP), 0f), cornerEffect)
    val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = STROKE_WIDTH
          strokeCap = Paint.Cap.ROUND
          strokeJoin = Paint.Join.ROUND
        }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val path = Path()
    val fillPath = Path()

    canvas.withClip(
        layout.graphLeft,
        layout.graphTop - STROKE_WIDTH,
        layout.graphRight,
        layout.baselineY + 0.5f,
    ) {
      for (group in model.groups) {
        val color = group.color.getComposeColor(isDarkMode).toArgb()
        drawGroupSegments(
            canvas,
            group.segments,
            color,
            layout,
            peakHeight,
            strokePaint,
            fillPaint,
            cornerEffect,
            dottedEffect,
            path,
            fillPath,
        )
        bandPaint.color = Color.argb(180, Color.red(color), Color.green(color), Color.blue(color))
        for (range in group.timeRanges) {
          val startX = layout.fractionToPixel(range.startFraction)
          val endX = layout.fractionToPixel(range.endFraction)
          canvas.drawRect(
              startX,
              layout.baselineY - TIME_RANGE_BAND_HEIGHT,
              endX,
              layout.baselineY,
              bandPaint,
          )
        }
      }
    }
  }

  @Suppress("LongParameterList")
  private fun drawGroupSegments(
      canvas: Canvas,
      segments: List<CurveSegment>,
      color: Int,
      layout: TimelineGraphLayout,
      peakHeight: Float,
      strokePaint: Paint,
      fillPaint: Paint,
      cornerEffect: CornerPathEffect,
      dottedEffect: ComposePathEffect,
      path: Path,
      fillPath: Path,
  ) {
    if (segments.isEmpty()) return
    val topColor =
        Color.argb(GRADIENT_TOP_ALPHA, Color.red(color), Color.green(color), Color.blue(color))
    val bottomColor =
        Color.argb(GRADIENT_BOTTOM_ALPHA, Color.red(color), Color.green(color), Color.blue(color))
    fillPaint.shader =
        LinearGradient(
            0f,
            layout.graphTop,
            0f,
            layout.baselineY,
            topColor,
            bottomColor,
            Shader.TileMode.CLAMP,
        )
    strokePaint.color = color

    for (segment in segments) {
      val pts = segment.points
      if (pts.size < 2) continue
      path.reset()
      val firstX = layout.fractionToPixel(pts.first().seconds)
      val firstY = layout.baselineY - pts.first().height * peakHeight
      path.moveTo(firstX, firstY)
      for (i in 1 until pts.size) {
        val pt = pts[i]
        val x = layout.fractionToPixel(pt.seconds)
        val y = layout.baselineY - pt.height * peakHeight
        val cs = pt.controlSeconds
        val ch = pt.controlHeight
        if (cs != null && ch != null) {
          path.quadTo(layout.fractionToPixel(cs), layout.baselineY - ch * peakHeight, x, y)
        } else {
          path.lineTo(x, y)
        }
      }
      val lastX = layout.fractionToPixel(pts.last().seconds)
      fillPath.set(path)
      fillPath.lineTo(lastX, layout.baselineY)
      fillPath.lineTo(firstX, layout.baselineY)
      fillPath.close()
      canvas.drawPath(fillPath, fillPaint)

      strokePaint.pathEffect = if (segment.dotted) dottedEffect else cornerEffect
      canvas.drawPath(path, strokePaint)
    }
  }

  private fun drawIngestionDots(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
      isDarkMode: Boolean,
  ) {
    val peakHeight = layout.graphHeight * PEAK_HEIGHT_FRACTION
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val haloPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = if (isDarkMode) Color.argb(200, 12, 12, 14) else Color.argb(220, 255, 255, 255)
          style = Paint.Style.STROKE
          strokeWidth = 1.8f
        }
    for (group in model.groups) {
      val color = group.color.getComposeColor(isDarkMode).toArgb()
      dotPaint.color = color
      for (dot in group.ingestionDots) {
        val dx = layout.fractionToPixel(dot.seconds)
        if (dx !in (layout.graphLeft - 2f)..(layout.graphRight + 2f)) continue
        val dy = layout.baselineY - dot.height * peakHeight
        canvas.drawCircle(dx, dy, INGESTION_DOT_RADIUS, dotPaint)
        canvas.drawCircle(dx, dy, INGESTION_DOT_RADIUS, haloPaint)
      }
    }
  }

  private fun drawNowIndicator(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
      isDarkMode: Boolean,
  ) {
    val nowSec = model.nowSecondsFromStart
    if (nowSec !in 0f..layout.widthInSeconds) return
    val nowX = layout.secToPixel(nowSec)
    val lineColor = if (isDarkMode) Color.WHITE else Color.rgb(24, 24, 28)
    val haloColor = if (isDarkMode) Color.rgb(18, 18, 22) else Color.WHITE
    val peakHeight = layout.graphHeight * PEAK_HEIGHT_FRACTION

    val nowPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = lineColor
          strokeWidth = 2.8f
          style = Paint.Style.STROKE
          strokeCap = Paint.Cap.ROUND
        }
    val capPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = lineColor
          style = Paint.Style.FILL
        }
    canvas.drawLine(nowX, layout.graphTop, nowX, layout.baselineY, nowPaint)
    canvas.drawCircle(nowX, layout.graphTop, NOW_CAP_RADIUS, capPaint)

    val outerPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = haloColor
          style = Paint.Style.FILL
        }
    val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    for (group in model.groups) {
      val heightFrac = group.nowHeightFraction ?: continue
      val dy = layout.baselineY - heightFrac * peakHeight
      innerPaint.color = group.color.getComposeColor(isDarkMode).toArgb()
      canvas.drawCircle(nowX, dy, NOW_DOT_OUTER_RADIUS, outerPaint)
      canvas.drawCircle(nowX, dy, NOW_DOT_INNER_RADIUS, innerPaint)
    }
  }

  private fun drawAxisLabels(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
      hourTicks: List<HourTick>,
      isDarkMode: Boolean,
  ) {
    val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = if (isDarkMode) Color.argb(210, 255, 255, 255) else Color.argb(210, 0, 0, 0)
          textSize = LABEL_TEXT_SIZE
          textAlign = Paint.Align.CENTER
        }
    val nowLabelPaint =
        Paint(textPaint).apply {
          color = if (isDarkMode) Color.WHITE else Color.rgb(24, 24, 28)
          isFakeBoldText = true
        }
    val labelY = layout.height - 8f
    val nowSec = model.nowSecondsFromStart
    val nowHalfWidth = nowLabelPaint.measureText("now") * 0.5f
    val clampedNowX =
        if (nowSec in 0f..layout.widthInSeconds) {
          TimelineGraphGeometry.clampLabelX(
              x = layout.secToPixel(nowSec),
              halfWidth = nowHalfWidth,
              minX = layout.graphLeft,
              maxX = layout.graphRight,
          )
        } else {
          null
        }

    var lastDrawnX: Float? = null
    var lastDrawnHalfW = 0f
    for (tick in hourTicks) {
      val halfW = textPaint.measureText(tick.label) * 0.5f
      val clampedX =
          TimelineGraphGeometry.clampLabelX(tick.x, halfW, layout.graphLeft, layout.graphRight)
      val collidesWithNow =
          clampedNowX != null &&
              TimelineGraphGeometry.labelsOverlap(
                  clampedX,
                  halfW,
                  clampedNowX,
                  nowHalfWidth,
                  LABEL_MIN_GAP_PX,
              )
      val collidesWithPrev =
          lastDrawnX != null &&
              TimelineGraphGeometry.labelsOverlap(
                  clampedX,
                  halfW,
                  lastDrawnX,
                  lastDrawnHalfW,
                  LABEL_MIN_GAP_PX,
              )
      if (!collidesWithNow && !collidesWithPrev) {
        canvas.drawText(tick.label, clampedX, labelY, textPaint)
        lastDrawnX = clampedX
        lastDrawnHalfW = halfW
      }
    }

    if (clampedNowX != null) {
      canvas.drawText("now", clampedNowX, labelY, nowLabelPaint)
    }
  }

  private fun writeBitmapToCache(context: Context, bitmap: Bitmap, appWidgetId: Int): String {
    val file = File(context.cacheDir, "widget_timeline_$appWidgetId.png")
    val tmpFile = File(context.cacheDir, "widget_timeline_${appWidgetId}_tmp.png")
    try {
      FileOutputStream(tmpFile).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
      if (!tmpFile.renameTo(file)) {
        tmpFile.copyTo(file, overwrite = true)
        tmpFile.delete()
      }
    } finally {
      if (tmpFile.exists()) tmpFile.delete()
      bitmap.recycle()
    }
    return file.absolutePath
  }

  private class TimelineGraphLayout(
      val width: Int,
      val height: Int,
      val widthInSeconds: Float,
      val paddingHorizontal: Float = 16f,
      val paddingTop: Float = 14f,
      val labelHeight: Float = 30f,
  ) {
    val graphLeft: Float = paddingHorizontal
    val graphRight: Float = width - paddingHorizontal
    val graphTop: Float = paddingTop
    val baselineY: Float = height - paddingTop - labelHeight
    val graphHeight: Float = baselineY - graphTop
    val graphWidth: Float = width - 2 * paddingHorizontal

    fun secToPixel(sec: Float): Float =
        TimelineGraphGeometry.secToPixel(sec, widthInSeconds, graphLeft, graphWidth)

    fun fractionToPixel(fraction: Float): Float = graphLeft + fraction * graphWidth
  }

  private class HourTick(val x: Float, val label: String)
}

/** Pure geometry helpers for the timeline graph, kept free of Android types for unit tests. */
internal object TimelineGraphGeometry {
  /** False when the time span or graph area would make the pixel mapping degenerate. */
  fun canRender(widthInSeconds: Float, graphWidth: Float, graphHeight: Float): Boolean =
      widthInSeconds.isPositiveFinite() &&
          graphWidth.isPositiveFinite() &&
          graphHeight.isPositiveFinite()

  fun secToPixel(sec: Float, widthInSeconds: Float, graphLeft: Float, graphWidth: Float): Float =
      if (widthInSeconds.isPositiveFinite()) graphLeft + (sec / widthInSeconds) * graphWidth
      else graphLeft

  /** Keeps centered label bounds inside `[minX, maxX]` so text never clips at bitmap edges. */
  fun clampLabelX(x: Float, halfWidth: Float, minX: Float, maxX: Float): Float {
    val lo = minX + halfWidth
    val hi = maxX - halfWidth
    return if (lo > hi) (minX + maxX) * 0.5f else x.coerceIn(lo, hi)
  }

  /** True when two centered labels overlap or come closer than [minGap]. */
  fun labelsOverlap(
      x1: Float,
      halfWidth1: Float,
      x2: Float,
      halfWidth2: Float,
      minGap: Float = 0f,
  ): Boolean = abs(x1 - x2) < halfWidth1 + halfWidth2 + minGap

  private fun Float.isPositiveFinite(): Boolean = isFinite() && this > 0f
}
