package foo.pilz.freaklog.ui.tabs.journal.experience

import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureReading
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateSample
import foo.pilz.freaklog.ui.tabs.settings.combinations.CombinationSettingsStorage
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.tabs.settings.funny.FunnyConfig
import foo.pilz.freaklog.ui.tabs.settings.funny.UltraFunSkinController
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class ExperienceVitalsTest {

  private val testDispatcher = UnconfinedTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>(relaxed = true)
  private val substanceRepo = mockk<SubstanceRepository>()
  private val userPreferences = mockk<UserPreferences>(relaxed = true)
  private val customProfiles = mockk<CustomSubstanceProfiles>()
  private val combinationSettings = mockk<CombinationSettingsStorage>()
  private val recent = Instant.now().minusSeconds(1800)
  private val ingestion = EntityBuilders.ingestion(experienceId = 42, time = recent)

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    mockkObject(HealthConnectClient.Companion, HeartRateHealthConnect, BloodPressureHealthConnect)
    every { userPreferences.areSubstanceHeightsIndependentFlow } returns flowOf(false)
    every { userPreferences.useIntranasalForRectalFlow } returns flowOf(false)
    every { userPreferences.isTimelineHiddenFlow } returns flowOf(false)
    every { userPreferences.extraVitalsFlow } returns flowOf(emptySet())
    every { userPreferences.funnyConfigFlow } returns flowOf(FunnyConfig())
    every { customProfiles.byNameFlow } returns MutableStateFlow(emptyMap())
    every { combinationSettings.enabledInteractionsFlow } returns flowOf(emptySet())
    every { substanceRepo.getSubstance(any()) } returns null
    every { experienceRepo.getIngestionsWithCompanionsFlow(42) } returns
        flowOf(listOf(IngestionWithCompanionAndCustomUnit(ingestion, null, null)))
    every { experienceRepo.getRatingsFlow(42) } returns flowOf(emptyList())
    every { experienceRepo.getBloodPressureReadingsFlow(42) } returns flowOf(emptyList())
    // Stretches the timeline into the future, so the experience counts as ongoing.
    every { experienceRepo.getTimedNotesFlowSorted(42) } returns
        flowOf(
            listOf(
                TimedNote(
                    id = 1,
                    time = recent.plusSeconds(4 * 3600),
                    note = "",
                    color = AdaptiveColor.RED,
                    experienceId = 42,
                    isPartOfTimeline = true,
                )
            )
        )
  }

  @After
  fun tearDown() {
    unmockkObject(HealthConnectClient.Companion, HeartRateHealthConnect, BloodPressureHealthConnect)
    Dispatchers.resetMain()
  }

  private fun createVm() =
      ExperienceViewModel(
          experienceRepo = experienceRepo,
          substanceRepo = substanceRepo,
          interactionChecker = mockk { every { getInteractionsAmong(any()) } returns emptyList() },
          userPreferences = userPreferences,
          customProfiles = customProfiles,
          skinController = UltraFunSkinController(),
          ingestionWebhookSender = mockk(relaxed = true),
          combinationSettingsStorage = combinationSettings,
          state = SavedStateHandle(mapOf("experienceId" to 42)),
          context = ApplicationProvider.getApplicationContext(),
      )

  private suspend fun awaitReal(condition: suspend () -> Unit) =
      withContext(Dispatchers.Default) { withTimeout(5_000) { condition() } }

  @Test
  fun `vitals are not re-read while nothing shows them`() =
      runTest(testDispatcher) {
        val reads = AtomicInteger()
        every { HealthConnectClient.getOrCreate(any(), any()) } returns
            mockk {
              coEvery { permissionController.getGrantedPermissions() } returns
                  setOf(HeartRateHealthConnect.readPermission)
            }
        coEvery { HeartRateHealthConnect.read(any(), any(), any(), any()) } coAnswers
            {
              reads.incrementAndGet()
              listOf(HeartRateSample(recent, 80))
            }
        val vm = createVm()
        try {
          awaitReal {
            vm.timelineDisplayOptionFlow.first { it is TimelineDisplayOption.Shown }
          }
          vm.toggleHeartRate(ApplicationProvider.getApplicationContext())
          awaitReal { while (reads.get() == 0) delay(10) }
          // Refresh intervals pass in virtual time while this waits in real time.
          withContext(Dispatchers.Default) { delay(500) }
          assertEquals(1, reads.get())

          val screen = backgroundScope.launch { vm.heartRateSamplesFlow.collect {} }
          awaitReal { while (reads.get() < 2) delay(10) }
          screen.cancelAndJoin()
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `blood pressure loads with the timeline hidden`() =
      runTest(testDispatcher) {
        every { userPreferences.isTimelineHiddenFlow } returns flowOf(true)
        coEvery { experienceRepo.getIngestionsWithCompanions(42) } returns
            listOf(IngestionWithCompanionAndCustomUnit(ingestion, null, null))
        coEvery { BloodPressureHealthConnect.isPermissionGranted(any()) } returns true
        coEvery { BloodPressureHealthConnect.read(any(), any(), any()) } returns
            listOf(BloodPressureReading("hc-1", recent, 120.0, 80.0, isEditable = true))
        val vm = createVm()
        try {
          vm.loadBloodPressure(ApplicationProvider.getApplicationContext())
          awaitReal { vm.bloodPressureReadingsFlow.first { it.isNotEmpty() } }
          assertEquals(listOf("hc-1"), vm.bloodPressureReadingsFlow.value.map { it.id })
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
