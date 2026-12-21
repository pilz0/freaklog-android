package foo.pilz.freaklog.data.health

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.BloodGlucose
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import java.time.Instant
import org.junit.Test

class BloodGlucoseHealthConnectTest {
  private val sampleTime: Instant = Instant.parse("2026-06-01T08:30:00Z")

  @Test
  fun permissionsIncludeReadBloodGlucoseAndHistory() {
    assertThat(BloodGlucoseHealthConnect.permissions)
        .containsExactlyInAnyOrder(
            HealthPermission.getReadPermission(BloodGlucoseRecord::class),
            HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY,
        )
  }

  @Test
  fun mapsRecordValuesAndKnownEnums() {
    val record =
        BloodGlucoseRecord(
            time = sampleTime,
            zoneOffset = null,
            metadata = Metadata.manualEntryWithId(id = "bg-1"),
            level = BloodGlucose.milligramsPerDeciliter(108.0),
            specimenSource = BloodGlucoseRecord.SPECIMEN_SOURCE_INTERSTITIAL_FLUID,
            mealType = MealType.MEAL_TYPE_BREAKFAST,
            relationToMeal = BloodGlucoseRecord.RELATION_TO_MEAL_AFTER_MEAL,
        )

    val reading = record.toBloodGlucoseReading()
    assertThat(reading.id).isEqualTo("bg-1")
    assertThat(reading.time).isEqualTo(sampleTime)
    assertThat(reading.mgPerDl).isEqualTo(108.0)
    assertThat(reading.mmolPerL)
        .isEqualTo(BloodGlucose.milligramsPerDeciliter(108.0).inMillimolesPerLiter)
    assertThat(reading.relationToMeal).isEqualTo("after_meal")
    assertThat(reading.mealType).isEqualTo("breakfast")
    assertThat(reading.specimenSource).isEqualTo("interstitial_fluid")
  }

  @Test
  fun mapsAllRelationToMealLabels() {
    assertThat(relationToMealLabel(BloodGlucoseRecord.RELATION_TO_MEAL_GENERAL))
        .isEqualTo("general")
    assertThat(relationToMealLabel(BloodGlucoseRecord.RELATION_TO_MEAL_FASTING))
        .isEqualTo("fasting")
    assertThat(relationToMealLabel(BloodGlucoseRecord.RELATION_TO_MEAL_BEFORE_MEAL))
        .isEqualTo("before_meal")
    assertThat(relationToMealLabel(BloodGlucoseRecord.RELATION_TO_MEAL_AFTER_MEAL))
        .isEqualTo("after_meal")
    assertThat(relationToMealLabel(BloodGlucoseRecord.RELATION_TO_MEAL_UNKNOWN)).isNull()
  }

  @Test
  fun mapsAllMealTypeLabels() {
    assertThat(mealTypeLabel(MealType.MEAL_TYPE_BREAKFAST)).isEqualTo("breakfast")
    assertThat(mealTypeLabel(MealType.MEAL_TYPE_LUNCH)).isEqualTo("lunch")
    assertThat(mealTypeLabel(MealType.MEAL_TYPE_DINNER)).isEqualTo("dinner")
    assertThat(mealTypeLabel(MealType.MEAL_TYPE_SNACK)).isEqualTo("snack")
    assertThat(mealTypeLabel(MealType.MEAL_TYPE_UNKNOWN)).isNull()
  }

  @Test
  fun mapsAllSpecimenSourceLabels() {
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_INTERSTITIAL_FLUID))
        .isEqualTo("interstitial_fluid")
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_CAPILLARY_BLOOD))
        .isEqualTo("capillary_blood")
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_PLASMA)).isEqualTo("plasma")
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_SERUM)).isEqualTo("serum")
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_TEARS)).isEqualTo("tears")
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_WHOLE_BLOOD))
        .isEqualTo("whole_blood")
    assertThat(specimenSourceLabel(BloodGlucoseRecord.SPECIMEN_SOURCE_UNKNOWN)).isNull()
  }
}
