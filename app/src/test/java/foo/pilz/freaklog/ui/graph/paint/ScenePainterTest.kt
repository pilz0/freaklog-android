package foo.pilz.freaklog.ui.graph.paint

import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import foo.pilz.freaklog.ui.graph.scene.CornerRole
import foo.pilz.freaklog.ui.graph.scene.DotRole
import foo.pilz.freaklog.ui.graph.scene.GraphPrimitive
import foo.pilz.freaklog.ui.graph.scene.GraphScene
import foo.pilz.freaklog.ui.graph.scene.MarkerRole
import foo.pilz.freaklog.ui.graph.scene.PathOp
import foo.pilz.freaklog.ui.graph.scene.StrokeRole
import foo.pilz.freaklog.ui.graph.scene.TextAnchor
import foo.pilz.freaklog.ui.graph.scene.TextRole
import foo.pilz.freaklog.ui.graph.scene.Vec2
import foo.pilz.freaklog.ui.graph.style.DefaultGraphStyle
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class ScenePainterTest {

  private fun richScene(): GraphScene {
    val red = Color.Red.toArgb()
    val blue = Color.Blue.toArgb()
    val green = Color.Green.toArgb()
    val ops =
        listOf(
            PathOp.MoveTo(Vec2(0.1f, 0.1f)),
            PathOp.LineTo(Vec2(0.5f, 0.8f)),
            PathOp.QuadTo(Vec2(0.7f, 0.9f), Vec2(0.9f, 0.2f)),
            PathOp.Close,
        )
    return GraphScene(
        widthInSeconds = 3600f,
        primitives =
            listOf(
                GraphPrimitive.StrokePath(ops, red, StrokeRole.Normal),
                GraphPrimitive.StrokePath(ops, blue, StrokeRole.Dotted),
                GraphPrimitive.FillPath(ops, green, alpha = 0.5f),
                GraphPrimitive.Dot(Vec2(0.5f, 0.5f), red, DotRole.Ingestion),
                GraphPrimitive.Dot(Vec2(0.25f, 0.4f), blue, DotRole.Rating),
                GraphPrimitive.Band(0.2f, 0.6f, green),
                GraphPrimitive.VerticalMarker(0.75f, red, MarkerRole.CurrentTime),
                GraphPrimitive.RoundRect(
                    0.1f,
                    0.8f,
                    0.3f,
                    0.2f,
                    blue,
                    CornerRole.Bar,
                    filled = true,
                ),
                GraphPrimitive.RoundRect(
                    0.4f,
                    0.7f,
                    0.6f,
                    0.3f,
                    red,
                    CornerRole.Band,
                    filled = false,
                ),
                GraphPrimitive.Text(
                    Vec2(0.1f, 0.5f),
                    "Start",
                    red,
                    TextRole.AxisHour,
                    TextAnchor.Start,
                ),
                GraphPrimitive.Text(
                    Vec2(0.5f, 0.5f),
                    "Mid",
                    blue,
                    TextRole.AxisLabel,
                    TextAnchor.Center,
                ),
                GraphPrimitive.Text(
                    Vec2(0.9f, 0.5f),
                    "End",
                    green,
                    TextRole.RatingSign,
                    TextAnchor.End,
                ),
                GraphPrimitive.Text(
                    Vec2(0.8f, 0.8f),
                    "Tip",
                    red,
                    TextRole.Tooltip,
                    TextAnchor.Start,
                ),
            ),
    )
  }

  @Test
  fun `android Canvas paintScene renders all primitive types and skips zero dimensions`() {
    val density = Density(2f)
    val scene = richScene()

    val realBitmap = createBitmap(200, 100)
    val canvas = Canvas(realBitmap)
    canvas.paintScene(scene, DefaultGraphStyle, density, progress = 0.75f)

    var nonZeroPixels = 0
    for (x in 0 until realBitmap.width step 4) {
      for (y in 0 until realBitmap.height step 4) {
        if (realBitmap[x, y] != 0) nonZeroPixels++
      }
    }
    assertTrue("Expected painted pixels on canvas", nonZeroPixels > 10)
    // Empty bitmap canvas (width=0) must return without crashing.
    Canvas().paintScene(scene, DefaultGraphStyle, density)
  }

  @Test
  fun `compileComposeScene compiles coordinates anchor offsets and respects zero size`() {
    val density = Density(2f)
    val scene = richScene()
    val measurer = mockk<TextMeasurer>()
    val layout = mockk<TextLayoutResult> { every { size } returns IntSize(40, 12) }
    every {
      measurer.measure(
          text = any<String>(),
          style = any<TextStyle>(),
          overflow = any(),
          softWrap = any(),
          maxLines = any(),
          constraints = any(),
          layoutDirection = any(),
          density = any(),
          fontFamilyResolver = any(),
          skipCache = any(),
      )
    } returns layout
    every { measurer.measure(text = any<AnnotatedString>(), style = any()) } returns layout

    val emptyCompiled = compileComposeScene(scene, DefaultGraphStyle, density, 0f, 100f, measurer)
    assertTrue(emptyCompiled.primitives.isEmpty())

    val compiled =
        compileComposeScene(
            scene,
            DefaultGraphStyle,
            density,
            200f,
            100f,
            measurer,
            progress = 0.5f,
        )
    assertEquals(scene.primitives.size, compiled.primitives.size)

    val ingestionDot = compiled.primitives[3] as CompiledPrimitive.Dot
    assertEquals(100f, ingestionDot.center.x, 0.01f)
    // center.y = 100 - 0.5 * 100 * 0.5 = 75
    assertEquals(75f, ingestionDot.center.y, 0.01f)
    assertEquals(with(density) { DefaultGraphStyle.dotRadius.toPx() }, ingestionDot.radius, 0.01f)

    val ratingDot = compiled.primitives[4] as CompiledPrimitive.Dot
    assertEquals(
        with(density) { DefaultGraphStyle.ratingDotRadius.toPx() },
        ratingDot.radius,
        0.01f,
    )

    val band = compiled.primitives[5] as CompiledPrimitive.Band
    assertEquals(40f, band.topLeft.x, 0.01f)
    assertEquals(80f, band.size.width, 0.01f)

    val marker = compiled.primitives[6] as CompiledPrimitive.VerticalMarker
    assertEquals(150f, marker.start.x, 0.01f)

    val barRect = compiled.primitives[7] as CompiledPrimitive.RoundRect
    assertEquals(null, barRect.stroke)
    val strokedRect = compiled.primitives[8] as CompiledPrimitive.RoundRect
    assertTrue(strokedRect.stroke != null)

    val startText = compiled.primitives[9] as CompiledPrimitive.Text
    val centerText = compiled.primitives[10] as CompiledPrimitive.Text
    val endText = compiled.primitives[11] as CompiledPrimitive.Text
    assertEquals(20f, startText.topLeft.x, 0.01f)
    assertEquals(80f, centerText.topLeft.x, 0.01f)
    assertEquals(140f, endText.topLeft.x, 0.01f)
  }
}
