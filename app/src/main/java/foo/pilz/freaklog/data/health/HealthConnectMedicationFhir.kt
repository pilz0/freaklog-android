package foo.pilz.freaklog.data.health

import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.ui.tabs.search.substance.roa.toReadableString
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Optional details the user chose to put on their FHIR `Patient` record. */
data class FhirPatientDetails(val name: String = "", val birthDate: LocalDate? = null)

/**
 * Builds FHIR R4 `MedicationStatement` and `Patient` JSON payloads for Health Connect Personal
 * Health Records from logged medicinal [Ingestion] rows.
 */
object HealthConnectMedicationFhir {
  const val DATA_SOURCE_FHIR_BASE_URI = "https://freaklog.app/fhir/r4/"
  const val DATA_SOURCE_DISPLAY_NAME = "Freaklog"
  const val PATIENT_ID = "self"
  private const val MAX_NOTE_LENGTH = 500

  fun resourceId(ingestionId: Int): String = "freaklog-ingestion-$ingestionId"

  fun buildSelfPatientJson(details: FhirPatientDetails = FhirPatientDetails()): String =
      buildJsonObject {
            put("resourceType", "Patient")
            put("id", PATIENT_ID)
            put("active", true)
            val name = details.name.trim()
            if (name.isNotEmpty()) {
              putJsonArray("name") { add(buildJsonObject { put("text", name) }) }
            }
            details.birthDate?.let { put("birthDate", it.toString()) }
          }
          .toString()

  fun buildMedicationStatementJson(
      ingestion: Ingestion,
      pureDose: Double?,
      unit: String?,
      zoneId: ZoneId = ZoneId.systemDefault(),
  ): String? {
    if (ingestion.id <= 0 || !ingestion.consumerName.isNullOrBlank()) return null
    val medicationText = formatMedicationText(ingestion)
    if (medicationText.isBlank()) return null

    val startIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(ingestion.time.atZone(zoneId))
    val endInstant = ingestion.endTime?.takeIf { it.isAfter(ingestion.time) }
    val validDose = pureDose?.takeIf { it.isFinite() && it > 0.0 }
    val trimmedUnit = unit?.trim()?.takeIf { it.isNotEmpty() }

    return buildJsonObject {
          put("resourceType", "MedicationStatement")
          put("id", resourceId(ingestion.id))
          put("status", "completed")
          putJsonObject("medicationCodeableConcept") { put("text", medicationText) }
          putJsonObject("subject") { put("reference", "Patient/$PATIENT_ID") }
          if (endInstant != null) {
            val endIso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(endInstant.atZone(zoneId))
            putJsonObject("effectivePeriod") {
              put("start", startIso)
              put("end", endIso)
            }
          } else {
            put("effectiveDateTime", startIso)
          }
          putJsonArray("dosage") { addDosageEntry(ingestion, validDose, trimmedUnit) }
          val trimmedNotes = ingestion.notes?.trim()?.takeIf { it.isNotEmpty() }
          if (trimmedNotes != null) {
            putJsonArray("note") {
              add(buildJsonObject { put("text", trimmedNotes.take(MAX_NOTE_LENGTH)) })
            }
          }
        }
        .toString()
  }

  private fun JsonArrayBuilder.addDosageEntry(
      ingestion: Ingestion,
      dose: Double?,
      unit: String?,
  ) {
    add(
        buildJsonObject {
          put("text", formatDosageText(ingestion, dose, unit))
          putJsonObject("route") { put("text", ingestion.administrationRoute.displayText) }
          putSiteAndDose(ingestion, dose, unit)
        }
    )
  }

  private fun JsonObjectBuilder.putSiteAndDose(
      ingestion: Ingestion,
      dose: Double?,
      unit: String?,
  ) {
    val trimmedSite = ingestion.administrationSite?.trim()?.takeIf { it.isNotEmpty() }
    if (trimmedSite != null) {
      putJsonObject("site") { put("text", trimmedSite) }
    }
    if (dose != null && unit != null) {
      putJsonArray("doseAndRate") {
        add(
            buildJsonObject {
              putJsonObject("doseQuantity") {
                put("value", dose)
                put("unit", unit)
              }
            }
        )
      }
    }
  }

  private fun formatMedicationText(ingestion: Ingestion): String {
    val base = ingestion.substanceName.trim()
    if (base.isEmpty()) return ""
    val qualifiers =
        listOfNotNull(
            ingestion.saltForm?.trim()?.takeIf { it.isNotEmpty() },
            ingestion.formulationName?.trim()?.takeIf { it.isNotEmpty() },
        )
    return if (qualifiers.isEmpty()) base else "$base (${qualifiers.joinToString(", ")})"
  }

  private fun formatDosageText(ingestion: Ingestion, dose: Double?, unit: String?): String {
    val routeText = ingestion.administrationRoute.displayText
    if (dose == null || unit == null) return routeText
    val estimatePrefix = if (ingestion.isDoseAnEstimate) "~" else ""
    return "$estimatePrefix${dose.toReadableString()} $unit $routeText"
  }
}
