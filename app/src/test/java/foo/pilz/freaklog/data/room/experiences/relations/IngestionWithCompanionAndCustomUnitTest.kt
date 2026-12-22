package foo.pilz.freaklog.data.room.experiences.relations

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.substances.AdministrationRoute
import java.time.Instant
import org.junit.Test

class IngestionWithCompanionAndCustomUnitTest {
  private val now = Instant.parse("2026-05-01T12:00:00Z")

  private fun ingestion(customUnitId: Int?) =
      Ingestion(
          id = 1,
          experienceId = 1,
          substanceName = "Substance",
          time = now,
          administrationRoute = AdministrationRoute.ORAL,
          dose = 2.0,
          isDoseAnEstimate = false,
          estimatedDoseStandardDeviation = 0.5,
          units = "pill",
          notes = null,
          stomachFullness = null,
          consumerName = null,
          customUnitId = customUnitId,
      )

  @Test
  fun `pureDose and sd are null when custom unit has no dose or is missing`() {
    val unitWithoutDose =
        CustomUnit(
            id = 7,
            substanceName = "Substance",
            name = "Mystery pill",
            creationDate = now,
            administrationRoute = AdministrationRoute.ORAL,
            dose = null,
            estimatedDoseStandardDeviation = null,
            isEstimate = false,
            isArchived = false,
            unit = "pill",
            originalUnit = "mg",
            note = "",
        )
    val withNullDoseUnit =
        IngestionWithCompanionAndCustomUnit(
            ingestion = ingestion(customUnitId = 7),
            substanceCompanion = null,
            customUnit = unitWithoutDose,
        )
    assertThat(withNullDoseUnit.pureDose).isNull()
    assertThat(withNullDoseUnit.pureDoseStandardDeviation).isNull()

    val withMissingUnit =
        IngestionWithCompanionAndCustomUnit(
            ingestion = ingestion(customUnitId = 99),
            substanceCompanion = null,
            customUnit = null,
        )
    assertThat(withMissingUnit.pureDose).isNull()
    assertThat(withMissingUnit.pureDoseStandardDeviation).isNull()
  }

  @Test
  fun `pureDose and sd pass through raw ingestion values when no custom unit is referenced`() {
    val plain =
        IngestionWithCompanionAndCustomUnit(
            ingestion = ingestion(customUnitId = null).copy(units = "mg"),
            substanceCompanion = null,
            customUnit = null,
        )
    assertThat(plain.pureDose).isEqualTo(2.0)
    assertThat(plain.pureDoseStandardDeviation).isEqualTo(0.5)
  }
}
