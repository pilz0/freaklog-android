package com.ndm4.freakquery

import java.io.ByteArrayInputStream
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueryEngineTest {

  private fun utcMillis(year: Int, month: Int, day: Int, hour: Int = 12): Long {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    cal.set(year, month, day, hour, 0, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
  }

  private fun withDefaultTimeZone(zoneId: String, block: () -> Unit) {
    val prev = TimeZone.getDefault()
    try {
      TimeZone.setDefault(TimeZone.getTimeZone(zoneId))
      block()
    } finally {
      TimeZone.setDefault(prev)
    }
  }

  private fun sampleRows(): List<Map<String, Any?>> {
    val base = 1_700_000_000_000L
    val hour = 3_600_000L
    return listOf(
        mapOf(
            "substance" to "Caffeine",
            "route" to "ORAL",
            "dose" to 100,
            "unit" to "mg",
            "site" to "cup",
            "time" to base,
        ),
        mapOf(
            "substance" to "Caffeine",
            "route" to "ORAL",
            "dose" to 1,
            "unit" to "g",
            "site" to "mug",
            "time" to base + 2 * hour,
        ),
        mapOf(
            "substance" to "LSD",
            "route" to "SUBLINGUAL",
            "dose" to 100,
            "unit" to "ug",
            "site" to "tongue",
            "time" to base + 4 * hour,
        ),
        mapOf(
            "substance" to "Ketamine",
            "route" to "INSUFFLATED",
            "dose" to 50,
            "unit" to "mg",
            "site" to "left",
            "time" to base + 30 * hour,
        ),
        mapOf(
            "substance" to "CustomDrops",
            "route" to "ORAL",
            "dose" to 3,
            "unit" to "ml",
            "time" to base + 31 * hour,
        ),
    )
  }

  @Test
  fun planner_normalizesStagesTerminalMetricsFormatPriorityAndValidates() {
    val parts = Planner.parseTag("  lines | json | dose | substance | binges | limit=3 | last  ")
    val normalized = Planner.normalizeParts(parts)
    assertEquals(listOf("limit=3", "binges", "last", "dose", "json"), normalized)

    assertEquals(
        true to null,
        Planner.validateParts(listOf("substance=LSD", "binges", "largest", "count")),
    )
    val badParam = Planner.validateParts(listOf("binges", "substance=LSD"))
    assertFalse(badParam.first)
    assertTrue(badParam.second?.contains("requires log_rows") == true)

    val badLargest = Planner.validateParts(listOf("largest"))
    assertFalse(badLargest.first)
    assertTrue(badLargest.second?.contains("requires group_rows") == true)
  }

  @Test
  fun filters_applyDayWeekMonthYearAndKeyValues() =
      withDefaultTimeZone("UTC") {
        val now = utcMillis(2026, Calendar.MAY, 15, hour = 15)
        val sameDay = utcMillis(2026, Calendar.MAY, 15, hour = 9)
        val sameWeek = utcMillis(2026, Calendar.MAY, 12, hour = 10)
        val sameMonth = utcMillis(2026, Calendar.MAY, 2, hour = 10)
        val sameYear = utcMillis(2026, Calendar.FEBRUARY, 1, hour = 10)
        val olderYear = utcMillis(2025, Calendar.DECEMBER, 20, hour = 10)
        val rows =
            listOf(
                mapOf("substance" to "LSD", "route" to "oral", "time" to sameDay),
                mapOf("substance" to "MDMA", "route" to "oral", "time" to sameWeek),
                mapOf("substance" to "LSD", "route" to "sublingual", "time" to sameMonth),
                mapOf("substance" to "Ketamine", "route" to "insufflated", "time" to sameYear),
                mapOf("substance" to "Caffeine", "route" to "oral", "time" to olderYear),
            )
        val ctx = Context(rows, FreakQueryConfig(), nowMs = now)
        assertEquals("1", FreakQuery.executeTag("today | count", rows, ctx))
        assertEquals("2", FreakQuery.executeTag("week | count", rows, ctx))
        assertEquals("3", FreakQuery.executeTag("month | count", rows, ctx))
        assertEquals("4", FreakQuery.executeTag("year | count", rows, ctx))
        assertEquals("2", FreakQuery.executeTag("substance=lsd | count", rows, ctx))
        assertEquals("1", FreakQuery.executeTag("substance=LSD | roa=oral | count", rows, ctx))
      }

  @Test
  fun groupingSelectorsAndGroupMetricsWorkAcrossBingesAndStreaks() =
      withDefaultTimeZone("UTC") {
        val day1a = utcMillis(2026, Calendar.JUNE, 1, hour = 10)
        val day1b = utcMillis(2026, Calendar.JUNE, 1, hour = 12)
        val day2 = utcMillis(2026, Calendar.JUNE, 2, hour = 10)
        val day5 = utcMillis(2026, Calendar.JUNE, 5, hour = 10)
        val rows =
            listOf(
                mapOf("substance" to "Caffeine", "dose" to 100, "unit" to "mg", "time" to day2),
                mapOf("substance" to "MDMA", "dose" to 120, "unit" to "mg", "time" to day5),
                mapOf("substance" to "Caffeine", "dose" to 50, "unit" to "mg", "time" to day1a),
                mapOf("substance" to "LSD", "dose" to 100, "unit" to "ug", "time" to day1b),
            )
        val ctx = Context(rows, FreakQueryConfig(), nowMs = day5 + 3_600_000L)

        assertEquals("2", FreakQuery.executeTag("streaks | group_count", rows, ctx))
        assertEquals("1", FreakQuery.executeTag("binges | group_count", rows, ctx))
        assertEquals(
            "Caffeine",
            FreakQuery.executeTag("binges | largest | main_substance", rows, ctx),
        )
        assertEquals("150.1", FreakQuery.executeTag("streaks | largest | group_sum", rows, ctx))
        assertEquals("2h 0m", FreakQuery.executeTag("binges | longest | group_duration", rows, ctx))
        assertEquals("Caffeine", FreakQuery.executeTag("first | substance", rows, ctx))
        assertEquals("MDMA", FreakQuery.executeTag("last | substance", rows, ctx))
        assertTrue(FreakQuery.executeTag("random | substance", rows, ctx).isNotEmpty())
      }

  @Test
  fun metricsComputeTotalsRatiosSequencesGapsAndSince() {
    val rows = sampleRows()
    val ctx = Context(rows, FreakQueryConfig(), nowMs = 1_700_000_000_000L + 35 * 3_600_000L)

    // 100 mg + 1 g (1000 mg) + 100 ug (0.1 mg) + 50 mg = 1150.1 mg (ml row skipped in
    // substance_totals & sum_dose)
    assertEquals("1150.1", FreakQuery.executeTag("sum_dose", rows, ctx))
    val totalsJson = FreakQuery.executeTag("substance_totals | json", rows, ctx)
    assertTrue(
        totalsJson.contains("\"substance\":\"Caffeine\"") && totalsJson.contains("\"dose\":1100")
    )
    assertFalse(totalsJson.contains("CustomDrops"))

    assertEquals("Caffeine (2)", FreakQuery.executeTag("top_substances | limit=1", rows, ctx))
    assertEquals("oral (3)", FreakQuery.executeTag("top_routes | limit=1", rows, ctx))
    assertEquals(
        "mug 1\ncup 1",
        FreakQuery.executeTag("sites | reverse | limit=2 | parens=false", rows, ctx),
    )
    assertTrue(FreakQuery.executeTag("ratio=route", rows, ctx).contains("60%"))
    assertEquals(
        "Caffeine x2 -> LSD -> Ketamine -> CustomDrops",
        FreakQuery.executeTag("sequence", rows, ctx),
    )
    assertTrue(
        FreakQuery.executeTag("sequence=dose", rows, ctx)
            .contains("Caffeine (100 mg) -> Caffeine (1 g)")
    )
    assertTrue(FreakQuery.executeTag("sequence=time", rows, ctx).contains("+2h 0m"))
    assertTrue(
        FreakQuery.executeTag("sequence=patterns | lines", rows, ctx).contains("Caffeine -> LSD")
    )
    assertTrue(FreakQuery.executeTag("sequence=after:Caffeine", rows, ctx).contains("LSD"))
    assertTrue(FreakQuery.executeTag("sequence=before:Ketamine", rows, ctx).contains("LSD"))
    assertEquals("4h 0m", FreakQuery.executeTag("since", rows, ctx))
    assertEquals(
        4,
        Metrics.apply(rows, QueryPlan(metrics = mutableListOf("substances_count")), ctx),
    )
    assertTrue(
        Metrics.apply(rows, QueryPlan(metrics = mutableListOf("avg_gap")), ctx)
            .toString()
            .contains("h")
    )
  }

  @Test
  fun renderersJsonOptionsAndTemplateRenderWorkSafely() {
    val rows = sampleRows()
    assertTrue(FreakQuery.loadLogs(ByteArrayInputStream("".toByteArray())).isEmpty())
    assertTrue(FreakQuery.loadLogs("plain invalid input").isEmpty())

    val optsOut = FreakQuery.query("timeline | route | site | parens=false | compact=true", rows)
    assertTrue(optsOut.contains("oral") && optsOut.contains("cup") && !optsOut.contains("("))

    val tpl =
        FreakQuery.render(
            "v={{version}} {{json|version}} {{}} {{unknowncmd}} {{unclosed",
            rows,
            FreakQueryConfig(),
        )
    assertTrue(tpl.contains("v=${FreakQuery.VERSION}"))
    assertTrue(tpl.contains(""""version":"${FreakQuery.VERSION}""""))
    assertTrue(tpl.contains("[error: unknown query 'unknowncmd']"))
    assertTrue(tpl.endsWith("{{unclosed"))

    val bounded =
        FreakQuery.render("prefix {{count}} suffix", rows, FreakQueryConfig(maxOutputLength = 9))
    assertEquals("prefix 5 ", bounded)

    val json =
        JsonRenderer.render(
            mapOf("a" to Double.NaN, "b" to "line\n\t\"q\\"),
            Context(rows, FreakQueryConfig()),
        )
    assertTrue(json.contains("\"a\":null"))
    assertTrue(json.contains("\\n\\t\\\"q\\\\"))
  }

  @Test
  fun aliasesResolveCanonicalFieldsAndValues() {
    val config = FreakQueryConfig()
    assertEquals("oral", Aliases.canonicalValue(config, "route", "po"))
    assertTrue(Aliases.sameValue(config, "route", "ORAL", "po"))
    assertEquals("tab", Aliases.rowGet(config, mapOf("measurement" to "tab"), "unit"))
    assertNull(Aliases.rowGet(config, mapOf("other" to 1), "unit"))
    assertEquals("", Aliases.norm(""))
    assertEquals("a b c", Aliases.norm("A_B-C"))
  }

  @Test
  fun loadLogsRejectsDeeplyNestedJson() {
    val open = "{\"nested\":".repeat(70)
    val close = "}".repeat(70)
    assertTrue(FreakQueryLoader.loadLogs("[${open}1$close]").isEmpty())
    assertTrue(FreakQueryLoader.loadLogs("""{"experiences":${open}1$close}""").isEmpty())
  }

  @Test
  fun orderedRows_sortsMixedLongAndStringTimestamps() {
    val config = FreakQueryConfig()
    val r3 = mapOf("substance" to "C", "time" to 3000L)
    val r1 = mapOf("substance" to "A", "time" to "1000")
    val r2 = mapOf("substance" to "B", "time" to 2000)

    val ordered = orderedRows(listOf(r3, r1, r2), config)

    assertEquals(listOf("A", "B", "C"), ordered.map { it["substance"] })
  }

  @Test
  fun rowGet_respectsCustomFieldNamesPriorityAndCanonicalFastPath() {
    val config =
        FreakQueryConfig(
            fieldNames =
                mapOf(
                    "dose" to listOf("amount", "dose"),
                    "substance" to listOf("substance", "name"),
                )
        )
    val row = mapOf("dose" to 10, "amount" to 25, "substance" to "LSD")

    assertEquals(listOf("amount", "dose"), Aliases.fieldKeys(config, "dose"))
    assertEquals(25, Aliases.rowGet(config, row, "dose"))
    assertEquals("LSD", Aliases.rowGet(config, row, "substance"))
  }

  @Test
  fun aliasMaps_initializeWithoutClearingNormCache() {
    val cacheField = Aliases::class.java.getDeclaredField("normCache").apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") val cache = cacheField.get(Aliases) as MutableMap<String, String>
    val sentinelKey = "__freakquery_norm_sentinel__"
    assertEquals("freakquery norm sentinel", Aliases.norm(sentinelKey))
    assertTrue(cache.containsKey(sentinelKey))

    assertEquals("1,4-Butanediol", GeneratedSubstanceAliases.map["1 4 bdo"])
    assertEquals("1,4-Butanediol", AnodyneAliases.normalizedMap["1 4 bdo"])
    assertEquals("1,4-Butanediol", AnodyneAliases.map["1,4-BDO"])
    assertTrue(cache.containsKey(sentinelKey))
  }

  @Test
  fun keyValueFilters_ignoreCaseForValuesWithoutAnAlias() {
    val rows =
        listOf(
            mapOf("substance" to "MyCustomSubstance", "route" to "Intramuscular", "time" to 1000L),
            mapOf("substance" to "Caffeine", "route" to "Oral", "time" to 2000L),
        )
    val ctx = Context(rows, FreakQueryConfig(), nowMs = 3000L)

    assertEquals("1", FreakQuery.executeTag("substance=MyCustomSubstance | count", rows, ctx))
    assertEquals("1", FreakQuery.executeTag("roa=intramuscular | count", rows, ctx))
    assertEquals("0", FreakQuery.executeTag("substance=MyCustom | count", rows, ctx))
  }

  @Test
  fun cleanNumber_neverUsesScientificNotation() {
    assertEquals("0.0001", cleanNumber(0.0001))
    assertEquals("0.00000000015", cleanNumber(1.5E-10))
    assertEquals("12345678.9", cleanNumber(12345678.9))
    assertEquals("100000000000000000000", cleanNumber(1.0E20))
    assertEquals("2.5", cleanNumber(2.50))
    assertEquals("100", cleanNumber(100.0))
  }

  @Test
  fun streaks_continueAcrossADayWithoutMidnight() =
      withDefaultTimeZone("America/Havana") {
        // Clocks go from 00:00 to 01:00 on 8 March 2026.
        val rows =
            (7..10).map { day ->
              mapOf("substance" to "Caffeine", "time" to utcMillis(2026, Calendar.MARCH, day, 17))
            }
        val ctx = Context(rows, FreakQueryConfig(), nowMs = utcMillis(2026, Calendar.MARCH, 11))

        assertEquals("1", FreakQuery.executeTag("streaks | group_count", rows, ctx))
      }
}
