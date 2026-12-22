package com.ndm4.freakquery

import org.junit.Assert.assertEquals
import org.junit.Test

class RenderTest {

  @Test
  fun render_replacesEachTagAndKeepsSurroundingText() {
    assertEquals("a  b  c", FreakQuery.render("a {{}} b {{  }} c", emptyList()))
  }

  @Test
  fun render_keepsUnclosedOpeningsLiterally() {
    assertEquals("x {{ y", FreakQuery.render("x {{ y", emptyList()))
    assertEquals("{{{{", FreakQuery.render("{{{{", emptyList()))
  }

  @Test(timeout = 5_000)
  fun render_manyUnclosedOpeningsStayLinear() {
    val template = "{{".repeat(200_000)
    assertEquals(template, FreakQuery.render(template, emptyList()))
  }

  @Test
  fun render_groupedRowsMetricsDoNotThrowClassCastException() {
    val rows =
        listOf(
            mapOf("substance" to "MDMA", "dose" to 100, "unit" to "mg", "time" to 1700000000000L),
            mapOf("substance" to "MDMA", "dose" to 50, "unit" to "mg", "time" to 1700003600000L),
        )
    val sumResult = FreakQuery.query("binges | group_sum", rows)
    assertEquals("150", sumResult)

    val durationResult = FreakQuery.query("binges | group_duration", rows)
    assertEquals("1h 0m", durationResult)

    val fieldResult = FreakQuery.query("binges | field=dose", rows)
    assertEquals("100", fieldResult)

    val mainSubstanceResult = FreakQuery.query("binges | main_substance", rows)
    assertEquals("MDMA", mainSubstanceResult)
  }

  @Test
  fun render_emptyGroupedRows_handlesMetricsGracefully() {
    assertEquals("0", FreakQuery.query("binges | group_sum", emptyList()))
    assertEquals("0s", FreakQuery.query("binges | group_duration", emptyList()))
    assertEquals("", FreakQuery.query("binges | main_substance", emptyList()))
  }

  @Test
  fun render_boundedOutputStopsWhenBudgetExceeded() {
    val config = FreakQueryConfig(maxOutputLength = 20)
    val result = FreakQuery.render("abcdefghijklmnopqrstuvwxyz1234567890", emptyList(), config)
    assertEquals(20, result.length)
    assertEquals("abcdefghijklmnopqrst", result)
  }

  @Test
  fun jsonRender_compactWithoutIndentation() {
    val rows = listOf(mapOf("substance" to "LSD", "dose" to 100))
    val result = FreakQuery.query("all | json", rows)
    org.junit.Assert.assertFalse(result.contains("\n"))
  }

  @Test
  fun limitAndTopZeroOrOneParseAsIntegersInsteadOfBooleans() {
    val rows =
        listOf(
            mapOf("substance" to "LSD", "dose" to 100, "time" to 1_700_000_000_000L),
            mapOf("substance" to "MDMA", "dose" to 120, "time" to 1_700_010_000_000L),
        )
    assertEquals(
        "[{\"substance\":\"LSD\",\"dose\":100,\"time\":1700000000000}]",
        FreakQuery.query("all | limit=1 | json", rows),
    )
    assertEquals("[]", FreakQuery.query("all | limit=0 | json", rows))
    assertEquals("LSD (1)", FreakQuery.query("top_substances | top=1", rows))
  }

  @Test
  fun jsonRender_emitsNullForNonFiniteFloatingPointNumbers() {
    val rows =
        listOf(
            mapOf("substance" to "LSD", "dose" to Double.NaN, "extra" to Double.POSITIVE_INFINITY)
        )
    val result = FreakQuery.query("all | json", rows)
    assertEquals("[{\"substance\":\"LSD\",\"dose\":null,\"extra\":null}]", result)
  }

  @Test
  fun weekFilter_handlesIsoWeekYearAcrossDecJanBoundary() {
    fun millis(year: Int, monthZeroBased: Int, day: Int): Long =
        java.util.Calendar.getInstance()
            .apply {
              set(year, monthZeroBased, day, 12, 0, 0)
              set(java.util.Calendar.MILLISECOND, 0)
            }
            .timeInMillis

    val dec30Year2024 = millis(2024, java.util.Calendar.DECEMBER, 30)
    val jan01Year2025 = millis(2025, java.util.Calendar.JANUARY, 1)
    val rows = listOf(mapOf("substance" to "LSD", "dose" to 100, "time" to dec30Year2024))
    val ctx = Context(rows, FreakQueryConfig(), nowMs = jan01Year2025)
    assertEquals("1", FreakQuery.executeTag("week | count", rows, ctx))
  }

  @Test
  fun norm_handlesAsciiDiacriticsPunctuationAndWhitespace() {
    assertEquals("", Aliases.norm(null))
    assertEquals("", Aliases.norm("   ---  "))
    assertEquals("4 aco dmt", Aliases.norm("  4-AcO_DMT  "))
    assertEquals("4 aco dmt!!?", Aliases.norm("  4-AcO_DMT!!? "))
    assertEquals("4 aco dmt", Aliases.norm("4-AcO_DMT"))
    assertEquals("cafe creme", Aliases.norm("Café-Crème"))
  }

  @Test(timeout = 5_000)
  fun filtersAndGrouping_handleFiveHundredRowsEfficiently() {
    val startMs = 1_700_000_000_000L
    val rows =
        (0 until 500).map { i ->
          mapOf(
              "substance" to if (i % 2 == 0) "LSD" else "MDMA",
              "dose" to 50 + (i % 50),
              "unit" to "mg",
              "route" to "oral",
              "time" to startMs + i * 3_600_000L,
          )
        }
    assertEquals("250", FreakQuery.query("substance=LSD | count", rows))
    val streaks = FreakQuery.query("streaks | group_count", rows)
    org.junit.Assert.assertTrue(streaks.toInt() >= 1)
  }

  @Test
  fun textRenderer_formatsMultipleRowsWithTimeEnabled() {
    val tz = java.util.TimeZone.getDefault()
    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
    try {
      val rows =
          listOf(
              mapOf(
                  "substance" to "LSD",
                  "dose" to 100.0,
                  "unit" to "ug",
                  "time" to 1_700_000_000_000L,
              ),
              mapOf(
                  "substance" to "MDMA",
                  "dose" to 120,
                  "unit" to "mg",
                  "time" to "1700003600000",
              ),
          )
      assertEquals(
          "22:13 LSD (100 ug)\n23:13 MDMA (120 mg)",
          FreakQuery.query("timeline | time=true", rows),
      )
    } finally {
      java.util.TimeZone.setDefault(tz)
    }
  }

  @Test
  fun configDefaultsApplyWhenDisplayFlagsUnsetAndTimeIsoWorks() {
    val tz = java.util.TimeZone.getDefault()
    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
    try {
      val rows =
          listOf(
              mapOf(
                  "substance" to "LSD",
                  "dose" to 100.0,
                  "unit" to "ug",
                  "time" to 1_700_000_000_000L,
              )
          )
      val cfg = FreakQueryConfig(renderDose = false, renderUnit = false, renderTimeFormat = "iso")
      assertEquals("2023-11-14T22:13:20 LSD", FreakQuery.query("timeline", rows, cfg))
      assertEquals(
          "2023-11-14 LSD",
          FreakQuery.query("timeline | time=date", rows, FreakQueryConfig(renderDose = false)),
      )
    } finally {
      java.util.TimeZone.setDefault(tz)
    }
  }

  @Test
  fun unitsCleanNonAsciiAndAliasesRowGetPreservesPriority() {
    assertEquals("µg", Units.cleanUnit("μg"))
    assertEquals("µg", Units.cleanUnit("µg"))
    assertEquals("café", Units.cleanUnit("CAFÉ"))
    assertEquals("mg", Units.cleanUnit("MG"))
    val cfg =
        FreakQueryConfig(
            fieldNames = mapOf("substance" to listOf("substance", "drug")),
        )
    // Normalized match on higher-priority key "substance" beats exact match on "drug".
    val row = mapOf("Substance" to "LSD", "drug" to "Caffeine")
    assertEquals("LSD", Aliases.rowGet(cfg, row, "substance"))
    assertEquals(
        "LSD",
        Aliases.rowGet(cfg, mapOf("substance" to "LSD", "drug" to "Caffeine"), "substance"),
    )
  }

  @Test
  fun rowTimeRejectsNonIntegerNumbersAndJsonLoaderTracksSingleQuotes() {
    val cfg = FreakQueryConfig()
    assertEquals(1700000000000L, rowTime(mapOf("time" to 1700000000000L), cfg))
    assertEquals(0L, rowTime(mapOf("time" to 123.45), cfg))
    val deep = "[".repeat(80) + "]".repeat(80)
    assertEquals(emptyList<Map<String, Any?>>(), FreakQueryLoader.loadLogs(deep))
    org.junit.Assert.assertFalse(FreakQueryLoader.exceedsMaxJsonDepth("['" + "[".repeat(80) + "']"))
    org.junit.Assert.assertFalse(
        FreakQueryLoader.exceedsMaxJsonDepth("""[{"s":"St. John's wort"}]""")
    )
    org.junit.Assert.assertTrue(FreakQueryLoader.exceedsMaxJsonDepth(deep))
  }
}
