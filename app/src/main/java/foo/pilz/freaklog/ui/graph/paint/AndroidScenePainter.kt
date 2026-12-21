package foo.pilz.freaklog.ui.graph.paint

import android.graphics.Canvas
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.unit.Density
import foo.pilz.freaklog.ui.graph.scene.CornerRole
import foo.pilz.freaklog.ui.graph.scene.DotRole
import foo.pilz.freaklog.ui.graph.scene.GraphPrimitive
import foo.pilz.freaklog.ui.graph.scene.GraphScene
import foo.pilz.freaklog.ui.graph.scene.PathOp
import foo.pilz.freaklog.ui.graph.scene.StrokeRole
import foo.pilz.freaklog.ui.graph.scene.TextAnchor
import foo.pilz.freaklog.ui.graph.scene.TextRole
import foo.pilz.freaklog.ui.graph.style.GraphStyle

fun Canvas.paintScene(
    scene: GraphScene,
    graphStyle: GraphStyle,
    density: Density,
    progress: Float = 1f,
) {
  val w = width.toFloat()
  val h = height.toFloat()
  if (w <= 0f || h <= 0f) return

  val paints = AndroidPaintState(graphStyle, density)
  scene.primitives.forEach { primitive ->
    paintPrimitive(primitive, w, h, progress, graphStyle, density, paints)
  }
}

private class AndroidPaintState(graphStyle: GraphStyle, density: Density) {
  val strokeWidthPx = with(density) { graphStyle.strokeWidth.toPx() }
  val cornerRadiusPx = with(density) { graphStyle.cornerRadius.toPx() }
  val bandHeightPx = with(density) { graphStyle.timeRangeBandHeight.toPx() }
  val ingestionDotPx = with(density) { graphStyle.dotRadius.toPx() }
  val ratingDotPx = with(density) { graphStyle.ratingDotRadius.toPx() }
  val markerStrokePx = with(density) { graphStyle.markerStrokeWidth.toPx() }

  val solidStroke by
      lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = strokeWidthPx
          strokeCap = Paint.Cap.ROUND
          strokeJoin = Paint.Join.ROUND
          pathEffect = CornerPathEffect(cornerRadiusPx)
        }
      }
  val dottedStroke by
      lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = strokeWidthPx
          strokeCap = Paint.Cap.ROUND
          strokeJoin = Paint.Join.ROUND
          pathEffect =
              DashPathEffect(
                  floatArrayOf(
                      strokeWidthPx * graphStyle.dashOnMultiplier,
                      strokeWidthPx * graphStyle.dashOffMultiplier,
                  ),
                  0f,
              )
        }
      }
  val fillPaint by
      lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
      }
  val opaqueFill by
      lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
      }
  val markerPaint by
      lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = markerStrokePx
          strokeCap = Paint.Cap.ROUND
        }
      }
  val strokeRoundRectPaint by
      lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          style = Paint.Style.STROKE
          strokeWidth = strokeWidthPx
        }
      }
  val textPaint by lazy(LazyThreadSafetyMode.NONE) { Paint(Paint.ANTI_ALIAS_FLAG) }
  val rectF by lazy(LazyThreadSafetyMode.NONE) { RectF() }
  val reusablePath by lazy(LazyThreadSafetyMode.NONE) { Path() }
}

private fun Canvas.paintPrimitive(
    primitive: GraphPrimitive,
    w: Float,
    h: Float,
    progress: Float,
    graphStyle: GraphStyle,
    density: Density,
    paints: AndroidPaintState,
) {
  when (primitive) {
    is GraphPrimitive.StrokePath -> {
      val paint =
          if (primitive.role == StrokeRole.Dotted) paints.dottedStroke else paints.solidStroke
      paint.color = primitive.color
      paints.reusablePath.reset()
      paints.reusablePath.fillAndroidPath(primitive.ops, w, h, progress)
      drawPath(paints.reusablePath, paint)
    }
    is GraphPrimitive.FillPath -> {
      paints.fillPaint.color = withAlpha(primitive.color, primitive.alpha)
      paints.reusablePath.reset()
      paints.reusablePath.fillAndroidPath(primitive.ops, w, h, progress)
      drawPath(paints.reusablePath, paints.fillPaint)
    }
    is GraphPrimitive.Dot -> {
      paints.opaqueFill.color = primitive.color
      val radius =
          if (primitive.role == DotRole.Rating) paints.ratingDotPx else paints.ingestionDotPx
      drawCircle(
          primitive.center.x * w,
          h - primitive.center.y * h * progress,
          radius,
          paints.opaqueFill,
      )
    }
    is GraphPrimitive.Band -> {
      paints.opaqueFill.color = primitive.color
      drawRect(
          primitive.startXFraction * w,
          h - paints.bandHeightPx,
          primitive.endXFraction * w,
          h,
          paints.opaqueFill,
      )
    }
    is GraphPrimitive.VerticalMarker -> {
      paints.markerPaint.color = primitive.color
      val x = primitive.xFraction * w
      drawLine(x, h, x, 0f, paints.markerPaint)
    }
    is GraphPrimitive.RoundRect -> paintRoundRectPrimitive(primitive, w, h, graphStyle, paints)
    is GraphPrimitive.Text ->
        paintTextPrimitive(primitive, w, h, graphStyle, density, paints.textPaint)
  }
}

private fun Canvas.paintRoundRectPrimitive(
    primitive: GraphPrimitive.RoundRect,
    w: Float,
    h: Float,
    graphStyle: GraphStyle,
    paints: AndroidPaintState,
) {
  val left = primitive.left * w
  val right = primitive.right * w
  val top = h - primitive.top * h
  val bottom = h - primitive.bottom * h
  val radius =
      if (primitive.corner == CornerRole.Bar) (right - left) * graphStyle.barCornerRatio else 0f
  val paint = if (primitive.filled) paints.opaqueFill else paints.strokeRoundRectPaint
  paint.color = primitive.color
  paints.rectF.set(left, top, right, bottom)
  drawRoundRect(paints.rectF, radius, radius, paint)
}

private fun Canvas.paintTextPrimitive(
    primitive: GraphPrimitive.Text,
    w: Float,
    h: Float,
    graphStyle: GraphStyle,
    density: Density,
    textPaint: Paint,
) {
  textPaint.color = primitive.color
  textPaint.textSize =
      with(density) {
        when (primitive.role) {
          TextRole.AxisHour,
          TextRole.AxisLabel -> graphStyle.axisLabelSize.toPx()
          TextRole.RatingSign,
          TextRole.Tooltip -> graphStyle.ratingSignSize.toPx()
        }
      }
  textPaint.textAlign =
      when (primitive.anchor) {
        TextAnchor.Start -> Paint.Align.LEFT
        TextAnchor.Center -> Paint.Align.CENTER
        TextAnchor.End -> Paint.Align.RIGHT
      }
  drawText(primitive.text, primitive.pos.x * w, h - primitive.pos.y * h, textPaint)
}

private fun withAlpha(color: Int, alpha: Float): Int {
  val a = (alpha * 255f).toInt().coerceIn(0, 255)
  return (color and 0x00FFFFFF) or (a shl 24)
}

private fun Path.fillAndroidPath(ops: List<PathOp>, w: Float, h: Float, progress: Float) {
  for (op in ops) {
    when (op) {
      is PathOp.MoveTo -> moveTo(op.to.x * w, h - op.to.y * h * progress)
      is PathOp.LineTo -> lineTo(op.to.x * w, h - op.to.y * h * progress)
      is PathOp.QuadTo ->
          quadTo(
              op.control.x * w,
              h - op.control.y * h * progress,
              op.to.x * w,
              h - op.to.y * h * progress,
          )
      PathOp.Close -> close()
    }
  }
}
