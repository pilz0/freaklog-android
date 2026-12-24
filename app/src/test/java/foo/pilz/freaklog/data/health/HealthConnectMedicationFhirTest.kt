package foo.pilz.freaklog.data.health

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.testing.EntityBuilders
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class HealthConnectMedicationFhirTest {
  private val t0 = Instant.parse("2026-11-04T08:00:00Z")

  private fun build(
      ingestion: Ingestion,
      dose: Double? = 20.0,
      unit: String? = "mg",
  ): JsonObject? =
      HealthConnectMedicationFhir.buildMedicationStatementJson(
              ingestion,
              dose,
              unit,
              ZoneOffset.UTC,
          )
          ?.let { Json.parseToJsonElement(it).jsonObject }

  private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content

  @Test
  fun `builds a valid MedicationStatement`() {
    val ing =
        EntityBuilders.ingestion(
                id = 42,
                substanceName = "Methylphenidate",
                time = t0,
                notes = "x".repeat(600),
                administrationSite = "Left",
            )
            .copy(saltForm = "HCl", formulationName = "ER")
    val json = build(ing)
    assertThat(json).isNotNull()
    json ?: return
    assertThat(json.str("resourceType")).isEqualTo("MedicationStatement")
    assertThat(json.str("id")).isEqualTo("freaklog-ingestion-42")
    assertThat(json.str("status")).isEqualTo("completed")
    assertThat(json.getValue("subject").jsonObject.str("reference")).isEqualTo("Patient/self")
    assertThat(json.getValue("medicationCodeableConcept").jsonObject.str("text"))
        .isEqualTo("Methylphenidate (HCl, ER)")
    val dosage = json.getValue("dosage").jsonArray[0].jsonObject
    assertThat(dosage.getValue("route").jsonObject.str("text")).isEqualTo("Oral")
    assertThat(dosage.getValue("site").jsonObject.str("text")).isEqualTo("Left")
    val quantity =
        dosage.getValue("doseAndRate").jsonArray[0].jsonObject.getValue("doseQuantity").jsonObject
    assertThat(quantity.getValue("value").jsonPrimitive.double).isEqualTo(20.0)
    assertThat(quantity.str("unit")).isEqualTo("mg")
    assertThat(json.getValue("note").jsonArray[0].jsonObject.str("text").length).isEqualTo(500)
  }

  @Test
  fun `plain name without qualifiers or dose`() {
    val json = build(EntityBuilders.ingestion(id = 1, substanceName = "Sertraline"), dose = null)
    assertThat(json?.getValue("medicationCodeableConcept")?.jsonObject?.str("text"))
        .isEqualTo("Sertraline")
    val dosage = json?.getValue("dosage")?.jsonArray?.get(0)?.jsonObject
    assertThat(dosage?.containsKey("doseAndRate")).isEqualTo(false)
    assertThat(json?.containsKey("note")).isEqualTo(false)
  }

  @Test
  fun `effective time is either a dateTime or a period, never both`() {
    val point = build(EntityBuilders.ingestion(id = 1, time = t0))
    assertThat(point?.containsKey("effectiveDateTime") == true).isTrue()
    assertThat(point?.containsKey("effectivePeriod") == true).isFalse()
    assertThat(point?.str("effectiveDateTime")).isEqualTo("2026-11-04T08:00:00Z")

    val range = build(EntityBuilders.ingestion(id = 1, time = t0, endTime = t0.plusSeconds(60)))
    assertThat(range?.containsKey("effectiveDateTime") == true).isFalse()
    assertThat(range?.getValue("effectivePeriod")?.jsonObject?.str("end"))
        .isEqualTo("2026-11-04T08:01:00Z")
  }

  @Test
  fun `other consumers and unsaved ingestions are skipped`() {
    assertThat(build(EntityBuilders.ingestion(id = 1, consumerName = "Alex"))).isNull()
    assertThat(build(EntityBuilders.ingestion(id = 0))).isNull()
  }

  @Test
  fun `self patient is a minimal FHIR Patient`() {
    val patient =
        Json.parseToJsonElement(HealthConnectMedicationFhir.buildSelfPatientJson()).jsonObject
    assertThat(patient.str("resourceType")).isEqualTo("Patient")
    assertThat(patient.str("id")).isEqualTo("self")
    assertThat("name" in patient).isFalse()
    assertThat("birthDate" in patient).isFalse()
  }

  @Test
  fun `self patient carries the optional name and date of birth`() {
    val json =
        HealthConnectMedicationFhir.buildSelfPatientJson(
            FhirPatientDetails(name = " Alex Doe ", birthDate = LocalDate.of(1990, 2, 3))
        )
    val patient = Json.parseToJsonElement(json).jsonObject
    assertThat(patient.getValue("name").jsonArray.single().jsonObject.str("text"))
        .isEqualTo("Alex Doe")
    assertThat(patient.str("birthDate")).isEqualTo("1990-02-03")
  }
}
