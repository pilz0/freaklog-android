package foo.pilz.freaklog.data.health

import android.content.Context
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.MealType
import foo.pilz.freaklog.ui.utils.readHealthRecords
import java.time.Duration
import java.time.Instant

data class BloodGlucoseReading(
    val id: String,
    val time: Instant,
    val mgPerDl: Double,
    val mmolPerL: Double,
    val relationToMeal: String? = null,
    val mealType: String? = null,
    val specimenSource: String? = null,
)

object BloodGlucoseHealthConnect {
  val readPermission: String = HealthPermission.getReadPermission(BloodGlucoseRecord::class)
  val permissions: Set<String> =
      setOf(
          readPermission,
          HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY,
      )

  suspend fun read(context: Context, start: Instant, end: Instant): List<BloodGlucoseReading> =
      readHealthRecords(context, BloodGlucoseRecord::class, start, end, lookback = Duration.ZERO)
          .filter { !it.time.isBefore(start) && !it.time.isAfter(end) }
          .map { it.toBloodGlucoseReading() }
          .sortedBy { it.time }
}

internal fun BloodGlucoseRecord.toBloodGlucoseReading(): BloodGlucoseReading =
    BloodGlucoseReading(
        id = metadata.id,
        time = time,
        mgPerDl = level.inMilligramsPerDeciliter,
        mmolPerL = level.inMillimolesPerLiter,
        relationToMeal = relationToMealLabel(relationToMeal),
        mealType = mealTypeLabel(mealType),
        specimenSource = specimenSourceLabel(specimenSource),
    )

internal fun relationToMealLabel(relationToMeal: Int): String? =
    when (relationToMeal) {
      BloodGlucoseRecord.RELATION_TO_MEAL_GENERAL -> "general"
      BloodGlucoseRecord.RELATION_TO_MEAL_FASTING -> "fasting"
      BloodGlucoseRecord.RELATION_TO_MEAL_BEFORE_MEAL -> "before_meal"
      BloodGlucoseRecord.RELATION_TO_MEAL_AFTER_MEAL -> "after_meal"
      else -> null
    }

internal fun mealTypeLabel(mealType: Int): String? =
    when (mealType) {
      MealType.MEAL_TYPE_BREAKFAST -> "breakfast"
      MealType.MEAL_TYPE_LUNCH -> "lunch"
      MealType.MEAL_TYPE_DINNER -> "dinner"
      MealType.MEAL_TYPE_SNACK -> "snack"
      else -> null
    }

internal fun specimenSourceLabel(specimenSource: Int): String? =
    when (specimenSource) {
      BloodGlucoseRecord.SPECIMEN_SOURCE_INTERSTITIAL_FLUID -> "interstitial_fluid"
      BloodGlucoseRecord.SPECIMEN_SOURCE_CAPILLARY_BLOOD -> "capillary_blood"
      BloodGlucoseRecord.SPECIMEN_SOURCE_PLASMA -> "plasma"
      BloodGlucoseRecord.SPECIMEN_SOURCE_SERUM -> "serum"
      BloodGlucoseRecord.SPECIMEN_SOURCE_TEARS -> "tears"
      BloodGlucoseRecord.SPECIMEN_SOURCE_WHOLE_BLOOD -> "whole_blood"
      else -> null
    }
