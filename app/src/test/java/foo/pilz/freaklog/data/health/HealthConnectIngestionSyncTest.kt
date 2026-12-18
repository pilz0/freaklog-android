package foo.pilz.freaklog.data.health

import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalPersonalHealthRecordApi::class)
class HealthConnectIngestionSyncTest {
  private val repo = mockk<ExperienceRepository>()
  private val prefs = mockk<UserPreferences>()
  private val gateway = mockk<HealthConnectWriteGateway>(relaxed = true)
  private val nutritionPerm = HealthPermission.getWritePermission(NutritionRecord::class)
  private val allPerms = setOf(nutritionPerm, HealthPermission.PERMISSION_WRITE_MEDICAL_DATA)

  private fun sync(
      nutrition: Boolean = true,
      medications: Boolean = true,
      recreational: Boolean = false,
      granted: Set<String> = allPerms,
      companion: SubstanceCompanion? = null,
      customUnit: CustomUnit? = null,
  ): HealthConnectIngestionSync {
    every { prefs.hcWriteNutritionEnabledFlow } returns flowOf(nutrition)
    every { prefs.hcWriteMedicationsEnabledFlow } returns flowOf(medications)
    every { prefs.hcWriteRecreationalMedicationsFlow } returns flowOf(recreational)
    every { repo.getSubstanceCompanionFlow(any()) } returns flowOf(companion)
    coEvery { repo.getCustomUnit(any()) } returns customUnit
    every { gateway.isAvailable() } returns true
    every { gateway.isPersonalHealthRecordSupported() } returns true
    coEvery { gateway.getGrantedPermissions() } returns granted
    return HealthConnectIngestionSync(repo, prefs, gateway)
  }

  @Test
  fun `opted out does nothing`() = runTest {
    sync(nutrition = false, medications = false).syncIngestion(EntityBuilders.ingestion(id = 1))
    coVerify(exactly = 0) { gateway.getGrantedPermissions() }
    coVerify(exactly = 0) { gateway.upsertNutrition(any()) }
  }

  @Test
  fun `caffeine is written as nutrition, recreational is not a medication`() = runTest {
    sync().syncIngestion(EntityBuilders.ingestion(id = 3, substanceName = "Caffeine"))
    coVerify { gateway.upsertNutrition(any()) }
    coVerify(exactly = 0) { gateway.upsertMedicationStatement(any(), any()) }
    coVerify { gateway.deleteMedicationStatements(listOf("freaklog-ingestion-3")) }
  }

  @Test
  fun `recreational is written as a medication when included`() = runTest {
    sync(recreational = true)
        .syncIngestion(EntityBuilders.ingestion(id = 3, substanceName = "MDMA"))
    coVerify { gateway.upsertMedicationStatement(any(), any()) }
    coVerify(exactly = 0) { gateway.deleteMedicationStatements(any()) }
  }

  @Test
  fun `included recreational still skips other consumers`() = runTest {
    sync(recreational = true)
        .syncIngestion(
            EntityBuilders.ingestion(id = 3, substanceName = "MDMA", consumerName = "Alex")
        )
    coVerify(exactly = 0) { gateway.upsertMedicationStatement(any(), any()) }
    coVerify { gateway.deleteMedicationStatements(listOf("freaklog-ingestion-3")) }
  }

  @Test
  fun `custom unit dose is multiplied`() = runTest {
    val unit =
        CustomUnit(
            id = 9,
            substanceName = "Caffeine",
            name = "Espresso",
            administrationRoute = AdministrationRoute.ORAL,
            dose = 80.0,
            estimatedDoseStandardDeviation = null,
            isEstimate = false,
            isArchived = false,
            unit = "shot",
            originalUnit = "mg",
            note = "",
        )
    val record = slot<NutritionRecord>()
    coEvery { gateway.upsertNutrition(capture(record)) } returns Unit
    sync(customUnit = unit)
        .syncIngestion(
            EntityBuilders.ingestion(id = 3, dose = 2.0, units = "shot", customUnitId = 9)
        )
    assertEquals(160.0, record.captured.caffeine?.inMilligrams ?: 0.0, 1e-9)
  }

  @Test
  fun `medicinal via companion default is written as a medication`() = runTest {
    val json = slot<String>()
    coEvery { gateway.upsertMedicationStatement(capture(json), any()) } returns Unit
    sync(
            companion =
                SubstanceCompanion("Sertraline", defaultCategory = IngestionCategory.MEDICINAL)
        )
        .syncIngestion(EntityBuilders.ingestion(id = 4, substanceName = "Sertraline"))
    assertTrue(json.captured.contains("\"MedicationStatement\""))
    coVerify { gateway.deleteNutrition(listOf("freaklog-ingestion-4")) }
  }

  @Test
  fun `another consumer removes previous entries`() = runTest {
    sync()
        .syncIngestion(
            EntityBuilders.ingestion(id = 5, consumerName = "Alex")
                .copy(category = IngestionCategory.MEDICINAL)
        )
    coVerify(exactly = 0) { gateway.upsertNutrition(any()) }
    coVerify(exactly = 0) { gateway.upsertMedicationStatement(any(), any()) }
    coVerify { gateway.deleteNutrition(listOf("freaklog-ingestion-5")) }
    coVerify { gateway.deleteMedicationStatements(listOf("freaklog-ingestion-5")) }
  }

  @Test
  fun `missing permission skips that target`() = runTest {
    sync(granted = setOf(nutritionPerm))
        .syncIngestion(
            EntityBuilders.ingestion(id = 6).copy(category = IngestionCategory.MEDICINAL)
        )
    coVerify(exactly = 0) { gateway.upsertMedicationStatement(any(), any()) }
    coVerify(exactly = 0) { gateway.deleteMedicationStatements(any()) }
  }

  @Test
  fun `deletes from granted targets and swallows errors`() = runTest {
    val s = sync()
    s.deleteIngestions(listOf(1, 0, 2))
    coVerify { gateway.deleteNutrition(listOf("freaklog-ingestion-1", "freaklog-ingestion-2")) }
    coVerify {
      gateway.deleteMedicationStatements(listOf("freaklog-ingestion-1", "freaklog-ingestion-2"))
    }
    coEvery { gateway.deleteNutrition(any()) } throws IllegalStateException("boom")
    s.deleteIngestion(3)
  }
}
