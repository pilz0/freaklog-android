/*
 * Copyright (c) 2026. Freaklog.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * Freaklog is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Freaklog.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.ui.tabs.settings.exportbackup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.backup.BackupPasswordStore
import foo.pilz.freaklog.data.backup.BackupWorker
import foo.pilz.freaklog.data.export.ExportEncryption
import foo.pilz.freaklog.data.export.ExportFilter
import foo.pilz.freaklog.data.export.JournalExport
import foo.pilz.freaklog.data.export.buildJournalExportJson
import foo.pilz.freaklog.data.export.loadExportData
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.report.ClinicianReport
import foo.pilz.freaklog.data.report.ReportSettings
import foo.pilz.freaklog.data.report.buildClinicianReport
import foo.pilz.freaklog.data.report.shareClinicianReportPdf
import foo.pilz.freaklog.data.report.shareClinicianReportText
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.scheduled.NotificationScheduler
import foo.pilz.freaklog.ui.tabs.settings.FileSystemConnection
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.stateInVm
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

@HiltViewModel
@Suppress("TooManyFunctions", "LongParameterList")
class ExportBackupViewModel
@Inject
constructor(
    @ApplicationContext private val appContext: Context,
    private val experienceRepository: ExperienceRepository,
    private val webhookRepository: WebhookRepository,
    private val fileSystemConnection: FileSystemConnection,
    private val userPreferences: UserPreferences,
    private val exportEncryption: ExportEncryption,
    private val backupPasswordStore: BackupPasswordStore,
    private val auth: foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAuthManager,
    private val customSubstanceRepository:
        foo.pilz.freaklog.data.room.experiences.CustomSubstanceRepository,
    private val notificationScheduler: NotificationScheduler,
    private val healthConnectIngestionSync: HealthConnectIngestionSync,
) : ViewModel() {

  val snackbarHostState = SnackbarHostState()

  private val lenientJson = Json { ignoreUnknownKeys = true }

  val exportFilterFlow = MutableStateFlow(ExportFilter())
  val usedSubstanceNamesFlow: StateFlow<List<String>> =
      experienceRepository
          .getAllSubstanceCompanionsFlow()
          .map { companions -> companions.map { it.substanceName }.sorted() }
          .stateInVm(viewModelScope, emptyList())

  /** Set after an encrypted export so the UI can show the one-time passphrase. */
  private val _exportPassphrase = MutableStateFlow<String?>(null)
  val exportPassphrase: StateFlow<String?> = _exportPassphrase.asStateFlow()

  /** An encrypted file waiting for the user to type its passphrase. */
  private val _pendingEncryptedImport = MutableStateFlow<Uri?>(null)
  val pendingEncryptedImport: StateFlow<Uri?> = _pendingEncryptedImport.asStateFlow()

  val backupDirUriFlow = userPreferences.backupDirUriFlow.stateInVm(viewModelScope, null)
  val lastBackupTimeFlow = userPreferences.lastBackupTimeFlow.stateInVm(viewModelScope, null)

  fun setExportFilter(filter: ExportFilter) {
    exportFilterFlow.value = filter
  }

  fun clearExportPassphrase() {
    _exportPassphrase.value = null
  }

  fun clearPendingImport() {
    _pendingEncryptedImport.value = null
  }

  /**
   * The file picker pauses the activity, and its result arrives before the app lock engages on
   * resume. Waiting keeps the chosen file usable without touching the journal while locked.
   */
  private suspend fun awaitUnlocked() {
    auth.shouldLock.first { !it }
  }

  fun exportPlaintextFile(uri: Uri) = export { json ->
    awaitUnlocked()
    fileSystemConnection.saveBytesInUri(uri, json.toByteArray())
  }

  fun exportEncryptedFile(uri: Uri) = export { json ->
    val encrypted = exportEncryption.encrypt(json.toByteArray())
    awaitUnlocked()
    fileSystemConnection.saveBytesInUri(uri, encrypted.data)
    _exportPassphrase.value = encrypted.passphrase
  }

  @Suppress("TooGenericExceptionCaught")
  private fun export(write: suspend (json: String) -> Unit) {
    viewModelScope.launch {
      awaitUnlocked()
      val message =
          try {
            withContext(Dispatchers.Default) {
              write(
                  buildJournalExportJson(
                      experienceRepository,
                      webhookRepository,
                      exportFilterFlow.value,
                  )
              )
            }
            "Export successful"
          } catch (e: CancellationException) {
            throw e
          } catch (_: Exception) {
            "Export failed"
          }
      snackbarHostState.showSnackbar(message)
    }
  }

  val reportSettingsFlow = MutableStateFlow(ReportSettings())

  private val _isGeneratingReport = MutableStateFlow(false)
  val isGeneratingReportFlow: StateFlow<Boolean> = _isGeneratingReport.asStateFlow()

  fun setReportSettings(settings: ReportSettings) {
    reportSettingsFlow.value = settings
  }

  fun shareReportPdf() = shareReport { shareClinicianReportPdf(appContext, it) }

  fun shareReportText() = shareReport { shareClinicianReportText(appContext, it) }

  /** Builds the report from the export filter above it and the report settings. */
  @Suppress("TooGenericExceptionCaught")
  private fun shareReport(share: suspend (ClinicianReport) -> Unit) {
    if (auth.shouldLock.value || _isGeneratingReport.value) return
    _isGeneratingReport.value = true
    viewModelScope.launch {
      try {
        val settings = reportSettingsFlow.value
        val zone = ZoneId.systemDefault()
        val (from, to) = settings.range(Instant.now(), zone)
        val report =
            withContext(Dispatchers.Default) {
              buildClinicianReport(
                  data = loadExportData(experienceRepository).filtered(exportFilterFlow.value),
                  from = from,
                  to = to,
                  style = settings.style,
                  patientName = settings.patientName,
                  zone = zone,
              )
            }
        if (auth.shouldLock.value) return@launch
        share(report)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        snackbarHostState.showSnackbar("Report failed")
      } finally {
        _isGeneratingReport.value = false
      }
    }
  }

  /** Imports a plaintext export right away; an encrypted one waits for [importWithPassphrase]. */
  fun handleImportFile(uri: Uri) {
    if (auth.shouldLock.value) return
    viewModelScope.launch {
      if (auth.shouldLock.value) return@launch
      val bytes = readImportBytes(uri) ?: return@launch
      when {
        ExportEncryption.looksLikeJson(bytes) -> importPlaintext(bytes.decodeToString())
        else -> _pendingEncryptedImport.value = uri
      }
    }
  }

  @Suppress("TooGenericExceptionCaught")
  fun importWithPassphrase(passphrase: String) {
    if (auth.shouldLock.value) return
    viewModelScope.launch {
      if (auth.shouldLock.value) return@launch
      val uri = _pendingEncryptedImport.value ?: return@launch
      _pendingEncryptedImport.value = null
      val bytes = readImportBytes(uri) ?: return@launch
      val text =
          try {
            withContext(Dispatchers.Default) {
              exportEncryption.decrypt(bytes, passphrase).decodeToString()
            }
          } catch (e: CancellationException) {
            throw e
          } catch (_: Exception) {
            snackbarHostState.showSnackbar(
                if (ExportEncryption.isUnsupportedV2Export(bytes)) {
                  "This file uses a newer encryption format that this app cannot read"
                } else {
                  "Import failed - check your passphrase"
                }
            )
            return@launch
          }
      importPlaintext(text)
    }
  }

  private suspend fun readImportBytes(uri: Uri): ByteArray? =
      try {
        withContext(Dispatchers.IO) { fileSystemConnection.getBytesFromUri(uri) }
            .also {
              if (it == null) snackbarHostState.showSnackbar("File not found")
            }
      } catch (e: IllegalArgumentException) {
        snackbarHostState.showSnackbar(e.message ?: "Could not read file")
        null
      }

  @Suppress("TooGenericExceptionCaught")
  private suspend fun importPlaintext(text: String) {
    val journalExport =
        try {
          withContext(Dispatchers.Default) {
            lenientJson.decodeFromString<JournalExport>(text)
          }
        } catch (e: CancellationException) {
          throw e
        } catch (_: Exception) {
          snackbarHostState.showSnackbar("Decoding file failed")
          return
        }
    awaitUnlocked()
    val message =
        try {
          // Leaving the screen must not stop between the replaced journal and its alarms.
          withContext(NonCancellable) {
            val oldReminderIds = experienceRepository.getAllReminders().map { it.id }
            val oldIngestionIds =
                withContext(Dispatchers.IO) {
                  experienceRepository.getAllIngestionsWithCompanions().map { it.ingestion.id }
                }
            experienceRepository.replaceEverything(journalExport)
            oldReminderIds.forEach { notificationScheduler.cancelReminder(it) }
            notificationScheduler.rescheduleAll()
            healthConnectIngestionSync.deleteIngestions(oldIngestionIds)
            healthConnectIngestionSync.resyncAll()
          }
          "Import successful"
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          "Restore failed: ${e.message}"
        }
    snackbarHostState.showSnackbar(message)
  }

  /**
   * A shared substance whose name is already taken, waiting for the user to pick replace or keep
   * both.
   */
  private val _substanceCollision =
      MutableStateFlow<foo.pilz.freaklog.data.substanceshare.SharedSubstance?>(null)
  val substanceCollision: StateFlow<foo.pilz.freaklog.data.substanceshare.SharedSubstance?> =
      _substanceCollision.asStateFlow()

  fun importSubstanceFile(uri: Uri) {
    viewModelScope.launch {
      awaitUnlocked()
      when (
          val result =
              foo.pilz.freaklog.data.substanceshare.parseAndImport(
                  appContext,
                  uri,
                  customSubstanceRepository,
              )
      ) {
        is foo.pilz.freaklog.data.substanceshare.ImportResult.Imported ->
            snackbarHostState.showSnackbar("Imported ${result.name}")
        is foo.pilz.freaklog.data.substanceshare.ImportResult.CollisionPending ->
            _substanceCollision.value = result.payload
        is foo.pilz.freaklog.data.substanceshare.ImportResult.Failed ->
            snackbarHostState.showSnackbar(
                when (result.reason) {
                  foo.pilz.freaklog.data.substanceshare.ImportFailure.OpenStream -> "File not found"
                  foo.pilz.freaklog.data.substanceshare.ImportFailure.Parse ->
                      "This is not a substance file"
                  foo.pilz.freaklog.data.substanceshare.ImportFailure.UnsupportedFormat ->
                      "This substance file needs a newer app version"
                }
            )
      }
    }
  }

  fun resolveSubstanceCollision(replace: Boolean) {
    val payload = _substanceCollision.value ?: return
    _substanceCollision.value = null
    viewModelScope.launch {
      val name =
          if (replace) {
            foo.pilz.freaklog.data.substanceshare.resolveCollisionReplace(
                payload,
                customSubstanceRepository,
            )
            payload.name
          } else {
            val existingNames = experienceRepository.getAllCustomSubstanceNames().toSet()
            foo.pilz.freaklog.data.substanceshare.resolveCollisionKeepBoth(
                payload,
                existingNames,
                customSubstanceRepository,
            )
          }
      snackbarHostState.showSnackbar("Imported $name")
    }
  }

  fun dismissSubstanceCollision() {
    _substanceCollision.value = null
  }

  fun enableAutomaticBackups(dirUri: Uri, password: String) {
    if (auth.shouldLock.value) return
    viewModelScope.launch {
      if (auth.shouldLock.value) return@launch
      // Without a persisted grant the worker loses access to the folder after a reboot.
      try {
        appContext.contentResolver.takePersistableUriPermission(
            dirUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
      } catch (_: SecurityException) {
        snackbarHostState.showSnackbar("Selected folder does not grant persistent access")
        return@launch
      } catch (_: IllegalArgumentException) {
        snackbarHostState.showSnackbar("Selected folder cannot be used for automatic backups")
        return@launch
      }
      userPreferences.saveBackupConfig(dirUri.toString(), backupPasswordStore.seal(password))
      BackupWorker.schedule(appContext)
      BackupWorker.backupNow(appContext)
    }
  }

  fun disableAutomaticBackups() {
    viewModelScope.launch {
      BackupWorker.cancel(appContext)
      userPreferences.clearBackupConfig()
    }
  }

  fun backupNow() {
    if (auth.shouldLock.value) return
    BackupWorker.backupNow(appContext)
    viewModelScope.launch { snackbarHostState.showSnackbar("Backup started") }
  }
}
