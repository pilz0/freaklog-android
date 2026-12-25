package foo.pilz.freaklog.ui.tabs.journal.experience.editingestion

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimit
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimitType
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithExperienceAndCustomUnit
import foo.pilz.freaklog.data.room.webhooks.IngestionWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.IngestionWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import foo.pilz.freaklog.data.webhook.IngestionWebhookSender
import foo.pilz.freaklog.data.webhook.WebhookResult
import foo.pilz.freaklog.data.webhook.WebhookService
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.IngestionTimePickerOption
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.utils.getLocalDateTime
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class EditIngestionViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val userPreferences = mockk<UserPreferences>()
  private val webhookService = mockk<WebhookService>()
  private val webhookRepository = mockk<WebhookRepository>()
  private val webhookMessageRepo = mockk<IngestionWebhookMessageRepository>()
  private val webhookSender = mockk<IngestionWebhookSender>()
  private val t0 = Instant.parse("2026-03-10T10:00:00Z")

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { experienceRepo.getAllCustomUnitsFlow() } returns flowOf(emptyList())
    every { experienceRepo.getSortedIngestions(any()) } returns flowOf(emptyList())
    every { experienceRepo.getIngestionsWithExperiencesFlow(any(), any()) } returns
        flowOf(emptyList())
    every { webhookRepository.getEnabledFlow() } returns flowOf(emptyList())
    coEvery { experienceRepo.update(any<Ingestion>()) } returns Unit
    coEvery { experienceRepo.getIntakeLimitsForSubstance(any()) } returns emptyList()
    coEvery { experienceRepo.getIngestionsWithCustomUnitsForSubstanceSince(any(), any()) } returns
        emptyList()
    coEvery { webhookMessageRepo.getByIngestion(any()) } returns emptyList()
    coEvery { webhookSender.deleteWithMessages(any()) } returns Unit
    coEvery { userPreferences.saveClonedIngestionTime(any()) } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun unit(id: Int, substance: String = "MDMA", unitName: String = "cap") =
      CustomUnit(
          id = id,
          substanceName = substance,
          name = "Green",
          administrationRoute = AdministrationRoute.ORAL,
          dose = 50.0,
          estimatedDoseStandardDeviation = null,
          isEstimate = false,
          isArchived = false,
          unit = unitName,
          originalUnit = "mg",
          note = "",
      )

  private fun createVm(
      id: Int = 7,
      externalScope: CoroutineScope = CoroutineScope(SupervisorJob() + testDispatcher),
  ): EditIngestionViewModel =
      EditIngestionViewModel(
          experienceRepo = experienceRepo,
          userPreferences = userPreferences,
          webhookService = webhookService,
          webhookRepository = webhookRepository,
          ingestionWebhookMessageRepository = webhookMessageRepo,
          ingestionWebhookSender = webhookSender,
          healthConnectIngestionSync = io.mockk.mockk(relaxed = true),
          externalScope = externalScope,
          state = SavedStateHandle(mapOf("ingestionId" to id)),
      )

  @Test
  fun `init hydrates point in time and time range fields accurately`() =
      runTest(testDispatcher) {
        val u = unit(5)
        val end = t0.plusSeconds(3600)
        val ing =
            EntityBuilders.ingestion(
                    id = 7,
                    substanceName = "MDMA",
                    time = t0,
                    endTime = end,
                    dose = 2.0,
                    isDoseAnEstimate = true,
                    estimatedDoseStandardDeviation = 0.5,
                    units = "cap",
                    experienceId = 3,
                    notes = "warm",
                    consumerName = "Bob",
                    customUnitId = 5,
                    administrationSite = "arm",
                )
                .copy(saltForm = "HCl", category = IngestionCategory.RECREATIONAL)
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, u))

        val vm = createVm(7)
        try {
          advanceUntilIdle()
          assertEquals("2", vm.dose)
          assertEquals("0.5", vm.estimatedDoseStandardDeviation)
          assertTrue(vm.isEstimate)
          assertTrue(vm.isKnown)
          assertEquals("cap", vm.units)
          assertEquals(3, vm.experienceId)
          assertEquals("warm", vm.note)
          assertEquals("Bob", vm.consumerName)
          assertEquals("arm", vm.administrationSite)
          assertEquals("HCl", vm.saltForm)
          assertEquals(IngestionCategory.RECREATIONAL, vm.ingestionCategory)
          assertEquals(u, vm.customUnit)
          assertEquals(IngestionTimePickerOption.TIME_RANGE, vm.ingestionTimePickerOptionFlow.value)
          assertEquals(t0.getLocalDateTime(), vm.localDateTimeStartFlow.value)
          assertEquals(end.getLocalDateTime(), vm.localDateTimeEndFlow.value)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `null ingestion init does not crash and done or delete is a safe no-op`() =
      runTest(testDispatcher) {
        every { experienceRepo.getIngestionFlow(99) } returns flowOf(null)
        val vm = createVm(99)
        var doneCount = 0
        try {
          advanceUntilIdle()
          assertNull(vm.ingestion)
          vm.onDoneTap { doneCount++ }
          advanceUntilIdle()
          vm.deleteIngestion { doneCount++ }
          advanceUntilIdle()
          assertEquals(2, doneCount)
          coVerify(exactly = 0) { experienceRepo.update(any<Ingestion>()) }
          coVerify(exactly = 0) { webhookSender.deleteWithMessages(any()) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `start and end time changes keep valid ordering and custom unit updates units`() =
      runTest(testDispatcher) {
        val ing = EntityBuilders.ingestion(id = 7, substanceName = "LSD", time = t0, units = "ug")
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, null))
        val vm = createVm(7)
        try {
          advanceUntilIdle()
          val laterStart = t0.plus(2, ChronoUnit.HOURS)
          vm.onChangeStartTime(laterStart.getLocalDateTime())
          advanceUntilIdle()
          assertEquals(
              laterStart.plus(30, ChronoUnit.MINUTES).getLocalDateTime(),
              vm.localDateTimeEndFlow.value,
          )

          val earlierEnd = t0.minus(1, ChronoUnit.HOURS)
          vm.onChangeEndTime(earlierEnd.getLocalDateTime())
          advanceUntilIdle()
          assertEquals(
              earlierEnd.minus(30, ChronoUnit.MINUTES).getLocalDateTime(),
              vm.localDateTimeStartFlow.value,
          )

          vm.onChangeCustomUnit(unit(8, substance = "LSD", unitName = "tab"))
          assertEquals("tab", vm.units)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  private fun stubWebhookEdit(activeHook: Webhook) {
    val movedHook =
        Webhook(
            id = 2,
            name = "B",
            url = "https://discord.com/api/webhooks/2/b",
            isEnabled = true,
        )
    val linkActive =
        IngestionWebhookMessage(id = 1, ingestionId = 7, webhookId = 1, messageId = "m1")
    val linkMoved =
        IngestionWebhookMessage(id = 2, ingestionId = 7, webhookId = 2, messageId = "m2")
    coEvery { webhookMessageRepo.getByIngestion(7) } returns listOf(linkActive, linkMoved)
    coEvery { webhookRepository.getById(1) } returns activeHook
    coEvery { webhookRepository.getById(2) } returns movedHook
    coEvery { webhookMessageRepo.isCurrentDestination(linkActive, activeHook.url) } returns true
    coEvery { webhookMessageRepo.isCurrentDestination(linkMoved, movedHook.url) } returns false
    coEvery { experienceRepo.getWebhookDisplayValues(any()) } returns (25.0 to "mg")
    coEvery {
      webhookService.editWebhook(
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
          any(),
      )
    } returns WebhookResult(success = false, messageId = null, error = RuntimeException("net"))
  }

  @Test
  fun `onDoneTap evaluates expressions clears unknown or blank fields and updates webhooks`() =
      runTest(testDispatcher) {
        val ing =
            EntityBuilders.ingestion(
                id = 7,
                substanceName = "Ketamine",
                time = t0,
                dose = 10.0,
                isDoseAnEstimate = true,
                estimatedDoseStandardDeviation = 2.0,
                units = "mg",
                consumerName = "Alice",
                administrationSite = "left",
            )
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, null))
        val activeHook =
            Webhook(
                id = 1,
                name = "A",
                url = "https://discord.com/api/webhooks/1/a",
                isEnabled = true,
            )
        stubWebhookEdit(activeHook)

        val vm = createVm(7)
        try {
          advanceUntilIdle()
          vm.onDoseChange("20 + 5")
          vm.onChangeConsumerName("   ")
          vm.onChangeAdministrationSite("")
          vm.onChangeSaltForm("  ")
          vm.onChangeIsEstimate(false)
          var saved = false
          vm.onDoneTap { saved = true }
          advanceUntilIdle()

          assertTrue(saved)
          coVerify(exactly = 1) {
            experienceRepo.update(
                match<Ingestion> {
                  it.dose == 25.0 &&
                      it.estimatedDoseStandardDeviation == null &&
                      it.consumerName == null &&
                      it.administrationSite == null &&
                      it.saltForm == null
                }
            )
          }
          coVerify(exactly = 1) {
            webhookService.editWebhook(
                activeHook.url,
                "m1",
                "User",
                "Ketamine",
                25.0,
                "mg",
                false,
                any(),
                null,
                any(),
                WebhookService.DEFAULT_TEMPLATE,
                true,
                any(),
                null,
                null,
            )
          }

          vm.toggleIsKnown()
          assertFalse(vm.isKnown)
          vm.onDoneTap()
          advanceUntilIdle()
          coVerify { experienceRepo.update(match<Ingestion> { it.dose == null }) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `onDoneClicked checks intake limits only for self and handles dismiss or confirm`() =
      runTest(testDispatcher) {
        val ing =
            EntityBuilders.ingestion(
                id = 7,
                substanceName = "Caffeine",
                time = t0,
                dose = 50.0,
                units = "mg",
            )
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, null))
        val limit =
            IntakeLimit(
                id = 1,
                substanceName = "Caffeine",
                limitType = IntakeLimitType.DOSE,
                maxDose = 200.0,
                unit = "mg",
                maxCount = null,
                windowSeconds = 86_400,
                warningPercent = 80,
            )
        coEvery { experienceRepo.getIntakeLimitsForSubstance("Caffeine") } returns listOf(limit)

        val vm = createVm(7)
        try {
          advanceUntilIdle()
          vm.onDoseChange("250")
          var savedCount = 0
          vm.onDoneClicked { savedCount++ }
          advanceUntilIdle()

          assertTrue(vm.isShowingLimitWarning)
          assertEquals(1, vm.limitWarningStatuses.size)
          assertEquals(0, savedCount)

          vm.dismissLimitWarning()
          assertFalse(vm.isShowingLimitWarning)

          vm.onDoneClicked { savedCount++ }
          advanceUntilIdle()
          vm.confirmLimitWarningAndSave()
          advanceUntilIdle()
          assertEquals(1, savedCount)
          coVerify(exactly = 1) { experienceRepo.update(any<Ingestion>()) }

          // Consumer name set skips personal intake limits even on high doses.
          vm.onChangeConsumerName("Guest")
          vm.onDoneClicked { savedCount++ }
          advanceUntilIdle()
          assertFalse(vm.isShowingLimitWarning)
          assertEquals(2, savedCount)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `delete matchingCustomUnits and relevantExperiences behave correctly`() =
      runTest(testDispatcher) {
        val ing =
            EntityBuilders.ingestion(id = 7, substanceName = "MDMA", time = t0, customUnitId = 10)
        val matchingOther = unit(11, substance = "MDMA")
        val sameUnit = unit(10, substance = "MDMA")
        val wrongSubstance = unit(12, substance = "LSD")
        val exp1 = Experience(id = 1, title = "Party", text = "", sortDate = t0, location = null)
        val exp2 = Experience(id = 2, title = "Home", text = "", sortDate = t0, location = null)
        val ingWithExp =
            listOf(
                IngestionWithExperienceAndCustomUnit(ing, exp1, null),
                IngestionWithExperienceAndCustomUnit(ing.copy(id = 8), exp1, null),
                IngestionWithExperienceAndCustomUnit(ing.copy(id = 9), exp2, null),
            )
        every { experienceRepo.getIngestionFlow(7) } returns
            MutableStateFlow(IngestionWithCompanionAndCustomUnit(ing, null, null))
        every { experienceRepo.getAllCustomUnitsFlow() } returns
            flowOf(listOf(matchingOther, sameUnit, wrongSubstance))
        every { experienceRepo.getIngestionsWithExperiencesFlow(any(), any()) } returns
            flowOf(ingWithExp)
        every { experienceRepo.getSortedIngestions(any()) } returns
            flowOf(
                listOf(
                    ing.copy(consumerName = "Zoe"),
                    ing.copy(consumerName = null),
                    ing.copy(consumerName = "Zoe"),
                )
            )

        val vm = createVm(7)
        try {
          val units =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.matchingCustomUnits.first { it.isNotEmpty() } }
              }
          val experiences =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.relevantExperiences.first { it.isNotEmpty() } }
              }
          val consumers =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.sortedConsumerNamesFlow.first { it.isNotEmpty() } }
              }
          assertEquals(listOf(matchingOther, sameUnit), units)
          assertEquals(
              listOf(ExperienceOption(1, "Party"), ExperienceOption(2, "Home")),
              experiences,
          )
          assertEquals(listOf("Zoe"), consumers)

          var deleted = false
          vm.deleteIngestion { deleted = true }
          vm.saveClonedIngestionTime()
          advanceUntilIdle()
          assertTrue(deleted)
          coVerify(exactly = 1) { webhookSender.deleteWithMessages(ing) }
          coVerify(exactly = 1) { userPreferences.saveClonedIngestionTime(t0) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `onSelectNewExperience inserts a new experience and assigns its id on save`() =
      runTest(testDispatcher) {
        val ing = EntityBuilders.ingestion(id = 7, substanceName = "MDMA", time = t0)
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, null))
        coEvery { experienceRepo.insert(any<Experience>()) } returns 42

        val vm = createVm(7)
        try {
          advanceUntilIdle()
          vm.onSelectNewExperience()
          assertTrue(vm.isNewExperience)

          vm.onChangeExperienceId(9)
          assertFalse(vm.isNewExperience)
          assertEquals(9, vm.experienceId)

          vm.onSelectNewExperience()
          assertTrue(vm.isNewExperience)

          var saved = false
          vm.onDoneTap { saved = true }
          advanceUntilIdle()

          assertTrue(saved)
          assertFalse(vm.isNewExperience)
          assertEquals(42, vm.experienceId)
          coVerify(exactly = 1) {
            experienceRepo.insert(
                match<Experience> {
                  it.id == 0 && it.sortDate == t0 && it.title.isNotBlank() && it.location == null
                }
            )
          }
          coVerify(exactly = 1) {
            experienceRepo.update(match<Ingestion> { it.experienceId == 42 })
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `unreadable dose text blocks saving instead of clearing the dose`() =
      runTest(testDispatcher) {
        val ing = EntityBuilders.ingestion(id = 7, substanceName = "MDMA", time = t0, dose = 100.0)
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, null))
        val vm = createVm(7)
        try {
          advanceUntilIdle()
          var savedCount = 0
          vm.onDoseChange("5 mg")
          vm.onDoneClicked { savedCount++ }
          advanceUntilIdle()
          assertFalse(vm.isDoseInputReadable)
          assertEquals(0, savedCount)
          coVerify(exactly = 0) { experienceRepo.update(any<Ingestion>()) }

          vm.onDoseChange("")
          vm.onDoneClicked { savedCount++ }
          advanceUntilIdle()
          assertEquals(1, savedCount)
          coVerify(exactly = 1) { experienceRepo.update(match<Ingestion> { it.dose == null }) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `editing the note keeps a time in the repeated hour`() {
    val zone = TimeZone.getDefault()
    TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
    try {
      runTest(testDispatcher) {
        // 02:30 for the second time, after clocks went back at 01:00 UTC.
        val start = Instant.parse("2025-10-26T01:30:00Z")
        val end = start.plusSeconds(600)
        val ing =
            EntityBuilders.ingestion(id = 7, substanceName = "MDMA", time = start, endTime = end)
        every { experienceRepo.getIngestionFlow(7) } returns
            flowOf(IngestionWithCompanionAndCustomUnit(ing, null, null))
        val vm = createVm(7)
        try {
          advanceUntilIdle()
          vm.note = "warm"
          vm.onDoneClicked {}
          advanceUntilIdle()
          coVerify(exactly = 1) {
            experienceRepo.update(
                match<Ingestion> { it.notes == "warm" && it.time == start && it.endTime == end }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
    } finally {
      TimeZone.setDefault(zone)
    }
  }
}
