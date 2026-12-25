package foo.pilz.freaklog.ui.tabs.journal.addingestion.group

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.SubstanceGroupRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestions
import foo.pilz.freaklog.data.room.experiences.relations.SubstanceGroupWithItems
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import foo.pilz.freaklog.data.substances.repositories.DefaultSubstanceColors
import foo.pilz.freaklog.data.webhook.IngestionWebhookSender
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.main.navigation.graphs.SubstanceGroupFinishRoute
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.IngestionTimePickerOption
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.mergeExperiencesInRange
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.resolveInitialIngestionTime
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.resolveSelectedExperience
import foo.pilz.freaklog.ui.tabs.journal.experience.notification.TimelineNotificationService
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.getLocalDateTime
import foo.pilz.freaklog.ui.utils.getStringOfPattern
import foo.pilz.freaklog.ui.utils.stateInVm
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
@Suppress("LongParameterList") // Hilt-injected dependencies.
class SubstanceGroupFinishViewModel
@Inject
constructor(
    @param:ApplicationContext private val appContext: Context,
    private val groupRepo: SubstanceGroupRepository,
    private val experienceRepo: ExperienceRepository,
    private val userPreferences: UserPreferences,
    private val defaultSubstanceColors: DefaultSubstanceColors,
    webhookRepository: WebhookRepository,
    private val ingestionWebhookSender: IngestionWebhookSender,
    private val healthConnectIngestionSync: HealthConnectIngestionSync,
    @param:ApplicationScope private val externalScope: CoroutineScope,
    state: SavedStateHandle,
) : ViewModel() {

  private val route: SubstanceGroupFinishRoute? =
      runCatching { state.toRoute<SubstanceGroupFinishRoute>() }.getOrNull()
  private val groupId: Int = route?.groupId ?: state.get<Int>("groupId") ?: 0
  private val targetExperienceId: Int? =
      route?.targetExperienceId ?: state.get<Int>("targetExperienceId")
  private val clonedIngestionTime: Instant? =
      (route?.clonedIngestionTimeEpochMilli ?: state.get<Long>("clonedIngestionTimeEpochMilli"))
          ?.let(Instant::ofEpochMilli)
  private var targetExperience: ExperienceWithIngestions? = null
  private var hasUserChangedExperience = false

  private val _group = MutableStateFlow<SubstanceGroupWithItems?>(null)
  val group = _group.asStateFlow()

  val localDateTimeStartFlow = MutableStateFlow(LocalDateTime.now())
  val localDateTimeEndFlow = MutableStateFlow(LocalDateTime.now().plusMinutes(30))
  val ingestionTimePickerOptionFlow = MutableStateFlow(IngestionTimePickerOption.POINT_IN_TIME)
  val experiencesInRangeFlow = MutableStateFlow<List<ExperienceWithIngestions>>(emptyList())
  val selectedExperienceFlow = MutableStateFlow<ExperienceWithIngestions?>(null)

  val selectedItemIds = mutableStateMapOf<Int, Boolean>()

  /** Webhook id -> "send this group to it"; enabled webhooks are selected unless unticked. */
  val selectedWebhookIds = mutableStateMapOf<Int, Boolean>()

  val enabledWebhooksFlow: StateFlow<List<Webhook>> =
      webhookRepository.getEnabledFlow().stateInVm(viewModelScope, emptyList())

  var enteredTitle by mutableStateOf(LocalDateTime.now().getStringOfPattern("dd MMMM yyyy"))
    private set

  val isEnteredTitleOk: Boolean
    get() = enteredTitle.isNotBlank()

  private var hasTitleBeenChanged = false

  var consumerName by mutableStateOf("")
    private set

  var ingestionCategory by mutableStateOf<IngestionCategory?>(null)
    private set

  var inheritedIngestionCategory by mutableStateOf(IngestionCategory.DEFAULT_INGESTION_CATEGORY)
    private set

  var note by mutableStateOf("")
  var addingWithoutExperience by mutableStateOf(false)
  var doseMultiplierText by mutableStateOf("1")
    private set

  val isDoseMultiplierValid: Boolean
    get() = doseMultiplier != null

  // This app has no ingestions without an experience, so the upstream toggle stays off.
  val areStandaloneIngestionsEnabledFlow = MutableStateFlow(false).asStateFlow()

  val sortedConsumerNamesFlow =
      experienceRepo
          .getSortedIngestions(limit = 200)
          .map { ingestions ->
            ingestions.mapNotNull { it.consumerName }.distinct()
          }
          .stateInVm(viewModelScope, emptyList())

  private val _previousNotesFlow = MutableStateFlow<List<String>>(emptyList())
  val previousNotesFlow = _previousNotesFlow.asStateFlow()

  private var loaded = false
  private val _isLoaded = MutableStateFlow(false)
  val isLoaded = _isLoaded.asStateFlow()

  init {
    viewModelScope.launch {
      targetExperience = targetExperienceId?.let { experienceRepo.getExperienceWithIngestions(it) }
      val loadedGroup = groupRepo.getWithItems(groupId)
      if (loadedGroup != null) {
        _group.value = loadedGroup
        loadedGroup.sortedItems.forEach { item -> selectedItemIds[item.id] = true }
        seedInitialTime()
        refreshExperiencesInRange()
        refreshPreviousNotes(loadedGroup)
        inheritedIngestionCategory = IngestionCategory.DEFAULT_INGESTION_CATEGORY
      }
      loaded = true
      _isLoaded.value = true
    }
  }

  private suspend fun seedInitialTime() {
    val seed =
        resolveInitialIngestionTime(
            now = Instant.now(),
            clonedIngestionTime = clonedIngestionTime,
            targetExperience = targetExperience,
        )
    if (seed != null) {
      localDateTimeStartFlow.emit(seed.getLocalDateTime())
      localDateTimeEndFlow.emit(seed.plus(30, ChronoUnit.MINUTES).getLocalDateTime())
      if (!hasTitleBeenChanged) updateTitleBasedOnTime(seed)
    }
  }

  private suspend fun refreshExperiencesInRange() {
    val selectedInstant = localDateTimeStartFlow.value.atZone(ZoneId.systemDefault()).toInstant()
    val fromInstant = selectedInstant.minus(3, ChronoUnit.DAYS)
    val toInstant = selectedInstant.plus(1, ChronoUnit.DAYS)
    val experiencesInRange =
        experienceRepo.getSortedExperiencesWithIngestionsWithSortDateBetween(fromInstant, toInstant)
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

  private suspend fun refreshPreviousNotes(loadedGroup: SubstanceGroupWithItems) {
    val names = loadedGroup.items.map { it.substanceName }.distinct()
    if (names.isEmpty()) {
      _previousNotesFlow.value = emptyList()
      return
    }
    val combined = mutableListOf<String>()
    for (name in names) {
      val notes =
          experienceRepo
              .getSortedIngestionsFlow(name, limit = 10)
              .firstOrNull()
              .orEmpty()
              .mapNotNull { it.notes }
              .filter { it.isNotBlank() }
      combined.addAll(notes)
    }
    _previousNotesFlow.value = combined.distinct().take(10)
  }

  fun onChangeTimePickerOption(option: IngestionTimePickerOption) {
    viewModelScope.launch { ingestionTimePickerOptionFlow.emit(option) }
  }

  fun onChangeStartDateOrTime(newLocalDateTime: LocalDateTime) {
    viewModelScope.launch {
      localDateTimeStartFlow.emit(newLocalDateTime)
      val startTime = newLocalDateTime.atZone(ZoneId.systemDefault()).toInstant()
      if (!hasTitleBeenChanged) updateTitleBasedOnTime(startTime)
      val endTime = localDateTimeEndFlow.first().atZone(ZoneId.systemDefault()).toInstant()
      if (startTime > endTime || Duration.between(startTime, endTime).toHours() > 24) {
        localDateTimeEndFlow.emit(startTime.plus(30, ChronoUnit.MINUTES).getLocalDateTime())
      }
      refreshExperiencesInRange()
    }
  }

  fun onChangeEndDateOrTime(newLocalDateTime: LocalDateTime) {
    viewModelScope.launch {
      localDateTimeEndFlow.emit(newLocalDateTime)
      val endTime = newLocalDateTime.atZone(ZoneId.systemDefault()).toInstant()
      val startTime = localDateTimeStartFlow.first().atZone(ZoneId.systemDefault()).toInstant()
      if (startTime > endTime) {
        val newStart = endTime.minus(30, ChronoUnit.MINUTES)
        localDateTimeStartFlow.emit(newStart.getLocalDateTime())
        // The start moved, so the title and the matching experience follow it, exactly as when
        // the start is changed directly. Otherwise the group could be saved into the wrong one.
        if (!hasTitleBeenChanged) updateTitleBasedOnTime(newStart)
        refreshExperiencesInRange()
      }
    }
  }

  fun onChangeOfSelectedExperience(experienceWithIngestions: ExperienceWithIngestions?) {
    viewModelScope.launch {
      hasUserChangedExperience = true
      selectedExperienceFlow.emit(experienceWithIngestions)
    }
  }

  fun changeTitle(newTitle: String) {
    enteredTitle = newTitle
    hasTitleBeenChanged = true
  }

  fun changeConsumerName(newName: String) {
    consumerName = newName
  }

  fun onIngestionCategoryChange(newCategory: IngestionCategory?) {
    ingestionCategory = newCategory
  }

  fun onDoseMultiplierChange(value: String) {
    doseMultiplierText = value
  }

  fun toggleItem(item: SubstanceGroupItem) {
    selectedItemIds[item.id] = !(selectedItemIds[item.id] ?: true)
  }

  fun setWebhookSelected(webhookId: Int, selected: Boolean) {
    selectedWebhookIds[webhookId] = selected
  }

  private fun updateTitleBasedOnTime(time: Instant) {
    enteredTitle = time.getStringOfPattern("dd MMMM yyyy")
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
   * save would log the group twice.
   */
  private var isSaving = false

  /**
   * Saves right away unless the group, with its multiplier applied, would cross an intake limit; in
   * that case it asks first, like the single-ingestion screen.
   */
  fun onDoneClicked(dismiss: () -> Unit) {
    if (isSaving) return
    val loadedGroup = _group.value ?: return
    val checkedItems = loadedGroup.sortedItems.filter { selectedItemIds[it.id] ?: true }
    val multiplier = doseMultiplier ?: return
    if (checkedItems.isEmpty()) return
    isSaving = true
    viewModelScope.launch {
      val breached =
          if (consumerName.isNotBlank()) {
            emptyList()
          } else {
            // ponytail: items of one substance are summed only when they share a unit; mixed
            // units are checked one by one, and a count limit sees each group as one ingestion.
            checkedItems
                .groupBy { Triple(it.substanceName, it.units, it.customUnitId) }
                .flatMap { (key, items) ->
                  val doses = items.mapNotNull { it.dose?.times(multiplier) }
                  foo.pilz.freaklog.ui.tabs.settings.intakelimits.loadBreachedIntakeLimits(
                      experienceRepo = experienceRepo,
                      substanceName = key.first,
                      pendingDose = if (doses.size == items.size) doses.sum() else null,
                      pendingUnits = key.second,
                      pendingCustomUnitId = key.third,
                  )
                }
                .distinctBy { it.limit.id }
          }
      if (breached.isEmpty()) {
        saveAndDismissInternal(checkedItems, multiplier, dismiss)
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
    dismiss?.let { confirmAndDismiss(it) }
  }

  fun dismissLimitWarning() {
    isShowingLimitWarning = false
    pendingDismiss = null
  }

  fun confirmAndDismiss(dismiss: () -> Unit) {
    if (isSaving) return
    val loadedGroup = _group.value ?: return
    val checkedItems = loadedGroup.sortedItems.filter { selectedItemIds[it.id] ?: true }
    val multiplier = doseMultiplier
    if (checkedItems.isEmpty() || multiplier == null) return
    isSaving = true
    viewModelScope.launch { saveAndDismissInternal(checkedItems, multiplier, dismiss) }
  }

  private suspend fun saveAndDismissInternal(
      checkedItems: List<SubstanceGroupItem>,
      multiplier: Double,
      dismiss: () -> Unit,
  ) {
    // Leaving the screen cancels this scope, which would save only part of the group.
    withContext(NonCancellable) {
      val startTime = localDateTimeStartFlow.value.atZone(ZoneId.systemDefault()).toInstant()
      val endTime =
          if (ingestionTimePickerOptionFlow.value == IngestionTimePickerOption.TIME_RANGE) {
            maxOf(localDateTimeEndFlow.value.atZone(ZoneId.systemDefault()).toInstant(), startTime)
          } else null
      val (savedExperienceId, savedIngestions) =
          insertGroupIngestions(checkedItems, startTime, endTime, multiplier)
      // SnapshotStateMap must be read here, not from the background send.
      val webhookSelection = selectedWebhookIds.toMap()
      TimelineNotificationService.refreshOrAutoStart(appContext, userPreferences, savedExperienceId)
      externalScope.launch {
        ingestionWebhookSender.send(savedIngestions, webhookSelection)
      }
      externalScope.launch { healthConnectIngestionSync.syncIngestions(savedIngestions) }
    }
    withContext(Dispatchers.Main) { dismiss() }
  }

  private val doseMultiplier: Double?
    get() =
        doseMultiplierText.replace(',', '.').toDoubleOrNull()?.takeIf { multiplier ->
          multiplier.isFinite() &&
              multiplier > 0 &&
              _group.value
                  ?.items
                  .orEmpty()
                  .filter { selectedItemIds[it.id] ?: true }
                  .all { item ->
                    item.dose?.times(multiplier)?.isFinite() != false &&
                        item.estimatedDoseStandardDeviation?.times(multiplier)?.isFinite() != false
                  }
        }

  /** Inserts the items and returns the target experience id plus the saved ingestions. */
  private suspend fun insertGroupIngestions(
      items: List<SubstanceGroupItem>,
      startTime: Instant,
      endTime: Instant?,
      multiplier: Double,
  ): Pair<Int, List<Ingestion>> {
    val existingId = selectedExperienceFlow.value?.experience?.id
    val savedIngestions = mutableListOf<Ingestion>()
    val targetId =
        existingId
            ?: createNewExperience(startTime, items.first(), endTime, multiplier).let {
                (newId, firstIngestion) ->
              savedIngestions.add(firstIngestion)
              newId
            }
    val itemsToInsert = if (existingId == null) items.drop(1) else items
    for (item in itemsToInsert) {
      savedIngestions.add(insertIngestion(item, targetId, startTime, endTime, multiplier))
    }
    return targetId to savedIngestions
  }

  private suspend fun createNewExperience(
      startTime: Instant,
      firstItem: SubstanceGroupItem,
      endTime: Instant?,
      multiplier: Double,
  ): Pair<Int, Ingestion> {
    val newExperience =
        Experience(
            id = 0,
            title = enteredTitle.trim(),
            text = "",
            creationDate = Instant.now(),
            sortDate = startTime,
            location = null,
        )
    val ingestion = buildIngestion(firstItem, 0, startTime, endTime, multiplier)
    val companion = companionFor(firstItem.substanceName)
    val created =
        experienceRepo.insertNewExperienceWithIngestionAndCompanion(
            ingestion = ingestion,
            experience = newExperience,
            substanceCompanion = companion,
        )
    return created.experienceId to
        ingestion.copy(id = created.ingestionId.toInt(), experienceId = created.experienceId)
  }

  private suspend fun insertIngestion(
      item: SubstanceGroupItem,
      experienceId: Int,
      startTime: Instant,
      endTime: Instant?,
      multiplier: Double,
  ): Ingestion {
    val ingestion = buildIngestion(item, experienceId, startTime, endTime, multiplier)
    val companion = companionFor(item.substanceName)
    val insertedId = experienceRepo.insertIngestionAndCompanion(ingestion, companion)
    return ingestion.copy(id = insertedId.toInt())
  }

  private suspend fun companionFor(substanceName: String): SubstanceCompanion =
      experienceRepo.getSubstanceCompanion(substanceName)
          ?: SubstanceCompanion(
              substanceName = substanceName,
              color = AdaptiveColor.Custom(defaultSubstanceColors.colorOrRandom(substanceName)),
          )

  private fun buildIngestion(
      item: SubstanceGroupItem,
      experienceId: Int,
      startTime: Instant,
      endTime: Instant?,
      multiplier: Double,
  ): Ingestion =
      Ingestion(
          substanceName = item.substanceName,
          time = startTime,
          endTime = endTime,
          administrationRoute = item.administrationRoute,
          dose = item.dose?.times(multiplier),
          isDoseAnEstimate = item.isEstimate,
          estimatedDoseStandardDeviation = item.estimatedDoseStandardDeviation?.times(multiplier),
          units = item.units,
          experienceId = experienceId,
          notes = note.ifBlank { null },
          stomachFullness = null,
          consumerName = consumerName.trim().ifBlank { null },
          customUnitId = item.customUnitId,
          saltForm = item.saltForm?.trim()?.ifBlank { null },
          category = ingestionCategory,
      )
}
