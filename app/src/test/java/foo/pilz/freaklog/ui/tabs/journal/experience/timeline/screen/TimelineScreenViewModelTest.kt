package foo.pilz.freaklog.ui.tabs.journal.experience.timeline.screen

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.BloodPressureReading
import foo.pilz.freaklog.data.room.experiences.entities.ShulginRating
import foo.pilz.freaklog.data.room.experiences.entities.ShulginRatingOption
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.roa.DurationRange
import foo.pilz.freaklog.data.substances.classes.roa.DurationUnits
import foo.pilz.freaklog.data.substances.classes.roa.Roa
import foo.pilz.freaklog.data.substances.classes.roa.RoaDose
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.YOU
import foo.pilz.freaklog.ui.tabs.journal.experience.TimelineDisplayOption
import foo.pilz.freaklog.ui.tabs.journal.experience.components.SavedTimeDisplayOption
import foo.pilz.freaklog.ui.tabs.journal.experience.components.TimeDisplayOption
import foo.pilz.freaklog.ui.tabs.settings.combinations.BloodPressureDisplay
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineScreenViewModelTest {

  private val testDispatcher = UnconfinedTestDispatcher()
  private val profileScope = TestScope(testDispatcher + SupervisorJob())
  private val experienceRepo = mockk<ExperienceRepository>()
  private val substanceRepo = mockk<SubstanceRepository>()
  private val userPreferences = mockk<UserPreferences>()
  private val experienceDao = mockk<ExperienceDao>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { experienceDao.getAllCustomSubstancesWithEverythingFlow() } returns flowOf(emptyList())
    every { userPreferences.areSubstanceHeightsIndependentFlow } returns flowOf(false)
    every { userPreferences.useIntranasalForRectalFlow } returns flowOf(false)
    every { userPreferences.savedTimeDisplayOptionFlow } returns flowOf(SavedTimeDisplayOption.AUTO)
    every { userPreferences.isVitalsEnabledFlow } returns flowOf(false)
    every { userPreferences.areSleepStagesEnabledFlow } returns flowOf(false)
    every { userPreferences.bloodPressureDisplayFlow } returns flowOf(BloodPressureDisplay.OFF)
    every { userPreferences.extraVitalsFlow } returns flowOf(emptySet())
    every { experienceRepo.getRatingsFlow(7) } returns flowOf(emptyList())
    every { experienceRepo.getTimedNotesFlowSorted(7) } returns flowOf(emptyList())
    every { experienceRepo.getBloodPressureReadingsFlow(any()) } returns flowOf(emptyList())
    every { substanceRepo.getSubstance(any()) } returns null
  }

  @After
  fun tearDown() {
    profileScope.cancel()
    Dispatchers.resetMain()
  }

  private fun substanceWithDuration(name: String): Substance =
      Substance(
          name = name,
          commonNames = emptyList(),
          url = "",
          isApproved = true,
          tolerance = null,
          crossTolerances = emptyList(),
          addictionPotential = null,
          toxicities = emptyList(),
          categories = emptyList(),
          summary = null,
          effectsSummary = null,
          dosageRemark = null,
          generalRisks = null,
          longtermRisks = null,
          saferUse = emptyList(),
          interactions = null,
          roas =
              listOf(
                  Roa(
                      route = AdministrationRoute.ORAL,
                      roaDose = RoaDose("mg", 10.0, 20.0, 40.0, 80.0),
                      roaDuration =
                          RoaDuration(
                              onset = DurationRange(15f, 30f, DurationUnits.MINUTES),
                              comeup = null,
                              peak = DurationRange(1f, 2f, DurationUnits.HOURS),
                              offset = null,
                              total = DurationRange(3f, 5f, DurationUnits.HOURS),
                              afterglow = null,
                          ),
                      bioavailability = null,
                  )
              ),
      )

  private fun createVm(consumerName: String): TimelineScreenViewModel {
    val context = ApplicationProvider.getApplicationContext<Context>()
    return TimelineScreenViewModel(
        experienceRepo = experienceRepo,
        substanceRepo = substanceRepo,
        userPreferences = userPreferences,
        customProfiles = CustomSubstanceProfiles(experienceDao, profileScope),
        context = context,
        state = SavedStateHandle(mapOf("consumerName" to consumerName, "experienceId" to 7)),
    )
  }

  private fun stubRichTimelineData(recent: Instant) {
    val ownIng =
        IngestionWithCompanionAndCustomUnit(
            EntityBuilders.ingestion(
                id = 1,
                substanceName = "Caffeine",
                experienceId = 7,
                time = recent,
                dose = 40.0,
                units = "mg",
            ),
            SubstanceCompanion("Caffeine", AdaptiveColor.GREEN),
            null,
        )
    val guestIng =
        IngestionWithCompanionAndCustomUnit(
            EntityBuilders.ingestion(
                id = 2,
                substanceName = "Caffeine",
                experienceId = 7,
                time = recent,
                consumerName = "Alex",
            ),
            SubstanceCompanion("Caffeine", AdaptiveColor.BLUE),
            null,
        )
    every { experienceRepo.getIngestionsWithCompanionsFlow(7) } returns
        flowOf(listOf(ownIng, guestIng))
    every { experienceRepo.getRatingsFlow(7) } returns
        flowOf(
            listOf(
                ShulginRating(
                    id = 1,
                    time = recent.plusSeconds(600),
                    option = ShulginRatingOption.TWO_PLUS,
                    experienceId = 7,
                )
            )
        )
    every { experienceRepo.getTimedNotesFlowSorted(7) } returns
        flowOf(
            listOf(
                TimedNote(
                    id = 1,
                    time = recent.plusSeconds(300),
                    note = "Focus",
                    color = AdaptiveColor.PURPLE,
                    experienceId = 7,
                    isPartOfTimeline = true,
                ),
                TimedNote(
                    id = 2,
                    time = recent.plusSeconds(400),
                    note = "Hidden",
                    color = AdaptiveColor.RED,
                    experienceId = 7,
                    isPartOfTimeline = false,
                ),
            )
        )
    every { substanceRepo.getSubstance("Caffeine") } returns substanceWithDuration("Caffeine")
  }

  @Test
  fun `filters by YOU builds Shown timeline with ratings notes and resolves AUTO time mode`() =
      runTest(testDispatcher) {
        stubRichTimelineData(Instant.now().minusSeconds(1800))

        val vm = createVm(YOU)
        try {
          val shown =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                  vm.timelineDisplayOptionFlow.first { it is TimelineDisplayOption.Shown }
                }
              }
                  as TimelineDisplayOption.Shown
          assertEquals(1, shown.allTimelinesModel.timelineGroups(isDarkTheme = false).size)
          assertEquals(1, shown.allTimelinesModel.dataForRatings.size)
          assertEquals(1, shown.allTimelinesModel.timedNotes.size)
          assertEquals(
              TimeDisplayOption.RELATIVE_TO_NOW,
              vm.timeDisplayOptionFlow.first { it == TimeDisplayOption.RELATIVE_TO_NOW },
          )
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `named consumer without durations or ratings yields NotWorthDrawing`() =
      runTest(testDispatcher) {
        val ing =
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 3,
                    substanceName = "Mystery",
                    experienceId = 7,
                    time = Instant.parse("2020-01-01T12:00:00Z"),
                    consumerName = "Alex",
                ),
                SubstanceCompanion("Mystery", AdaptiveColor.RED),
                null,
            )
        val ingestionsFlow = MutableStateFlow(listOf(ing))
        every { experienceRepo.getIngestionsWithCompanionsFlow(7) } returns ingestionsFlow

        val vm = createVm("Alex")
        try {
          val hidden =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                  vm.timelineDisplayOptionFlow.first { it is TimelineDisplayOption.NotWorthDrawing }
                }
              }
          assertTrue(hidden is TimelineDisplayOption.NotWorthDrawing)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `journal blood pressure readings only show on the own timeline`() =
      runTest(testDispatcher) {
        val time = Instant.parse("2026-01-01T12:00:00Z")
        every { experienceRepo.getIngestionsWithCompanionsFlow(7) } returns flowOf(emptyList())
        every { experienceRepo.getBloodPressureReadingsFlow(7) } returns
            flowOf(
                listOf(
                    BloodPressureReading(
                        id = 1,
                        time = time,
                        systolic = 120,
                        diastolic = 80,
                        experienceId = 7,
                    )
                )
            )
        val mine = createVm(YOU)
        val guest = createVm("Alex")
        try {
          val own =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { mine.bloodPressureReadingsFlow.first { it.isNotEmpty() } }
              }
          assertEquals(listOf(time), own.map { it.time })
          val shown =
              withContext(Dispatchers.Default) {
                withTimeoutOrNull(500) {
                  guest.bloodPressureReadingsFlow.first { it.isNotEmpty() }
                }
              }
          assertNull(shown)
        } finally {
          mine.viewModelScope.cancel()
          guest.viewModelScope.cancel()
        }
      }
}
