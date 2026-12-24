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
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import foo.pilz.freaklog.ui.utils.isPersonalHealthRecordSupported
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "HealthConnectSync"
private const val NUTRITION_BATCH_SIZE = 500
private const val MEDICATION_BATCH_SIZE = 50

sealed interface HealthConnectResyncResult {
  data object Disabled : HealthConnectResyncResult

  data object Unavailable : HealthConnectResyncResult

  data object MissingPermission : HealthConnectResyncResult

  data class Completed(
      val nutritionUpserted: Int,
      val medicationUpserted: Int,
      val failedBatches: Int,
  ) : HealthConnectResyncResult
}

internal interface HealthConnectWriteGateway {
  fun isAvailable(): Boolean

  fun isPersonalHealthRecordSupported(): Boolean

  suspend fun getGrantedPermissions(): Set<String>

  suspend fun upsertNutritionBatch(records: List<NutritionRecord>)

  suspend fun deleteNutrition(clientRecordIds: List<String>)

  suspend fun upsertMedicationStatements(resourceJsons: List<String>, patientJson: String)

  suspend fun upsertPatient(patientJson: String)

  suspend fun deleteMedicationStatements(resourceIds: List<String>)
}

@OptIn(ExperimentalPersonalHealthRecordApi::class)
internal class AndroidHealthConnectWriteGateway(
    private val context: Context,
) : HealthConnectWriteGateway {
  private val dataSourceMutex = Mutex()
  private var cachedDataSourceId: String? = null
  private var upsertedPatientJson: String? = null
  // Lazy because FhirVersion() enforces FEATURE_PERSONAL_HEALTH_RECORD at construction time and
  // throws UnsupportedOperationException on Android 12-15 (API 31-35).
  private val fhirR4: FhirVersion by lazy { FhirVersion(4, 0, 1) }

  override fun isAvailable(): Boolean = isHealthConnectAvailable(context)

  override fun isPersonalHealthRecordSupported(): Boolean = isPersonalHealthRecordSupported(context)

  override suspend fun getGrantedPermissions(): Set<String> =
      HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

  override suspend fun upsertNutritionBatch(records: List<NutritionRecord>) {
    if (records.isEmpty()) return
    val client = HealthConnectClient.getOrCreate(context)
    records.chunked(NUTRITION_BATCH_SIZE).forEach { chunk -> client.insertRecords(chunk) }
  }

  override suspend fun deleteNutrition(clientRecordIds: List<String>) {
    if (clientRecordIds.isEmpty()) return
    val client = HealthConnectClient.getOrCreate(context)
    clientRecordIds.chunked(NUTRITION_BATCH_SIZE).forEach { chunk ->
      client.deleteRecords(NutritionRecord::class, emptyList(), chunk)
    }
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  override suspend fun upsertMedicationStatements(
      resourceJsons: List<String>,
      patientJson: String,
  ) {
    if (resourceJsons.isEmpty() || !isPersonalHealthRecordSupported()) return
    val client = HealthConnectClient.getOrCreate(context)
    retryWithFreshDataSource { upsertMedicationsWithDataSource(client, resourceJsons, patientJson) }
  }

  override suspend fun upsertPatient(patientJson: String) {
    if (!isPersonalHealthRecordSupported()) return
    val client = HealthConnectClient.getOrCreate(context)
    retryWithFreshDataSource { ensureDataSourceAndPatient(client, patientJson) }
  }

  private suspend fun retryWithFreshDataSource(block: suspend () -> Unit) {
    try {
      block()
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      invalidateDataSource()
      block()
    }
  }

  private suspend fun upsertMedicationsWithDataSource(
      client: HealthConnectClient,
      resourceJsons: List<String>,
      patientJson: String,
  ) {
    val dataSourceId = ensureDataSourceAndPatient(client, patientJson)
    val requests = resourceJsons.map { resourceJson ->
      UpsertMedicalResourceRequest(
          dataSourceId = dataSourceId,
          fhirVersion = fhirR4,
          data = resourceJson,
      )
    }
    requests.chunked(MEDICATION_BATCH_SIZE).forEach { chunk ->
      client.upsertMedicalResources(chunk)
    }
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  override suspend fun deleteMedicationStatements(resourceIds: List<String>) {
    if (resourceIds.isEmpty() || !isPersonalHealthRecordSupported()) return
    val client = HealthConnectClient.getOrCreate(context)
    val dataSourceId = dataSourceMutex.withLock { findExistingDataSourceIdLocked(client) } ?: return
    val ids = resourceIds.map { resourceId ->
      MedicalResourceId(
          dataSourceId = dataSourceId,
          fhirResourceType = FhirResource.FHIR_RESOURCE_TYPE_MEDICATION_STATEMENT,
          fhirResourceId = resourceId,
      )
    }
    try {
      ids.chunked(MEDICATION_BATCH_SIZE).forEach { chunk -> client.deleteMedicalResources(chunk) }
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      invalidateDataSource()
      throw e
    }
  }

  private suspend fun invalidateDataSource() {
    dataSourceMutex.withLock {
      cachedDataSourceId = null
      upsertedPatientJson = null
    }
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  private suspend fun ensureDataSourceAndPatient(
      client: HealthConnectClient,
      patientJson: String,
  ): String = dataSourceMutex.withLock {
    val dataSourceId =
        findExistingDataSourceIdLocked(client)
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
    if (upsertedPatientJson != patientJson) {
      client.upsertMedicalResources(
          listOf(
              UpsertMedicalResourceRequest(
                  dataSourceId = dataSourceId,
                  fhirVersion = fhirR4,
                  data = patientJson,
              )
          )
      )
      upsertedPatientJson = patientJson
    }
    dataSourceId
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  private suspend fun findExistingDataSourceIdLocked(client: HealthConnectClient): String? {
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

  private val syncMutex = Mutex()
  private val nutritionWritePermission: String =
      HealthPermission.getWritePermission(NutritionRecord::class)

  suspend fun syncIngestions(ingestions: List<Ingestion>) {
    syncIngestionsInternal(ingestions, preloadedCompanions = null)
  }

  /** Re-writes every logged ingestion (past included) using the current Health Connect settings. */
  suspend fun resyncAll(): HealthConnectResyncResult =
      withContext(Dispatchers.IO) {
        val rows = experienceRepo.getAllIngestionsWithCompanions()
        val companions = rows.mapNotNull { it.substanceCompanion }.associateBy { it.substanceName }
        syncIngestionsInternal(rows.map { it.ingestion }, preloadedCompanions = companions)
      }

  suspend fun syncIngestion(ingestion: Ingestion) {
    syncIngestions(listOf(ingestion))
  }

  /**
   * Writes the saved name and date of birth to Health Connect right away, so that removed details
   * don't linger until the next ingestion. Clearing them works even after opting out. Returns false
   * if Health Connect wasn't updated.
   */
  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  suspend fun syncPatientDetails(): Boolean =
      withContext(Dispatchers.IO) {
        syncMutex.withLock {
          runIsolated("Failed to update the Health Connect patient record") {
            val details = userPreferences.fhirPatientDetailsFlow.first()
            check(
                details == FhirPatientDetails() ||
                    userPreferences.hcWriteMedicationsEnabledFlow.first()
            ) {
              "Sync is off"
            }
            check(gateway.isAvailable() && gateway.isPersonalHealthRecordSupported()) {
              "Medical records are not supported"
            }
            check(
                HealthPermission.PERMISSION_WRITE_MEDICAL_DATA in gateway.getGrantedPermissions()
            ) {
              "Write permission missing"
            }
            gateway.upsertPatient(HealthConnectMedicationFhir.buildSelfPatientJson(details))
          }
        }
      }

  suspend fun deleteIngestion(ingestionId: Int) {
    deleteIngestions(listOf(ingestionId))
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  suspend fun deleteIngestions(ingestionIds: List<Int>) {
    val validIds = ingestionIds.filter { it > 0 }.distinct()
    if (validIds.isEmpty()) return
    withContext(Dispatchers.IO) {
      syncMutex.withLock {
        try {
          if (!gateway.isAvailable()) return@withLock
          val granted = gateway.getGrantedPermissions()
          if (nutritionWritePermission in granted) {
            runIsolated("Failed to delete ${validIds.size} Health Connect nutrition entries") {
              gateway.deleteNutrition(validIds.map(HealthConnectNutritionMapper::clientRecordId))
            }
          }
          if (
              gateway.isPersonalHealthRecordSupported() &&
                  HealthPermission.PERMISSION_WRITE_MEDICAL_DATA in granted
          ) {
            runIsolated("Failed to delete ${validIds.size} Health Connect medication entries") {
              gateway.deleteMedicationStatements(
                  validIds.map(HealthConnectMedicationFhir::resourceId)
              )
            }
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          Log.w(TAG, "Failed to delete ${validIds.size} Health Connect entries", e)
        }
      }
    }
  }

  @OptIn(ExperimentalPersonalHealthRecordApi::class)
  private suspend fun syncIngestionsInternal(
      ingestions: List<Ingestion>,
      preloadedCompanions: Map<String, SubstanceCompanion>?,
  ): HealthConnectResyncResult =
      withContext(Dispatchers.IO) {
        syncMutex.withLock {
          try {
            val writeNutrition = userPreferences.hcWriteNutritionEnabledFlow.first()
            val writeMedications = userPreferences.hcWriteMedicationsEnabledFlow.first()
            if (!writeNutrition && !writeMedications)
                return@withLock HealthConnectResyncResult.Disabled
            if (!gateway.isAvailable()) return@withLock HealthConnectResyncResult.Unavailable

            val granted = gateway.getGrantedPermissions()
            val canWriteNutrition = writeNutrition && nutritionWritePermission in granted
            val canWriteMedications =
                writeMedications &&
                    gateway.isPersonalHealthRecordSupported() &&
                    HealthPermission.PERMISSION_WRITE_MEDICAL_DATA in granted
            if (!canWriteNutrition && !canWriteMedications) {
              return@withLock HealthConnectResyncResult.MissingPermission
            }
            val validIngestions = ingestions.filter { it.id > 0 }
            if (validIngestions.isEmpty()) {
              return@withLock HealthConnectResyncResult.Completed(0, 0, 0)
            }
            val includeRecreational =
                if (canWriteMedications) userPreferences.hcWriteRecreationalMedicationsFlow.first()
                else false

            val batch =
                buildSyncBatch(
                    ingestions = validIngestions,
                    canWriteNutrition = canWriteNutrition,
                    canWriteMedications = canWriteMedications,
                    includeRecreational = includeRecreational,
                    preloadedCompanions = preloadedCompanions,
                )
            dispatchSyncBatch(batch)
          } catch (ce: CancellationException) {
            throw ce
          } catch (e: Exception) {
            Log.w(TAG, "Failed to sync ${ingestions.size} ingestions to Health Connect", e)
            HealthConnectResyncResult.Completed(0, 0, failedBatches = 1)
          }
        }
      }

  private suspend fun buildSyncBatch(
      ingestions: List<Ingestion>,
      canWriteNutrition: Boolean,
      canWriteMedications: Boolean,
      includeRecreational: Boolean,
      preloadedCompanions: Map<String, SubstanceCompanion>?,
  ): SyncBatch {
    val customUnitIds = ingestions.mapNotNull { it.customUnitId }.distinct()
    val customUnits =
        if (customUnitIds.isEmpty()) emptyMap()
        else experienceRepo.getCustomUnitsByIds(customUnitIds).associateBy { it.id }
    val companions =
        preloadedCompanions
            ?: ingestions
                .map { it.substanceName }
                .distinct()
                .mapNotNull { name ->
                  experienceRepo.getSubstanceCompanionFlow(name).first()?.let { name to it }
                }
                .toMap()

    val nutritionUpserts = mutableListOf<NutritionRecord>()
    val nutritionDeletes = mutableListOf<String>()
    val medicationUpserts = mutableListOf<String>()
    val medicationDeletes = mutableListOf<String>()

    for (ingestion in ingestions) {
      val resolved =
          resolveDoseAndCategory(
              ingestion,
              customUnits[ingestion.customUnitId],
              companions[ingestion.substanceName],
          )
      if (canWriteNutrition) {
        val record =
            HealthConnectNutritionMapper.toNutritionRecord(
                ingestion,
                resolved.pureDose,
                resolved.unit,
            )
        if (record != null) {
          nutritionUpserts += record
        } else {
          nutritionDeletes += HealthConnectNutritionMapper.clientRecordId(ingestion.id)
        }
      }
      if (canWriteMedications) {
        val categoryAllowed =
            resolved.category == IngestionCategory.MEDICINAL || includeRecreational
        val eligible = categoryAllowed && ingestion.consumerName.isNullOrBlank()
        val json =
            if (eligible) {
              HealthConnectMedicationFhir.buildMedicationStatementJson(
                  ingestion,
                  resolved.pureDose,
                  resolved.unit,
              )
            } else {
              null
            }
        if (json != null) {
          medicationUpserts += json
        } else {
          medicationDeletes += HealthConnectMedicationFhir.resourceId(ingestion.id)
        }
      }
    }
    return SyncBatch(nutritionUpserts, nutritionDeletes, medicationUpserts, medicationDeletes)
  }

  private suspend fun dispatchSyncBatch(batch: SyncBatch): HealthConnectResyncResult.Completed {
    var failedBatches = 0
    var nutritionWritten = 0
    var medicationWritten = 0

    if (batch.nutritionUpserts.isNotEmpty()) {
      batch.nutritionUpserts.chunked(NUTRITION_BATCH_SIZE).forEach { chunk ->
        if (
            runIsolated("Failed to upsert ${chunk.size} nutrition records") {
              gateway.upsertNutritionBatch(chunk)
            }
        ) {
          nutritionWritten += chunk.size
        } else {
          failedBatches++
        }
      }
    }
    if (batch.nutritionDeletes.isNotEmpty()) {
      batch.nutritionDeletes.chunked(NUTRITION_BATCH_SIZE).forEach { chunk ->
        if (
            !runIsolated("Failed to delete ${chunk.size} nutrition records") {
              gateway.deleteNutrition(chunk)
            }
        ) {
          failedBatches++
        }
      }
    }
    if (batch.medicationUpserts.isNotEmpty()) {
      val patientJson =
          HealthConnectMedicationFhir.buildSelfPatientJson(
              userPreferences.fhirPatientDetailsFlow.first()
          )
      batch.medicationUpserts.chunked(MEDICATION_BATCH_SIZE).forEach { chunk ->
        if (
            runIsolated("Failed to upsert ${chunk.size} medication statements") {
              gateway.upsertMedicationStatements(chunk, patientJson)
            }
        ) {
          medicationWritten += chunk.size
        } else {
          failedBatches++
        }
      }
    }
    if (batch.medicationDeletes.isNotEmpty()) {
      batch.medicationDeletes.chunked(MEDICATION_BATCH_SIZE).forEach { chunk ->
        if (
            !runIsolated("Failed to delete ${chunk.size} medication statements") {
              gateway.deleteMedicationStatements(chunk)
            }
        ) {
          failedBatches++
        }
      }
    }
    return HealthConnectResyncResult.Completed(nutritionWritten, medicationWritten, failedBatches)
  }

  private suspend fun runIsolated(message: String, block: suspend () -> Unit): Boolean =
      try {
        block()
        true
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Log.w(TAG, message, e)
        false
      }

  private data class SyncBatch(
      val nutritionUpserts: List<NutritionRecord>,
      val nutritionDeletes: List<String>,
      val medicationUpserts: List<String>,
      val medicationDeletes: List<String>,
  )

  private data class ResolvedIngestion(
      val category: IngestionCategory,
      val pureDose: Double?,
      val unit: String?,
  )

  private fun resolveDoseAndCategory(
      ingestion: Ingestion,
      customUnit: CustomUnit?,
      companion: SubstanceCompanion?,
  ): ResolvedIngestion {
    val category = ingestion.computedCategory(customUnit, companion)
    val ingDose = ingestion.dose
    val (pureDose, unit) =
        if (ingestion.customUnitId != null) {
          val unitDose = customUnit?.dose
          if (
              customUnit != null &&
                  ingDose != null &&
                  unitDose != null &&
                  ingDose > 0.0 &&
                  unitDose > 0.0
          ) {
            (ingDose * unitDose) to customUnit.originalUnit
          } else {
            null to null
          }
        } else {
          ingDose to ingestion.units
        }
    return ResolvedIngestion(category = category, pureDose = pureDose, unit = unit)
  }
}
