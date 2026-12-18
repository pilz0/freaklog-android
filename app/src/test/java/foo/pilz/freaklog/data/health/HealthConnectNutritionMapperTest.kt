package foo.pilz.freaklog.data.health

import assertk.assertThat
import assertk.assertions.isCloseTo
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import foo.pilz.freaklog.testing.EntityBuilders
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Test

class HealthConnectNutritionMapperTest {
  private val t0 = Instant.parse("2026-11-04T08:00:00Z")

  private fun record(
      substance: String,
      dose: Double?,
      unit: String?,
      id: Int = 42,
      consumer: String? = null,
      endTime: Instant? = null,
  ) =
      HealthConnectNutritionMapper.toNutritionRecord(
          ingestion =
              EntityBuilders.ingestion(
                  id = id,
                  substanceName = substance,
                  time = t0,
                  endTime = endTime,
                  consumerName = consumer,
              ),
          pureDose = dose,
          unit = unit,
          zoneId = ZoneOffset.UTC,
          clientRecordVersion = 1L,
      )

  @Test
  fun `caffeine maps to caffeine with a deterministic client id`() {
    val r = record("Caffeine", 100.0, "mg")
    assertThat(r).isNotNull()
    assertThat(r?.caffeine?.inMilligrams ?: 0.0).isCloseTo(100.0, 1e-9)
    assertThat(r?.metadata?.clientRecordId).isEqualTo("freaklog-ingestion-42")
    assertThat(r?.endTime).isEqualTo(t0.plusSeconds(1))
    assertThat(r?.name).isEqualTo("Caffeine")
  }

  @Test
  fun `converts g, µg and vitamin D IU to milligrams`() {
    assertThat(record("Caffeine", 0.2, "g")?.caffeine?.inMilligrams ?: 0.0).isCloseTo(200.0, 1e-9)
    assertThat(record("Vitamin B12", 500.0, "µg")?.vitaminB12?.inMilligrams ?: 0.0)
        .isCloseTo(0.5, 1e-9)
    assertThat(record("Vitamin D3", 2000.0, "IU")?.vitaminD?.inMilligrams ?: 0.0)
        .isCloseTo(0.05, 1e-9)
  }

  @Test
  fun `resolves common aliases`() {
    assertThat(HealthConnectNutritionMapper.resolveNutrient("Magnesium Glycinate"))
        .isEqualTo(NutrientField.MAGNESIUM)
    assertThat(HealthConnectNutritionMapper.resolveNutrient("Ascorbic Acid"))
        .isEqualTo(NutrientField.VITAMIN_C)
    assertThat(HealthConnectNutritionMapper.resolveNutrient("Methylcobalamin"))
        .isEqualTo(NutrientField.VITAMIN_B12)
    assertThat(HealthConnectNutritionMapper.resolveNutrient("Folic Acid"))
        .isEqualTo(NutrientField.FOLIC_ACID)
    assertThat(HealthConnectNutritionMapper.resolveNutrient("L-Methylfolate"))
        .isEqualTo(NutrientField.FOLATE)
    assertThat(record("Magnesium Glycinate", 200.0, "mg")?.magnesium?.inMilligrams ?: 0.0)
        .isCloseTo(200.0, 1e-9)
  }

  @Test
  fun `non nutrition substances are skipped`() {
    assertThat(record("LSD", 100.0, "µg")).isNull()
    assertThat(record("Ibuprofen", 400.0, "mg")).isNull()
  }

  @Test
  fun `ineligible inputs are skipped`() {
    assertThat(record("Caffeine", 100.0, "mg", consumer = "Alex")).isNull()
    assertThat(record("Caffeine", 100.0, "mg", id = 0)).isNull()
    assertThat(record("Caffeine", 2.0, "pills")).isNull()
    assertThat(record("Caffeine", 2.0, "ml")).isNull()
    assertThat(record("Magnesium", 200.0, "IU")).isNull()
    assertThat(record("Caffeine", 0.0, "mg")).isNull()
    assertThat(record("Caffeine", -1.0, "mg")).isNull()
    assertThat(record("Caffeine", Double.NaN, "mg")).isNull()
    assertThat(record("Caffeine", 101.0, "g")).isNull()
    assertThat(record("Caffeine", null, "mg")).isNull()
  }

  @Test
  fun `keeps a later end time and falls back otherwise`() {
    val end = t0.plusSeconds(3600)
    assertThat(record("Caffeine", 100.0, "mg", endTime = end)?.endTime).isEqualTo(end)
    assertThat(record("Caffeine", 100.0, "mg", endTime = t0)?.endTime).isEqualTo(t0.plusSeconds(1))
  }
}
