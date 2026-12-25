/*
 * Copyright (c) 2022-2023. Isaak Hanimann.
 * This file is part of PsychonautWiki Journal.
 *
 * PsychonautWiki Journal is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * PsychonautWiki Journal is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with PsychonautWiki Journal.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.ui.tabs.journal.addingestion.time

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestions
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepositoryInterface
import foo.pilz.freaklog.data.webhook.IngestionWebhookSender
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.main.navigation.graphs.FinishIngestionRoute
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.getInstant
import foo.pilz.freaklog.ui.utils.getLocalDateTime
import foo.pilz.freaklog.ui.utils.getStringOfPattern
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val HOUR_LIMIT_TO_SEPARATE_INGESTIONS: Long = 12

enum class IngestionTimePickerOption {
  POINT_IN_TIME,
  TIME_RANGE,
}

enum class IngestionTimePreset(val label: String, val minutesAgo: Long) {
  NOW("Now", 0),
  FIFTEEN_MINUTES_AGO("15m ago", 15),
  THIRTY_MINUTES_AGO("30m ago", 30),
  ONE_HOUR_AGO("1h ago", 60),
  TWO_HOURS_AGO("2h ago", 120),
}

@HiltViewModel
class FinishIngestionScreenViewModel
@Inject
constructor(
    private val experienceRepo: ExperienceRepository,
    private val userPreferences: UserPreferences,
    private val webhookRepository: WebhookRepository,
    private val ingestionWebhookSender: IngestionWebhookSender,
    private val healthConnectIngestionSync: HealthConnectIngestionSync,
    private val substanceRepository: SubstanceRepositoryInterface,
    @ApplicationScope private val externalScope: CoroutineScope,
    @dagger.hilt.android.qualifiers.ApplicationContext
    private val appContext: android.content.Context,
    state: SavedStateHandle,
) : ViewModel() {

  private val finishIngestionRoute: FinishIngestionRoute? =
      runCatching { state.toRoute<FinishIngestionRoute>() }.getOrNull()

  private val _administrationRoute: AdministrationRoute =
      finishIngestionRoute?.administrationRoute
          ?: runCatching { state.get<AdministrationRoute>("administrationRoute") }.getOrNull()
          ?: state.get<String>("administrationRoute")?.let {
            runCatching { AdministrationRoute.valueOf(it) }.getOrNull()
          }
          ?: AdministrationRoute.ORAL
  val administrationRoute: AdministrationRoute
    get() = _administrationRoute

  var substanceName by
      mutableStateOf(
          finishIngestionRoute?.substanceName ?: state.get<String>("substanceName").orEmpty()
      )

  private val dose: Double? = finishIngestionRoute?.dose ?: state.get<Double>("dose")
  private val units: String? =
      (finishIngestionRoute?.units ?: state.get<String>("units"))?.takeIf { it != "null" }
  private val isEstimate: Boolean =
      finishIngestionRoute?.isEstimate ?: state.get<Boolean>("isEstimate") ?: false
  private val estimatedDoseStandardDeviation: Double? =
      finishIngestionRoute?.estimatedDoseStandardDeviation
          ?: state.get<Double>("estimatedDoseStandardDeviation")
  private val customUnitId: Int? =
      finishIngestionRoute?.customUnitId ?: state.get<Int>("customUnitId")
  private val targetExperienceId: Int? =
      finishIngestionRoute?.targetExperienceId ?: state.get<Int>("targetExperienceId")
  private val clonedIngestionTime: Instant? =
      (finishIngestionRoute?.clonedIngestionTimeEpochMilli
              ?: state.get<Long>("clonedIngestionTimeEpochMilli"))
          ?.let(Instant::ofEpochMilli)
  private var targetExperience: ExperienceWithIngestions? = null
  private var hasUserChangedExperience = false
  private var substanceCompanion: SubstanceCompanion? = null

  // Check if site selection is relevant for the current administration route
  val showSiteSelection: Boolean
    get() = _administrationRoute.showSiteSelection

  // Get the appropriate site options for the current administration route
  val siteOptions: List<String>
    get() = _administrationRoute.siteOptions

  var selectedFormulationName by mutableStateOf<String?>(null)

  val localDateTimeStartFlow = MutableStateFlow(LocalDateTime.now())
  val localDateTimeEndFlow = MutableStateFlow(LocalDateTime.now().plusMinutes(30))
  val ingestionTimePickerOptionFlow = MutableStateFlow(IngestionTimePickerOption.POINT_IN_TIME)
  val experiencesInRangeFlow = MutableStateFlow<List<ExperienceWithIngestions>>(emptyList())
  val selectedExperienceFlow = MutableStateFlow<ExperienceWithIngestions?>(null)
  var enteredTitle by mutableStateOf(LocalDateTime.now().getStringOfPattern("dd MMMM yyyy"))
  val isEnteredTitleOk
    get() = enteredTitle.isNotBlank()

  var consumerName by mutableStateOf("")
  var ingestionCategory: foo.pilz.freaklog.data.substances.classes.IngestionCategory? by
      mutableStateOf(null)
  var inheritedCategory: foo.pilz.freaklog.data.substances.classes.IngestionCategory? by
      mutableStateOf(null)

  /**
   * Mutable map of webhook-id -> "should send to this webhook" for the current ingestion.
   * Initialised to all enabled webhooks pre-selected.
   */
  val selectedWebhookIds: SnapshotStateMap<Int, Boolean> = mutableStateMapOf()

  val enabledWebhooksFlow: StateFlow<List<Webhook>> =
      webhookRepository
          .getEnabledFlow()
          .stateIn(
              initialValue = emptyList(),
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  // Declared before init: its coroutines can finish while the constructor is still running.
  var isLoadingColor by mutableStateOf(true)
  var isShowingColorPicker by mutableStateOf(false)
  var selectedColor: AdaptiveColor by mutableStateOf(AdaptiveColor.BLUE)

  init {
    viewModelScope.launch {
      val companion = experienceRepo.getSubstanceCompanionFlow(substanceName).first()
      val customUnit = customUnitId?.let { experienceRepo.getCustomUnit(it) }
      inheritedCategory =
          customUnit?.defaultCategory
              ?: companion?.defaultCategory
              ?: foo.pilz.freaklog.data.substances.classes.IngestionCategory
                  .DEFAULT_INGESTION_CATEGORY
    }
    viewModelScope.launch {
      // Pre-select every enabled webhook by default. We only mutate
      // entries that the user hasn't already touched.
      enabledWebhooksFlow.collect { hooks ->
        for (hook in hooks) {
          if (!selectedWebhookIds.containsKey(hook.id)) {
            selectedWebhookIds[hook.id] = true
          }
        }
      }
    }
    viewModelScope.launch {
      targetExperience = targetExperienceId?.let { experienceRepo.getExperienceWithIngestions(it) }
      val initialTime =
          resolveInitialIngestionTime(
              now = Instant.now(),
              clonedIngestionTime = clonedIngestionTime,
              targetExperience = targetExperience,
          )
      if (initialTime != null) {
        localDateTimeStartFlow.emit(initialTime.getLocalDateTime())
        localDateTimeEndFlow.emit(initialTime.plus(30, ChronoUnit.MINUTES).getLocalDateTime())
        updateTitleBasedOnTime(initialTime)
      }
      updateExperiencesBasedOnSelectedTime()
      val allCompanions = experienceRepo.getAllSubstanceCompanionsFlow().first()
      val thisCompanion = allCompanions.firstOrNull { it.substanceName == substanceName }
      substanceCompanion = thisCompanion
      if (thisCompanion == null) {
        isShowingColorPicker = true
        val alreadyUsedColors = allCompanions.map { it.color }
        val otherColors = AdaptiveColor.entries.filter { !alreadyUsedColors.contains(it) }
        selectedColor =
            otherColors.filter { it.isPreferred }.randomOrNull()
                ?: otherColors.randomOrNull()
                ?: AdaptiveColor.entries.random()
      } else {
        selectedColor = thisCompanion.color
      }
      isLoadingColor = false
    }
  }

  fun setWebhookSelected(webhookId: Int, selected: Boolean) {
    selectedWebhookIds[webhookId] = selected
  }

  fun onChangeTimePickerOption(ingestionTimePickerOption: IngestionTimePickerOption) =
      viewModelScope.launch {
        ingestionTimePickerOptionFlow.emit(ingestionTimePickerOption)
      }

  val sortedConsumerNamesFlow =
      experienceRepo
          .getSortedIngestions(limit = 200)
          .map { ingestions ->
            return@map ingestions.mapNotNull { it.consumerName }.distinct()
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              initialValue = emptyList(),
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  val availableFormulations: List<String> =
      substanceRepository
          .getSubstance(substanceName)
          ?.formulations
          ?.filter { it.route == _administrationRoute }
          ?.map { it.name }
          .orEmpty()

  var note by mutableStateOf("")
  var administrationSite by mutableStateOf("")
  var saltForm by mutableStateOf("")
  private var hasTitleBeenChanged = false

  fun changeTitle(newTitle: String) {
    enteredTitle = newTitle
    hasTitleBeenChanged = true
  }

  fun changeConsumerName(newName: String) {
    consumerName = newName
  }

  fun changeAdministrationSite(newSite: String) {
    administrationSite = newSite
  }

  fun changeSaltForm(value: String) {
    saltForm = value
  }

  private val recentSubstanceIngestionsFlow =
      experienceRepo
          .getSortedIngestionsFlow(substanceName, limit = 10)
          .shareIn(
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
              replay = 1,
          )

  val previousNotesFlow: StateFlow<List<String>> =
      recentSubstanceIngestionsFlow
          .map { list ->
            list.mapNotNull { it.notes }.filter { it.isNotBlank() }.distinct()
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              initialValue = emptyList(),
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  val previousSaltFormsFlow: StateFlow<List<String>> =
      recentSubstanceIngestionsFlow
          .map { list ->
            list.mapNotNull { it.saltForm }.filter { it.isNotBlank() }.distinct()
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              initialValue = emptyList(),
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  private val companionFlow = experienceRepo.getAllSubstanceCompanionsFlow()

  val alreadyUsedColorsFlow: StateFlow<List<AdaptiveColor>> =
      companionFlow
          .map { companions ->
            companions.map { it.color }.distinct()
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              initialValue = emptyList(),
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  val otherColorsFlow: StateFlow<List<AdaptiveColor>> =
      alreadyUsedColorsFlow
          .map { alreadyUsedColors ->
            val usedSet = alreadyUsedColors.toHashSet()
            AdaptiveColor.entries.filter { it !in usedSet }
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              initialValue = emptyList(),
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  fun onChangeOfSelectedExperience(experienceWithIngestions: ExperienceWithIngestions?) =
      viewModelScope.launch {
        hasUserChangedExperience = true
        selectedExperienceFlow.emit(experienceWithIngestions)
      }

  fun applyTimePreset(preset: IngestionTimePreset, now: Instant = Instant.now()) =
      onChangeStartDateOrTime(now.minus(preset.minutesAgo, ChronoUnit.MINUTES).getLocalDateTime())

  fun onChangeStartDateOrTime(newLocalDateTime: LocalDateTime) = viewModelScope.launch {
    localDateTimeStartFlow.emit(newLocalDateTime)
    updateExperiencesBasedOnSelectedTime()
    val startTime = newLocalDateTime.atZone(ZoneId.systemDefault()).toInstant()
    if (!hasTitleBeenChanged) {
      updateTitleBasedOnTime(startTime)
    }
    val endTime = localDateTimeEndFlow.first().atZone(ZoneId.systemDefault()).toInstant()
    if (startTime > endTime || Duration.between(startTime, endTime).toHours() > 24) {
      val newEndTime = startTime.plus(30, ChronoUnit.MINUTES)
      localDateTimeEndFlow.emit(newEndTime.getLocalDateTime())
    }
  }

  fun onChangeEndDateOrTime(newLocalDateTime: LocalDateTime) = viewModelScope.launch {
    localDateTimeEndFlow.emit(newLocalDateTime)
    val endTime = newLocalDateTime.atZone(ZoneId.systemDefault()).toInstant()
    val startTime = localDateTimeStartFlow.first().atZone(ZoneId.systemDefault()).toInstant()
    if (startTime > endTime) {
      val newStartTime = endTime.minus(30, ChronoUnit.MINUTES)
      localDateTimeStartFlow.emit(newStartTime.getLocalDateTime())
      // The corrected start can fall outside the selected experience or on another day.
      updateExperiencesBasedOnSelectedTime()
      if (!hasTitleBeenChanged) {
        updateTitleBasedOnTime(newStartTime)
      }
    }
  }

  private fun updateTitleBasedOnTime(time: Instant) {
    enteredTitle = time.getStringOfPattern("dd MMMM yyyy")
  }

  private suspend fun updateExperiencesBasedOnSelectedTime() {
    val selectedInstant = localDateTimeStartFlow.value.getInstant()
    val zone = ZoneId.systemDefault()
    val fromInstant = selectedInstant.atZone(zone).minusDays(3).toInstant()
    val toInstant = selectedInstant.atZone(zone).plusDays(1).toInstant()
    val experiencesInRange =
        experienceRepo.getSortedExperiencesWithIngestionsWithSortDateBetween(
            fromInstant = fromInstant,
            toInstant = toInstant,
        )
    val selectedExperience =
        resolveSelectedExperience(
            experiencesInRange = experiencesInRange,
            selectedInstant = selectedInstant,
            targetExperience = targetExperience,
            currentSelection = selectedExperienceFlow.value,
            hasUserChangedExperience = hasUserChangedExperience,
        )
    val mergedExperiences =
        mergeExperiencesInRange(
            experiencesInRange = experiencesInRange,
            targetExperience = targetExperience,
            currentSelection = selectedExperience,
        )
    experiencesInRangeFlow.emit(mergedExperiences)
    selectedExperienceFlow.emit(selectedExperience)
  }

  var isShowingLimitWarning by mutableStateOf(false)
    private set

  var limitWarningStatuses by
      mutableStateOf<List<foo.pilz.freaklog.ui.tabs.settings.intakelimits.IntakeLimitStatus>>(
          emptyList()
      )
    private set

  private var pendingDismiss: (() -> Unit)? = null

  /**
   * Stays set after a save: the screen can still be tapped while it animates away, and a second
   * save would log the dose twice.
   */
  private var isSaving = false

  /** Saves right away unless the dose would cross an intake limit, in which case it asks first. */
  fun onDoneClicked(dismiss: () -> Unit) {
    if (isSaving) return
    isSaving = true
    viewModelScope.launch {
      val breached =
          if (consumerName.isBlank()) {
            foo.pilz.freaklog.ui.tabs.settings.intakelimits.loadBreachedIntakeLimits(
                experienceRepo = experienceRepo,
                substanceName = substanceName,
                pendingDose = dose,
                pendingUnits = units,
                pendingCustomUnitId = customUnitId,
            )
          } else {
            emptyList()
          }
      if (breached.isEmpty()) {
        saveAndDismissInternal(dismiss)
      } else {
        isSaving = false
        limitWarningStatuses = breached
        pendingDismiss = dismiss
        isShowingLimitWarning = true
      }
    }
  }

  fun confirmLimitWarningAndSave() {
    isShowingLimitWarning = false
    val dismiss = pendingDismiss
    pendingDismiss = null
    dismiss?.let { createSaveAndDismissAfter(it) }
  }

  fun dismissLimitWarning() {
    isShowingLimitWarning = false
    pendingDismiss = null
  }

  fun createSaveAndDismissAfter(dismiss: () -> Unit) {
    if (isSaving) return
    isSaving = true
    viewModelScope.launch { saveAndDismissInternal(dismiss) }
  }

  private suspend fun saveAndDismissInternal(dismiss: () -> Unit) {
    // Leaving the screen cancels this scope, which would drop the webhook and Health Connect sync.
    withContext(NonCancellable) { createAndSaveIngestion() }
    withContext(Dispatchers.Main) { dismiss() }
  }

  private suspend fun createAndSaveIngestion() {
    // Stored with REPLACE: copy the existing companion so its default category survives.
    val substanceCompanion =
        substanceCompanion?.copy(color = selectedColor)
            ?: SubstanceCompanion(substanceName, color = selectedColor)
    val oldIdToUse = selectedExperienceFlow.firstOrNull()?.experience?.id
    var newIngestion: Ingestion
    if (oldIdToUse == null) {
      val ingestionTime = localDateTimeStartFlow.first().atZone(ZoneId.systemDefault()).toInstant()
      val newExperience =
          Experience(
              id = 0,
              title = enteredTitle.trim(),
              text = "",
              creationDate = Instant.now(),
              sortDate = ingestionTime,
              location = null, // todo: allow to add real location
          )
      newIngestion = createNewIngestion(0)
      val created =
          experienceRepo.insertNewExperienceWithIngestionAndCompanion(
              ingestion = newIngestion,
              experience = newExperience,
              substanceCompanion = substanceCompanion,
          )
      newIngestion =
          newIngestion.copy(
              id = created.ingestionId.toInt(),
              experienceId = created.experienceId,
          )
    } else {
      newIngestion = createNewIngestion(oldIdToUse)
      val insertedId =
          experienceRepo.insertIngestionAndCompanion(
              ingestion = newIngestion,
              substanceCompanion = substanceCompanion,
          )
      newIngestion = newIngestion.copy(id = insertedId.toInt())
    }

    // Capture the selection on the (currently main-thread) caller before
    // launching background work — SnapshotStateMap is not safe to read
    // from arbitrary threads.
    val selectionSnapshot: Map<Int, Boolean> = selectedWebhookIds.toMap()
    // Refresh a running live notification, or start one if the user opted in.
    foo.pilz.freaklog.ui.tabs.journal.experience.notification.TimelineNotificationService
        .refreshOrAutoStart(
            appContext,
            userPreferences,
            newIngestion.experienceId,
        )
    // Send webhook notification in background
    externalScope.launch {
      ingestionWebhookSender.send(listOf(newIngestion), selectionSnapshot)
    }
    externalScope.launch { healthConnectIngestionSync.syncIngestion(newIngestion) }
  }

  private suspend fun createNewIngestion(experienceId: Int): Ingestion {
    val time = localDateTimeStartFlow.first().atZone(ZoneId.systemDefault()).toInstant()
    val ingestionTimePickerOption = ingestionTimePickerOptionFlow.first()
    val endTime =
        when (ingestionTimePickerOption) {
          IngestionTimePickerOption.POINT_IN_TIME -> null
          IngestionTimePickerOption.TIME_RANGE ->
              maxOf(
                  localDateTimeEndFlow.first().atZone(ZoneId.systemDefault()).toInstant(),
                  time,
              )
        }
    return Ingestion(
        substanceName = substanceName,
        time = time,
        endTime = endTime,
        administrationRoute = administrationRoute,
        dose = dose,
        isDoseAnEstimate = isEstimate,
        estimatedDoseStandardDeviation = estimatedDoseStandardDeviation,
        units = units,
        experienceId = experienceId,
        notes = note,
        stomachFullness = null, // todo: allow to add real stomach fullness
        consumerName =
            consumerName.trim().ifBlank {
              null
            },
        customUnitId = customUnitId,
        administrationSite = administrationSite.ifBlank { null },
        formulationName = selectedFormulationName,
        saltForm = saltForm.trim().ifBlank { null },
        category = ingestionCategory,
    )
  }
}
