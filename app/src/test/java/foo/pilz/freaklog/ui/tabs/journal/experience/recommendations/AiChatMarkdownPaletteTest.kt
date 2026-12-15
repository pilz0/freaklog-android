package foo.pilz.freaklog.ui.tabs.journal.experience.recommendations

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiChatMarkdownPaletteTest {

  private fun contrastRatio(foreground: Color, background: Color): Float {
    val fg = foreground.luminance()
    val bg = background.luminance()
    return (max(fg, bg) + 0.05f) / (min(fg, bg) + 0.05f)
  }

  private fun assertAccessibleScheme(schemeName: String, colorScheme: ColorScheme) {
    val roles =
        listOf(
            "assistant" to (false to false),
            "user" to (true to false),
            "error" to (false to true),
        )
    roles.forEach { (roleName, flags) ->
      val palette =
          markdownBubblePalette(
              colorScheme = colorScheme,
              isUser = flags.first,
              isError = flags.second,
          )
      assertNotEquals(
          "$schemeName/$roleName must not use MarkdownText's hardcoded LightGray code background",
          Color.LightGray,
          palette.codeBackgroundColor,
      )
      assertNotEquals(
          "$schemeName/$roleName must explicitly set codeTextColor",
          Color.Unspecified,
          palette.codeTextColor,
      )
      val bodyContrast = contrastRatio(palette.contentColor, palette.containerColor)
      assertTrue(
          "$schemeName/$roleName body contrast $bodyContrast < 4.5",
          bodyContrast >= 4.5f,
      )
      val codeContrast = contrastRatio(palette.codeTextColor, palette.codeBackgroundColor)
      assertTrue(
          "$schemeName/$roleName code contrast $codeContrast < 4.5",
          codeContrast >= 4.5f,
      )
      val linkContrast = contrastRatio(palette.linkColor, palette.containerColor)
      assertTrue(
          "$schemeName/$roleName link contrast $linkContrast < 4.5",
          linkContrast >= 4.5f,
      )
    }
  }

  @Test
  fun `markdown bubble palette meets WCAG AA contrast in light and dark themes`() {
    assertAccessibleScheme("light", lightColorScheme())
    assertAccessibleScheme("dark", darkColorScheme())
  }
}
