package foo.pilz.freaklog.ui.tabs.settings

import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.ai.history.AiChatHistoryStore
import foo.pilz.freaklog.data.health.FhirPatientDetails
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.reminders.entities.Reminder
import foo.pilz.freaklog.scheduled.NotificationScheduler
import foo.pilz.freaklog.ui.tabs.settings.appicon.AppIcon
import foo.pilz.freaklog.ui.tabs.settings.appicon.AppIconManager
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.tabs.settings.funny.FunnyConfig
import foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAuthManager
import foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAvailability
import foo.pilz.freaklog.ui.tabs.settings.lock.LockTimeOption
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val userPreferences = mockk<UserPreferences>()
  private val biometricAuthManager = mockk<BiometricAuthManager>()
  private val notificationScheduler = mockk<NotificationScheduler>()
  private val appIconManager = mockk<AppIconManager>()
  private val aiChatHistoryStore = mockk<AiChatHistoryStore>()
  private val shouldLockFlow = MutableStateFlow(false)

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { userPreferences.funnyConfigFlow } returns flowOf(FunnyConfig())
    every { userPreferences.isTimelineNotificationAutoStartEnabledFlow } returns flowOf(true)
    every { userPreferences.isTimelineHiddenFlow } returns flowOf(false)
    every { userPreferences.isStatsHiddenFlow } returns flowOf(false)
    every { userPreferences.isDrugsHiddenFlow } returns flowOf(false)
    every { userPreferences.areSubstanceHeightsIndependentFlow } returns flowOf(false)
    every { userPreferences.areDosageDotsHiddenFlow } returns flowOf(false)
    every { userPreferences.activateSaferFlow } returns flowOf(false)
    every { userPreferences.isRedoseShownFlow } returns flowOf(false)
    every { userPreferences.redoseOnsetFractionFlow } returns flowOf(1.0f)
    every { userPreferences.redoseComeupFractionFlow } returns flowOf(1.0f)
    every { userPreferences.redosePeakFractionFlow } returns flowOf(0.5f)
    every { userPreferences.isHapticFeedbackEnabledFlow } returns flowOf(true)
    every { userPreferences.nightModeFlow } returns flowOf(0)
    every { userPreferences.aiAssistantEnabledFlow } returns flowOf(true)
    every { userPreferences.accentColorFlow } returns flowOf(null)
    every { userPreferences.useIntranasalForRectalFlow } returns flowOf(false)
    every { userPreferences.isLockEnabledFlow } returns flowOf(true)
    every { userPreferences.lockTimeOptionFlow } returns flowOf(LockTimeOption.IMMEDIATELY)

    coEvery { userPreferences.saveDosageDotsAreHidden(any()) } returns Unit
    coEvery { userPreferences.saveAreSubstanceHeightsIndependent(any()) } returns Unit
    coEvery { userPreferences.saveFunnyConfig(any()) } returns Unit
    coEvery { userPreferences.saveTimelineNotificationAutoStartEnabled(any()) } returns Unit
    coEvery { userPreferences.saveIsTimelineHidden(any()) } returns Unit
    coEvery { userPreferences.saveIsStatsHidden(any()) } returns Unit
    coEvery { userPreferences.saveIsDrugsHidden(any()) } returns Unit
    coEvery { userPreferences.saveActivateSafer(any()) } returns Unit
    coEvery { userPreferences.saveRedoseShown(any()) } returns Unit
    coEvery { userPreferences.saveRedoseFractions(any(), any(), any()) } returns Unit
    coEvery { userPreferences.saveHapticFeedbackEnabled(any()) } returns Unit
    coEvery { userPreferences.saveAiAssistantEnabled(any()) } returns Unit
    coEvery { userPreferences.saveUseIntranasalForRectal(any()) } returns Unit

    every { biometricAuthManager.shouldLock } returns shouldLockFlow
    every { biometricAuthManager.availability() } returns BiometricAvailability.AVAILABLE
    every { biometricAuthManager.setLockEnabled(any()) } returns Unit
    every { biometricAuthManager.setLockTimeOption(any()) } returns Unit
    every { notificationScheduler.cancelReminder(any<Int>(), any()) } returns Unit
    every { appIconManager.currentIcon } returns MutableStateFlow(AppIcon.DEFAULT)
    every { appIconManager.selectIcon(any()) } returns true
    coEvery { experienceRepo.getAllReminders() } returns emptyList()
    coEvery { experienceRepo.getAllIngestionsWithCompanions() } returns emptyList()
    coEvery { experienceRepo.deleteEverything() } returns Unit
    coEvery { aiChatHistoryStore.clearAll() } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `preference setters and biometric helpers forward cleanly`() =
      runTest(testDispatcher) {
        val vm =
            SettingsViewModel(
                mockk(relaxed = true),
                experienceRepo,
                userPreferences,
                biometricAuthManager,
                notificationScheduler,
                appIconManager,
                aiChatHistoryStore,
                mockk(relaxed = true),
            )
        try {
          assertEquals(true, vm.isTimelineNotificationAutoStartFlow.first { it })
          assertEquals(BiometricAvailability.AVAILABLE, vm.biometricAvailability())
          assertEquals(AppIcon.DEFAULT, vm.currentAppIconFlow.value)
          assertEquals(true, vm.selectAppIcon(AppIcon.ANODYNE))

          vm.saveDosageDotsAreHidden(true)
          vm.saveAreSubstanceHeightsIndependent(true)
          vm.saveIsTimelineHidden(true)
          vm.saveIsStatsHidden(true)
          vm.saveIsDrugsHidden(true)
          vm.saveActivateSafer(true)
          vm.saveRedoseShown(true)
          vm.saveRedoseFractions(0.5f, 0.7f, 0.3f)
          vm.saveHapticFeedbackEnabled(false)
          vm.saveAiAssistantEnabled(false)
          vm.saveUseIntranasalForRectal(true)
          vm.saveLockEnabled(true)
          vm.saveLockTimeOption(LockTimeOption.AFTER_5_MINUTES)
          advanceUntilIdle()

          coVerify(exactly = 1) { userPreferences.saveDosageDotsAreHidden(true) }
          coVerify(exactly = 1) { userPreferences.saveRedoseFractions(0.5f, 0.7f, 0.3f) }
          coVerify(exactly = 1) { userPreferences.saveUseIntranasalForRectal(true) }
          verify(exactly = 1) { biometricAuthManager.setLockEnabled(true) }
          verify(exactly = 1) {
            biometricAuthManager.setLockTimeOption(LockTimeOption.AFTER_5_MINUTES)
          }
          verify(exactly = 1) { appIconManager.selectIcon(AppIcon.ANODYNE) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `deleteEverything respects lock state and cancels reminders when unlocked`() =
      runTest(testDispatcher) {
        val reminder = Reminder(id = 14, title = "Vitamins", hour = 9, minute = 0, isEnabled = true)
        val oldIngestion =
            foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanion(
                ingestion = foo.pilz.freaklog.testing.EntityBuilders.ingestion(id = 42),
                substanceCompanion = null,
            )
        val hcSync = mockk<foo.pilz.freaklog.data.health.HealthConnectIngestionSync>(relaxed = true)
        coEvery { experienceRepo.getAllReminders() } returns listOf(reminder)
        coEvery { experienceRepo.getAllIngestionsWithCompanions() } returns listOf(oldIngestion)
        every { userPreferences.fhirPatientDetailsFlow } returns
            flowOf(FhirPatientDetails(name = "Alex"))
        coEvery { userPreferences.saveFhirPatientDetails(any()) } returns Unit
        val vm =
            SettingsViewModel(
                mockk(relaxed = true),
                experienceRepo,
                userPreferences,
                biometricAuthManager,
                notificationScheduler,
                appIconManager,
                aiChatHistoryStore,
                hcSync,
            )
        try {
          shouldLockFlow.value = true
          vm.deleteEverything()
          advanceUntilIdle()
          coVerify(exactly = 0) { experienceRepo.deleteEverything() }
          coVerify(exactly = 0) { aiChatHistoryStore.clearAll() }
          coVerify(exactly = 0) { hcSync.deleteIngestions(any()) }

          shouldLockFlow.value = false
          vm.deleteEverything()
          advanceUntilIdle()
          verify(exactly = 1) { notificationScheduler.cancelReminder(14) }
          coVerify(exactly = 1) { experienceRepo.deleteEverything() }
          coVerify(exactly = 1) { hcSync.deleteIngestions(listOf(42)) }
          coVerify(exactly = 1) { userPreferences.saveFhirPatientDetails(FhirPatientDetails()) }
          coVerify(exactly = 1) { hcSync.syncPatientDetails() }
          coVerify(exactly = 1) { aiChatHistoryStore.clearAll() }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `deleteEverything finishes its cleanup after the screen is left`() =
      runTest(testDispatcher) {
        val deleted = CompletableDeferred<Unit>()
        coEvery { experienceRepo.deleteEverything() } coAnswers { deleted.await() }
        every { userPreferences.fhirPatientDetailsFlow } returns flowOf(FhirPatientDetails())
        val vm =
            SettingsViewModel(
                mockk(relaxed = true),
                experienceRepo,
                userPreferences,
                biometricAuthManager,
                notificationScheduler,
                appIconManager,
                aiChatHistoryStore,
                mockk(relaxed = true),
            )

        vm.deleteEverything()
        advanceUntilIdle()
        vm.viewModelScope.cancel()
        deleted.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { aiChatHistoryStore.clearAll() }
      }
}
