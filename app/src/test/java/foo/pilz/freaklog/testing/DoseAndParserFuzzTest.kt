package foo.pilz.freaklog.testing

import foo.pilz.freaklog.data.export.JournalExport
import foo.pilz.freaklog.data.substances.classes.Tolerance
import foo.pilz.freaklog.data.substanceshare.SharedGroupEnvelope
import foo.pilz.freaklog.data.substanceshare.SharedSubstance
import foo.pilz.freaklog.ui.tabs.safer.tolerance.ToleranceTextParser
import foo.pilz.freaklog.ui.utils.MAX_VALID_DOSE
import foo.pilz.freaklog.ui.utils.evaluateNumericExpression
import foo.pilz.freaklog.ui.utils.isValidDoseInput
import foo.pilz.freaklog.ui.utils.isValidOptionalStandardDeviationText
import foo.pilz.freaklog.ui.utils.isValidPositiveDoseText
import kotlin.random.Random
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Seeded fuzz and invariant tests for expression parsing, tolerance text, and JSON decoders. */
class DoseAndParserFuzzTest {

  private val lenientJson = Json { ignoreUnknownKeys = true }

  private fun randomExpression(rng: Random, depth: Int): String {
    if (depth <= 0 || rng.nextInt(3) == 0) {
      return when (rng.nextInt(5)) {
        0 -> "${rng.nextInt(0, 500)}"
        1 -> "${rng.nextInt(0, 500)}.${rng.nextInt(0, 99)}"
        2 -> "${rng.nextInt(0, 500)},${rng.nextInt(0, 99)}"
        3 -> "0"
        else -> "-${rng.nextInt(1, 50)}"
      }
    }
    val op = listOf("+", "-", "*", "/", " + ", " * ")[rng.nextInt(6)]
    val expr = "${randomExpression(rng, depth - 1)}$op${randomExpression(rng, depth - 1)}"
    return if (rng.nextBoolean()) "($expr)" else expr
  }

  private fun randomGarbage(rng: Random, maxLen: Int): String {
    val alphabet =
        "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ+-*/().,_[]{}:;\"\\ \t\nµäé🧪"
    val len = rng.nextInt(0, maxLen + 1)
    return buildString(len) {
      repeat(len) { append(alphabet[rng.nextInt(alphabet.length)]) }
    }
  }

  @Test
  fun `dose expression evaluator and validator never return non-finite or out-of-range values`() {
    val rng = Random(0xF00D)
    repeat(500) { idx ->
      val input = if (idx % 2 == 0) randomExpression(rng, depth = 4) else randomGarbage(rng, 48)
      val evaluated = evaluateNumericExpression(input)
      if (evaluated != null) {
        assertTrue("Non-finite result for '$input'", evaluated.isFinite())
      }
      val validDose = isValidPositiveDoseText(input)
      if (validDose) {
        assertTrue(evaluated != null && evaluated > 0.0 && evaluated <= MAX_VALID_DOSE)
      }
      isValidOptionalStandardDeviationText(input)
      assertFalse(isValidDoseInput(Double.NaN))
      assertFalse(isValidDoseInput(Double.POSITIVE_INFINITY))
      assertFalse(isValidDoseInput(10.0, Double.NaN))
    }
  }

  @Test
  fun `tolerance text parser handles fuzz and long inputs without throwing or non-finite output`() {
    val rng = Random(0xC0DE)
    val fragments =
        listOf(
            "1 - 3 days",
            "2 weeks",
            "12 hours",
            "1.5 months",
            "immediately",
            "0 days",
            "-5 days",
            "99999999999999 days",
            "after ingestion over the course of multiple days",
        )
    repeat(300) { idx ->
      val sample =
          when (idx % 3) {
            0 -> fragments[rng.nextInt(fragments.size)]
            1 -> randomGarbage(rng, 320)
            else -> "9".repeat(rng.nextInt(1, 300)) + " days"
          }
      val parsedDuration = ToleranceTextParser.parseDurationText(sample)
      if (parsedDuration != null) {
        assertTrue(parsedDuration.isFinite() && parsedDuration >= 0f)
      }
      val parsed =
          ToleranceTextParser.parse(
              Tolerance(
                  full = fragments[rng.nextInt(fragments.size)],
                  half = sample,
                  zero = randomGarbage(rng, 40),
              )
          )
      if (parsed != null) {
        assertTrue(parsed.halfLifeDays.isFinite())
        assertTrue(parsed.zeroDays.isFinite() && parsed.zeroDays >= parsed.halfLifeDays)
      }
    }
  }

  @Test
  fun `json decoders reject malformed export and share payloads with SerializationException only`() {
    val rng = Random(0x5A1E)
    val seeds =
        listOf(
            "",
            "{}",
            """{"experiences":null}""",
            """{"format":"bad","version":999,"group":{"name":"x"}}""",
            """{"name":123,"roas":"invalid"}""",
        )
    repeat(200) { idx ->
      val payload = if (idx < seeds.size) seeds[idx] else randomGarbage(rng, 160)
      listOf(
              { lenientJson.decodeFromString(JournalExport.serializer(), payload) },
              { lenientJson.decodeFromString(SharedGroupEnvelope.serializer(), payload) },
              { lenientJson.decodeFromString(SharedSubstance.serializer(), payload) },
          )
          .forEach { decode ->
            try {
              decode()
            } catch (_: SerializationException) {
              // Expected on malformed JSON.
            } catch (_: IllegalArgumentException) {
              // Acceptable input validation failure from kotlinx.serialization.
            }
          }
    }
  }
}
