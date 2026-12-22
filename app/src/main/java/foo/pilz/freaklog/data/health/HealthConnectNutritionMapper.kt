package foo.pilz.freaklog.data.health

import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.substances.classes.roa.DoseUnits
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class NutrientField {
  CAFFEINE,
  MAGNESIUM,
  ZINC,
  IRON,
  CALCIUM,
  POTASSIUM,
  SODIUM,
  SELENIUM,
  COPPER,
  MANGANESE,
  CHROMIUM,
  IODINE,
  PHOSPHORUS,
  BIOTIN,
  FOLATE,
  FOLIC_ACID,
  NIACIN,
  PANTOTHENIC_ACID,
  RIBOFLAVIN,
  THIAMIN,
  VITAMIN_A,
  VITAMIN_B6,
  VITAMIN_B12,
  VITAMIN_C,
  VITAMIN_D,
  VITAMIN_E,
  VITAMIN_K,
}

/**
 * Maps logged ingestions of caffeine, vitamins, and minerals into Health Connect [NutritionRecord]
 * instances with deterministic client record IDs so edits and deletes stay idempotent.
 */
object HealthConnectNutritionMapper {
  /** Health Connect rejects [NutritionRecord] nutrient values above 100 g. */
  private const val MAX_NUTRIENT_MG = 100_000.0
  private const val VITAMIN_D_IU_TO_MG = 0.000025
  private val whitespaceOrDash = Regex("[\\s-]+")
  private val lastClientRecordVersion = AtomicLong(0L)

  fun nextClientRecordVersion(): Long = lastClientRecordVersion.updateAndGet { prev ->
    maxOf(prev + 1L, System.currentTimeMillis())
  }

  private val aliasToField: Map<String, NutrientField> =
      mapOf(
          "caffeine" to NutrientField.CAFFEINE,
          "magnesium" to NutrientField.MAGNESIUM,
          "magnesium glycinate" to NutrientField.MAGNESIUM,
          "magnesium citrate" to NutrientField.MAGNESIUM,
          "magnesium l threonate" to NutrientField.MAGNESIUM,
          "magnesium oxide" to NutrientField.MAGNESIUM,
          "magnesium malate" to NutrientField.MAGNESIUM,
          "magnesium taurate" to NutrientField.MAGNESIUM,
          "zinc" to NutrientField.ZINC,
          "zinc picolinate" to NutrientField.ZINC,
          "zinc glycinate" to NutrientField.ZINC,
          "zinc citrate" to NutrientField.ZINC,
          "zinc gluconate" to NutrientField.ZINC,
          "iron" to NutrientField.IRON,
          "ferrous sulfate" to NutrientField.IRON,
          "iron bisglycinate" to NutrientField.IRON,
          "calcium" to NutrientField.CALCIUM,
          "calcium citrate" to NutrientField.CALCIUM,
          "calcium carbonate" to NutrientField.CALCIUM,
          "potassium" to NutrientField.POTASSIUM,
          "potassium citrate" to NutrientField.POTASSIUM,
          "potassium chloride" to NutrientField.POTASSIUM,
          "sodium" to NutrientField.SODIUM,
          "selenium" to NutrientField.SELENIUM,
          "copper" to NutrientField.COPPER,
          "manganese" to NutrientField.MANGANESE,
          "chromium" to NutrientField.CHROMIUM,
          "chromium picolinate" to NutrientField.CHROMIUM,
          "iodine" to NutrientField.IODINE,
          "potassium iodide" to NutrientField.IODINE,
          "phosphorus" to NutrientField.PHOSPHORUS,
          "biotin" to NutrientField.BIOTIN,
          "vitamin b7" to NutrientField.BIOTIN,
          "folate" to NutrientField.FOLATE,
          "methylfolate" to NutrientField.FOLATE,
          "l methylfolate" to NutrientField.FOLATE,
          "vitamin b9" to NutrientField.FOLATE,
          "folic acid" to NutrientField.FOLIC_ACID,
          "niacin" to NutrientField.NIACIN,
          "niacinamide" to NutrientField.NIACIN,
          "nicotinamide" to NutrientField.NIACIN,
          "vitamin b3" to NutrientField.NIACIN,
          "pantothenic acid" to NutrientField.PANTOTHENIC_ACID,
          "vitamin b5" to NutrientField.PANTOTHENIC_ACID,
          "riboflavin" to NutrientField.RIBOFLAVIN,
          "vitamin b2" to NutrientField.RIBOFLAVIN,
          "thiamin" to NutrientField.THIAMIN,
          "thiamine" to NutrientField.THIAMIN,
          "vitamin b1" to NutrientField.THIAMIN,
          "vitamin a" to NutrientField.VITAMIN_A,
          "retinol" to NutrientField.VITAMIN_A,
          "vitamin b6" to NutrientField.VITAMIN_B6,
          "pyridoxine" to NutrientField.VITAMIN_B6,
          "p5p" to NutrientField.VITAMIN_B6,
          "pyridoxal 5 phosphate" to NutrientField.VITAMIN_B6,
          "vitamin b12" to NutrientField.VITAMIN_B12,
          "cobalamin" to NutrientField.VITAMIN_B12,
          "methylcobalamin" to NutrientField.VITAMIN_B12,
          "cyanocobalamin" to NutrientField.VITAMIN_B12,
          "hydroxocobalamin" to NutrientField.VITAMIN_B12,
          "vitamin c" to NutrientField.VITAMIN_C,
          "ascorbic acid" to NutrientField.VITAMIN_C,
          "vitamin d" to NutrientField.VITAMIN_D,
          "vitamin d3" to NutrientField.VITAMIN_D,
          "vitamin d2" to NutrientField.VITAMIN_D,
          "cholecalciferol" to NutrientField.VITAMIN_D,
          "ergocalciferol" to NutrientField.VITAMIN_D,
          "vitamin e" to NutrientField.VITAMIN_E,
          "tocopherol" to NutrientField.VITAMIN_E,
          "alpha tocopherol" to NutrientField.VITAMIN_E,
          "vitamin k" to NutrientField.VITAMIN_K,
          "vitamin k1" to NutrientField.VITAMIN_K,
          "vitamin k2" to NutrientField.VITAMIN_K,
          "menaquinone" to NutrientField.VITAMIN_K,
          "phylloquinone" to NutrientField.VITAMIN_K,
      )

  fun clientRecordId(ingestionId: Int): String = "freaklog-ingestion-$ingestionId"

  fun resolveNutrient(substanceName: String): NutrientField? {
    val normalized =
        substanceName.trim().lowercase(Locale.ROOT).replace(whitespaceOrDash, " ").trim()
    return aliasToField[normalized]
  }

  fun toMilligrams(dose: Double?, unit: String?, nutrient: NutrientField): Double? {
    if (dose == null || !dose.isFinite() || dose <= 0.0) return null
    val trimmedUnit = unit?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val mg =
        if (nutrient == NutrientField.VITAMIN_D && trimmedUnit.equals("iu", ignoreCase = true)) {
          dose * VITAMIN_D_IU_TO_MG
        } else {
          val (baseUnit, factor) = DoseUnits.toBase(trimmedUnit) ?: return null
          if (baseUnit != "mg") return null
          dose * factor
        }
    return mg.takeIf { it.isFinite() && it > 0.0 && it <= MAX_NUTRIENT_MG }
  }

  fun toNutritionRecord(
      ingestion: Ingestion,
      pureDose: Double?,
      unit: String?,
      zoneId: ZoneId = ZoneId.systemDefault(),
      clientRecordVersion: Long = nextClientRecordVersion(),
  ): NutritionRecord? {
    if (ingestion.id <= 0 || !ingestion.consumerName.isNullOrBlank()) return null
    val nutrient = resolveNutrient(ingestion.substanceName) ?: return null
    val mg = toMilligrams(pureDose, unit, nutrient) ?: return null
    val startTime = ingestion.time
    val endTime = ingestion.endTime?.takeIf { it.isAfter(startTime) } ?: startTime.plusSeconds(1)
    val mass = Mass.milligrams(mg)
    fun pick(field: NutrientField): Mass? = if (nutrient == field) mass else null

    return NutritionRecord(
        startTime = startTime,
        startZoneOffset = zoneId.rules.getOffset(startTime),
        endTime = endTime,
        endZoneOffset = zoneId.rules.getOffset(endTime),
        metadata =
            Metadata.manualEntry(
                clientRecordId = clientRecordId(ingestion.id),
                clientRecordVersion = clientRecordVersion,
            ),
        name = ingestion.substanceName.trim(),
        biotin = pick(NutrientField.BIOTIN),
        caffeine = pick(NutrientField.CAFFEINE),
        calcium = pick(NutrientField.CALCIUM),
        chromium = pick(NutrientField.CHROMIUM),
        copper = pick(NutrientField.COPPER),
        folate = pick(NutrientField.FOLATE),
        folicAcid = pick(NutrientField.FOLIC_ACID),
        iodine = pick(NutrientField.IODINE),
        iron = pick(NutrientField.IRON),
        magnesium = pick(NutrientField.MAGNESIUM),
        manganese = pick(NutrientField.MANGANESE),
        niacin = pick(NutrientField.NIACIN),
        pantothenicAcid = pick(NutrientField.PANTOTHENIC_ACID),
        phosphorus = pick(NutrientField.PHOSPHORUS),
        potassium = pick(NutrientField.POTASSIUM),
        riboflavin = pick(NutrientField.RIBOFLAVIN),
        selenium = pick(NutrientField.SELENIUM),
        sodium = pick(NutrientField.SODIUM),
        thiamin = pick(NutrientField.THIAMIN),
        vitaminA = pick(NutrientField.VITAMIN_A),
        vitaminB6 = pick(NutrientField.VITAMIN_B6),
        vitaminB12 = pick(NutrientField.VITAMIN_B12),
        vitaminC = pick(NutrientField.VITAMIN_C),
        vitaminD = pick(NutrientField.VITAMIN_D),
        vitaminE = pick(NutrientField.VITAMIN_E),
        vitaminK = pick(NutrientField.VITAMIN_K),
        zinc = pick(NutrientField.ZINC),
    )
  }
}
