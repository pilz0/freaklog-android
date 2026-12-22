/*
 * Copyright (c) 2023. Isaak Hanimann.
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

package foo.pilz.freaklog.ui.tabs.journal.experience.timeline.screen

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.classes.roa.RoaDose
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.ui.YOU
import foo.pilz.freaklog.ui.main.navigation.graphs.TimelineScreenRoute
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.HOUR_LIMIT_TO_SEPARATE_INGESTIONS
import foo.pilz.freaklog.ui.tabs.journal.experience.ExperienceViewModel
import foo.pilz.freaklog.ui.tabs.journal.experience.TimelineDisplayOption
import foo.pilz.freaklog.ui.tabs.journal.experience.components.SavedTimeDisplayOption
import foo.pilz.freaklog.ui.tabs.journal.experience.components.TimeDisplayOption
import foo.pilz.freaklog.ui.tabs.journal.experience.models.IngestionElement
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.AllTimelinesModel
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureReading
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.DataForOneRating
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.DataForOneTimedNote
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VITALS_REFRESH_INTERVAL
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalsHealthConnect
import foo.pilz.freaklog.ui.tabs.settings.combinations.BloodPressureDisplay
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.isHealthConnectAvailable
import foo.pilz.freaklog.ui.utils.stateInVm
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class TimelineScreenViewModel
@Inject
constructor(
    experienceRepo: ExperienceRepository,
    private val substanceRepo: SubstanceRepository,
    private val userPreferences: UserPreferences,
    private val customProfiles: CustomSubstanceProfiles,
    @ApplicationContext private val context: Context,
    state: SavedStateHandle,
) : ViewModel() {

  private val areSubstanceHeightsIndependentFlow =
      userPreferences.areSubstanceHeightsIndependentFlow.stateIn(
          initialValue = false,
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
      )

  private val timelineRoute = state.toRoute<TimelineScreenRoute>()
  private val experienceID = timelineRoute.experienceId
  val consumerName = timelineRoute.consumerName

  private val ingestionsWithCompanionsFlow =
      experienceRepo
          .getIngestionsWithCompanionsFlow(experienceID)
          .map { ingestions ->
            ingestions.filter {
              if (consumerName == YOU) {
                it.ingestion.consumerName == null
              } else {
                it.ingestion.consumerName == consumerName
              }
            }
          }
          .flowOn(Dispatchers.Default)
          .shareIn(
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
              replay = 1,
          )

  private val ratingsFlow = experienceRepo.getRatingsFlow(experienceID)

  private val timedNotesFlow = experienceRepo.getTimedNotesFlowSorted(experienceID)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val isCurrentExperienceFlow =
      ingestionsWithCompanionsFlow
          .map { list -> list.maxOfOrNull { it.ingestion.time } }
          .distinctUntilChanged()
          .flatMapLatest { lastIngestionTime ->
            flow {
              if (lastIngestionTime == null) {
                emit(false)
                return@flow
              }
              val expiry =
                  lastIngestionTime.plus(HOUR_LIMIT_TO_SEPARATE_INGESTIONS, ChronoUnit.HOURS)
              val remainingMs = java.time.Duration.between(Instant.now(), expiry).toMillis()
              if (remainingMs <= 0L) {
                emit(false)
              } else {
                emit(true)
                delay(remainingMs)
                emit(false)
              }
            }
          }
          .flowOn(Dispatchers.Default)
          .distinctUntilChanged()

  val timeDisplayOptionFlow =
      userPreferences.savedTimeDisplayOptionFlow
          .combine(isCurrentExperienceFlow) {
              savedOption: SavedTimeDisplayOption,
              isCurrentExperience: Boolean ->
            when (savedOption) {
              SavedTimeDisplayOption.AUTO ->
                  if (isCurrentExperience) TimeDisplayOption.RELATIVE_TO_NOW
                  else TimeDisplayOption.REGULAR
              SavedTimeDisplayOption.RELATIVE_TO_NOW -> TimeDisplayOption.RELATIVE_TO_NOW
              SavedTimeDisplayOption.RELATIVE_TO_START -> TimeDisplayOption.RELATIVE_TO_START
              SavedTimeDisplayOption.TIME_BETWEEN -> TimeDisplayOption.TIME_BETWEEN
              SavedTimeDisplayOption.REGULAR -> TimeDisplayOption.REGULAR
            }
          }
          .stateIn(
              initialValue = TimeDisplayOption.REGULAR,
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  private val sortedIngestionsWithCompanionsFlow =
      ingestionsWithCompanionsFlow.map { ingestionsWithCompanions ->
        ingestionsWithCompanions.sortedBy { it.ingestion.time }
      }

  private data class IngestionWithAssociatedData(
      val ingestionWithCompanionAndCustomUnit: IngestionWithCompanionAndCustomUnit,
      val roaDuration: RoaDuration?,
      val roaDose: RoaDose?,
  )

  private val ingestionsWithAssociatedDataFlow: Flow<List<IngestionWithAssociatedData>> =
      combine(
          sortedIngestionsWithCompanionsFlow,
          customProfiles.byNameFlow,
          userPreferences.useIntranasalForRectalFlow,
      ) { ingestionsWithComps, profiles, useIntranasalForRectal ->
        ingestionsWithComps.map { oneIngestionWithComp ->
          val ingestion = oneIngestionWithComp.ingestion
          val roa =
              substanceRepo
                  .getSubstance(oneIngestionWithComp.ingestion.substanceName)
                  ?.getEffectiveRoa(ingestion.administrationRoute, useIntranasalForRectal)
                  ?: foo.pilz.freaklog.data.room.experiences.findEffectiveRoa(
                      profiles,
                      ingestion.substanceName,
                      ingestion.administrationRoute,
                      useIntranasalForRectal,
                  )
          val roaDuration = roa?.roaDuration
          IngestionWithAssociatedData(
              ingestionWithCompanionAndCustomUnit = oneIngestionWithComp,
              roaDuration = roaDuration,
              roaDose = roa?.roaDose,
          )
        }
      }

  private val dataForEffectLinesFlow =
      ingestionsWithAssociatedDataFlow.map { ingestionWithAssociatedData ->
        val ingestionElements = getIngestionElements(ingestionWithAssociatedData)
        val substances = ingestionElements.mapNotNull {
          substanceRepo.getSubstance(it.ingestionWithCompanionAndCustomUnit.ingestion.substanceName)
        }
        ExperienceViewModel.getDataForEffectTimelines(
            ingestionElements = ingestionElements,
            substances = substances,
        )
      }

  val timelineDisplayOptionFlow =
      combine(
              dataForEffectLinesFlow,
              ratingsFlow,
              timedNotesFlow,
              areSubstanceHeightsIndependentFlow,
          ) { dataForEffectLines, ratings, timedNotesSorted, areSubstanceHeightsIndependent ->
            val newRatings = if (consumerName == YOU) ratings else emptyList()
            val newTimedNotes = if (consumerName == YOU) timedNotesSorted else emptyList()

            if (dataForEffectLines.isEmpty()) {
              return@combine TimelineDisplayOption.NotWorthDrawing
            } else {
              val dataForRatings = newRatings.mapNotNull {
                val ratingTime = it.time
                return@mapNotNull if (ratingTime == null) {
                  null
                } else {
                  DataForOneRating(
                      time = ratingTime,
                      option = it.option,
                  )
                }
              }
              val dataForTimedNotes =
                  newTimedNotes
                      .filter { it.isPartOfTimeline }
                      .map {
                        DataForOneTimedNote(time = it.time, color = it.color)
                      }
              val isWorthDrawing =
                  dataForEffectLines.isNotEmpty() &&
                      !(dataForEffectLines.all { it.roaDuration == null } &&
                          newRatings.isEmpty() &&
                          newTimedNotes.isEmpty())
              if (isWorthDrawing) {
                val model =
                    AllTimelinesModel(
                        dataForLines = dataForEffectLines,
                        dataForRatings = dataForRatings,
                        timedNotes = dataForTimedNotes,
                        areSubstanceHeightsIndependent = areSubstanceHeightsIndependent,
                    )
                return@combine TimelineDisplayOption.Shown(model)
              } else {
                return@combine TimelineDisplayOption.NotWorthDrawing
              }
            }
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              initialValue = TimelineDisplayOption.Loading,
              scope = viewModelScope,
              started = SharingStarted.WhileSubscribed(5000),
          )

  private fun getIngestionElements(
      sortedIngestionsWith: List<IngestionWithAssociatedData>
  ): List<IngestionElement> {
    return sortedIngestionsWith.map { ingestionWith ->
      val customUnit = ingestionWith.ingestionWithCompanionAndCustomUnit.customUnit
      val numDots =
          if (customUnit != null) {
            ingestionWith.roaDose?.getNumDots(
                ingestionDose =
                    ingestionWith.ingestionWithCompanionAndCustomUnit.customUnitDose
                        ?.calculatedDose,
                ingestionUnits = customUnit.originalUnit,
            )
          } else {
            ingestionWith.roaDose?.getNumDots(
                ingestionDose = ingestionWith.ingestionWithCompanionAndCustomUnit.ingestion.dose,
                ingestionUnits = ingestionWith.ingestionWithCompanionAndCustomUnit.ingestion.units,
            )
          }
      IngestionElement(
          ingestionWithCompanionAndCustomUnit = ingestionWith.ingestionWithCompanionAndCustomUnit,
          roaDuration = ingestionWith.roaDuration,
          numDots = numDots,
          roaDose = ingestionWith.roaDose,
      )
    }
  }

  /** Reads once per timeline, then every few minutes while the experience is still ongoing. */
  @OptIn(ExperimentalCoroutinesApi::class)
  @Suppress("TooGenericExceptionCaught")
  private fun <T> healthConnectFlow(
      enabledFlow: Flow<Boolean>,
      isAvailable: () -> Boolean,
      isPermissionGranted: suspend () -> Boolean,
      read: suspend (start: Instant, end: Instant) -> List<T>,
  ) =
      combine(timelineDisplayOptionFlow, enabledFlow) { option, isEnabled ->
            (option as? TimelineDisplayOption.Shown)
                ?.allTimelinesModel
                ?.takeIf { isEnabled }
                ?.let {
                  it.startTime to it.widthInSeconds
                }
          }
          .distinctUntilChanged()
          .flatMapLatest { window ->
            flow {
              if (window == null || consumerName != YOU || !isAvailable()) {
                emit(emptyList())
                return@flow
              }
              val (startTime, widthInSeconds) = window
              val endTime = startTime.plusSeconds(widthInSeconds.toLong())
              while (true) {
                val values =
                    try {
                      if (isPermissionGranted()) {
                        read(startTime, endTime)
                      } else {
                        emptyList()
                      }
                    } catch (e: CancellationException) {
                      throw e
                    } catch (_: Exception) {
                      emptyList()
                    }
                emit(values)
                if (!endTime.isAfter(Instant.now())) break
                delay(VITALS_REFRESH_INTERVAL.toMillis())
              }
            }
          }
          .flowOn(Dispatchers.IO)
          .stateInVm(viewModelScope, emptyList<T>())

  val heartRateSamplesFlow =
      healthConnectFlow(
          enabledFlow = userPreferences.isVitalsEnabledFlow,
          isAvailable = { HeartRateHealthConnect.isAvailable(context) },
          isPermissionGranted = { HeartRateHealthConnect.isPermissionGranted(context) },
          read = { start, end -> HeartRateHealthConnect.read(context, start, end) },
      )

  val sleepSamplesFlow =
      healthConnectFlow(
          enabledFlow = userPreferences.isVitalsEnabledFlow,
          isAvailable = { isHealthConnectAvailable(context) },
          isPermissionGranted = { SleepHealthConnect.isPermissionGranted(context) },
          read = { start, end -> SleepHealthConnect.read(context, start, end) },
      )

  val showSleepStagesFlow =
      userPreferences.areSleepStagesEnabledFlow.stateInVm(viewModelScope, false)

  private val healthConnectBloodPressureReadingsFlow =
      healthConnectFlow(
          enabledFlow =
              combine(
                  userPreferences.isVitalsEnabledFlow,
                  userPreferences.bloodPressureDisplayFlow,
              ) { vitals, display ->
                vitals && display != BloodPressureDisplay.OFF
              },
          isAvailable = { BloodPressureHealthConnect.isAvailable(context) },
          isPermissionGranted = { BloodPressureHealthConnect.isPermissionGranted(context) },
          read = { start, end -> BloodPressureHealthConnect.read(context, start, end) },
      )

  val bloodPressureReadingsFlow: StateFlow<List<BloodPressureReading>> =
      combine(
              healthConnectBloodPressureReadingsFlow,
              experienceRepo.getBloodPressureReadingsFlow(experienceID),
          ) { fromHealthConnect, legacy ->
            val legacyReadings = legacy.map {
              BloodPressureReading(
                  id =
                      foo.pilz.freaklog.ui.tabs.journal.experience.LEGACY_BLOOD_PRESSURE_ID_PREFIX +
                          it.id,
                  time = it.time,
                  systolic = it.systolic.toDouble(),
                  diastolic = it.diastolic.toDouble(),
                  isEditable = false,
              )
            }
            (fromHealthConnect + legacyReadings).sortedBy { it.time }
          }
          .flowOn(Dispatchers.Default)
          .stateInVm(viewModelScope, emptyList())

  @OptIn(ExperimentalCoroutinesApi::class)
  @Suppress("TooGenericExceptionCaught")
  val vitalSeriesFlow =
      combine(
              timelineDisplayOptionFlow,
              userPreferences.isVitalsEnabledFlow,
              userPreferences.extraVitalsFlow,
          ) { option, vitals, kinds ->
            (option as? TimelineDisplayOption.Shown)
                ?.allTimelinesModel
                ?.takeIf { vitals && kinds.isNotEmpty() }
                ?.let { Triple(it.startTime, it.widthInSeconds, kinds) }
          }
          .distinctUntilChanged()
          .flatMapLatest { request ->
            flow {
              if (request == null || consumerName != YOU || !isHealthConnectAvailable(context)) {
                emit(emptyList())
                return@flow
              }
              val (startTime, widthInSeconds, kinds) = request
              val endTime = startTime.plusSeconds(widthInSeconds.toLong())
              while (true) {
                val values =
                    try {
                      VitalsHealthConnect.read(context, kinds, startTime, endTime)
                    } catch (e: CancellationException) {
                      throw e
                    } catch (_: Exception) {
                      emptyList()
                    }
                emit(values)
                if (!endTime.isAfter(Instant.now())) break
                delay(VITALS_REFRESH_INTERVAL.toMillis())
              }
            }
          }
          .flowOn(Dispatchers.IO)
          .stateInVm(viewModelScope, emptyList())
}
