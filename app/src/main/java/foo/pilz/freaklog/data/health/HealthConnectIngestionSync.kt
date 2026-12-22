package foo.pilz.freaklog.data.health

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.FhirResource
import androidx.health.connect.client.records.FhirVersion
import androidx.health.connect.client.records.MedicalResourceId
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.request.CreateMedicalDataSourceRequest
import androidx.health.connect.client.request.GetMedicalDataSourcesRequest
import androidx.health.connect.client.request.UpsertMedicalResourceRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import foo.pilz.freaklog.ui.utils.isPersonalHealthRecordSupported
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "HealthConnectSync"

internal interface HealthConnectWriteGateway {
  fun isAvailable(): Boolean

  fun isPersonalHealthRecordSupported(): Boolean

  suspend fun getGrantedPermissions(): Set<String>

  suspend fun upsertNutrition(record: NutritionRecord)

  suspend fun deleteNutrition(clientRecordIds: List<String>)

  suspend fun upsertMedicationStatement(resourceJson: String, patientJson: String)

  suspend fun deleteMedicationStatements(resourceIds: List<String>)
}

@OptIn(ExperimentalPersonalHealthRecordApi::class)
internal class AndroidHealthConnectWriteGateway(
    private val context: Context,
) : HealthConnectWriteGateway {
  private val dataSourceMutex = Mutex()
  private var cachedDataSourceId: String? = null
  private var patientUpserted = false
  private val fhirR4 = FhirVersion(4, 0, 1)

  override fun isAvailable(): Boolean = isHealthConnectAvailable(context)

  override fun isPersonalHealthRecordSupported(): Boolean = isPersonalHealthRecordSupported(context)

  override suspend fun getGrantedPermissions(): Set<String> =
      HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

  override suspend fun upsertNutrition(record: NutritionRecord) {
    HealthConnectClient.getOrCreate(context).insertRecords(listOf(record))
  }

  override suspend fun deleteNutrition(clientRecordIds: List<String>) {
    if (clientRecordIds.isEmpty()) return
    HealthConnectClient.getOrCreate(context)
        .deleteRecords(NutritionRecord::class, emptyList(), clientRecordIds)
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  override suspend fun upsertMedicationStatement(resourceJson: String, patientJson: String) {
    val client = HealthConnectClient.getOrCreate(context)
    val dataSourceId = ensureDataSourceAndPatient(client, patientJson)
    client.upsertMedicalResources(
        listOf(
            UpsertMedicalResourceRequest(
                dataSourceId = dataSourceId,
                fhirVersion = fhirR4,
                data = resourceJson,
            )
        )
    )
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  override suspend fun deleteMedicationStatements(resourceIds: List<String>) {
    if (resourceIds.isEmpty()) return
    val client = HealthConnectClient.getOrCreate(context)
    val dataSourceId = findExistingDataSourceId(client) ?: return
    val ids = resourceIds.map { resourceId ->
      MedicalResourceId(
          dataSourceId = dataSourceId,
          fhirResourceType = FhirResource.FHIR_RESOURCE_TYPE_MEDICATION_STATEMENT,
          fhirResourceId = resourceId,
      )
    }
    client.deleteMedicalResources(ids)
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  private suspend fun ensureDataSourceAndPatient(
      client: HealthConnectClient,
      patientJson: String,
  ): String = dataSourceMutex.withLock {
    val dataSourceId =
        findExistingDataSourceId(client)
            ?: client
                .createMedicalDataSource(
                    CreateMedicalDataSourceRequest(
                        fhirBaseUri = HealthConnectMedicationFhir.DATA_SOURCE_FHIR_BASE_URI.toUri(),
                        displayName = HealthConnectMedicationFhir.DATA_SOURCE_DISPLAY_NAME,
                        fhirVersion = fhirR4,
                    )
                )
                .id
                .also { cachedDataSourceId = it }
    if (!patientUpserted) {
      client.upsertMedicalResources(
          listOf(
              UpsertMedicalResourceRequest(
                  dataSourceId = dataSourceId,
                  fhirVersion = fhirR4,
                  data = patientJson,
              )
          )
      )
      patientUpserted = true
    }
    dataSourceId
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  private suspend fun findExistingDataSourceId(client: HealthConnectClient): String? {
    cachedDataSourceId?.let {
      return it
    }
    val baseUri = HealthConnectMedicationFhir.DATA_SOURCE_FHIR_BASE_URI.toUri()
    val match =
        client
            .getMedicalDataSources(GetMedicalDataSourcesRequest(listOf(context.packageName)))
            .firstOrNull { it.fhirBaseUri == baseUri }
    if (match != null) cachedDataSourceId = match.id
    return match?.id
  }
}

/**
 * Syncs newly created, edited, and deleted ingestions to Health Connect when the user explicitly
 * opted in via Health & vitals settings. Never throws, so logging never fails due to Health Connect
 * errors.
 */
@Singleton
class HealthConnectIngestionSync
internal constructor(
    private val experienceRepo: ExperienceRepository,
    private val userPreferences: UserPreferences,
    private val gateway: HealthConnectWriteGateway,
) {
  @Inject
  constructor(
      @ApplicationContext context: Context,
      experienceRepo: ExperienceRepository,
      userPreferences: UserPreferences,
  ) : this(experienceRepo, userPreferences, AndroidHealthConnectWriteGateway(context))

  private val nutritionWritePermission: String =
      HealthPermission.getWritePermission(NutritionRecord::class)

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  suspend fun syncIngestions(ingestions: List<Ingestion>) {
    val validIngestions = ingestions.filter { it.id > 0 }
    if (validIngestions.isEmpty()) return
    try {
      val writeNutrition = userPreferences.hcWriteNutritionEnabledFlow.first()
      val writeMedications = userPreferences.hcWriteMedicationsEnabledFlow.first()
      if ((!writeNutrition && !writeMedications) || !gateway.isAvailable()) return

      val granted = gateway.getGrantedPermissions()
      val canWriteNutrition = writeNutrition && nutritionWritePermission in granted
      val canWriteMedications =
          writeMedications &&
              gateway.isPersonalHealthRecordSupported() &&
              HealthPermission.PERMISSION_WRITE_MEDICAL_DATA in granted
      if (!canWriteNutrition && !canWriteMedications) return
      val includeRecreational =
          if (canWriteMedications) userPreferences.hcWriteRecreationalMedicationsFlow.first()
          else false

      for (ingestion in validIngestions) {
        try {
          val resolved = resolveDoseAndCategory(ingestion)
          if (canWriteNutrition) {
            syncNutrition(ingestion, resolved.pureDose, resolved.unit)
          }
          if (canWriteMedications) {
            syncMedication(
                ingestion = ingestion,
                includeRecreational = includeRecreational,
                category = resolved.category,
                pureDose = resolved.pureDose,
                unit = resolved.unit,
            )
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          Log.w(TAG, "Failed to sync ingestion ${ingestion.id} to Health Connect", e)
        }
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      Log.w(TAG, "Failed to sync ${validIngestions.size} ingestions to Health Connect", e)
    }
  }

  /** Re-writes every logged ingestion (past included) using the current Health Connect settings. */
  suspend fun resyncAll() {
    syncIngestions(experienceRepo.getAllIngestionsWithCompanions().map { it.ingestion })
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  suspend fun syncIngestion(ingestion: Ingestion) {
    syncIngestions(listOf(ingestion))
  }

  suspend fun deleteIngestion(ingestionId: Int) {
    deleteIngestions(listOf(ingestionId))
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  suspend fun deleteIngestions(ingestionIds: List<Int>) {
    val validIds = ingestionIds.filter { it > 0 }.distinct()
    if (validIds.isEmpty()) return
    try {
      if (!gateway.isAvailable()) return
      val granted = gateway.getGrantedPermissions()
      if (nutritionWritePermission in granted) {
        gateway.deleteNutrition(validIds.map(HealthConnectNutritionMapper::clientRecordId))
      }
      if (
          gateway.isPersonalHealthRecordSupported() &&
              HealthPermission.PERMISSION_WRITE_MEDICAL_DATA in granted
      ) {
        gateway.deleteMedicationStatements(validIds.map(HealthConnectMedicationFhir::resourceId))
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      Log.w(TAG, "Failed to delete ${validIds.size} Health Connect entries", e)
    }
  }

  private suspend fun syncNutrition(ingestion: Ingestion, pureDose: Double?, unit: String?) {
    val record = HealthConnectNutritionMapper.toNutritionRecord(ingestion, pureDose, unit)
    if (record != null) {
      gateway.upsertNutrition(record)
    } else {
      gateway.deleteNutrition(listOf(HealthConnectNutritionMapper.clientRecordId(ingestion.id)))
    }
  }

  private suspend fun syncMedication(
      ingestion: Ingestion,
      includeRecreational: Boolean,
      category: IngestionCategory,
      pureDose: Double?,
      unit: String?,
  ) {
    val categoryAllowed = category == IngestionCategory.MEDICINAL || includeRecreational
    val eligible = categoryAllowed && ingestion.consumerName.isNullOrBlank()
    val json =
        if (eligible) {
          HealthConnectMedicationFhir.buildMedicationStatementJson(ingestion, pureDose, unit)
        } else {
          null
        }
    if (json != null) {
      gateway.upsertMedicationStatement(
          resourceJson = json,
          patientJson = HealthConnectMedicationFhir.buildSelfPatientJson(),
      )
    } else {
      gateway.deleteMedicationStatements(
          listOf(HealthConnectMedicationFhir.resourceId(ingestion.id))
      )
    }
  }

  private data class ResolvedIngestion(
      val category: IngestionCategory,
      val pureDose: Double?,
      val unit: String?,
  )

  private suspend fun resolveDoseAndCategory(ingestion: Ingestion): ResolvedIngestion {
    val customUnit = ingestion.customUnitId?.let { experienceRepo.getCustomUnit(it) }
    val companion = experienceRepo.getSubstanceCompanionFlow(ingestion.substanceName).first()
    val category = ingestion.computedCategory(customUnit, companion)
    val unitDose = customUnit?.dose
    val ingDose = ingestion.dose
    val (pureDose, unit) =
        if (customUnit != null && ingDose != null && unitDose != null) {
          (ingDose * unitDose) to customUnit.originalUnit
        } else {
          ingDose to ingestion.units
        }
    return ResolvedIngestion(category = category, pureDose = pureDose, unit = unit)
  }
}
