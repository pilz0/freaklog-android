package foo.pilz.freaklog.data.room.experiences.relations

import foo.pilz.freaklog.data.room.experiences.entities.CustomCategoryAssignment
import foo.pilz.freaklog.data.room.experiences.entities.CustomCrossTolerance
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteraction
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteractionSeverity
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteractionTargetType
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoa
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoaDose
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoaDuration
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.roa.Bioavailability
import foo.pilz.freaklog.data.substances.classes.roa.DurationRange
import foo.pilz.freaklog.data.substances.classes.roa.DurationUnits
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomSubstanceWithDurationsTest {

  private val json = Json { ignoreUnknownKeys = true }

  private fun sampleCustomSubstanceWithDurations(
      onset: DurationRange
  ): CustomSubstanceWithDurations {
    val sub =
        CustomSubstance(
            id = 7,
            name = "2C-B-FLY",
            units = "mg",
            description = "Phenethylamine",
            summary = "Short summary",
            toleranceFull = "1d",
            toleranceHalf = "3d",
            toleranceZero = "7d",
            effectsText = "Visuals",
            generalRisks = "Vasoconstriction",
            longTermRisks = "Unknown",
        )
    val total = DurationRange(min = 6f, max = 10f, units = DurationUnits.HOURS)
    return CustomSubstanceWithDurations(
        substance = sub,
        durations =
            listOf(
                CustomRoaDuration(
                    route = AdministrationRoute.ORAL,
                    customSubstanceId = 7,
                    onset = onset,
                    comeup = null,
                    peak = null,
                    offset = null,
                    total = total,
                )
            ),
        doses =
            listOf(
                CustomRoaDose(
                    customSubstanceId = 7,
                    route = AdministrationRoute.ORAL,
                    units = "mg",
                    lightMin = 5.0,
                    commonMin = 10.0,
                    strongMin = 18.0,
                    heavyMin = 25.0,
                )
            ),
        roas =
            listOf(
                CustomRoa(
                    customSubstanceId = 7,
                    route = AdministrationRoute.ORAL,
                    bioavailability = Bioavailability(min = 40.0, max = 70.0),
                )
            ),
        interactions =
            listOf(
                CustomInteraction(
                    customSubstanceId = 7,
                    severity = CustomInteractionSeverity.DANGEROUS,
                    targetType = CustomInteractionTargetType.SUBSTANCE,
                    targetName = "Tramadol",
                )
            ),
        categories =
            listOf(CustomCategoryAssignment(customSubstanceId = 7, categoryName = "psychedelic")),
        crossTolerances =
            listOf(CustomCrossTolerance(customSubstanceId = 7, categoryName = "phenethylamine")),
    )
  }

  @Test
  fun `toSerializable round-trips through JSON and back to entity`() {
    val onset = DurationRange(min = 20f, max = 60f, units = DurationUnits.MINUTES)
    val orig = sampleCustomSubstanceWithDurations(onset)

    val dto = orig.toSerializable()
    val encoded = json.encodeToString(CustomSubstanceWithDurationsSerializable.serializer(), dto)
    val decoded =
        json.decodeFromString(CustomSubstanceWithDurationsSerializable.serializer(), encoded)
    val roundTripped = decoded.toEntity()

    assertEquals("2C-B-FLY", roundTripped.substance.name)
    assertEquals("Short summary", roundTripped.substance.summary)
    assertEquals("7d", roundTripped.substance.toleranceZero)
    assertEquals(1, roundTripped.durations.size)
    assertEquals(onset, roundTripped.durations.single().onset)
    assertEquals(10.0, roundTripped.doses.single().commonMin ?: 0.0, 0.001)
    assertEquals(40.0, roundTripped.roas.single().bioavailability?.min ?: 0.0, 0.001)
    assertEquals("Tramadol", roundTripped.interactions.single().targetName)
    assertEquals("psychedelic", roundTripped.categories.single().categoryName)
    assertEquals("phenethylamine", roundTripped.crossTolerances.single().categoryName)
  }

  @Test
  fun `durations without doses or bioavailability omit empty dose and roa rows`() {
    val dto =
        CustomSubstanceWithDurationsSerializable(
            name = "Plain",
            units = "mg",
            description = "",
            durations =
                listOf(
                    CustomRoaDurationSerializable(
                        route = AdministrationRoute.INSUFFLATED,
                        onset = DurationRange(5f, 10f, DurationUnits.MINUTES),
                    )
                ),
        )
    val entity = dto.toEntity()
    assertEquals(1, entity.durations.size)
    assertTrue(entity.doses.isEmpty())
    assertTrue(entity.roas.isEmpty())
  }
}
