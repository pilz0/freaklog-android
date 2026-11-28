package com.ndm4.freakquery

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Seeded fuzzing and algebraic property tests for FreakQuery parsing, execution, and aliases. */
class QueryFuzzAndPropertyTest {

  private fun randomToken(rng: Random): String {
    val tokens =
        listOf(
            "count",
            "sum_dose",
            "since",
            "binges",
            "streaks",
            "last",
            "first",
            "largest",
            "longest",
            "top_substances",
            "top_routes",
            "sites",
            "ratio=route",
            "substance=Caffeine",
            "roa=oral",
            "limit=2",
            "limit=-1",
            "reverse=true",
            "today",
            "week",
            "month",
            "year",
            "json",
            "pretty",
            "numbered",
            "bullets",
            "lines",
            "sequence=dose",
            "sequence=after:Caffeine",
            "badtag",
            "",
            "{{nested}}",
        )
    return tokens[rng.nextInt(tokens.size)]
  }

  @Test
  fun `query and template renderer never throw on fuzzed tags rows and length limits`() {
    val rng = Random(0xBEEF)
    val rows: List<Map<String, Any?>> =
        listOf(
            mapOf(
                "substance" to "Caffeine",
                "route" to "ORAL",
                "dose" to 100,
                "unit" to "mg",
                "time" to 1_700_000_000_000L,
            ),
            mapOf("substance" to null, "dose" to Double.NaN, "unit" to "", "time" to -5L),
            mapOf("other" to "x"),
        )
    repeat(400) { idx ->
      val tag = List(rng.nextInt(1, 6)) { randomToken(rng) }.joinToString(" | ")
      val out = FreakQuery.query(tag, rows)
      assertTrue(out.length >= 0)

      val maxLen = rng.nextInt(0, 64)
      val tpl = "{{$tag}} middle {{$tag"
      val rendered = FreakQuery.render(tpl, rows, FreakQueryConfig(maxOutputLength = maxLen))
      assertTrue(
          "Output '${rendered.length}' exceeded maxLen $maxLen at $idx",
          rendered.length <= maxLen,
      )
    }
  }

  @Test
  fun `aliases norm is idempotent lowercase and whitespace-trimmed on arbitrary strings`() {
    val rng = Random(0xA11A)
    val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-./|()[]{} \t"
    repeat(400) {
      val len = rng.nextInt(0, 40)
      val raw = buildString(len) { repeat(len) { append(chars[rng.nextInt(chars.length)]) } }
      val n1 = Aliases.norm(raw)
      val n2 = Aliases.norm(n1)
      assertEquals("norm must be idempotent for '$raw'", n1, n2)
      assertEquals(n1, n1.trim())
      assertTrue(n1.none { it in 'A'..'Z' })
    }
  }
}
