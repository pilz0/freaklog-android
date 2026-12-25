package foo.pilz.freaklog.ui.tabs.search.custom

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.relations.CustomSubstanceWithEverything
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import foo.pilz.freaklog.data.substanceshare.shareCustomSubstance
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.main.navigation.graphs.EditCustomSubstanceRoute
import foo.pilz.freaklog.ui.utils.stateInVm
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@HiltViewModel
class EditCustomSubstanceViewModel
@Inject
constructor(
    val experienceRepo: ExperienceRepository,
    private val customRepo: CustomSubstanceRepository,
    state: SavedStateHandle,
    private val healthConnectIngestionSync: HealthConnectIngestionSync,
    @ApplicationScope private val externalScope: CoroutineScope,
) : ViewModel() {

  val id = state.toRoute<EditCustomSubstanceRoute>().customSubstanceId

  private val persistLock = Mutex()
  private var isDeleting = false

  val substanceFlow =
      customRepo
          .getWithEverythingFlow(id)
          .stateInVm(viewModelScope, null as CustomSubstanceWithEverything?)

  val nameFlow = MutableStateFlow("")
  val unitsFlow = MutableStateFlow("")
  val summaryFlow = MutableStateFlow("")
  val categoryFlow = MutableStateFlow<IngestionCategory?>(null)

  private var hasHydrated = false

  init {
    viewModelScope.launch {
      substanceFlow.collect { sub ->
        if (sub != null && !hasHydrated) {
          // Loaded first, so that no edit of a filled field comes before hasHydrated and is
          // dropped.
          val category = experienceRepo.getSubstanceCompanion(sub.substance.name)?.defaultCategory
          hasHydrated = true
          categoryFlow.value = category
          unitsFlow.value = sub.substance.units
          summaryFlow.value =
              sub.substance.summary ?: sub.substance.description.takeIf { it.isNotBlank() } ?: ""
          nameFlow.value = sub.substance.name
        }
      }
    }
  }

  /** Only shown until [commitName]: a rename moves every reference to the substance. */
  fun onNameChange(value: String) {
    nameFlow.value = value
  }

  /**
   * Renames the substance to the typed name; called when the user leaves the editor. Renaming on
   * every keystroke took over the references of each name typed on the way to the final one.
   */
  fun commitName(): Job = externalScope.launch { commitNameLocked() }

  override fun onCleared() {
    commitName()
  }

  private suspend fun commitNameLocked() {
    if (!hasHydrated) return
    val renamedTo = persistLock.withLock {
      if (isDeleting) return@withLock null
      val oldName = customRepo.getWithEverything(id)?.substance?.name ?: return@withLock null
      val newName = nameFlow.value
      if (newName == oldName || newName.isBlank()) return@withLock null
      // A name that is already taken keeps the old one.
      newName.takeIf { customRepo.renameCustom(oldName, newName) }
    }
    if (renamedTo != null) resyncSubstanceIngestions(renamedTo)
  }

  fun onUnitsChange(value: String) {
    unitsFlow.value = value
    persistSubstance()
  }

  fun onSummaryChange(value: String) {
    summaryFlow.value = value
    persistSubstance()
  }

  fun onCategoryChange(value: IngestionCategory?) {
    categoryFlow.value = value
    persistCategory()
  }

  private fun persistSubstance() {
    if (!hasHydrated || isDeleting) return
    viewModelScope.launch { persistSubstanceLocked() }
  }

  private suspend fun persistSubstanceLocked() {
    if (!hasHydrated || isDeleting) return
    // One save at a time, from the row as stored: concurrent saves from fast typing read a stale
    // copy and reverted other fields.
    persistLock.withLock {
      if (isDeleting) return@withLock
      val current = customRepo.getWithEverything(id)?.substance ?: return@withLock
      val newUnits = unitsFlow.value
      if (current.units != newUnits) {
        customRepo.setAllRoaDoseUnits(current.id, newUnits)
      }
      val updated =
          current.copy(
              units = newUnits,
              description = "",
              summary = summaryFlow.value.ifBlank { null },
          )
      experienceRepo.update(updated)
    }
  }

  private fun persistCategory() {
    if (!hasHydrated) return
    viewModelScope.launch { persistCategoryLocked() }
  }

  private suspend fun persistCategoryLocked() {
    if (!hasHydrated || isDeleting) return
    val persistedName = persistLock.withLock {
      if (isDeleting) return@withLock null
      val name =
          customRepo.getWithEverything(id)?.substance?.name?.takeIf { it.isNotBlank() }
              ?: return@withLock null
      val companion = experienceRepo.getSubstanceCompanion(name) ?: SubstanceCompanion(name)
      experienceRepo.upsert(companion.copy(defaultCategory = categoryFlow.value))
      name
    }
    if (persistedName != null) resyncSubstanceIngestions(persistedName)
  }

  private fun resyncSubstanceIngestions(substanceName: String) {
    externalScope.launch {
      val affected =
          withContext(Dispatchers.IO) {
            experienceRepo.getSortedIngestionsFlow(substanceName, Int.MAX_VALUE).first()
          }
      if (affected.isNotEmpty()) {
        healthConnectIngestionSync.syncIngestions(affected)
      }
    }
  }

  fun save(onDone: () -> Unit = {}) {
    viewModelScope.launch {
      persistSubstanceLocked()
      commitName().join()
      persistCategoryLocked()
      withContext(Dispatchers.Main) { onDone() }
    }
  }

  fun share(context: Context) {
    viewModelScope.launch {
      commitName().join()
      val current = customRepo.getWithEverything(id) ?: return@launch
      shareCustomSubstance(context, current)
    }
  }

  fun deleteCustomSubstance(onDone: () -> Unit = {}) {
    if (isDeleting) return
    isDeleting = true
    viewModelScope.launch {
      try {
        persistLock.withLock {
          val current = customRepo.getWithEverything(id)?.substance ?: return@withLock
          experienceRepo.delete(current)
        }
        withContext(Dispatchers.Main) { onDone() }
      } finally {
        isDeleting = false
      }
    }
  }
}
